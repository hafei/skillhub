package com.iflytek.skillhub.controller.portal;

import com.iflytek.skillhub.auth.device.DeviceAuthService;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceMember;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceService;
import com.iflytek.skillhub.domain.webhook.WebhookScope;
import com.iflytek.skillhub.dto.WebhookEndpointRequest;
import com.iflytek.skillhub.dto.WebhookEndpointResponse;
import com.iflytek.skillhub.service.WebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NamespaceWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WebhookService webhookService;

    @MockBean
    private NamespaceService namespaceService;

    @MockBean
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockBean
    private DeviceAuthService deviceAuthService;

    @Test
    void createNamespaceWebhook_successForSuperAdmin() throws Exception {
        Namespace ns = mock(Namespace.class);
        when(ns.getId()).thenReturn(1L);
        when(ns.getSlug()).thenReturn("my-team");
        when(namespaceService.getNamespaceBySlug("my-team")).thenReturn(ns);

        WebhookEndpointResponse response = new WebhookEndpointResponse(
                10L, "My Webhook", "http://example.com/webhook", true, "*", "NAMESPACE", 1L, "user1", Instant.now(), Instant.now()
        );
        when(webhookService.createEndpoint(any(WebhookEndpointRequest.class), eq("user1"), eq(WebhookScope.NAMESPACE), eq(1L)))
                .thenReturn(response);

        mockMvc.perform(post("/api/v1/namespaces/my-team/webhooks")
                        .with(authentication(superAdminAuth("user1")))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "name": "My Webhook",
                                  "url": "http://example.com/webhook",
                                  "events": "*",
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.scope").value("NAMESPACE"));

        verify(webhookService).createEndpoint(any(WebhookEndpointRequest.class), eq("user1"), eq(WebhookScope.NAMESPACE), eq(1L));
    }

    @Test
    void createNamespaceWebhook_forbiddenForNonSuperAdmin() throws Exception {
        Namespace ns = mock(Namespace.class);
        when(ns.getId()).thenReturn(1L);
        when(ns.getSlug()).thenReturn("my-team");
        when(namespaceService.getNamespaceBySlug("my-team")).thenReturn(ns);

        mockMvc.perform(post("/api/v1/namespaces/my-team/webhooks")
                        .with(authentication(regularUserAuth("user1")))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "name": "My Webhook",
                                  "url": "http://example.com/webhook",
                                  "events": "*",
                                  "active": true
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    private UsernamePasswordAuthenticationToken superAdminAuth(String userId) {
        PlatformPrincipal principal = new PlatformPrincipal(userId, userId, "admin@example.com", "", "github", Set.of("SUPER_ADMIN"));
        return new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
    }

    private UsernamePasswordAuthenticationToken regularUserAuth(String userId) {
        PlatformPrincipal principal = new PlatformPrincipal(userId, userId, "user@example.com", "", "github", Set.of());
        return new UsernamePasswordAuthenticationToken(principal, null, List.of());
    }
}
