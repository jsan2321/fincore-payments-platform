package com.fincore.risk.adapters.out.s3;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.adapters.out.dynamodb.AwsClientConfig;
import com.fincore.risk.domain.ports.ReportStoragePort;
import com.fincore.risk.domain.reports.DailyReport;
import com.fincore.risk.domain.reports.PresignedReportUrl;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

/** S3 report persistence and 15-minute pre-signed GET URL generator. */
public class S3ReportStorage implements ReportStoragePort {

  private final S3Client s3;
  private final S3Presigner presigner;
  private final String bucketName;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public S3ReportStorage(
      String region,
      String endpointUrl,
      String bucketName,
      ObjectMapper objectMapper,
      Clock clock) {
    this(region, endpointUrl, endpointUrl, bucketName, objectMapper, clock);
  }

  public S3ReportStorage(
      String region,
      String endpointUrl,
      String presignEndpointUrl,
      String bucketName,
      ObjectMapper objectMapper,
      Clock clock) {
    this(
        createS3Client(region, endpointUrl),
        createPresigner(
            region,
            (presignEndpointUrl == null || presignEndpointUrl.isBlank())
                ? endpointUrl
                : presignEndpointUrl),
        bucketName,
        objectMapper,
        clock);
  }

  public S3ReportStorage(
      S3Client s3,
      S3Presigner presigner,
      String bucketName,
      ObjectMapper objectMapper,
      Clock clock) {
    this.s3 = s3;
    this.presigner = presigner;
    this.bucketName = bucketName;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Override
  public void storeReport(DailyReport report) {
    try {
      String json = objectMapper.writeValueAsString(report);
      s3.putObject(
          PutObjectRequest.builder()
              .bucket(bucketName)
              .key(reportKey(report.reportId()))
              .contentType("application/json")
              .build(),
          RequestBody.fromString(json, StandardCharsets.UTF_8));
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to serialize DailyReport", ex);
    }
  }

  @Override
  public Optional<PresignedReportUrl> presignDownload(String reportId, Duration validFor) {
    String key = reportKey(reportId);
    try {
      s3.headObject(HeadObjectRequest.builder().bucket(bucketName).key(key).build());
    } catch (NoSuchKeyException ex) {
      return Optional.empty();
    } catch (S3Exception ex) {
      if (ex.statusCode() == 404) {
        return Optional.empty();
      }
      throw ex;
    }

    Instant expiresAt = Instant.now(clock).plus(validFor);
    var presigned =
        presigner.presignGetObject(
            GetObjectPresignRequest.builder()
                .signatureDuration(validFor)
                .getObjectRequest(GetObjectRequest.builder().bucket(bucketName).key(key).build())
                .build());
    return Optional.of(new PresignedReportUrl(reportId, presigned.url().toString(), expiresAt));
  }

  private static String reportKey(String reportId) {
    return "reports/" + reportId + ".json";
  }

  private static S3Client createS3Client(String region, String endpointUrl) {
    S3Configuration s3Config = S3Configuration.builder().pathStyleAccessEnabled(true).build();
    S3ClientBuilder builder =
        S3Client.builder()
            .region(Region.of(region))
            .serviceConfiguration(s3Config)
            .httpClientBuilder(UrlConnectionHttpClient.builder());
    if (endpointUrl != null && !endpointUrl.isBlank()) {
      builder
          .endpointOverride(URI.create(endpointUrl))
          .credentialsProvider(AwsClientConfig.localCredentials());
    } else {
      builder.credentialsProvider(DefaultCredentialsProvider.create());
    }
    return builder.build();
  }

  private static S3Presigner createPresigner(String region, String endpointUrl) {
    S3Configuration s3Config = S3Configuration.builder().pathStyleAccessEnabled(true).build();
    S3Presigner.Builder builder =
        S3Presigner.builder().region(Region.of(region)).serviceConfiguration(s3Config);
    if (endpointUrl != null && !endpointUrl.isBlank()) {
      builder
          .endpointOverride(URI.create(endpointUrl))
          .credentialsProvider(AwsClientConfig.localCredentials());
    } else {
      builder.credentialsProvider(DefaultCredentialsProvider.create());
    }
    return builder.build();
  }
}
