package com.fincore.risk.adapters.out.bedrock;

/** Loaded prompt resources for a specific prompt version. */
public record PromptBundle(
    String version, String systemPrompt, String userTemplate, String outputSchemaJson) {}
