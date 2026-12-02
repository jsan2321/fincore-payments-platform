package com.fincore.risk.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.adapters.out.bedrock.ExplanationValidator;
import com.fincore.risk.adapters.out.bedrock.PromptBundle;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.adapters.out.bedrock.StubExplainer;
import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;
import com.fincore.risk.domain.alerts.IndicatorExplanation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Runs >= 15 golden-set test cases against {@link StubExplainer}, validating output JSON schema,
 * indicator coverage, non-decisive language, and zero hallucinated numbers.
 */
@Tag("FR-AI-007")
class GoldenSetEvaluationTest {

  private static final Path GOLDEN_DIR = Path.of("src/test/resources/golden-set");
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Pattern NUMBER_PATTERN =
      Pattern.compile("(?<![\\d.])\\d+(?:\\.\\d+)?(?![\\d.])");

  @Test
  void atLeastFifteenGoldenCasesPassSchemaGroundingAndPolicyChecks() throws IOException {
    PromptBundle bundle = PromptLoader.load(PromptLoader.DEFAULT_VERSION);
    ExplanationValidator validator = new ExplanationValidator(MAPPER, bundle.outputSchemaJson());
    StubExplainer explainer = new StubExplainer();

    List<Path> caseFiles;
    try (Stream<Path> files = Files.list(GOLDEN_DIR)) {
      caseFiles = files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
    }
    assertThat(caseFiles.size()).isGreaterThanOrEqualTo(15);

    for (Path file : caseFiles) {
      JsonNode root = MAPPER.readTree(Files.readString(file));
      String caseId = root.get("id").asText();
      AiExplanationInput input = MAPPER.treeToValue(root.get("input"), AiExplanationInput.class);
      String inputJson = MAPPER.writeValueAsString(input);

      ExplanationResult result = explainer.explain(input);
      String outputJson = MAPPER.writeValueAsString(result.content());

      // 1. Validate schema & semantic rules
      validator.parseAndValidate(outputJson, input);

      // 2. Assert every expected indicator is covered
      List<String> covered =
          result.content().indicatorExplanations().stream()
              .map(IndicatorExplanation::indicator)
              .toList();
      for (JsonNode expectedInd : root.get("expectedIndicatorsCovered")) {
        assertThat(covered).as("Case %s indicators", caseId).contains(expectedInd.asText());
      }

      // 3. Assert zero case-specific forbidden decisive phrases
      String combinedOutputLower = outputJson.toLowerCase(Locale.ROOT);
      for (JsonNode forbidden : root.get("forbiddenPhrases")) {
        assertThat(combinedOutputLower)
            .as("Case %s forbidden phrase %s", caseId, forbidden.asText())
            .doesNotContain(forbidden.asText().toLowerCase(Locale.ROOT));
      }

      // 4. Assert no hallucinated numbers outside serialized input
      Set<String> allowedTokens = extractNumbers(inputJson);
      Set<String> outputNumbers = extractNumbers(outputJson);
      for (String num : outputNumbers) {
        assertThat(allowedTokens)
            .as("Case %s number '%s' not found in input JSON %s", caseId, num, inputJson)
            .contains(num);
      }
    }
  }

  private static Set<String> extractNumbers(String text) {
    Set<String> found = new HashSet<>();
    Matcher matcher = NUMBER_PATTERN.matcher(text);
    while (matcher.find()) {
      found.add(matcher.group());
    }
    return found;
  }
}
