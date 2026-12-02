package com.fincore.risk.adapters.out.bedrock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/** Validates analyst Q&amp;A JSON outputs against schema and non-decisive policy rules. */
final class AnalystQaValidator {

  private final ObjectMapper objectMapper;
  private final JsonSchema outputSchema;

  AnalystQaValidator(ObjectMapper objectMapper, String outputSchemaJson) {
    this.objectMapper = objectMapper;
    JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    this.outputSchema = factory.getSchema(outputSchemaJson);
  }

  AnalystQaAnswer parseAndValidate(String rawText, String promptVersion, String modelId) {
    String jsonPayload = BedrockSupport.stripMarkdownFences(rawText);
    try {
      JsonNode node = objectMapper.readTree(jsonPayload);
      Set<ValidationMessage> errors = outputSchema.validate(node);
      if (!errors.isEmpty()) {
        throw new IllegalArgumentException("Analyst Q&A failed schema validation: " + errors);
      }
      RawQaPayload payload = objectMapper.treeToValue(node, RawQaPayload.class);
      if (payload.disclaimer() == null || payload.disclaimer().isBlank()) {
        throw new IllegalArgumentException("Disclaimer must not be blank");
      }

      StringBuilder combined = new StringBuilder(payload.answer()).append(' ');
      for (String followUp : payload.suggestedFollowUps()) {
        combined.append(followUp).append(' ');
      }
      combined.append(payload.disclaimer());
      BedrockSupport.assertNoForbiddenPhrases(combined.toString());

      return new AnalystQaAnswer(
          payload.answer(),
          payload.citedSignals(),
          payload.suggestedFollowUps(),
          payload.disclaimer(),
          ExplanationSource.BEDROCK,
          promptVersion,
          modelId);
    } catch (IOException ex) {
      throw new IllegalArgumentException("Invalid JSON analyst Q&A payload", ex);
    }
  }

  private record RawQaPayload(
      String answer,
      List<String> citedSignals,
      List<String> suggestedFollowUps,
      String disclaimer) {}
}
