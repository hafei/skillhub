package com.iflytek.skillhub.auth.sso;

import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for the company internal SSO validation endpoint.
 *
 * <p>Calls {@code GET <baseUrl>/sso/valid?jwt_ticket=<ticket>} and parses the JSON response.
 * Expected response body:
 * <pre>{@code {"isvalid":"true", "user":"DEV\\zhangsan"}}</pre>
 *
 * <p>Returns an empty {@link Optional} when the ticket is invalid or the call fails,
 * rather than propagating exceptions to the caller.
 */
@Component
public class CompanySsoClient {

    /**
     * JSON response shape returned by {@code /sso/valid}.
     */
    record SsoValidResponse(String isvalid, String user) {}

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CompanySsoClient.class);

    private final RestClient restClient;
    private final CompanySsoProperties properties;

    @org.springframework.beans.factory.annotation.Autowired
    public CompanySsoClient(CompanySsoProperties properties) {
        log.info("SSO CLIENT INIT - baseUrl: '{}', callbackUrl: '{}'", properties.getBaseUrl(), properties.getCallbackUrl());
        this.properties = properties;
        
        org.springframework.http.client.SimpleClientHttpRequestFactory factory = 
            new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setProxy(java.net.Proxy.NO_PROXY);

        this.restClient = RestClient.builder()
            .requestFactory(factory)
            .baseUrl(properties.getBaseUrl())
            .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    /** Package-private constructor for testing with a pre-configured {@link RestClient}. */
    CompanySsoClient(RestClient restClient) {
        this.properties = null;
        this.restClient = restClient;
    }

    /**
     * Validates a JWT ticket with the SSO service.
     *
     * @param jwtTicket the ticket received from the SSO redirect callback
     * @return the domain account name (e.g. {@code DEV\zhangsan}) wrapped in an Optional,
     *         or empty if validation fails or the service is unreachable
     */
    public Optional<String> validateTicket(String jwtTicket) {
        try {
            if (properties != null) {
                String fullUrl = properties.getBaseUrl() + "/sso/valid?jwt_ticket=" + jwtTicket;
                log.info("SSO CLIENT CALLING: '{}'", fullUrl);
            } else {
                log.info("SSO CLIENT CALLING (TEST/MOCKED)");
            }

            return restClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/sso/valid")
                    .queryParam("jwt_ticket", jwtTicket)
                    .build())
                .exchange((requestSpec, responseSpec) -> {
                    log.info("SSO CLIENT RESPONSE STATUS: {}", responseSpec.getStatusCode());
                    log.debug("SSO CLIENT RESPONSE HEADERS: {}", responseSpec.getHeaders());
                    
                    if (responseSpec.getStatusCode().is2xxSuccessful()) {
                        SsoValidResponse response = responseSpec.bodyTo(SsoValidResponse.class);
                        if (response != null && "true".equalsIgnoreCase(response.isvalid())
                                && response.user() != null && !response.user().isBlank()) {
                            String rawUser = response.user();
                            int backslashIndex = rawUser.lastIndexOf('\\');
                            String cleanUser = backslashIndex >= 0 ? rawUser.substring(backslashIndex + 1) : rawUser;
                            return Optional.of(cleanUser);
                        }
                    } else {
                        log.warn("SSO CLIENT RESPONSE BODY ON ERROR: {}", responseSpec.bodyTo(String.class));
                    }
                    return Optional.empty();
                });
        } catch (org.springframework.web.client.UnknownContentTypeException ex) {
            log.error("SSO Valid Response Body: {}", ex.getResponseBodyAsString(), ex);
            return Optional.empty();
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            log.error("SSO Valid Response Body: {}", ex.getResponseBodyAsString(), ex);
            return Optional.empty();
        } catch (RestClientException e) {
            log.error("SSO client request failed", e);
            return Optional.empty();
        }
    }
}
