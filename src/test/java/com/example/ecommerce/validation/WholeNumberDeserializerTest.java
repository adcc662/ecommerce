package com.example.ecommerce.validation;

import com.example.ecommerce.models.dto.request.StockChangeRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WholeNumberDeserializerTest {

    private final JsonMapper json = new JsonMapper();

    private Integer read(String number) {
        return json.readValue("{\"change\":%s}".formatted(number), StockChangeRequest.class).getChange();
    }

    @ParameterizedTest
    @CsvSource({"5, 5", "-3, -3", "5.0, 5", "1e2, 100"})
    void readsAnyNumberWithoutAFraction(String number, int value) {
        assertThat(read(number)).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.9", "-0.5", "1e-1", "3000000000", "1e400"})
    void rejectsFractionsAndNumbersOutOfRange(String number) {
        assertThatThrownBy(() -> read(number)).isInstanceOf(JacksonException.class);
    }
}
