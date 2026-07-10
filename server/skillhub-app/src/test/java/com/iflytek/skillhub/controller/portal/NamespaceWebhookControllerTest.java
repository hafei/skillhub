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
    void createNamespaceWebhook_successForOwner() throws Exception {
        Namespace ns = mock(Namespace.class);
        when(ns.getId()).thenReturn(1L);
        when(ns.getSlug()).thenReturn("my-team");
        when(namespaceService.getNamespaceBySlug("my-team")).thenReturn(ns);

        NamespaceMember membership = new NamespaceMember(1L, "user1", NamespaceRole.OWNER);
        when(namespaceMemberRepository.findByUserId("user1")).thenReturn(List.of(membership));

        WebhookEndpointResponse response = new WebhookEndpointResponse(
                10L, "http://example.com/webhook", "mysecret", true, "*", "NAMESPACE", 1L, "user1", Instant.now(), Instant.now()
        );
        when(webhookService.createEndpoint(any(WebhookEndpointRequest.class), eq("user1"), eq(WebhookScope.NAMESPACE), eq(1L)))
                .thenReturn(response);

        mockMvc.perform(post("/api/v1/namespaces/my-team/webhooks")
                        .with(authentication(userAuth("user1")))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "url": "http://example.com/webhook",
                                  "secret": "mysecret",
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
    void createNamespaceWebhook_forbiddenForMember() throws Exception {
        Namespace ns = mock(Namespace.class);
        when(ns.getId()).thenReturn(1L);
        when(ns.getSlug()).thenReturn("my-team");
        when(namespaceService.getNamespaceBySlug("my-team")).thenReturn(ns);

        NamespaceMember membership = new NamespaceMember(1L, "user1", NamespaceRole.MEMBER);
        when(namespaceMemberRepository.findByUserId("user1")).thenReturn(List.of(membership));

        mockMvc.perform(post("/api/v1/namespaces/my-team/webhooks")
                        .with(authentication(userAuth("user1")))
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "url": "http://example.com/webhook",
                                  "secret": "mysecret",
                                  "events": "*",
                                  "active": true
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    private UsernamePasswordAuthenticationToken userAuth(String userId) {
        PlatformPrincipal principal = new PlatformPrincipal(userId, userId, "user@example.com", "", "github", Set.of());
        return new UsernamePasswordAuthenticationToken(principal, null, List.of());
    }
}
