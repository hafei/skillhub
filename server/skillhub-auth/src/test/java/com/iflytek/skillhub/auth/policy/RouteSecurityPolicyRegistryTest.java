package com.iflytek.skillhub.auth.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.springframework.http.HttpMethod;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RouteSecurityPolicyRegistryTest {

    private final RouteSecurityPolicyRegistry registry = new RouteSecurityPolicyRegistry();

    @Test
    void authorizeApiToken_requiresPublishScopeForPublishEndpoints() {
        var denied = registry.authorizeApiToken("POST", "/api/web/skills/global/publish", Set.of("skill:read"));
        var allowed = registry.authorizeApiToken("POST", "/api/web/skills/global/publish", Set.of("skill:publish"));

        assertFalse(denied.allowed());
        assertEquals("skill:publish", denied.requiredScope());
        assertTrue(allowed.allowed());
    }

    @Test
    void authorizeApiToken_requiresDeleteScopeForHardDeleteEndpoint() {
        var denied = registry.authorizeApiToken("DELETE", "/api/v1/skills/global/demo-skill", Set.of("skill:publish"));
        var allowed = registry.authorizeApiToken("DELETE", "/api/v1/skills/global/demo-skill", Set.of("skill:delete"));

        assertFalse(denied.allowed());
        assertEquals("skill:delete", denied.requiredScope());
        assertTrue(allowed.allowed());
    }

    @Test
    void authorizationPolicies_shouldDeclareSuperAdminDeleteRuleForHardDeleteEndpoint() {
        boolean matched = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.DELETE
                        && "/api/v1/skills/*/*".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.ROLE_PROTECTED
                        && Set.of(policy.roles()).contains("SUPER_ADMIN"));

        assertTrue(matched);
    }

    @Test
    void authorizationPolicies_shouldKeepPublicLabelsEndpointsAnonymous() {
        boolean matchedV1 = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && "/api/v1/labels".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.PERMIT_ALL);
        boolean matchedWeb = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && "/api/web/labels".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.PERMIT_ALL);

        assertTrue(matchedV1);
        assertTrue(matchedWeb);
    }

    @Test
    void authorizationPolicies_shouldRequireAuthenticationForNamespaceDiscovery() {
        boolean matchedV1 = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && "/api/v1/namespaces".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.AUTHENTICATED);
        boolean matchedWeb = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && "/api/web/namespaces".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.AUTHENTICATED);

        assertTrue(matchedV1);
        assertTrue(matchedWeb);
    }

    @Test
    void authorizationPolicies_shouldNotDeclareNamespaceBundleDownloadRoutes() {
        String v1Route = "/api/v1/namespaces/*/skills/" + "download";
        String webRoute = "/api/web/namespaces/*/skills/" + "download";
        boolean matchedV1 = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && v1Route.equals(policy.pattern()));
        boolean matchedWeb = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.GET
                        && webRoute.equals(policy.pattern()));

        assertFalse(matchedV1);
        assertFalse(matchedWeb);
        assertFalse(registry.authorizeApiToken("GET", "/api/v1/namespaces/global/skills/" + "download", Set.of()).allowed());
        assertFalse(registry.authorizeApiToken("GET", "/api/web/namespaces/global/skills/" + "download", Set.of()).allowed());
    }

    @Test
    void apiTokenPolicySupportsNativeCliRoutes() {
        assertTrue(registry.authorizeApiToken("GET", "/api/cli/v1/auth/whoami", Set.of()).allowed());
        assertTrue(registry.authorizeApiToken("GET", "/api/cli/v1/skills/search", Set.of()).allowed());
        assertTrue(registry.authorizeApiToken("GET", "/api/cli/v1/skills/global/demo/resolve", Set.of()).allowed());
        assertFalse(registry.authorizeApiToken("POST", "/api/cli/v1/skills/global/publish", Set.of()).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/cli/v1/skills/global/publish", Set.of("skill:publish")).allowed());
        assertFalse(registry.authorizeApiToken("POST", "/api/cli/v1/skills/global/publish/validate", Set.of()).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/cli/v1/skills/global/publish/validate", Set.of("skill:publish")).allowed());
        assertTrue(registry.authorizeApiToken("DELETE", "/api/cli/v1/skills/global/demo", Set.of("skill:delete")).allowed());
    }

    @Test
    void routeAuthorizationProtectsNativeCliRemoteDeleteByAuthenticationNotSuperAdminRole() {
        boolean matched = registry.authorizationPolicies().stream()
                .anyMatch(policy -> policy.method() == HttpMethod.DELETE
                        && "/api/cli/v1/skills/*/*".equals(policy.pattern())
                        && policy.accessLevel() == RouteSecurityPolicyRegistry.AccessLevel.AUTHENTICATED);

        assertTrue(matched);
    }

    @Test
    void shouldIgnoreCsrf_onlyForBearerTokensAndDeviceTokenFlow() {
        assertFalse(registry.shouldIgnoreCsrf("POST", "/api/v1/admin/users", null, false));
        assertFalse(registry.shouldIgnoreCsrf("POST", "/api/v1/auth/local/change-password", null, false));
        assertTrue(registry.shouldIgnoreCsrf("POST", "/not-api", "Bearer token", false));
        assertFalse(registry.shouldIgnoreCsrf("POST", "/not-api", "Bearer token", true));
        assertTrue(registry.shouldIgnoreCsrf("POST", "/api/v1/auth/device/code", null, false));
        assertTrue(registry.shouldIgnoreCsrf("POST", "/api/v1/auth/device/token", null, false));
        assertFalse(registry.shouldIgnoreCsrf("GET", "/api/v1/auth/device/code", null, false));
        assertFalse(registry.shouldIgnoreCsrf("POST", "/api/v1/auth/device/authorize", null, false));
        assertFalse(registry.shouldIgnoreCsrf("POST", "/ui/settings", null, false));
    }

    @Test
    void shouldProjectRequestContext_onlyForApiRoutes() {
        assertTrue(registry.shouldProjectRequestContext("/api/web/namespaces/team-a"));
        assertFalse(registry.shouldProjectRequestContext("/assets/index.css"));
    }

    @Test
    void authorizeApiToken_requiresManageScopeForArchiveAndYank() {
        var deniedArchive = registry.authorizeApiToken("POST", "/api/v1/skills/team-a/demo-skill/archive", Set.of("skill:read"));
        var allowedArchive = registry.authorizeApiToken("POST", "/api/v1/skills/team-a/demo-skill/archive", Set.of("skill:manage"));
        assertFalse(deniedArchive.allowed());
        assertEquals("skill:manage", deniedArchive.requiredScope());
        assertTrue(allowedArchive.allowed());

        var deniedYank = registry.authorizeApiToken("POST", "/api/v1/admin/skills/versions/123/yank", Set.of("skill:read"));
        var allowedYank = registry.authorizeApiToken("POST", "/api/v1/admin/skills/versions/123/yank", Set.of("skill:manage"));
        assertFalse(deniedYank.allowed());
        assertEquals("skill:manage", deniedYank.requiredScope());
        assertTrue(allowedYank.allowed());
    }

    @Test
    void authorizeApiToken_requiresApproveScopeForReviewApprove() {
        var deniedApprove = registry.authorizeApiToken("POST", "/api/v1/reviews/456/approve", Set.of("skill:read"));
        var allowedApprove = registry.authorizeApiToken("POST", "/api/v1/reviews/456/approve", Set.of("review:approve"));
        assertFalse(deniedApprove.allowed());
        assertEquals("review:approve", deniedApprove.requiredScope());
        assertTrue(allowedApprove.allowed());
    }

    @Test
    void apiTokenPolicies_validateAllExpandedRoutes() {
        // 1. 归档 / 取消归档 (skill:manage)
        assertTrue(registry.authorizeApiToken("POST", "/api/web/skills/ns/slug/archive", Set.of("skill:manage")).allowed());
        assertFalse(registry.authorizeApiToken("POST", "/api/web/skills/ns/slug/archive", Set.of("skill:read")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/skills/ns/slug/unarchive", Set.of("skill:manage")).allowed());

        // 2. 删除版本 (skill:delete)
        assertTrue(registry.authorizeApiToken("DELETE", "/api/v1/skills/ns/slug/versions/v1", Set.of("skill:delete")).allowed());
        assertFalse(registry.authorizeApiToken("DELETE", "/api/v1/skills/ns/slug/versions/v1", Set.of("skill:publish")).allowed());
        assertTrue(registry.authorizeApiToken("DELETE", "/api/web/skills/ns/slug/versions/v1", Set.of("skill:delete")).allowed());

        // 3. 提审、重新发布、撤回审核 (skill:publish)
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/skills/ns/slug/submit-review", Set.of("skill:publish")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/web/skills/ns/slug/confirm-publish", Set.of("skill:publish")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/skills/ns/slug/versions/v1/withdraw-review", Set.of("skill:publish")).allowed());
        assertFalse(registry.authorizeApiToken("POST", "/api/v1/skills/ns/slug/submit-review", Set.of("skill:read")).allowed());

        // 4. 审核管理
        // GET 直接允许只读
        assertTrue(registry.authorizeApiToken("GET", "/api/v1/reviews", Set.of()).allowed());
        assertTrue(registry.authorizeApiToken("GET", "/api/web/reviews/1", Set.of()).allowed());
        // POST 需要对应权限
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/reviews", Set.of("skill:publish")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/reviews/1/reject", Set.of("review:approve")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/web/reviews/1/withdraw", Set.of("skill:publish")).allowed());

        // 5. 提升管理
        // GET 允许只读
        assertTrue(registry.authorizeApiToken("GET", "/api/v1/promotions", Set.of()).allowed());
        // POST 操作需要对应权限
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/promotions", Set.of("skill:promote")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/promotions/1/approve", Set.of("promotion:approve")).allowed());

        // 6. 技能治理 (skill:manage)
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/admin/skills/1/hide", Set.of("skill:manage")).allowed());
        assertTrue(registry.authorizeApiToken("POST", "/api/v1/admin/skills/1/unhide", Set.of("skill:manage")).allowed());
    }
}
