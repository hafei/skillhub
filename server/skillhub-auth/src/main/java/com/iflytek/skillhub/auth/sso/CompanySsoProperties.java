package com.iflytek.skillhub.auth.sso;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for the company internal Windows domain SSO service.
 *
 * <p>The SSO protocol is a simple redirect-based ticket flow:
 * <ol>
 *   <li>Browser is redirected to {@code baseUrl/sso/login?redirecturl=<callback>}; the SSO
 *       service uses the current Windows Kerberos/NTLM session to authenticate the user
 *       automatically and redirects back with a short-lived JWT ticket.</li>
 *   <li>SkillHub calls {@code baseUrl/sso/valid?jwt_ticket=<ticket>} to exchange the ticket
 *       for the user's domain account name.</li>
 * </ol>
 */
@Component
@ConfigurationProperties(prefix = "skillhub.auth.company-sso")
public class CompanySsoProperties {

    /**
     * Base URL of the company SSO service.
     * Example: {@code https://ssoservice.company.com}
     */
    private String baseUrl = "";

    /**
     * Callback URL that the SSO service will redirect to after authentication.
     * Example: {@code https://skillhub.company.com/valid}
     */
    private String callbackUrl = "";

    /**
     * Unique provider code mapping to identity binding provider.
     */
    private String providerCode = "company-sso";

    /**
     * Display name exposed to the UI catalog.
     */
    private String displayName = "公司单点登录";

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getCallbackUrl() { return callbackUrl; }
    public void setCallbackUrl(String callbackUrl) { this.callbackUrl = callbackUrl; }

    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String providerCode) { this.providerCode = providerCode; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
}
