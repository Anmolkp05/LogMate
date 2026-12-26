package com.logmate.oauth;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.authentication.AuthenticationConverter;

/**
 * Lets Claude swap its refresh token for a new access token.
 *
 * Spring asks "which app is calling?" before it looks at the refresh token, and by default it only
 * accepts an app that has a password. Claude has none, so here its client_id is enough.
 * That is safe, because the refresh token itself is the secret. Spring checks it next.
 */
class RefreshRequest extends OAuth2ClientAuthenticationToken {

    private RefreshRequest(String clientId) {
        super(clientId, ClientAuthenticationMethod.NONE, null, null);
    }

    /** Step 1: recognise the request. Null means "not a refresh request", and Spring tries its other ways. */
    static final AuthenticationConverter CONVERTER = request -> {
        String[] clientIds = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID);
        boolean isRefresh = AuthorizationGrantType.REFRESH_TOKEN.getValue()
                .equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE));
        return isRefresh && clientIds != null && clientIds.length == 1 ? new RefreshRequest(clientIds[0]) : null;
    };

    /** Step 2: accept it only for an app we know. */
    record Provider(RegisteredClientRepository clients) implements AuthenticationProvider {

        @Override
        public Authentication authenticate(Authentication request) {
            RegisteredClient client = clients.findByClientId(request.getName());
            if (client == null) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
            }
            return new OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null);
        }

        @Override
        public boolean supports(Class<?> type) {
            return RefreshRequest.class.isAssignableFrom(type);
        }
    }
}
