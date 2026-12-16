package pl.commercelink.starter.security.config;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import pl.commercelink.starter.security.model.CustomUser;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Ministack's userinfo omits custom attributes, so the localdev service reads them from Cognito GetUser. */
class LocalDevOAuth2UserServiceTest {

    private static final String GET_USER_TARGET = "AWSCognitoIdentityProviderService.GetUser";

    private HttpServer cognito;
    private int getUserStatus;
    private String getUserBody;
    private String getUserTarget;

    @BeforeEach
    void startCognitoStub() throws IOException {
        cognito = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        cognito.createContext("/userinfo", exchange ->
                reply(exchange, 200, "{\"sub\":\"u1\",\"email\":\"a@b\"}"));
        cognito.createContext("/", exchange -> {
            getUserTarget = exchange.getRequestHeaders().getFirst("X-Amz-Target");
            reply(exchange, getUserStatus, getUserBody);
        });
        cognito.start();
    }

    @AfterEach
    void stopCognitoStub() {
        cognito.stop(0);
    }

    @Test
    void fillsCustomAttributesFromGetUserWhenUserinfoHasNone() {
        // given
        getUserStatus = 200;
        getUserBody = "{\"UserAttributes\":[{\"Name\":\"custom:role\",\"Value\":\"ADMIN\"},"
                + "{\"Name\":\"custom:storeId\",\"Value\":\"s1\"},{\"Name\":\"email\",\"Value\":\"a@b\"}]}";

        // when
        CustomUser user = (CustomUser) service().loadUser(request());

        // then
        assertThat(getUserTarget).isEqualTo(GET_USER_TARGET);
        assertThat(user.customAttributes()).isEqualTo(Map.of("role", "ADMIN", "storeId", "s1"));
    }

    @Test
    void keepsUserUnchangedWhenGetUserFails() {
        // given
        getUserStatus = 500;
        getUserBody = "boom";

        // when
        CustomUser user = (CustomUser) service().loadUser(request());

        // then
        assertThat(user.customAttributes()).isEmpty();
    }

    @Test
    void keepsUserUnchangedWhenGetUserReturnsNoAttributes() {
        // given
        getUserStatus = 200;
        getUserBody = "{\"__type\":\"X\"}";

        // when
        CustomUser user = (CustomUser) service().loadUser(request());

        // then
        assertThat(user.customAttributes()).isEmpty();
    }

    private LocalDevOAuth2UserService service() {
        LocalDevOAuth2UserService service = new LocalDevOAuth2UserService();
        ReflectionTestUtils.setField(service, "cognitoDomain", baseUrl());
        return service;
    }

    private OAuth2UserRequest request() {
        ClientRegistration registration = ClientRegistration.withRegistrationId("cognito")
                .clientId("client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/callback")
                .authorizationUri(baseUrl() + "/authorize")
                .tokenUri(baseUrl() + "/token")
                .userInfoUri(baseUrl() + "/userinfo")
                .userNameAttributeName("sub")
                .build();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access-token",
                Instant.now(), Instant.now().plusSeconds(3600));
        return new OAuth2UserRequest(registration, token);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + cognito.getAddress().getPort();
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
