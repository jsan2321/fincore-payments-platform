package com.fincore.risk.scorer;

import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fincore.risk.adapters.out.dynamodb.AwsClientConfig;
import java.net.URI;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/**
 * Local long-polling SQS runner invoking {@link RiskScorerHandler} against Floci for Docker Compose
 * local end-to-end execution.
 */
public final class LocalSqsPoller {

  private static final Logger log = LoggerFactory.getLogger(LocalSqsPoller.class);

  private LocalSqsPoller() {}

  public static void main(String[] args) {
    RiskScorerConfig config = RiskScorerConfig.fromEnv();
    SqsClient sqs = createSqsClient(config.awsRegion(), config.awsEndpointUrl());
    RiskScorerHandler handler = new RiskScorerHandler(config);

    log.info("Starting LocalSqsPoller on queueUrl={}", config.queueUrl());
    while (!Thread.currentThread().isInterrupted()) {
      try {
        pollOnce(sqs, config.queueUrl(), handler);
      } catch (Exception ex) {
        log.warn("Poll cycle error on queueUrl={}", config.queueUrl(), ex);
        sleepQuietly(2000L);
      }
    }
  }

  public static void pollOnce(SqsClient sqs, String queueUrl, RiskScorerHandler handler) {
    List<Message> messages =
        sqs.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(10)
                    .waitTimeSeconds(5)
                    .build())
            .messages();
    if (messages.isEmpty()) {
      return;
    }

    SQSEvent event = new SQSEvent();
    event.setRecords(messages.stream().map(LocalSqsPoller::toLambdaMessage).toList());
    var response = handler.handleRequest(event, null);
    var failedIds =
        response.getBatchItemFailures().stream()
            .map(f -> f.getItemIdentifier())
            .collect(java.util.stream.Collectors.toSet());

    for (Message msg : messages) {
      if (!failedIds.contains(msg.messageId())) {
        sqs.deleteMessage(
            DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(msg.receiptHandle())
                .build());
      }
    }
  }

  private static SQSEvent.SQSMessage toLambdaMessage(Message msg) {
    SQSEvent.SQSMessage sqsMessage = new SQSEvent.SQSMessage();
    sqsMessage.setMessageId(msg.messageId());
    sqsMessage.setBody(msg.body());
    sqsMessage.setReceiptHandle(msg.receiptHandle());
    return sqsMessage;
  }

  private static SqsClient createSqsClient(String region, String endpointUrl) {
    SqsClientBuilder builder =
        SqsClient.builder()
            .region(Region.of(region))
            .httpClientBuilder(UrlConnectionHttpClient.builder());
    if (endpointUrl != null && !endpointUrl.isBlank()) {
      builder
          .endpointOverride(URI.create(endpointUrl))
          .credentialsProvider(AwsClientConfig.localCredentials());
    }
    return builder.build();
  }

  private static void sleepQuietly(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
    }
  }
}
