package com.fincore.payments.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

/** Configures AWS SDK v2 SQS client with optional Floci endpoint override (CON-07). */
@Configuration
public class SqsConfig {

  @Bean
  public SqsClient sqsClient(
      @Value("${fincore.aws.region:us-east-1}") String region,
      @Value("${fincore.aws.endpoint-url:}") String endpointUrl) {
    SqsClientBuilder builder =
        SqsClient.builder()
            .region(Region.of(region))
            .httpClientBuilder(
                UrlConnectionHttpClient.builder()
                    .connectionTimeout(Duration.ofSeconds(2))
                    .socketTimeout(Duration.ofSeconds(3)));
    if (endpointUrl != null && !endpointUrl.isBlank()) {
      builder
          .endpointOverride(URI.create(endpointUrl))
          .credentialsProvider(
              StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")));
    }
    return builder.build();
  }
}
