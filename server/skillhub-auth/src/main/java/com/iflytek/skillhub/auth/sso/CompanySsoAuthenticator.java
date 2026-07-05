package com.iflytek.skillhub.auth.sso;

import com.iflytek.skillhub.auth.bootstrap.PassiveSessionAuthenticator;
import com.iflytek.skillhub.auth.identity.IdentityBindingService;
import com.iflytek.skillhub.auth.oauth.OAuthClaims;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.user.UserStatus;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Authenticates browser sessions via the company's Windows domain SSO service.
 *
 * <p>This is a {@link PassiveSessionAuthenticator}: it is invoked when the frontend calls
 * {@code POST /api/v1/auth/session/bootstrap} with {@code provider=company-sso}. The
 * authenticator looks for a JWT ticket in the request (either as a cookie named
 * {@code sso_ticket} or as a query parameter {@code jwt_ticket}), then validates it
 * against the SSO service to obtain the domain account name.
 *
 * <p>The domain account is used as the {@code subject} in an {@link OAuthClaims} record.
 * {@link IdentityBindingService} handles first-time user creation and subsequent logins
 * transparently.
 *
 * <p>This bean is only registered when {@code skillhub.auth.company-sso.base-url} is set,
 * so it does not interfere with other deployments.
 */
@Component
@ConditionalOnProperty(prefix = "skillhub.auth.company-sso", name = "base-url",
        matchIfMissing = false)
public class CompanySsoAuthenticator implements PassiveSessionAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(CompanySsoAuthenticator.class);

    /** Cookie name written by the SSO callback controller after successful redirect. */
    static final String SSO_TICKET_COOKIE = "sso_ticket";

    /** Query-parameter name used by the SSO redirect callback URL. */
    static final String SSO_TICKET_PARAM = "jwt_ticket";

    /** Provider code stored in {@code identity_binding.provider_code}. */
    static final String PROVIDER_CODE = "company-sso";

    private final CompanySsoClient ssoClient;
    private final IdentityBindingService identityBindingService;
    private final CompanySsoProperties properties;

    public CompanySsoAuthenticator(CompanySsoClient ssoClient,
                                   IdentityBindingService identityBindingService,
                                   CompanySsoProperties properties) {
        this.ssoClient = ssoClient;
        this.identityBindingService = identityBindingService;
        this.properties = properties;
    }

    @Override
    public String providerCode() {
        return properties.getProviderCode();
    }

    @Override
    public String displayName() {
        return properties.getDisplayName();
    }

    /**
     * Attempts to establish a platform principal from the current request.
     *
     * <p>The JWT ticket is resolved in this priority order:
     * <ol>
     *   <li>Cookie {@value #SSO_TICKET_COOKIE} (set by the /valid callback)</li>
     *   <li>Query parameter {@value #SSO_TICKET_PARAM} (present immediately after redirect)</li>
     * </ol>
     *
     * @return the resolved {@link PlatformPrincipal}, or empty if no valid ticket is present
     */
    @Override
    public Optional<PlatformPrincipal> authenticate(HttpServletRequest request) {
        String ticket = resolveTicket(request);
        if (ticket == null || ticket.isBlank()) {
            return Optional.empty();
        }

        Optional<String> domainAccount = ssoClient.validateTicket(ticket);
        if (domainAccount.isEmpty()) {
            log.debug("[company-sso] Ticket validation failed or SSO service unreachable");
            return Optional.empty();
        }

        String account = domainAccount.get();
        log.debug("[company-sso] Authenticated domain account: {}", account);

        OAuthClaims claims = new OAuthClaims(
            properties.getProviderCode(),
            account,           // subject — domain account is the stable unique key
            null,              // email — not provided by this SSO service
            false,
            account,           // providerLogin / displayName
            Map.of()
        );

        PlatformPrincipal principal = identityBindingService.bindOrCreate(claims, UserStatus.ACTIVE);
        return Optional.of(principal);
    }

    /** Resolves the ticket from cookie first, then query parameter. */
    private String resolveTicket(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (SSO_TICKET_COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return request.getParameter(SSO_TICKET_PARAM);
    }
}
