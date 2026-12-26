package com.logmate.oauth;

import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.stereotype.Component;

/**
 * Spring can remember that a person pressed Allow and skip the page the next time.
 * LogMate remembers nothing, so no connection is ever made without a click. Otherwise a link on
 * another website could connect something in the background for a person who said yes once.
 */
@Component
class AlwaysAsk implements OAuth2AuthorizationConsentService {

    @Override
    public OAuth2AuthorizationConsent findById(String clientId, String userId) {
        return null;
    }

    @Override
    public void save(OAuth2AuthorizationConsent consent) {
        // forgotten on purpose
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consent) {
        // nothing is stored
    }
}
