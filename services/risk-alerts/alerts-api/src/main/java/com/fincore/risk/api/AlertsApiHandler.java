package com.fincore.risk.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fincore.risk.adapters.out.bedrock.BedrockAnalystQa;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.adapters.out.bedrock.StubAnalystQa;
import com.fincore.risk.adapters.out.dynamodb.AwsClientConfig;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAlertRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAssessmentRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbDailyCapAdapter;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbRiskTransactionAdapter;
import com.fincore.risk.adapters.out.dynamodb.RiskTableNames;
import com.fincore.risk.adapters.out.s3.S3ReportStorage;
import com.fincore.risk.api.security.JwtVerifier;
import com.fincore.risk.api.security.TokenAuthenticator;
import com.fincore.risk.api.web.AlertsRouter;
import com.fincore.risk.api.web.HttpRequestSupport;
import com.fincore.risk.api.web.ProblemDetailsMapper;
import com.fincore.risk.application.AskAlertQuestionUseCase;
import com.fincore.risk.application.GenerateReportUseCase;
import com.fincore.risk.application.GetAssessmentUseCase;
import com.fincore.risk.application.ReviewAlertUseCase;
import com.fincore.risk.domain.ports.AnalystQaPort;
import com.fincore.risk.domain.shared.DomainException;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/**
 * Plain Java 21 API Gateway HTTP API v2 Lambda entrypoint for Risk &amp; Alerts. Handles
 * correlation MDC and RFC 9457 exception mapping, delegating routing to {@link AlertsRouter}.
 */
public class AlertsApiHandler
    implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

  private static final Logger log = LoggerFactory.getLogger(AlertsApiHandler.class);

  private final AlertsRouter router;
  private final ProblemDetailsMapper problemMapper;

  public AlertsApiHandler() {
    this(AlertsApiConfig.fromEnv());
  }

  public AlertsApiHandler(AlertsApiConfig config) {
    ObjectMapper mapper = createMapper();
    DynamoDbClient ddb =
        AwsClientConfig.createDynamoDbClient(config.awsRegion(), config.awsEndpointUrl());
    RiskTableNames tables = RiskTableNames.defaults();
    DynamoDbAlertRepository alertRepo = new DynamoDbAlertRepository(ddb, tables, mapper);
    DynamoDbAssessmentRepository assessmentRepo = new DynamoDbAssessmentRepository(ddb, tables);
    DynamoDbRiskTransactionAdapter profileRepo = new DynamoDbRiskTransactionAdapter(ddb, tables);
    S3ReportStorage reportStorage =
        new S3ReportStorage(
            config.awsRegion(),
            config.awsEndpointUrl(),
            config.s3PresignEndpointUrl(),
            config.reportsBucketName(),
            mapper,
            Clock.systemUTC());

    AnalystQaPort qaPort =
        "BEDROCK".equalsIgnoreCase(config.aiExplainerMode())
            ? new BedrockAnalystQa(
                config.bedrockRegion(),
                config.bedrockModelId(),
                config.bedrockGuardrailId(),
                config.bedrockGuardrailVersion(),
                config.bedrockTimeoutSeconds(),
                config.bedrockDailyCap(),
                PromptLoader.load(PromptLoader.DEFAULT_QA_VERSION),
                mapper,
                new DynamoDbDailyCapAdapter(ddb, tables.aiUsageCounter()),
                Clock.systemUTC())
            : new StubAnalystQa();

    TokenAuthenticator authenticator =
        new JwtVerifier(config.jwtIssuerUri(), config.jwtAudience(), config.jwksUrl());
    this.router =
        new AlertsRouter(
            authenticator,
            new ReviewAlertUseCase(alertRepo, assessmentRepo, Clock.systemUTC()),
            new AskAlertQuestionUseCase(alertRepo, assessmentRepo, profileRepo, qaPort),
            new GetAssessmentUseCase(assessmentRepo),
            new GenerateReportUseCase(assessmentRepo, alertRepo, reportStorage, Clock.systemUTC()),
            new HttpRequestSupport(mapper));
    this.problemMapper = new ProblemDetailsMapper(mapper);
  }

  public AlertsApiHandler(
      TokenAuthenticator authenticator,
      ReviewAlertUseCase reviewAlertUseCase,
      GetAssessmentUseCase getAssessmentUseCase,
      GenerateReportUseCase generateReportUseCase,
      ObjectMapper objectMapper) {
    this(
        authenticator,
        reviewAlertUseCase,
        null,
        getAssessmentUseCase,
        generateReportUseCase,
        objectMapper);
  }

  public AlertsApiHandler(
      TokenAuthenticator authenticator,
      ReviewAlertUseCase reviewAlertUseCase,
      AskAlertQuestionUseCase askAlertQuestionUseCase,
      GetAssessmentUseCase getAssessmentUseCase,
      GenerateReportUseCase generateReportUseCase,
      ObjectMapper objectMapper) {
    this.router =
        new AlertsRouter(
            authenticator,
            reviewAlertUseCase,
            askAlertQuestionUseCase,
            getAssessmentUseCase,
            generateReportUseCase,
            new HttpRequestSupport(objectMapper));
    this.problemMapper = new ProblemDetailsMapper(objectMapper);
  }

  @Override
  public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
    String path = HttpRequestSupport.resolvePath(event);
    String method = HttpRequestSupport.resolveMethod(event);
    String correlationId = HttpRequestSupport.resolveCorrelationId(event);
    MDC.put("correlationId", correlationId);
    try {
      return router.dispatch(method, path, event, correlationId);
    } catch (DomainException ex) {
      log.warn("Request failed method={} path={} code={}", method, path, ex.errorCode());
      return problemMapper.fromDomainException(ex, path, correlationId);
    } catch (SdkException ex) {
      log.error("Upstream AWS SDK error method={} path={}", method, path, ex);
      return problemMapper.serviceUnavailable(path, correlationId);
    } catch (Exception ex) {
      log.error("Unhandled error method={} path={}", method, path, ex);
      return problemMapper.internalError(path, correlationId);
    } finally {
      MDC.clear();
    }
  }

  private static ObjectMapper createMapper() {
    return new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }
}
