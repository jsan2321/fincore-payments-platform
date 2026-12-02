import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Zero-dependency local JWKS server and dev JWT minter for FinCore (FR-PLT-010, NFR-POR-002).
 *
 * <p>Emulates Cognito JWT claim shape ({@code sub}, {@code cognito:groups}, {@code iss},
 * {@code aud}, {@code token_use}, {@code iat}, {@code exp}) using a runtime-generated RSA-2048
 * keypair stored outside version control.
 */
public final class DevJwtTool {

  private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
  private static final String DEFAULT_ISSUER = "http://dev-jwt:8090";
  private static final String DEFAULT_AUDIENCE = "fincore-local";
  private static final long DEFAULT_TTL_SECONDS = 3600L;

  private DevJwtTool() {}

  public static void main(String[] args) throws Exception {
    if (args.length == 0) {
      printUsageAndExit();
    }
    switch (args[0]) {
      case "serve" -> runServer();
      case "mint" -> runMintCli(Arrays.copyOfRange(args, 1, args.length));
      case "verify" -> runVerifySelfTest();
      default -> printUsageAndExit();
    }
  }

  private static void runServer() throws Exception {
    int port = Integer.parseInt(envOrDefault("PORT", "8090"));
    Path keyDir = Path.of(envOrDefault("KEY_DIR", "scripts/dev-jwt/.keys"));
    String defaultIssuer = envOrDefault("JWT_ISSUER", DEFAULT_ISSUER);
    String defaultAudience = envOrDefault("JWT_AUDIENCE", DEFAULT_AUDIENCE);

    RsaKeyMaterial keys = loadOrCreateKeyPair(keyDir);
    String jwksJson = buildJwksJson(keys);
    String oidcJson = buildOidcConfigJson(defaultIssuer);

    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext(
        "/health",
        exchange -> sendJson(exchange, 200, "{\"status\":\"UP\"}"));
    server.createContext(
        "/.well-known/jwks.json",
        exchange -> sendJson(exchange, 200, jwksJson));
    server.createContext(
        "/.well-known/openid-configuration",
        exchange -> sendJson(exchange, 200, oidcJson));
    server.createContext(
        "/token",
        exchange -> {
          Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
          String sub = params.getOrDefault("sub", "11111111-1111-1111-1111-111111111111");
          String group = params.getOrDefault("group", "CUSTOMER");
          String iss = params.getOrDefault("iss", defaultIssuer);
          String aud = params.getOrDefault("aud", defaultAudience);
          long ttl = Long.parseLong(params.getOrDefault("ttl", String.valueOf(DEFAULT_TTL_SECONDS)));
          try {
            String token = mintJwt(keys, sub, group, iss, aud, ttl);
            String body = "{\"token\":\"" + token + "\",\"sub\":\"" + escapeJson(sub)
                + "\",\"group\":\"" + escapeJson(group) + "\"}";
            sendJson(exchange, 200, body);
          } catch (IllegalArgumentException ex) {
            sendJson(exchange, 400, "{\"error\":\"" + escapeJson(ex.getMessage()) + "\"}");
          } catch (GeneralSecurityException ex) {
            sendJson(exchange, 500, "{\"error\":\"signing failed\"}");
          }
        });

    server.start();
    System.out.println("[dev-jwt] Listening on :" + port + " (kid=" + keys.kid() + ", iss=" + defaultIssuer + ")");
  }

  private static void runMintCli(String[] args) throws Exception {
    String sub = "11111111-1111-1111-1111-111111111111";
    String group = "CUSTOMER";
    String iss = envOrDefault("JWT_ISSUER", DEFAULT_ISSUER);
    String aud = envOrDefault("JWT_AUDIENCE", DEFAULT_AUDIENCE);
    long ttl = DEFAULT_TTL_SECONDS;
    Path keyDir = Path.of(envOrDefault("KEY_DIR", "scripts/dev-jwt/.keys"));

    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--sub" -> sub = requireArg(args, ++i, "--sub");
        case "--group" -> group = requireArg(args, ++i, "--group");
        case "--iss" -> iss = requireArg(args, ++i, "--iss");
        case "--aud" -> aud = requireArg(args, ++i, "--aud");
        case "--ttl" -> ttl = Long.parseLong(requireArg(args, ++i, "--ttl"));
        case "--key-dir" -> keyDir = Path.of(requireArg(args, ++i, "--key-dir"));
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(2);
        }
      }
    }

    RsaKeyMaterial keys = loadOrCreateKeyPair(keyDir);
    System.out.println(mintJwt(keys, sub, group, iss, aud, ttl));
  }

  private static void runVerifySelfTest() throws Exception {
    Path tmpDir = Files.createTempDirectory("fincore-dev-jwt-test");
    RsaKeyMaterial keys = loadOrCreateKeyPair(tmpDir);
    String jwt = mintJwt(keys, "11111111-1111-1111-1111-111111111111", "CUSTOMER", DEFAULT_ISSUER, DEFAULT_AUDIENCE, 300);
    String[] parts = jwt.split("\\.");
    if (parts.length != 3) {
      throw new IllegalStateException("Expected 3 JWT segments");
    }
    Signature verifier = Signature.getInstance("SHA256withRSA");
    verifier.initVerify(keys.publicKey());
    verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
    byte[] sig = Base64.getUrlDecoder().decode(parts[2]);
    if (!verifier.verify(sig)) {
      throw new IllegalStateException("RS256 signature verification failed");
    }
    String jwks = buildJwksJson(keys);
    if (!jwks.contains("\"kty\":\"RSA\"") || !jwks.contains(keys.kid())) {
      throw new IllegalStateException("Invalid JWKS payload");
    }
    System.out.println("DevJwtTool self-test passed (kid=" + keys.kid() + ")");
  }

  static String mintJwt(
      RsaKeyMaterial keys, String sub, String group, String iss, String aud, long ttlSeconds)
      throws GeneralSecurityException {
    if (!group.equals("CUSTOMER") && !group.equals("ANALYST") && !group.equals("ADMIN")) {
      throw new IllegalArgumentException("group must be CUSTOMER, ANALYST, or ADMIN");
    }
    Instant now = Instant.now();
    long iat = now.getEpochSecond();
    long exp = iat + ttlSeconds;

    String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"" + escapeJson(keys.kid()) + "\"}";
    String payloadJson =
        "{"
            + "\"sub\":\"" + escapeJson(sub) + "\","
            + "\"iss\":\"" + escapeJson(iss) + "\","
            + "\"aud\":\"" + escapeJson(aud) + "\","
            + "\"token_use\":\"id\","
            + "\"cognito:groups\":[\"" + escapeJson(group) + "\"],"
            + "\"jti\":\"" + UUID.randomUUID() + "\","
            + "\"iat\":" + iat + ","
            + "\"exp\":" + exp
            + "}";

    String encodedHeader = B64_URL.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
    String encodedPayload = B64_URL.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
    String signingInput = encodedHeader + "." + encodedPayload;

    Signature signer = Signature.getInstance("SHA256withRSA");
    signer.initSign(keys.privateKey());
    signer.update(signingInput.getBytes(StandardCharsets.UTF_8));
    String encodedSig = B64_URL.encodeToString(signer.sign());
    return signingInput + "." + encodedSig;
  }

  private static RsaKeyMaterial loadOrCreateKeyPair(Path keyDir)
      throws IOException, GeneralSecurityException {
    Files.createDirectories(keyDir);
    Path privPath = keyDir.resolve("private.pkcs8");
    Path pubPath = keyDir.resolve("public.x509");

    if (Files.exists(privPath) && Files.exists(pubPath)) {
      KeyFactory kf = KeyFactory.getInstance("RSA");
      PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privPath)));
      RSAPublicKey pub =
          (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pubPath)));
      return new RsaKeyMaterial(priv, pub, computeKid(pub));
    }

    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair pair = kpg.generateKeyPair();
    Files.write(privPath, pair.getPrivate().getEncoded());
    Files.write(pubPath, pair.getPublic().getEncoded());
    RSAPublicKey pub = (RSAPublicKey) pair.getPublic();
    return new RsaKeyMaterial(pair.getPrivate(), pub, computeKid(pub));
  }

  private static String computeKid(RSAPublicKey pub) throws GeneralSecurityException {
    byte[] digest = MessageDigest.getInstance("SHA-256").digest(pub.getEncoded());
    return B64_URL.encodeToString(Arrays.copyOf(digest, 8));
  }

  private static String buildJwksJson(RsaKeyMaterial keys) {
    String n = B64_URL.encodeToString(unsignedBytes(keys.publicKey().getModulus()));
    String e = B64_URL.encodeToString(unsignedBytes(keys.publicKey().getPublicExponent()));
    return "{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"" + escapeJson(keys.kid())
        + "\",\"use\":\"sig\",\"alg\":\"RS256\",\"n\":\"" + n + "\",\"e\":\"" + e + "\"}]}";
  }

  private static String buildOidcConfigJson(String issuer) {
    return "{\"issuer\":\"" + escapeJson(issuer) + "\",\"jwks_uri\":\""
        + escapeJson(issuer) + "/.well-known/jwks.json\"}";
  }

  private static byte[] unsignedBytes(BigInteger value) {
    byte[] raw = value.toByteArray();
    if (raw.length > 1 && raw[0] == 0) {
      return Arrays.copyOfRange(raw, 1, raw.length);
    }
    return raw;
  }

  private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(bytes);
    }
  }

  private static Map<String, String> parseQuery(String rawQuery) {
    Map<String, String> result = new HashMap<>();
    if (rawQuery == null || rawQuery.isBlank()) {
      return result;
    }
    for (String pair : rawQuery.split("&")) {
      int idx = pair.indexOf('=');
      if (idx > 0) {
        String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
        String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
        result.put(k, v);
      }
    }
    return result;
  }

  private static String requireArg(String[] args, int idx, String flag) {
    if (idx >= args.length) {
      throw new IllegalArgumentException("Missing value for " + flag);
    }
    return args[idx];
  }

  private static String envOrDefault(String name, String fallback) {
    String v = System.getenv(name);
    return (v == null || v.isBlank()) ? fallback : v;
  }

  private static String escapeJson(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static void printUsageAndExit() {
    System.err.println("Usage: DevJwtTool <serve|mint|verify> [options]");
    System.exit(2);
  }

  private record RsaKeyMaterial(PrivateKey privateKey, RSAPublicKey publicKey, String kid) {}
}
