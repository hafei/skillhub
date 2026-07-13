package com.iflytek.skillhub.controller.admin;

import com.iflytek.skillhub.auth.device.DeviceAuthService;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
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
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WebhookService webhookService;

    @MockBean
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockBean
    private DeviceAuthService deviceAuthService;

    @Test
    void createGlobalWebhook_returnsCreatedWebhook() throws Exception {
        WebhookEndpointResponse response = new WebhookEndpointResponse(
                1L, "My Webhook", "http://example.com/webhook", true, "*", "GLOBAL", null, "admin", Instant.now(), Instant.now()
        );
        when(webhookService.createEndpoint(any(WebhookEndpointRequest.class), eq("admin"), eq(WebhookScope.GLOBAL), eq(null)))
                .thenReturn(response);

        mockMvc.perform(post("/api/v1/admin/webhooks")
                        .with(authentication(superAdminAuth()))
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
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.url").value("http://example.com/webhook"));

        verify(webhookService).createEndpoint(any(WebhookEndpointRequest.class), eq("admin"), eq(WebhookScope.GLOBAL), eq(null));
    }

    @Test
    void listGlobalWebhooks_returnsWebhooks() throws Exception {
        WebhookEndpointResponse response = new WebhookEndpointResponse(
                1L, "My Webhook", "http://example.com/webhook", true, "*", "GLOBAL", null, "admin", Instant.now(), Instant.now()
        );
        when(webhookService.listEndpoints(eq(WebhookScope.GLOBAL), eq(null)))
                .thenReturn(List.of(response));

        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .with(authentication(superAdminAuth())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].id").value(1));
    }

    @Test
    void createGlobalWebhook_forbiddenForNonAdmin() throws Exception {
        mockMvc.perform(post("/api/v1/admin/webhooks")
                        .with(authentication(regularUserAuth()))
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

    private UsernamePasswordAuthenticationToken superAdminAuth() {
        PlatformPrincipal principal = new PlatformPrincipal("admin", "admin", "admin@example.com", "", "github", Set.of("SUPER_ADMIN"));
        return new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
    }

    private UsernamePasswordAuthenticationToken regularUserAuth() {
        PlatformPrincipal principal = new PlatformPrincipal("user", "user", "user@example.com", "", "github", Set.of());
        return new UsernamePasswordAuthenticationToken(principal, null, List.of());
    }
}
