package pl.commercelink.starter.security.filter;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import pl.commercelink.starter.secrets.SecretsManager;
import pl.commercelink.starter.security.model.CustomUser;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** On production the refresh call to Cognito authenticates with the client secret stored under the configured name. */
class CustomTokenRefreshFilterTest {

    private static final String CLIENT_ID = "client";

    private final OAuth2AuthorizedClientService authorizedClients = mock(OAuth2AuthorizedClientService.class);
    private final SecretsManager secretsManager = mock(SecretsManager.class);
    private HttpServer cognito;
    private String basicCredentials;

    @BeforeEach
    void startCognitoStub() throws IOException {
        cognito = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        cognito.createContext("/oauth2/token", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            basicCredentials = new String(Base64.getDecoder().decode(authorization.substring("Basic ".length())),
                    StandardCharsets.UTF_8);
            byte[] body = "{\"access_token\":\"new\",\"id_token\":\"id\",\"expires_in\":3600}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        cognito.start();
    }

    @AfterEach
    void cleanUp() {
        cognito.stop(0);
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsTheConfiguredClientSecretNameOnProd() throws Exception {
        // given
        when(secretsManager.getSecret("transfer-cognito-client-secret")).thenReturn("prod-secret");
        CustomTokenRefreshFilter filter = filter(new MockEnvironment()
                .withProperty("cognito.client-secret-name", "transfer-cognito-client-secret"));

        // when
        refreshWith(filter);

        // then
        verify(secretsManager).getSecret("transfer-cognito-client-secret");
        assertThat(basicCredentials).isEqualTo(CLIENT_ID + ":prod-secret");
    }

    @Test
    void fallsBackToTheDefaultSecretName() throws Exception {
        // given
        when(secretsManager.getSecret("cognito-client-secret")).thenReturn("default-secret");
        CustomTokenRefreshFilter filter = filter(new MockEnvironment());

        // when
        refreshWith(filter);

        // then
        verify(secretsManager).getSecret("cognito-client-secret");
        assertThat(basicCredentials).isEqualTo(CLIENT_ID + ":default-secret");
    }

    private CustomTokenRefreshFilter filter(MockEnvironment environment) {
        CustomTokenRefreshFilter filter = new CustomTokenRefreshFilter(authorizedClients, secretsManager, environment);
        ReflectionTestUtils.setField(filter, "env", "prod");
        ReflectionTestUtils.setField(filter, "clientId", CLIENT_ID);
        ReflectionTestUtils.setField(filter, "cognitoDomain", "http://127.0.0.1:" + cognito.getAddress().getPort());
        // @Value defaults are resolved by Spring, which is absent here
        ReflectionTestUtils.setField(filter, "clientSecretName",
                environment.getProperty("cognito.client-secret-name", "cognito-client-secret"));
        return filter;
    }

    private void refreshWith(CustomTokenRefreshFilter filter) throws Exception {
        ClientRegistration registration = ClientRegistration.withRegistrationId("cognito")
                .clientId(CLIENT_ID)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/callback")
                .authorizationUri("http://localhost/authorize")
                .tokenUri("http://localhost/token")
                .build();
        OAuth2AccessToken expired = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "old",
                Instant.now().minusSeconds(7200), Instant.now().minusSeconds(3600));
        OAuth2AuthorizedClient client = new OAuth2AuthorizedClient(registration, "u1", expired,
                new OAuth2RefreshToken("refresh", Instant.now()));
        when(authorizedClients.loadAuthorizedClient("cognito", "u1")).thenReturn(client);

        CustomUser user = new CustomUser(new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, Map.of("sub", "u1"), "sub"),
                expired, Map.of());
        SecurityContextHolder.getContext().setAuthentication(
                new OAuth2AuthenticationToken(user, AuthorityUtils.NO_AUTHORITIES, "cognito"));

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain());
        verify(authorizedClients).saveAuthorizedClient(any(), any());
    }
}
