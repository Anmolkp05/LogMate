package com.logmate.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigTest {

    @ParameterizedTest(name = "id [{0}], secret [{1}]")
    @CsvSource({"'',secret", "id,''", "' ',secret", "'',''"})
    void theAppRefusesToStartWithoutTheGoogleSettings(String id, String secret) {
        assertThatThrownBy(() -> new SecurityConfig(id, secret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GOOGLE_CLIENT_ID");
    }
}
