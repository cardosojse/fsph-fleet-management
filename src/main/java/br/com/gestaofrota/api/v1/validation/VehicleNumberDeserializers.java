package br.com.gestaofrota.api.v1.validation;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Prevents numeric coercion from changing vehicle capacity or odometer readings. */
public final class VehicleNumberDeserializers {
    private VehicleNumberDeserializers() {}

    public static final class Capacity extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.isExpectedNumberIntToken()) {
                return context.reportInputMismatch(Integer.class, "A capacidade deve ser um número inteiro");
            }
            return parser.getIntValue();
        }
    }

    public static final class Odometer extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.isExpectedNumberIntToken()) {
                return context.reportInputMismatch(Long.class, "A quilometragem atual deve ser um número inteiro");
            }
            return parser.getLongValue();
        }
    }
}
