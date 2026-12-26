package com.logmate.entry;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards a design rule: entries can only be searched together with a userId.
 * If someone goes back to JpaRepository or adds findByTitle(...), this test fails.
 */
class EntryRepositoryRulesTest {

    @Test
    void everySearchNeedsAUserId() {
        // getMethods() also returns inherited methods, so JpaRepository's findById would be caught.
        assertThat(Arrays.stream(EntryRepository.class.getMethods()).map(Method::getName))
                .isNotEmpty()
                .allMatch(name -> name.equals("save") || name.equals("delete") || name.contains("UserId"));
    }
}
