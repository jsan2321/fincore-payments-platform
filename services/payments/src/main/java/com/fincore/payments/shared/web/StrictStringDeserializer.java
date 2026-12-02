package com.fincore.payments.shared.web;

import com.fincore.payments.shared.domain.DomainException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Ensures monetary JSON inputs are strings, rejecting JSON numbers. */
public class StrictStringDeserializer extends ValueDeserializer<String> {

  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (parser.currentToken() != JsonToken.VALUE_STRING) {
      throw DomainException.validation("Money amount must be a JSON string, not a number");
    }
    return parser.getString();
  }
}
