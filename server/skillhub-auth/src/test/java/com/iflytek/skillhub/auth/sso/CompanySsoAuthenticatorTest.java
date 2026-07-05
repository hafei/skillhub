package com.iflytek.skillhub.auth.sso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.iflytek.skillhub.auth.identity.IdentityBindingService;
import com.iflytek.skillhub.auth.oauth.OAuthClaims;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.user.UserStatus;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Unit tests for {@link CompanySsoAuthenticator}.
 *
 * <p>The SSO HTTP client ({@link CompanySsoClient}) is mocked with Mockito so that
 * tests do not require a running SSO service.
 */
@ExtendWith(MockitoExtension.class)
class CompanySsoAuthenticatorTest {

    private static final String TICKET = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.mock";
    private static final String DOMAIN_ACCOUNT = "zhangsan";

    @Mock
    private CompanySsoClient ssoClient;

    @Mock
    private IdentityBindingService identityBindingService;

    private CompanySsoAuthenticator authenticator;

    @BeforeEach
    void setUp() {
        CompanySsoProperties properties = new CompanySsoProperties();
        authenticator = new CompanySsoAuthenticator(ssoClient, identityBindingService, properties);
    }

    // ── 票据来源：Cookie ─────────────────────────────────────────────────────────

    @Test
    void authenticate_returnsPrincipal_whenTicketInCookie() {
        PlatformPrincipal expectedPrincipal = principalFor(DOMAIN_ACCOUNT);
        when(ssoClient.validateTicket(TICKET)).thenReturn(Optional.of(DOMAIN_ACCOUNT));
        when(identityBindingService.bindOrCreate(any(), eq(UserStatus.ACTIVE))).thenReturn(expectedPrincipal);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CompanySsoAuthenticator.SSO_TICKET_COOKIE, TICKET));

        Optional<PlatformPrincipal> result = authenticator.authenticate(request);

        assertThat(result).contains(expectedPrincipal);

        // Verify the OAuthClaims passed to identityBindingService
        ArgumentCaptor<OAuthClaims> claimsCaptor = ArgumentCaptor.forClass(OAuthClaims.class);
        verify(identityBindingService).bindOrCreate(claimsCaptor.capture(), eq(UserStatus.ACTIVE));
        OAuthClaims claims = claimsCaptor.getValue();
        assertThat(claims.provider()).isEqualTo(CompanySsoAuthenticator.PROVIDER_CODE);
        assertThat(claims.subject()).isEqualTo(DOMAIN_ACCOUNT);
        assertThat(claims.providerLogin()).isEqualTo(DOMAIN_ACCOUNT);
    }

    // ── 票据来源：查询参数 ────────────────────────────────────────────────────────

    @Test
    void authenticate_returnsPrincipal_whenTicketInQueryParam() {
        PlatformPrincipal expectedPrincipal = principalFor(DOMAIN_ACCOUNT);
        when(ssoClient.validateTicket(TICKET)).thenReturn(Optional.of(DOMAIN_ACCOUNT));
        when(identityBindingService.bindOrCreate(any(), eq(UserStatus.ACTIVE))).thenReturn(expectedPrincipal);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter(CompanySsoAuthenticator.SSO_TICKET_PARAM, TICKET);

        Optional<PlatformPrincipal> result = authenticator.authenticate(request);

        assertThat(result).contains(expectedPrincipal);
    }

    // ── Cookie 优先于查询参数 ──────────────────────────────────────────────────────

    @Test
    void authenticate_prefersCookieOverQueryParam() {
        String cookieTicket = "cookie-ticket";
        when(ssoClient.validateTicket(cookieTicket)).thenReturn(Optional.of(DOMAIN_ACCOUNT));
        when(identityBindingService.bindOrCreate(any(), eq(UserStatus.ACTIVE))).thenReturn(principalFor(DOMAIN_ACCOUNT));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CompanySsoAuthenticator.SSO_TICKET_COOKIE, cookieTicket));
        request.addParameter(CompanySsoAuthenticator.SSO_TICKET_PARAM, "param-ticket");

        authenticator.authenticate(request);

        verify(ssoClient).validateTicket(cookieTicket);
        verify(ssoClient, never()).validateTicket("param-ticket");
    }

    // ── 无票据 ────────────────────────────────────────────────────────────────────

    @Test
    void authenticate_returnsEmpty_whenNoTicketPresent() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        Optional<PlatformPrincipal> result = authenticator.authenticate(request);

        assertThat(result).isEmpty();
        verify(ssoClient, never()).validateTicket(any());
    }

    // ── SSO 服务拒绝票据 ──────────────────────────────────────────────────────────

    @Test
    void authenticate_returnsEmpty_whenSsoClientReturnsEmpty() {
        when(ssoClient.validateTicket(TICKET)).thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter(CompanySsoAuthenticator.SSO_TICKET_PARAM, TICKET);

        Optional<PlatformPrincipal> result = authenticator.authenticate(request);

        assertThat(result).isEmpty();
        verify(identityBindingService, never()).bindOrCreate(any(), any());
    }

    // ── 辅助方法 ──────────────────────────────────────────────────────────────────

    private PlatformPrincipal principalFor(String account) {
        return new PlatformPrincipal(
            "usr_test-id",
            account,
            null,
            null,
            CompanySsoAuthenticator.PROVIDER_CODE,
            Set.of("USER")
        );
    }
}
