package com.logmate.oauth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.security.crypto.keygen.StringKeyGenerator;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;

/**
 * Makes and checks the tokens that Claude shows at /mcp.
 *
 * The access token is a JWT: a small text that says "user 7, until 10:15" plus a signature.
 * Only someone with our signing key can make a valid signature, so nobody can change the 7 to an 8.
 * LogMate both makes and checks the tokens, so one secret key is enough (HS256).
 */
@Configuration
class ClaudeTokens {

    private static final int MIN_KEY_LENGTH = 32;   // 256 bits, the minimum for HS256

    private final SecretKey key;
    private final String issuer;
    private final String mcpUrl;

    ClaudeTokens(@Value("${logmate.oauth.signing-key}") String signingKey, @Value("${logmate.url}") String url) {
        this.key = new SecretKeySpec(keyBytes(signingKey), "HmacSHA256");
        this.issuer = url;
        this.mcpUrl = url + "/mcp";
    }

    /**
     * Without a configured key (on a laptop) every start makes a new one. Old access tokens stop
     * working then, and Claude gets a new one with its refresh token without asking the person.
     */
    private static byte[] keyBytes(String signingKey) {
        if (signingKey.isBlank()) {
            return KeyGenerators.secureRandom(MIN_KEY_LENGTH).generateKey();
        }
        byte[] bytes = signingKey.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_KEY_LENGTH) {
            throw new IllegalStateException("OAUTH_SIGNING_KEY is too short: use at least 32 random characters");
        }
        return bytes;
    }

    /** Checks the signature, the expiry, who made the token, and that it was made for our /mcp. */
    @Bean
    JwtDecoder claudeTokenDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains(mcpUrl))));
        return decoder;
    }

    /** Spring adds the user id ("sub"), the issuer, the scope and the times. */
    @Bean
    OAuth2TokenGenerator<OAuth2Token> claudeTokenGenerator() {
        JwtGenerator accessTokens = new JwtGenerator(new NimbusJwtEncoder(new ImmutableSecret<>(key)));
        accessTokens.setJwtCustomizer(token -> {
            token.getJwsHeader().algorithm(MacAlgorithm.HS256);
            // Not List.of(): the token's content is saved as JSON, and Spring can't read that list type back.
            token.getClaims().audience(Collections.singletonList(mcpUrl));
        });
        return new DelegatingOAuth2TokenGenerator(accessTokens, new RefreshTokens());
    }

    /**
     * Refresh tokens are plain random text. Spring's own generator gives none to an app without a
     * password, and then people would have to sign in again every 15 minutes. The OAuth 2.1 rules
     * allow it for such apps when the refresh token is replaced at every use (see ClaudeClients).
     */
    private static class RefreshTokens implements OAuth2TokenGenerator<OAuth2RefreshToken> {

        private final StringKeyGenerator random = new Base64StringKeyGenerator(
                Base64.getUrlEncoder().withoutPadding(), 96);

        @Override
        public OAuth2RefreshToken generate(OAuth2TokenContext context) {
            if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) {
                return null;   // the other generator makes this one
            }
            Instant now = Instant.now();
            return new OAuth2RefreshToken(random.generateKey(), now,
                    now.plus(context.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive()));
        }
    }
}
