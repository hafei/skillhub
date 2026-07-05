package com.iflytek.skillhub.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;

import com.iflytek.skillhub.auth.repository.IdentityBindingRepository;
import com.iflytek.skillhub.auth.repository.UserRoleBindingRepository;
import com.iflytek.skillhub.auth.sso.CompanySsoClient;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.user.UserAccount;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration test for the company SSO authentication flow.
 *
 * <p>The external SSO HTTP service ({@link CompanySsoClient}) is replaced by a
 * {@code @MockBean} so the test runs offline without any real SSO server.
 *
 * <p>The test verifies the full chain:
 * <pre>
 *   POST /api/v1/auth/session/bootstrap  →  CompanySsoAuthenticator
 *   →  CompanySsoClient (mocked)         →  IdentityBindingService
 *   →  PlatformSessionService            →  GET /api/v1/auth/me (session check)
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    // 激活 session-bootstrap 功能
    "skillhub.auth.session-bootstrap.enabled=true",
    // 提供 base-url 非空值以满足 @ConditionalOnProperty，激活 CompanySsoAuthenticator Bean
    "skillhub.auth.company-sso.base-url=http://ssoservice.company.com",
    "skillhub.auth.company-sso.callback-url=https://skillhub.company.com/valid",
})
class CompanySsoIntegrationTest {

    private static final String MOCK_TICKET = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.mock";
    private static final String DOMAIN_ACCOUNT = "zhangsan";

    @Autowired
    private MockMvc mockMvc;

    /** Mock the SSO HTTP client — replaces the real RestClient call. */
    @MockBean
    private CompanySsoClient companySsoClient;

    @MockBean
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockBean
    private UserAccountRepository userAccountRepository;

    @MockBean
    private UserRoleBindingRepository userRoleBindingRepository;

    @MockBean
    private IdentityBindingRepository identityBindingRepository;

    @MockBean
    private NamespaceRepository namespaceRepository;

    // ── Happy path: Cookie 票据 ────────────────────────────────────────────────

    /**
     * Valid ticket in Cookie → SSO validates → session established → /me returns user.
     */
    @Test
    void bootstrapSession_withValidCookieTicket_establishesSession() throws Exception {
        stubSuccessfulSso();

        MockHttpSession session = (MockHttpSession) mockMvc.perform(
                post("/api/v1/auth/session/bootstrap")
                    .with(csrf())
                    .cookie(new Cookie("sso_ticket", MOCK_TICKET))
                    .contentType("application/json")
                    .content("{\"provider\":\"company-sso\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.oauthProvider").value("company-sso"))
            .andExpect(jsonPath("$.data.displayName").value(DOMAIN_ACCOUNT))
            .andReturn()
            .getRequest()
            .getSession(false);

        // 用返回的 Session 访问 /me，验证登录态持久
        given(userAccountRepository.findById(ArgumentMatchers.anyString()))
            .willReturn(Optional.of(new UserAccount("usr_sso_test", DOMAIN_ACCOUNT, null, null)));

        mockMvc.perform(get("/api/v1/auth/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.oauthProvider").value("company-sso"))
            .andExpect(jsonPath("$.data.displayName").value(DOMAIN_ACCOUNT));
    }

    // ── Happy path: 查询参数票据 ──────────────────────────────────────────────

    /**
     * Valid ticket in query parameter → session established.
     */
    @Test
    void bootstrapSession_withValidQueryParamTicket_establishesSession() throws Exception {
        stubSuccessfulSso();

        mockMvc.perform(
                post("/api/v1/auth/session/bootstrap")
                    .with(csrf())
                    .param("jwt_ticket", MOCK_TICKET)
                    .contentType("application/json")
                    .content("{\"provider\":\"company-sso\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.oauthProvider").value("company-sso"));
    }

    // ── Failure path: SSO 拒绝 ────────────────────────────────────────────────

    /**
     * SSO service rejects the ticket → 401.
     */
    @Test
    void bootstrapSession_withInvalidTicket_returnsUnauthorized() throws Exception {
        given(companySsoClient.validateTicket(ArgumentMatchers.anyString()))
            .willReturn(Optional.empty());

        mockMvc.perform(
                post("/api/v1/auth/session/bootstrap")
                    .with(csrf())
                    .cookie(new Cookie("sso_ticket", "invalid-ticket"))
                    .contentType("application/json")
                    .content("{\"provider\":\"company-sso\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value(401));
    }

    // ── Failure path: 无票据 ──────────────────────────────────────────────────

    /**
     * No ticket present in request → 401.
     */
    @Test
    void bootstrapSession_withNoTicket_returnsUnauthorized() throws Exception {
        mockMvc.perform(
                post("/api/v1/auth/session/bootstrap")
                    .with(csrf())
                    .contentType("application/json")
                    .content("{\"provider\":\"company-sso\"}"))
            .andExpect(status().isUnauthorized());
    }

    // ── SSO Redirect & Callback (/valid) ──────────────────────────────────────

    @Test
    void validCallback_withNoTicket_redirectsToSsoLogin() throws Exception {
        mockMvc.perform(get("/valid"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("http://ssoservice.company.com/sso/login?redirecturl=https%3A%2F%2Fskillhub.company.com%2Fvalid"));
    }
 
    @Test
    void validCallback_withNoTicketAndReturnTo_redirectsToSsoLoginWithReturnTo() throws Exception {
        mockMvc.perform(get("/valid").param("returnTo", "/dashboard/publish"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("http://ssoservice.company.com/sso/login?redirecturl=https%3A%2F%2Fskillhub.company.com%2Fvalid%3FreturnTo%3D%252Fdashboard%252Fpublish"));
    }

    /**
     * Accessing /valid with valid ticket -> Establishes session, sets cookie, and redirects to root.
     */
    @Test
    void validCallback_withValidTicket_establishesSessionAndRedirectsToRoot() throws Exception {
        stubSuccessfulSso();
 
        mockMvc.perform(get("/valid").param("jwt_ticket", MOCK_TICKET))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/"))
            .andExpect(cookie().exists("sso_ticket"))
            .andExpect(cookie().value("sso_ticket", MOCK_TICKET));
    }
 
    @Test
    void validCallback_withValidTicketAndReturnTo_redirectsToReturnTo() throws Exception {
        stubSuccessfulSso();
 
        mockMvc.perform(get("/valid").param("jwt_ticket", MOCK_TICKET).param("returnTo", "/dashboard/publish"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/dashboard/publish"));
    }

    /**
     * Accessing /valid with invalid ticket -> Redirects to login page with error reason.
     */
    @Test
    void validCallback_withInvalidTicket_redirectsToLoginWithError() throws Exception {
        given(companySsoClient.validateTicket(ArgumentMatchers.anyString()))
            .willReturn(Optional.empty());
 
        mockMvc.perform(get("/valid").param("jwt_ticket", "invalid-ticket"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/login?reason=ssoFailed"));
    }

    @Test
    void validCallback_withInvalidTicketAndReturnTo_redirectsToLoginWithReturnTo() throws Exception {
        given(companySsoClient.validateTicket(ArgumentMatchers.anyString()))
            .willReturn(Optional.empty());
 
        mockMvc.perform(get("/valid").param("jwt_ticket", "invalid-ticket").param("returnTo", "/dashboard/publish"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/login?reason=ssoFailed&returnTo=%2Fdashboard%2Fpublish"));
    }

    // ── 辅助方法 ──────────────────────────────────────────────────────────────

    /**
     * Sets up the common mocks needed for a successful SSO login:
     * SSO client returns the domain account, repositories simulate a first-time login.
     */
    private void stubSuccessfulSso() {
        given(companySsoClient.validateTicket(MOCK_TICKET))
            .willReturn(Optional.of(DOMAIN_ACCOUNT));

        // First-time login: no existing identity binding
        given(identityBindingRepository.findByProviderCodeAndSubject("company-sso", DOMAIN_ACCOUNT))
            .willReturn(Optional.empty());
        given(identityBindingRepository.save(ArgumentMatchers.any()))
            .willAnswer(invocation -> invocation.getArgument(0));

        // UserAccount.save() returns the passed-in entity (simulates JPA)
        given(userAccountRepository.save(ArgumentMatchers.any()))
            .willAnswer(invocation -> invocation.getArgument(0));

        // GlobalNamespaceMembershipService needs to find the global namespace
        Namespace globalNs = new Namespace("global", "Global", "system");
        org.springframework.test.util.ReflectionTestUtils.setField(globalNs, "id", 1L);
        given(namespaceRepository.findBySlug("global")).willReturn(Optional.of(globalNs));
        given(namespaceMemberRepository.findByNamespaceIdAndUserId(
                ArgumentMatchers.any(), ArgumentMatchers.anyString()))
            .willReturn(Optional.empty());
        given(namespaceMemberRepository.save(ArgumentMatchers.any()))
            .willAnswer(invocation -> invocation.getArgument(0));

        given(namespaceMemberRepository.findByUserId(ArgumentMatchers.anyString()))
            .willReturn(List.of());
        given(userRoleBindingRepository.findByUserId(ArgumentMatchers.anyString()))
            .willReturn(List.of());
    }
}
