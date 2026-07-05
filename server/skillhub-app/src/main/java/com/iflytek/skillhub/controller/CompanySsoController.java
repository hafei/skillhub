package com.iflytek.skillhub.controller;

import com.iflytek.skillhub.auth.identity.IdentityBindingService;
import com.iflytek.skillhub.auth.oauth.OAuthClaims;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.auth.session.PlatformSessionService;
import com.iflytek.skillhub.auth.sso.CompanySsoAuthenticator;
import com.iflytek.skillhub.auth.sso.CompanySsoClient;
import com.iflytek.skillhub.auth.sso.CompanySsoProperties;
import com.iflytek.skillhub.domain.user.UserStatus;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Controller handling redirect-based login flow with the company SSO service.
 *
 * <p>Exposes the {@code GET /valid} callback endpoint.
 * <ul>
 *   <li>If visited without a {@code jwt_ticket}, it redirects the browser to the SSO login page
 *       {@code <sso-service>/sso/login?redirecturl=<skillhub-callback>}.</li>
 *   <li>If visited with a {@code jwt_ticket}, it validates the ticket, establishes the Spring
 *       Security platform session, writes the ticket to a cookie for subsequent passive session
 *       bootstraps, and redirects the browser back to the homepage.</li>
 * </ul>
 */
@Controller
@ConditionalOnProperty(prefix = "skillhub.auth.company-sso", name = "base-url",
        matchIfMissing = false)
public class CompanySsoController {

    private final CompanySsoProperties properties;
    private final CompanySsoClient ssoClient;
    private final IdentityBindingService identityBindingService;
    private final PlatformSessionService platformSessionService;
    private final String publicBaseUrl;

    public CompanySsoController(CompanySsoProperties properties,
                                CompanySsoClient ssoClient,
                                IdentityBindingService identityBindingService,
                                PlatformSessionService platformSessionService,
                                @Value("${skillhub.public.base-url:}") String publicBaseUrl) {
        this.properties = properties;
        this.ssoClient = ssoClient;
        this.identityBindingService = identityBindingService;
        this.platformSessionService = platformSessionService;
        this.publicBaseUrl = publicBaseUrl;
    }

    /**
     * Handles the SSO redirect callback at {@code /valid}.
     *
     * @param ticket the ticket parameter passed by the SSO redirect
     * @param request the current HTTP servlet request
     * @param response the current HTTP servlet response
     * @return redirect instruction to the SSO login service or the SkillHub homepage
     */
    @GetMapping("/valid")
    public String handleSsoCallback(@RequestParam(name = "jwt_ticket", required = false) String ticket,
                                    @RequestParam(name = "returnTo", required = false) String returnTo,
                                    HttpServletRequest request,
                                    HttpServletResponse response) {
        String baseUrl = (publicBaseUrl != null && !publicBaseUrl.isBlank()) ? publicBaseUrl : "";
        if (ticket == null || ticket.isBlank()) {
            // No ticket yet: redirect the browser to /sso/login on the SSO server
            String callbackUrl = properties.getCallbackUrl();
            if (returnTo != null && !returnTo.isBlank()) {
                callbackUrl += (callbackUrl.contains("?") ? "&" : "?") + "returnTo=" + java.net.URLEncoder.encode(returnTo, java.nio.charset.StandardCharsets.UTF_8);
            }
            String ssoLoginUrl = properties.getBaseUrl() + "/sso/login?redirecturl=" + java.net.URLEncoder.encode(callbackUrl, java.nio.charset.StandardCharsets.UTF_8);
            return "redirect:" + ssoLoginUrl;
        }

        // Validate the ticket against the SSO validation endpoint
        Optional<String> domainAccount = ssoClient.validateTicket(ticket);
        if (domainAccount.isEmpty()) {
            String target = "/login?reason=ssoFailed";
            if (returnTo != null && !returnTo.isBlank()) {
                target += "&returnTo=" + java.net.URLEncoder.encode(returnTo, java.nio.charset.StandardCharsets.UTF_8);
            }
            return "redirect:" + baseUrl + target;
        }

        String account = domainAccount.get();
        OAuthClaims claims = new OAuthClaims(
            properties.getProviderCode(),
            account,
            null,
            false,
            account,
            Map.of()
        );

        PlatformPrincipal principal = identityBindingService.bindOrCreate(claims, UserStatus.ACTIVE);
        platformSessionService.establishSession(principal, request);

        // Store the ticket in a secure cookie to allow automatic passive session bootstrapping
        Cookie cookie = new Cookie("sso_ticket", ticket);
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        // Note: Secure flag can be configured according to server's deployment context
        cookie.setSecure(request.isSecure());
        response.addCookie(cookie);

        String targetUrl = (returnTo != null && !returnTo.isBlank()) ? returnTo : "/";
        return "redirect:" + baseUrl + targetUrl;
    }
}
