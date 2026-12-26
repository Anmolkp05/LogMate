package com.logmate.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.function.Supplier;

/**
 * A tiny stand-in for Google, so the login test runs the REAL login code of our app.
 *
 * In a real login the browser visits Google's page, and then our server calls Google twice:
 * to swap the code for an ID token (a signed "this is person 1234"), and to read the profile.
 * This class answers those server calls. The fields say who logs in and what is wrong with the token.
 */
public class FakeGoogle {

    private final HttpServer server;
    private final RSAKey publishedKey = newKey();

    // What the next login looks like. reset() puts back a normal one.
    public String subject;
    public String name;
    public String nonce;
    public String issuer;
    public String audience;
    public Instant expiresAt;
    public RSAKey signingKey;

    public FakeGoogle() {
        reset();
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        answer("/token", () -> """
                {"access_token":"google-access-token","token_type":"Bearer","expires_in":3600,\
                "scope":"openid profile","id_token":"%s"}""".formatted(idToken()));
        answer("/certs", () -> new JWKSet(publishedKey.toPublicJWK()).toString());
        answer("/userinfo", () -> name == null
                ? "{\"sub\":\"%s\"}".formatted(subject)
                : "{\"sub\":\"%s\",\"name\":\"%s\"}".formatted(subject, name));
        server.start();
    }

    public void reset() {
        subject = "google-1";
        name = "Riya Sharma";
        nonce = null;
        issuer = "https://accounts.google.com";
        audience = "test-client-id";
        expiresAt = Instant.now().plusSeconds(3600);
        signingKey = publishedKey;
    }

    public String url(String path) {
        return "http://localhost:" + server.getAddress().getPort() + path;
    }

    public static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("key-1").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private String idToken() {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("key-1").build(),
                    new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(subject)
                            .claim("nonce", nonce)
                            .issueTime(Date.from(expiresAt.minusSeconds(3600)))
                            .expirationTime(Date.from(expiresAt)).build());
            jwt.sign(new RSASSASigner(signingKey));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private void answer(String path, Supplier<String> json) {
        server.createContext(path, (HttpExchange exchange) -> {
            byte[] body = json.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (exchange) {
                exchange.getResponseBody().write(body);
            }
        });
    }
}
