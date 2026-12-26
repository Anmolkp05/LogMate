package com.logmate;

import com.logmate.support.TestcontainersConfiguration;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the app with the production profile, so a typo in application-prod.properties
 * breaks the build here instead of breaking the live deploy on Render.
 * (The DB_* values are dummies: Testcontainers replaces the connection details.)
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles({"test", "prod"})
@TestPropertySource(properties = {"DB_URL=jdbc:postgresql://unused/unused", "DB_USERNAME=unused", "DB_PASSWORD=unused",
        "RENDER_EXTERNAL_URL=https://logmate.onrender.com", "OAUTH_SIGNING_KEY=prod-signing-key-0123456789abcdef"})
class ProdProfileTest {

    @Autowired
    DataSource dataSource;

    @Value("${server.servlet.session.cookie.secure}")
    boolean cookieNeedsHttps;

    @Value("${logmate.url}")
    String url;

    @Test
    void theLoginCookieOnlyTravelsOverHttps() {
        assertThat(cookieNeedsHttps).isTrue();
    }

    @Test
    void tokensAreMadeForTheAddressThatRenderGivesUs() {
        assertThat(url).isEqualTo("https://logmate.onrender.com");
    }

    @Test
    void prodPoolIsTunedForFreeTiers() {
        HikariDataSource hikari = (HikariDataSource) dataSource;
        assertThat(hikari.getMaximumPoolSize()).isEqualTo(3);
        assertThat(hikari.getMinimumIdle()).isZero();          // lets Neon sleep
        assertThat(hikari.getKeepaliveTime()).isZero();        // no pings that keep Neon awake
        assertThat(hikari.getConnectionTimeout()).isEqualTo(20_000);
    }
}
