package com.logmate.oauth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.List;

/**
 * Who has connected their Claude. One row in oauth2_authorization is one connection.
 *
 * Spring's own class does the saving and reading. This one adds what LogMate needs:
 * is this person connected, disconnect them, and throw away old rows.
 */
@Service
public class ClaudeConnections implements OAuth2AuthorizationService {

    private final JdbcTemplate jdbc;
    private final OAuth2AuthorizationService store;

    ClaudeConnections(JdbcTemplate jdbc, RegisteredClientRepository clients) {
        this.jdbc = jdbc;
        this.store = new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    public boolean isConnected(Long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM oauth2_authorization
                               WHERE principal_name = ? AND refresh_token_expires_at > now())""",
                Boolean.class, String.valueOf(userId)));
    }

    /**
     * Forgets the refresh tokens, so Claude can't get new access tokens. An access token that Claude
     * already holds is not looked up in the database, so it works until it expires (15 minutes at most).
     */
    public void disconnect(Long userId) {
        jdbc.update("DELETE FROM oauth2_authorization WHERE principal_name = ?", String.valueOf(userId));
    }

    /** Once a day, right after the session cleanup, while the database is awake anyway. */
    @Scheduled(cron = "0 1 3 * * *")
    void deleteOldRows() {
        jdbc.update("""
                DELETE FROM oauth2_authorization
                WHERE refresh_token_expires_at < now()
                   OR (refresh_token_value IS NULL AND created_at < now() - INTERVAL '1 day')""");
    }

    /**
     * Spring wants to store the whole login next to the connection, with the person's Google token
     * inside. We only need to know who it is, so only the user id is stored.
     */
    @Override
    public void save(OAuth2Authorization connection) {
        store.save(OAuth2Authorization.from(connection)
                .attribute(Principal.class.getName(), UsernamePasswordAuthenticationToken.authenticated(
                        connection.getPrincipalName(), null, List.of()))
                .build());
    }

    @Override
    public void remove(OAuth2Authorization connection) {
        store.remove(connection);
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return store.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType type) {
        return store.findByToken(token, type);
    }
}
