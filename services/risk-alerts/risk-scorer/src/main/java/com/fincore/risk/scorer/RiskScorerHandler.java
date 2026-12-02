package com.fincore.risk.scorer;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fincore.risk.adapters.out.bedrock.BedrockExplainer;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.adapters.out.bedrock.StubExplainer;
import com.fincore.risk.adapters.out.dynamodb.AwsClientConfig;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAlertRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbDailyCapAdapter;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbRiskTransactionAdapter;
import com.fincore.risk.adapters.out.dynamodb.RiskTableNames;
import com.fincore.risk.application.ScoreTransferUseCase;
import com.fincore.risk.domain.ports.AiExplainer;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.scoring.TransferSignal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/**
 * Plain Java 21 SQS Lambda consumer for {@code q-payments-to-risk} with partial batch failure
 * reporting.
 */
public class RiskScorerHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

  private static final Logger log = LoggerFactory.getLogger(RiskScorerHandler.class);

  private final ScoreTransferUseCase scoreTransferUseCase;
  private final TransferEventParser eventParser;

  public RiskScorerHandler() {
    this(RiskScorerConfig.fromEnv());
  }

  public RiskScorerHandler(RiskScorerConfig config) {
    this(
        createUseCase(config),
        new TransferEventParser(
            new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)));
  }

  public RiskScorerHandler(
      ScoreTransferUseCase scoreTransferUseCase, TransferEventParser eventParser) {
    this.scoreTransferUseCase = scoreTransferUseCase;
    this.eventParser = eventParser;
  }

  private static ScoreTransferUseCase createUseCase(RiskScorerConfig config) {
    ObjectMapper mapper =
        new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    DynamoDbClient ddb =
        AwsClientConfig.createDynamoDbClient(config.awsRegion(), config.awsEndpointUrl());
    RiskTableNames tables = RiskTableNames.defaults();
    DynamoDbRiskTransactionAdapter txAdapter = new DynamoDbRiskTransactionAdapter(ddb, tables);
    DynamoDbAlertRepository alertRepo = new DynamoDbAlertRepository(ddb, tables, mapper);
    RiskScoringEngine engine = new RiskScoringEngine(config.riskConfig(), Clock.systemUTC());
    AiExplainer explainer =
        "BEDROCK".equalsIgnoreCase(config.aiExplainerMode())
            ? new BedrockExplainer(
                config.bedrockRegion(),
                config.bedrockModelId(),
                config.bedrockGuardrailId(),
                config.bedrockGuardrailVersion(),
                config.bedrockTimeoutSeconds(),
                config.bedrockDailyCap(),
                PromptLoader.load(PromptLoader.DEFAULT_VERSION),
                mapper,
                new DynamoDbDailyCapAdapter(ddb, tables.aiUsageCounter()),
                Clock.systemUTC())
            : new StubExplainer();
    return new ScoreTransferUseCase(
        engine, txAdapter, txAdapter, txAdapter, alertRepo, explainer, Clock.systemUTC());
  }

  @Override
  public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
    List<SQSBatchResponse.BatchItemFailure> failures = new ArrayList<>();
    if (event == null || event.getRecords() == null) {
      return SQSBatchResponse.builder().withBatchItemFailures(failures).build();
    }
    for (SQSEvent.SQSMessage msg : event.getRecords()) {
      try {
        processMessage(msg);
      } catch (Exception ex) {
        log.error("Failed SQS messageId={}", msg.getMessageId(), ex);
        failures.add(
            SQSBatchResponse.BatchItemFailure.builder()
                .withItemIdentifier(msg.getMessageId())
                .build());
      } finally {
        MDC.clear();
      }
    }
    return SQSBatchResponse.builder().withBatchItemFailures(failures).build();
  }

  public void processMessage(SQSEvent.SQSMessage msg) {
    TransferSignal signal = eventParser.parseAndValidate(msg.getBody());
    MDC.put("correlationId", signal.correlationId());
    MDC.put("eventId", signal.eventId().toString());
    scoreTransferUseCase.score(signal);
  }
}
