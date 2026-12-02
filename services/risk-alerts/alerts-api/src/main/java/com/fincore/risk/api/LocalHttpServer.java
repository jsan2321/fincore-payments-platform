package com.fincore.risk.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lightweight JDK {@link HttpServer} adapting HTTP requests into API Gateway HTTP API v2 events for
 * local Docker Compose runs.
 */
public final class LocalHttpServer {

  private static final Logger log = LoggerFactory.getLogger(LocalHttpServer.class);

  private LocalHttpServer() {}

  public static void main(String[] args) throws IOException {
    AlertsApiConfig config = AlertsApiConfig.fromEnv();
    AlertsApiHandler handler = new AlertsApiHandler(config);

    HttpServer server = HttpServer.create(new InetSocketAddress(config.localPort()), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", exchange -> dispatch(exchange, handler));
    server.start();
    log.info("Started alerts-api LocalHttpServer on port={}", config.localPort());
  }

  private static void dispatch(HttpExchange exchange, AlertsApiHandler handler) throws IOException {
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

    Map<String, String> headers = new HashMap<>();
    exchange
        .getRequestHeaders()
        .forEach(
            (k, values) -> {
              if (!values.isEmpty()) {
                headers.put(k, values.get(0));
              }
            });

    APIGatewayV2HTTPEvent.RequestContext.Http httpCtx =
        APIGatewayV2HTTPEvent.RequestContext.Http.builder()
            .withMethod(exchange.getRequestMethod())
            .withPath(exchange.getRequestURI().getPath())
            .build();
    APIGatewayV2HTTPEvent event =
        APIGatewayV2HTTPEvent.builder()
            .withRawPath(exchange.getRequestURI().getPath())
            .withHeaders(headers)
            .withQueryStringParameters(parseQuery(exchange.getRequestURI().getRawQuery()))
            .withRequestContext(
                APIGatewayV2HTTPEvent.RequestContext.builder().withHttp(httpCtx).build())
            .withBody(body)
            .withIsBase64Encoded(false)
            .build();

    APIGatewayV2HTTPResponse response = handler.handleRequest(event, null);
    if (response.getHeaders() != null) {
      response.getHeaders().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
    }
    byte[] outBytes =
        response.getBody() == null
            ? new byte[0]
            : response.getBody().getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(response.getStatusCode(), outBytes.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(outBytes);
    }
  }

  private static Map<String, String> parseQuery(String rawQuery) {
    Map<String, String> params = new HashMap<>();
    if (rawQuery == null || rawQuery.isBlank()) {
      return params;
    }
    for (String pair : rawQuery.split("&")) {
      int idx = pair.indexOf('=');
      if (idx > 0) {
        String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
        String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
        params.put(key, val);
      }
    }
    return params;
  }
}
