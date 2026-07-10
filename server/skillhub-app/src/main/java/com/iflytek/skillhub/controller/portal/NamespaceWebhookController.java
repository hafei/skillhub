package com.iflytek.skillhub.controller.portal;

import com.iflytek.skillhub.controller.BaseApiController;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceService;
import com.iflytek.skillhub.domain.shared.exception.DomainForbiddenException;
import com.iflytek.skillhub.domain.webhook.WebhookScope;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.dto.MessageResponse;
import com.iflytek.skillhub.dto.PageResponse;
import com.iflytek.skillhub.dto.WebhookDeliveryLogResponse;
import com.iflytek.skillhub.dto.WebhookEndpointRequest;
import com.iflytek.skillhub.dto.WebhookEndpointResponse;
import com.iflytek.skillhub.service.WebhookService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1/namespaces/{namespaceSlug}/webhooks", "/api/web/namespaces/{namespaceSlug}/webhooks"})
public class NamespaceWebhookController extends BaseApiController {

    private final WebhookService webhookService;
    private final NamespaceService namespaceService;

    public NamespaceWebhookController(WebhookService webhookService,
                                      NamespaceService namespaceService,
                                      ApiResponseFactory responseFactory) {
        super(responseFactory);
        this.webhookService = webhookService;
        this.namespaceService = namespaceService;
    }

    @PostMapping
    public ApiResponse<WebhookEndpointResponse> createNamespaceWebhook(
            @PathVariable String namespaceSlug,
            @Valid @RequestBody WebhookEndpointRequest request,
            @RequestAttribute("userId") String operatorId,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        return ok("response.success.created",
                webhookService.createEndpoint(request, operatorId, WebhookScope.NAMESPACE, namespace.getId()));
    }

    @GetMapping
    public ApiResponse<List<WebhookEndpointResponse>> listNamespaceWebhooks(
            @PathVariable String namespaceSlug,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        return ok("response.success.read",
                webhookService.listEndpoints(WebhookScope.NAMESPACE, namespace.getId()));
    }

    @GetMapping("/{id}")
    public ApiResponse<WebhookEndpointResponse> getNamespaceWebhook(
            @PathVariable String namespaceSlug,
            @PathVariable Long id,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        return ok("response.success.read",
                webhookService.getEndpoint(id, WebhookScope.NAMESPACE, namespace.getId()));
    }

    @PutMapping("/{id}")
    public ApiResponse<WebhookEndpointResponse> updateNamespaceWebhook(
            @PathVariable String namespaceSlug,
            @PathVariable Long id,
            @Valid @RequestBody WebhookEndpointRequest request,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        return ok("response.success.updated",
                webhookService.updateEndpoint(id, request, WebhookScope.NAMESPACE, namespace.getId()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<MessageResponse> deleteNamespaceWebhook(
            @PathVariable String namespaceSlug,
            @PathVariable Long id,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        webhookService.deleteEndpoint(id, WebhookScope.NAMESPACE, namespace.getId());
        return ok("response.success.deleted", new MessageResponse("Webhook deleted successfully"));
    }

    @GetMapping("/{id}/logs")
    public ApiResponse<PageResponse<WebhookDeliveryLogResponse>> listNamespaceWebhookLogs(
            @PathVariable String namespaceSlug,
            @PathVariable Long id,
            Pageable pageable,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        Page<WebhookDeliveryLogResponse> page = webhookService.listLogs(id, WebhookScope.NAMESPACE, namespace.getId(), pageable);
        return ok("response.success.read", PageResponse.from(page));
    }

    @PostMapping("/{id}/test")
    public ApiResponse<MessageResponse> testNamespaceWebhook(
            @PathVariable String namespaceSlug,
            @PathVariable Long id,
            @RequestAttribute("userId") String operatorId,
            @RequestAttribute(value = "userNsRoles", required = false) Map<Long, NamespaceRole> userNsRoles,
            @AuthenticationPrincipal PlatformPrincipal principal) {
        Namespace namespace = checkAdminPermission(namespaceSlug, userNsRoles, principal);
        webhookService.sendTestWebhook(id, WebhookScope.NAMESPACE, namespace.getId(), operatorId);
        return ok("response.success.created", new MessageResponse("Test webhook dispatched successfully"));
    }

    private Namespace checkAdminPermission(String namespaceSlug, Map<Long, NamespaceRole> userNsRoles, PlatformPrincipal principal) {
        Namespace namespace = namespaceService.getNamespaceBySlug(namespaceSlug);
        if (principal != null && principal.platformRoles() != null && principal.platformRoles().contains("SUPER_ADMIN")) {
            return namespace;
        }
        NamespaceRole role = userNsRoles != null ? userNsRoles.get(namespace.getId()) : null;
        if (role != NamespaceRole.OWNER && role != NamespaceRole.ADMIN) {
            throw new DomainForbiddenException("error.namespace.admin.required");
        }
        return namespace;
    }
}
