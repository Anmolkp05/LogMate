package com.logmate;

import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Health checks must be public (Render and the pinger have no login) but reveal nothing else. */
class HealthEndpointTest extends IntegrationTest {

    @ParameterizedTest(name = "{0} is UP without a login")
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void healthEndpointsArePublic(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void healthShowsNoDetails() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(content().string(not(containsString("postgres"))));
    }

    @ParameterizedTest(name = "{0} is locked")
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/beans", "/actuator/heapdump",
            "/actuator/configprops", "/actuator/healthz"})
    void otherActuatorEndpointsNeedALogin(String path) throws Exception {
        mvc.perform(get(path)).andExpect(redirectedUrl("/"));
    }

    @ParameterizedTest(name = "{0} is not exposed even with a login")
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/heapdump", "/actuator/configprops"})
    void sensitiveActuatorEndpointsAreNotExposedAtAll(String path) throws Exception {
        createOwner();
        mvc.perform(get(path).with(owner())).andExpect(status().isNotFound());
    }
}
