package com.fincore.payments.shared.web;

import com.fincore.payments.shared.domain.ValidationException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Ensures monetary JSON inputs are strings, rejecting JSON numbers (CON-02). */
public class StrictStringDeserializer extends ValueDeserializer<String> {

  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (parser.currentToken() != JsonToken.VALUE_STRING) {
      throw new ValidationException("Money amount must be a JSON string, not a number");
    }
    return parser.getString();
  }
}
