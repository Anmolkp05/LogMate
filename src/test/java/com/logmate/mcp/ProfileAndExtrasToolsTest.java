package com.logmate.mcp;

import com.logmate.common.BadRequestException;
import com.logmate.entry.EntryDtos.EntryResponse;
import com.logmate.entry.EntryType;
import com.logmate.user.Profile;
import com.logmate.user.ProfileView;
import com.logmate.support.IntegrationTest;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The profile tools, and the extras (links, highlights) on project entries. */
@SuppressWarnings("unchecked")
class ProfileAndExtrasToolsTest extends IntegrationTest {

    @Autowired
    DiaryTools tools;

    @BeforeEach
    void setUp() {
        logInOnThisThread(createOwner());
    }

    @Test
    void updateProfileThenGetProfile() {
        tools.updateProfile("Anmol Kamalapuri", "Java backend developer", "About me", "Assam, India",
                "me@example.com", "Open to internships",
                List.of(new Profile.Link("GitHub", "https://github.com/x")),
                List.of(new Profile.Education("Uni", "B.Tech", "2024 - 2028", "7.99/10", null)),
                List.of(new Profile.SkillGroup("Backend", List.of("Spring Boot"))),
                List.of(new Profile.Highlight("150+", "DSA problems")));

        ProfileView p = tools.getProfile();
        assertThat(p.name()).isEqualTo("Anmol Kamalapuri");
        assertThat(p.profile().skills()).extracting(Profile.SkillGroup::category).containsExactly("Backend");
        assertThat(p.profile().education().getFirst().score()).isEqualTo("7.99/10");
    }

    @Test
    void updateProfileOnlyChangesWhatIsSent() {
        tools.updateProfile(null, "Headline", "About", null, null, null, null, null,
                List.of(new Profile.SkillGroup("Backend", List.of("Java"))), null);
        tools.updateProfile(null, null, "Changed about", null, null, null, null, null, null, null);

        ProfileView p = tools.getProfile();
        assertThat(p.profile().about()).isEqualTo("Changed about");
        assertThat(p.headline()).isEqualTo("Headline");
        assertThat(p.profile().skills()).hasSize(1);
    }

    @Test
    void updateProfileIsValidated() {
        assertThatThrownBy(() -> tools.updateProfile(null, null, null, null, "bad-email", null, null, null, null, null))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> tools.updateProfile(null, null, null, null, null, null,
                List.of(new Profile.Link("x", "javascript:alert(1)")), null, null, null))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void projectExtrasAreStored() {
        EntryResponse e = tools.addEntry(EntryType.PROJECT, "UltraLab", null, "https://github.com/x/backend",
                List.of("spring-boot"), "2025-05-01", null,
                List.of(new Profile.Link("Live demo", "https://demo.example.com")),
                List.of("Built RBAC with Spring Security", "  "));

        assertThat((List<Object>) e.extra().get("highlights")).containsExactly("Built RBAC with Spring Security");
        assertThat((List<Object>) e.extra().get("links")).containsExactly(Map.of("label", "Live demo", "url", "https://demo.example.com"));
    }

    @Test
    void updateEntryKeepsExtrasUnlessReplaced() {
        EntryResponse e = tools.addEntry(EntryType.PROJECT, "P", null, null, null, null, null,
                null, List.of("point one"));
        EntryResponse u = tools.updateEntry(e.id(), "P2", null, null, null, null, null, null, null);

        assertThat((List<Object>) u.extra().get("highlights")).containsExactly("point one");
    }

    @Test
    void unsafeOrTooManyExtrasAreRejected() {
        assertThatThrownBy(() -> tools.addEntry(EntryType.PROJECT, "P", null, null, null, null, null,
                List.of(new Profile.Link("x", "javascript:alert(1)")), null))
                .isInstanceOf(ConstraintViolationException.class);
        List<Profile.Link> six = java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> new Profile.Link("l" + i, "https://x.com/" + i)).toList();
        assertThatThrownBy(() -> tools.addEntry(EntryType.PROJECT, "P", null, null, null, null, null, six, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> tools.addEntry(EntryType.PROJECT, "P", null, null, null, null, null, null,
                List.of("x".repeat(301))))
                .isInstanceOf(BadRequestException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entries", Integer.class)).isZero();
    }
}
