package pl.commercelink.starter.security.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.web.SecurityFilterChain;
import pl.commercelink.starter.security.filter.CustomTokenRefreshFilter;
import pl.commercelink.starter.security.handler.CustomAuthenticationSuccessHandler;
import pl.commercelink.starter.security.handler.CustomLogoutSuccessHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WebSecurityConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WebSecurityConfiguration.class, SecurityAutoConfiguration.class,
                    WebMvcAutoConfiguration.class))
            .withUserConfiguration(StarterBeans.class);

    @Test
    void applicationWithoutOwnChainGetsTheStarterDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).getBeans(SecurityFilterChain.class).containsOnlyKeys("filterChain");
        });
    }

    @Test
    void applicationWithOwnChainReplacesTheStarterDefault() {
        runner.withUserConfiguration(OwnChain.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).getBeans(SecurityFilterChain.class).containsOnlyKeys("ownChain");
        });
    }

    @Test
    void defaultIsRegisteredAsAutoConfiguration() {
        assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()))
                .contains(WebSecurityConfiguration.class.getName());
    }

    @Configuration(proxyBeanMethods = false)
    static class StarterBeans {

        @Bean
        CustomAuthenticationSuccessHandler successHandler() {
            return mock(CustomAuthenticationSuccessHandler.class);
        }

        @Bean
        CustomLogoutSuccessHandler logoutSuccessHandler() {
            return mock(CustomLogoutSuccessHandler.class);
        }

        @Bean
        CustomTokenRefreshFilter tokenRefreshFilter() {
            return mock(CustomTokenRefreshFilter.class);
        }

        @Bean
        ClientRegistrationRepository clientRegistrations() {
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("cognito")
                    .clientId("client")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri("https://auth.example/authorize")
                    .tokenUri("https://auth.example/token")
                    .build());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnChain {

        @Bean
        SecurityFilterChain ownChain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
        }
    }
}
