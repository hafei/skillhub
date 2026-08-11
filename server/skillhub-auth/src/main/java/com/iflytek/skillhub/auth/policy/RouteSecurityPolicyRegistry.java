package com.iflytek.skillhub.auth.policy;

import java.util.List;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

/**
 * Authoritative route-policy catalog shared by web security configuration,
 * API-token scope checks, and request-context projection.
 */
@Component
public class RouteSecurityPolicyRegistry {

    private static final List<RouteAuthorizationPolicy> AUTHORIZATION_POLICIES = List.of(
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/health"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/search"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/resolve/**"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/download/**"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/providers"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/methods"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/me"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/session/bootstrap"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/direct/login"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/local/**"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/auth/device/**"),
            RouteAuthorizationPolicy.permitAll(null, "/api/v1/check"),
            RouteAuthorizationPolicy.permitAll(null, "/actuator/health"),
            RouteAuthorizationPolicy.permitAll(null, "/v3/api-docs/**"),
            RouteAuthorizationPolicy.permitAll(null, "/swagger-ui/**"),
            RouteAuthorizationPolicy.permitAll(null, "/.well-known/**"),
            RouteAuthorizationPolicy.roles(null, "/actuator/prometheus", "SUPER_ADMIN", "AUDITOR"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/v1/skills/*/star"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/v1/skills/*/rating"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/web/skills/*/star"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/web/skills/*/rating"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/versions"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/versions/*"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/versions/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/versions/*/files"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/versions/*/file"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/resolve"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/tags"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/labels"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/tags/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/tags/*/files"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/skills/*/*/tags/*/file"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/v1/labels"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/versions"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/versions/*"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/versions/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/versions/*/files"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/versions/*/file"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/resolve"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/tags"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/labels"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/tags/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/tags/*/files"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/skills/*/*/tags/*/file"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/web/labels"),
            RouteAuthorizationPolicy.roles(HttpMethod.DELETE, "/api/v1/skills/id/*", "SUPER_ADMIN"),
            RouteAuthorizationPolicy.roles(HttpMethod.DELETE, "/api/v1/skills/*/*", "SUPER_ADMIN"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.DELETE, "/api/web/skills/id/*"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.DELETE, "/api/web/skills/*/*"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/v1/namespaces"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/v1/namespaces/*"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/web/namespaces"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/web/namespaces/*"),
            RouteAuthorizationPolicy.authenticated(null, "/api/v1/admin/**"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.GET, "/api/cli/v1/auth/whoami"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/cli/v1/skills/search"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/cli/v1/skills/*/*/resolve"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/cli/v1/skills/*/*/download"),
            RouteAuthorizationPolicy.permitAll(HttpMethod.GET, "/api/cli/v1/skills/*/*/versions/*/download"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.DELETE, "/api/cli/v1/skills/*/*"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.POST, "/api/cli/v1/skills/*/publish"),
            RouteAuthorizationPolicy.authenticated(HttpMethod.POST, "/api/cli/v1/skills/*/publish/validate")
    );

    private static final List<ApiTokenPolicy> API_TOKEN_POLICIES = List.of(
            ApiTokenPolicy.allow(null, "/api/v1/health"),
            ApiTokenPolicy.allow(null, "/api/v1/auth/providers"),
            ApiTokenPolicy.allow(null, "/api/v1/auth/me"),
            ApiTokenPolicy.allow(null, "/api/v1/auth/device/**"),
            ApiTokenPolicy.allow(null, "/api/v1/check"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/whoami"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/search"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/skills"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/skills/**"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/skills"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/skills/**"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/namespaces"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/namespaces/*"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/namespaces"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/namespaces/*"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/resolve/**"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/download"),
            ApiTokenPolicy.allow(null, "/.well-known/**"),
            ApiTokenPolicy.allow(null, "/actuator/health"),
            ApiTokenPolicy.allow(null, "/v3/api-docs/**"),
            ApiTokenPolicy.allow(null, "/swagger-ui/**"),
            ApiTokenPolicy.require(null, "/api/v1/tokens", "token:manage"),
            ApiTokenPolicy.require(null, "/api/v1/tokens/**", "token:manage"),
            ApiTokenPolicy.require(HttpMethod.DELETE, "/api/v1/skills/id/*", "skill:delete"),
            ApiTokenPolicy.require(HttpMethod.DELETE, "/api/v1/skills/*/*", "skill:delete"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/publish", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/publish", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/publish", "skill:publish"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/cli/v1/auth/whoami"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/cli/v1/skills/search"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/cli/v1/skills/*/*/resolve"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/cli/v1/skills/*/*/download"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/cli/v1/skills/*/*/versions/*/download"),
            ApiTokenPolicy.require(HttpMethod.DELETE, "/api/cli/v1/skills/*/*", "skill:delete"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/cli/v1/skills/*/publish", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/cli/v1/skills/*/publish/validate", "skill:publish"),

            // 技能归档、取消归档
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/archive", "skill:manage"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/archive", "skill:manage"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/unarchive", "skill:manage"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/unarchive", "skill:manage"),

            // 删除版本
            ApiTokenPolicy.require(HttpMethod.DELETE, "/api/v1/skills/*/*/versions/*", "skill:delete"),
            ApiTokenPolicy.require(HttpMethod.DELETE, "/api/web/skills/*/*/versions/*", "skill:delete"),

            // 重新发布、提审确认、撤回审核 (按生命周期和发布权限归类为 skill:publish)
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/versions/*/rerelease", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/versions/*/rerelease", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/submit-review", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/submit-review", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/confirm-publish", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/confirm-publish", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/skills/*/*/versions/*/withdraw-review", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/skills/*/*/versions/*/withdraw-review", "skill:publish"),

            // 审核操作 (通过、拒绝、撤回、读取等)
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/reviews", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/reviews", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/reviews/*/approve", "review:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/reviews/*/reject", "review:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/reviews/*/approve", "review:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/reviews/*/reject", "review:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/reviews/*/withdraw", "skill:publish"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/reviews/*/withdraw", "skill:publish"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/reviews"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/reviews/**"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/reviews"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/reviews/**"),

            // 提升申请及审核操作
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/promotions", "skill:promote"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/promotions", "skill:promote"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/promotions/*/approve", "promotion:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/promotions/*/reject", "promotion:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/promotions/*/approve", "promotion:approve"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/web/promotions/*/reject", "promotion:approve"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/promotions"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/promotions/**"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/promotions"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/web/promotions/**"),

            // 平台级技能治理 API (隐藏、下架版本、安全补扫描)
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/admin/skills/versions/*/yank", "skill:manage"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/admin/skills/*/hide", "skill:manage"),
            ApiTokenPolicy.require(HttpMethod.POST, "/api/v1/admin/skills/*/unhide", "skill:manage"),
            ApiTokenPolicy.require(null, "/api/v1/admin/security/backfill-scan", "skill:manage"),
            ApiTokenPolicy.allow(HttpMethod.GET, "/api/v1/admin/security/backfill-status")
    );

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public List<RouteAuthorizationPolicy> authorizationPolicies() {
        return AUTHORIZATION_POLICIES;
    }

    public ApiTokenAuthorizationDecision authorizeApiToken(String method, String path, Set<String> tokenScopes) {
        if (!isApiPath(path)) {
            return ApiTokenAuthorizationDecision.allow();
        }

        for (ApiTokenPolicy policy : API_TOKEN_POLICIES) {
            if (!policy.matches(method, path, pathMatcher)) {
                continue;
            }
            if (policy.requiredScope() == null || tokenScopes.contains(policy.requiredScope())) {
                return ApiTokenAuthorizationDecision.allow();
            }
            return ApiTokenAuthorizationDecision.missingScope(policy.requiredScope());
        }

        return ApiTokenAuthorizationDecision.unsupported(path);
    }

    public boolean shouldIgnoreCsrf(String method, String path, String authorizationHeader) {
        return shouldIgnoreCsrf(method, path, authorizationHeader, false);
    }

    public boolean shouldIgnoreCsrf(String method, String path, String authorizationHeader, boolean hasSessionCookie) {
        if (!hasSessionCookie && authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            return true;
        }
        if (path == null) {
            return false;
        }
        if (!"POST".equalsIgnoreCase(method)) {
            return false;
        }
        return "/api/v1/auth/device/code".equals(path)
                || "/api/v1/auth/device/token".equals(path)
                || "/api/v1/admin/security/backfill-scan".equals(path)
                || "/api/v1/admin/security/backfill-status".equals(path);
    }

    public boolean shouldProjectRequestContext(String path) {
        return path != null && path.startsWith("/api/");
    }

    private boolean isApiPath(String path) {
        return shouldProjectRequestContext(path);
    }

    public record ApiTokenAuthorizationDecision(boolean allowed, String requiredScope, String message) {
        public static ApiTokenAuthorizationDecision allow() {
            return new ApiTokenAuthorizationDecision(true, null, null);
        }

        public static ApiTokenAuthorizationDecision missingScope(String requiredScope) {
            return new ApiTokenAuthorizationDecision(false, requiredScope, "Missing API token scope: " + requiredScope);
        }

        public static ApiTokenAuthorizationDecision unsupported(String path) {
            return new ApiTokenAuthorizationDecision(false, null, "API token cannot access endpoint: " + path);
        }
    }

    public enum AccessLevel {
        PERMIT_ALL,
        AUTHENTICATED,
        ROLE_PROTECTED
    }

    public record RouteAuthorizationPolicy(HttpMethod method, String pattern, AccessLevel accessLevel, String[] roles) {
        public static RouteAuthorizationPolicy permitAll(HttpMethod method, String pattern) {
            return new RouteAuthorizationPolicy(method, pattern, AccessLevel.PERMIT_ALL, new String[0]);
        }

        public static RouteAuthorizationPolicy authenticated(HttpMethod method, String pattern) {
            return new RouteAuthorizationPolicy(method, pattern, AccessLevel.AUTHENTICATED, new String[0]);
        }

        public static RouteAuthorizationPolicy roles(HttpMethod method, String pattern, String... roles) {
            return new RouteAuthorizationPolicy(method, pattern, AccessLevel.ROLE_PROTECTED, roles);
        }

        public RequestMatcher toRequestMatcher() {
            return method == null
                    ? new AntPathRequestMatcher(pattern)
                    : new AntPathRequestMatcher(pattern, method.name());
        }
    }

    private record ApiTokenPolicy(HttpMethod method, String pattern, String requiredScope) {
        static ApiTokenPolicy allow(HttpMethod method, String pattern) {
            return new ApiTokenPolicy(method, pattern, null);
        }

        static ApiTokenPolicy require(HttpMethod method, String pattern, String requiredScope) {
            return new ApiTokenPolicy(method, pattern, requiredScope);
        }

        boolean matches(String requestMethod, String requestPath, AntPathMatcher matcher) {
            if (method != null && (requestMethod == null || !method.name().equalsIgnoreCase(requestMethod))) {
                return false;
            }
            return matcher.match(pattern, requestPath);
        }
    }
}
