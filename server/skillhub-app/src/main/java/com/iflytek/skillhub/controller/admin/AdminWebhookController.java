package com.iflytek.skillhub.controller.admin;

import com.iflytek.skillhub.controller.BaseApiController;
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
import org.springframework.security.access.prepost.PreAuthorize;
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

@RestController
@RequestMapping({"/api/v1/admin/webhooks", "/api/web/admin/webhooks"})
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminWebhookController extends BaseApiController {

    private final WebhookService webhookService;

    public AdminWebhookController(WebhookService webhookService, ApiResponseFactory responseFactory) {
        super(responseFactory);
        this.webhookService = webhookService;
    }

    @PostMapping
    public ApiResponse<WebhookEndpointResponse> createGlobalWebhook(
            @Valid @RequestBody WebhookEndpointRequest request,
            @RequestAttribute("userId") String operatorId) {
        return ok("response.success.created",
                webhookService.createEndpoint(request, operatorId, WebhookScope.GLOBAL, null));
    }

    @GetMapping
    public ApiResponse<List<WebhookEndpointResponse>> listGlobalWebhooks() {
        return ok("response.success.read",
                webhookService.listEndpoints(WebhookScope.GLOBAL, null));
    }

    @GetMapping("/{id}")
    public ApiResponse<WebhookEndpointResponse> getGlobalWebhook(@PathVariable Long id) {
        return ok("response.success.read",
                webhookService.getEndpoint(id, WebhookScope.GLOBAL, null));
    }

    @PutMapping("/{id}")
    public ApiResponse<WebhookEndpointResponse> updateGlobalWebhook(
            @PathVariable Long id,
            @Valid @RequestBody WebhookEndpointRequest request) {
        return ok("response.success.updated",
                webhookService.updateEndpoint(id, request, WebhookScope.GLOBAL, null));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<MessageResponse> deleteGlobalWebhook(@PathVariable Long id) {
        webhookService.deleteEndpoint(id, WebhookScope.GLOBAL, null);
        return ok("response.success.deleted", new MessageResponse("Webhook deleted successfully"));
    }

    @GetMapping("/{id}/logs")
    public ApiResponse<PageResponse<WebhookDeliveryLogResponse>> listGlobalWebhookLogs(
            @PathVariable Long id,
            Pageable pageable) {
        Page<WebhookDeliveryLogResponse> page = webhookService.listLogs(id, WebhookScope.GLOBAL, null, pageable);
        return ok("response.success.read", PageResponse.from(page));
    }

    @PostMapping("/{id}/test")
    public ApiResponse<MessageResponse> testGlobalWebhook(
            @PathVariable Long id,
            @RequestAttribute("userId") String operatorId) {
        webhookService.sendTestWebhook(id, WebhookScope.GLOBAL, null, operatorId);
        return ok("response.success.created", new MessageResponse("Test webhook dispatched successfully"));
    }
}
