package com.fincore.payments.outbox.adapters.out.sqs;

import com.fincore.payments.config.OutboxProperties;
import com.fincore.payments.outbox.application.EventPublisher;
import com.fincore.payments.outbox.domain.OutboxEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Publishes claimed outbox batches to SQS with {@code correlationId} attributes. */
@Component
public class SqsEventPublisher implements EventPublisher {

  private static final Logger log = LoggerFactory.getLogger(SqsEventPublisher.class);

  private final SqsClient sqsClient;
  private final OutboxProperties properties;
  private final ObjectMapper objectMapper;

  public SqsEventPublisher(
      SqsClient sqsClient, OutboxProperties properties, ObjectMapper objectMapper) {
    this.sqsClient = sqsClient;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Override
  public Set<Long> publishBatch(List<OutboxEvent> batch) {
    if (batch.isEmpty()) {
      return Set.of();
    }

    Map<String, List<OutboxEvent>> byQueue =
        batch.stream().collect(Collectors.groupingBy(e -> resolveQueueUrl(e.eventType())));
    Set<Long> failedIds = new HashSet<>();

    for (Map.Entry<String, List<OutboxEvent>> group : byQueue.entrySet()) {
      String queueUrl = group.getKey();
      List<OutboxEvent> events = group.getValue();
      try {
        List<SendMessageBatchRequestEntry> entries =
            events.stream().map(this::toBatchEntry).toList();
        SendMessageBatchResponse response =
            sqsClient.sendMessageBatch(
                SendMessageBatchRequest.builder().queueUrl(queueUrl).entries(entries).build());
        if (response.hasFailed()) {
          for (BatchResultErrorEntry err : response.failed()) {
            failedIds.add(Long.parseLong(err.id()));
            log.warn(
                "SQS batch item failed id={} code={} message={}",
                err.id(),
                err.code(),
                err.message());
          }
        }
      } catch (Exception ex) {
        log.warn("SQS batch publish failed for queueUrl={}: {}", queueUrl, ex.getMessage());
        events.forEach(e -> failedIds.add(e.id()));
      }
    }
    return failedIds;
  }

  private SendMessageBatchRequestEntry toBatchEntry(OutboxEvent event) {
    Map<String, MessageAttributeValue> attrs = new HashMap<>();
    attrs.put(
        "eventType",
        MessageAttributeValue.builder().dataType("String").stringValue(event.eventType()).build());
    String correlationId = extractCorrelationId(event.payloadJson());
    if (correlationId != null && !correlationId.isBlank()) {
      attrs.put(
          "correlationId",
          MessageAttributeValue.builder().dataType("String").stringValue(correlationId).build());
    }
    return SendMessageBatchRequestEntry.builder()
        .id(String.valueOf(event.id()))
        .messageBody(event.payloadJson())
        .messageAttributes(attrs)
        .build();
  }

  private String resolveQueueUrl(String eventType) {
    if ("TransferCompleted".equals(eventType)) {
      return properties.queues().paymentsToRisk();
    }
    throw new IllegalArgumentException("No SQS queue configured for eventType: " + eventType);
  }

  private String extractCorrelationId(String payloadJson) {
    try {
      JsonNode node = objectMapper.readTree(payloadJson);
      JsonNode corr = node.get("correlationId");
      return corr != null && !corr.isNull() ? corr.asText() : null;
    } catch (Exception ex) {
      return null;
    }
  }
}
