package com.example.ecommerce.validation;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/** Rejects 1.9 for an integer field. Jackson's default is to cut it to 1 without telling the client. */
public class WholeNumberDeserializer extends StdDeserializer<Integer> {

    public WholeNumberDeserializer() {
        super(Integer.class);
    }

    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.hasToken(JsonToken.VALUE_NUMBER_FLOAT)
                && parser.getDecimalValue().stripTrailingZeros().scale() > 0) {
            return context.reportInputMismatch(this, "Expected a whole number");
        }
        return _parseInteger(parser, context, Integer.class);
    }
}
