package com.iflytek.skillhub.auth.sso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestToUriTemplate;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Unit tests for {@link CompanySsoClient}.
 *
 * <p>Uses {@link MockRestServiceServer} to stub the SSO HTTP endpoint without
 * starting a real server.
 */
class CompanySsoClientTest {

    private static final String BASE_URL = "http://ssoservice.company.com";
    private static final String TICKET = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test";

    private MockRestServiceServer mockServer;
    private CompanySsoClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new CompanySsoClient(builder.build());
    }

    @Test
    void validateTicket_returnsAccount_whenSsoServiceReturnsValid() {
        mockServer.expect(
                requestToUriTemplate(BASE_URL + "/sso/valid?jwt_ticket={t}", TICKET))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(
                "{\"isvalid\":\"true\", \"user\":\"DEV\\\\zhangsan\"}",
                MediaType.APPLICATION_JSON));

        Optional<String> result = client.validateTicket(TICKET);

        assertThat(result).contains("zhangsan");
        mockServer.verify();
    }

    @Test
    void validateTicket_returnsEmpty_whenSsoServiceReturnsInvalid() {
        mockServer.expect(requestToUriTemplate(BASE_URL + "/sso/valid?jwt_ticket={t}", TICKET))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(
                "{\"isvalid\":\"false\", \"user\":\"\"}",
                MediaType.APPLICATION_JSON));

        Optional<String> result = client.validateTicket(TICKET);

        assertThat(result).isEmpty();
    }

    @Test
    void validateTicket_returnsEmpty_whenSsoServiceFails() {
        mockServer.expect(requestToUriTemplate(BASE_URL + "/sso/valid?jwt_ticket={t}", TICKET))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withServerError());

        Optional<String> result = client.validateTicket(TICKET);

        assertThat(result).isEmpty();
    }
}
