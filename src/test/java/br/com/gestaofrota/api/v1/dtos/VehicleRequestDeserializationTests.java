package br.com.gestaofrota.api.v1.dtos;

import br.com.gestaofrota.api.v1.dtos.requests.CreateVehicleRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateVehicleRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class VehicleRequestDeserializationTests {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(classes = {CreateVehicleRequest.class, UpdateVehicleRequest.class})
    void preservesIntegerCapacityAndFullPrecisionOdometer(Class<?> requestType) {
        Object request = mapper.readValue(json("5", "9223372036854775807"), requestType);

        if (request instanceof CreateVehicleRequest created) {
            assertEquals(5, created.capacity());
            assertEquals(Long.MAX_VALUE, created.currentOdometerKm());
        } else {
            UpdateVehicleRequest updated = (UpdateVehicleRequest) request;
            assertEquals(5, updated.capacity());
            assertEquals(Long.MAX_VALUE, updated.currentOdometerKm());
        }
    }

    @ParameterizedTest
    @ValueSource(classes = {CreateVehicleRequest.class, UpdateVehicleRequest.class})
    void rejectsFractionalCoercedAndOverflowCapacity(Class<?> requestType) {
        for (String invalid : new String[]{"5.9", "5.0", "1e1", "\"5\"", "true", "[]", "{}", "2147483648"}) {
            assertThrows(JacksonException.class, () -> mapper.readValue(json(invalid, "1200"), requestType),
                    "Capacidade inválida: " + invalid);
        }
    }

    @ParameterizedTest
    @ValueSource(classes = {CreateVehicleRequest.class, UpdateVehicleRequest.class})
    void rejectsFractionalCoercedAndOverflowOdometer(Class<?> requestType) {
        for (String invalid : new String[]{"1200.8", "1200.0", "1e3", "\"1200\"", "true", "[]", "{}", "9223372036854775808"}) {
            assertThrows(JacksonException.class, () -> mapper.readValue(json("5", invalid), requestType),
                    "Quilometragem inválida: " + invalid);
        }
    }

    @ParameterizedTest
    @ValueSource(classes = {CreateVehicleRequest.class, UpdateVehicleRequest.class})
    void leavesNullNumbersForRequiredFieldValidation(Class<?> requestType) {
        Object request = mapper.readValue(json("null", "null"), requestType);

        if (request instanceof CreateVehicleRequest created) {
            assertNull(created.capacity());
            assertNull(created.currentOdometerKm());
        } else {
            UpdateVehicleRequest updated = (UpdateVehicleRequest) request;
            assertNull(updated.capacity());
            assertNull(updated.currentOdometerKm());
        }
    }

    private String json(String capacity, String odometer) {
        return """
                {"plate":"ABC1234","model":"Van","capacity":%s,"usageType":"Transporte","currentOdometerKm":%s}
                """.formatted(capacity, odometer);
    }
}
