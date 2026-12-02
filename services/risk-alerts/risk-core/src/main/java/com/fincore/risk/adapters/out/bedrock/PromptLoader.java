package com.fincore.risk.adapters.out.bedrock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Loads versioned prompt templates and renders data-minimized user prompts. */
public final class PromptLoader {

  public static final String DEFAULT_VERSION = "alert-explanation/v1";
  public static final String DEFAULT_QA_VERSION = "alert-qa/v1";

  private PromptLoader() {}

  public static PromptBundle load(String version) {
    String base = "/prompts/" + version + "/";
    return new PromptBundle(
        version,
        readResource(base + "system.txt"),
        readResource(base + "user.template.txt"),
        readResource(base + "output.schema.json"));
  }

  public static String renderUserPrompt(
      PromptBundle bundle, Object input, ObjectMapper objectMapper) {
    try {
      String inputJson = objectMapper.writeValueAsString(input);
      return bundle.userTemplate().replace("{{INPUT_JSON}}", inputJson);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize AI prompt input", ex);
    }
  }

  private static String readResource(String path) {
    try (InputStream is = PromptLoader.class.getResourceAsStream(path)) {
      if (is == null) {
        throw new IllegalStateException("Missing prompt resource: " + path);
      }
      return new String(is.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed reading prompt resource: " + path, ex);
    }
  }
}
