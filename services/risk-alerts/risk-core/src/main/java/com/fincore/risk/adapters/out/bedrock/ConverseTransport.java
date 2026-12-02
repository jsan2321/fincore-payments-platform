package com.fincore.risk.adapters.out.bedrock;

/** Minimal transport abstraction over Amazon Bedrock Runtime Converse API for testability. */
@FunctionalInterface
public interface ConverseTransport {

  String converse(String systemPrompt, String userPrompt);
}
