package com.fincore.risk.adapters.out.bedrock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.alerts.ExplanationContent;
import com.fincore.risk.domain.alerts.IndicatorExplanation;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Validates AI JSON responses against {@code output.schema.json}, indicator coverage, and
 * non-decisive policy constraints.
 */
public final class ExplanationValidator {

  private final ObjectMapper objectMapper;
  private final JsonSchema outputSchema;

  public ExplanationValidator(ObjectMapper objectMapper, String outputSchemaJson) {
    this.objectMapper = objectMapper;
    JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    this.outputSchema = factory.getSchema(outputSchemaJson);
  }

  public ExplanationContent parseAndValidate(String rawText, AiExplanationInput input) {
    String jsonPayload = BedrockSupport.stripMarkdownFences(rawText);
    try {
      JsonNode node = objectMapper.readTree(jsonPayload);
      Set<ValidationMessage> errors = outputSchema.validate(node);
      if (!errors.isEmpty()) {
        throw new IllegalArgumentException("Explanation failed schema validation: " + errors);
      }
      ExplanationContent content = objectMapper.treeToValue(node, ExplanationContent.class);
      validateSemanticConstraints(content, input);
      return content;
    } catch (IOException ex) {
      throw new IllegalArgumentException("Invalid JSON explanation payload", ex);
    }
  }

  public static void validateSemanticConstraints(
      ExplanationContent content, AiExplanationInput input) {
    if (content.disclaimer() == null || content.disclaimer().isBlank()) {
      throw new IllegalArgumentException("Disclaimer must not be blank");
    }

    Set<String> explainedCodes =
        content.indicatorExplanations().stream()
            .map(IndicatorExplanation::indicator)
            .collect(Collectors.toSet());
    for (String required : input.indicators()) {
      if (!explainedCodes.contains(required)) {
        throw new IllegalArgumentException("Missing explanation for indicator " + required);
      }
    }

    StringBuilder combined = new StringBuilder(content.summary()).append(' ');
    for (IndicatorExplanation ie : content.indicatorExplanations()) {
      combined.append(ie.explanation()).append(' ');
    }
    for (String step : content.suggestedReviewSteps()) {
      combined.append(step).append(' ');
    }
    combined.append(content.disclaimer());
    BedrockSupport.assertNoForbiddenPhrases(combined.toString());
  }
}
