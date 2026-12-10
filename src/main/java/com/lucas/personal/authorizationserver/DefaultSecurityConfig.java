package com.lucas.personal.authorizationserver;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.*;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.provisioning.UserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

import javax.sql.DataSource;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
public class DefaultSecurityConfig {
    private final Logger log = LoggerFactory.getLogger(DefaultSecurityConfig.class);
    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        OAuth2AuthorizationServerConfigurer authorizationServerConfigurer = new OAuth2AuthorizationServerConfigurer();
        authorizationServerConfigurer.oidc(oidc ->
                oidc.logoutEndpoint(Customizer.withDefaults()) //use the default logout endpoints
        );
        http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher())
                .with(authorizationServerConfigurer, authorizationServer ->
                        authorizationServer.oidc(Customizer.withDefaults()) // Enable OpenID Connect 1.0
                            .authorizationEndpoint( endpointConfigurer ->
                                    {
                                        /*endpointConfigurer.authenticationProviders(
                                                configureAuthorizationValidator()
                                        );*/
                                        endpointConfigurer.authorizationRequestConverter(
                                                new UserScopeAuthenticationConverter() //handle the scopes
                                        );
                                    }

                            )
                )
                .authorizeHttpRequests( authorize ->
                            authorize.anyRequest().authenticated()  //any requests need to be authenticated
                        )
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling( exceptions ->
                        exceptions.defaultAuthenticationEntryPointFor(
                                new LoginUrlAuthenticationEntryPoint("/login"),
                                new MediaTypeRequestMatcher(MediaType.ALL)
                        )
                );
        return http.build();

    }

    @Bean
    public Consumer<List<AuthenticationProvider>> configureAuthorizationValidator(){
        return providers -> providers.forEach( provider -> {
            log.info("provider:{}",provider.getClass().getName());
            if(provider instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider authProvider){
                Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> validator =
                        OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR
                            .andThen(this::validateUserScopes);
                authProvider.setAuthenticationValidator(validator);
            }
        });
    }

    /*
    * Client requested for a scope should also be in the authorities table under the principal/user.
    * */
    private void validateUserScopes( OAuth2AuthorizationCodeRequestAuthenticationContext context){
        OAuth2AuthorizationCodeRequestAuthenticationToken request =context.getAuthentication();
        Authentication userAuthentication= (Authentication) request.getPrincipal();
        Set<String > userAuthorities= userAuthentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        Set<String> requestedScopes=request.getScopes();

        if (userAuthentication == null || !userAuthentication.isAuthenticated() || userAuthentication instanceof AnonymousAuthenticationToken) {
            return;
        }

        for (String scope : requestedScopes) {

            if ("openid".equals(scope)) {
                continue;
            }

            if (!userAuthorities.contains(scope)) { //if the scope is not in the authorities table
                throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                        new OAuth2Error(
                                OAuth2ErrorCodes.INVALID_SCOPE,
                                "-- User does not have permission for: " + scope,
                                null
                        ),
                        request
                );
            }
        }

    }


    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception{
        http.authorizeHttpRequests(authorize->
                authorize.anyRequest().authenticated())
                .formLogin(Customizer.withDefaults()); //ask user to log in with a form
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder(){
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public UserDetailsManager userDetailsManager(DataSource dataSource) {
        return new JdbcUserDetailsManager(dataSource); //this will use the default database config
    }

    @Bean
    public RegisteredClientRepository registeredClientRepository( JdbcTemplate jdbcTemplate,
                                                                  PasswordEncoder passwordEncoder
    ) {
        JdbcRegisteredClientRepository repository =
                new JdbcRegisteredClientRepository(jdbcTemplate);

        if(repository.findByClientId("medilog-android") == null){
            RegisteredClient androidClient = RegisteredClient
                    .withId(UUID.randomUUID().toString())
                    .clientId("medilog-android")
                    // NO client secret required for public mobile clients
                    .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                    // Custom redirect URI scheme for your Android app
                    .redirectUri("oauth://com.lucas.medilog/oauth2redirect")
                    .postLogoutRedirectUri("oauth://com.lucas.medilog/logout")
                    .scope(OidcScopes.OPENID)
                    .scope(OidcScopes.PROFILE)
                    .scope("medication.read")
                    .scope("medication.write")
                    // Require PKCE for public clients
                    .clientSettings(ClientSettings.builder().requireAuthorizationConsent(false)
                            .requireProofKey(true).build())
                    .tokenSettings(TokenSettings.builder()
                            .accessTokenTimeToLive(Duration.ofDays(1))
                            .refreshTokenTimeToLive(Duration.ofDays(30))
                            .build())
                    .build();
            repository.save(androidClient);
        }

        if (repository.findByClientId("articles-client") == null) {
            RegisteredClient oidcClient = RegisteredClient
                    .withId(UUID.randomUUID().toString())
                    .clientId("articles-client")
                    .clientSecret(passwordEncoder.encode("secret"))
                    /*.clientAuthenticationMethod(
                            ClientAuthenticationMethod.NONE
                    )*/ //For Android
                    .clientAuthenticationMethod(
                            ClientAuthenticationMethod.CLIENT_SECRET_BASIC
                    )
                    .authorizationGrantType(
                            AuthorizationGrantType.AUTHORIZATION_CODE
                    )
                    .authorizationGrantType(
                            AuthorizationGrantType.REFRESH_TOKEN
                    )
                    .redirectUri("http://127.0.0.1:8080/login/oauth2/code/articles-client-oidc")
                    .redirectUri("http://127.0.0.1:8080/authorized")
//                    .redirectUri("http://localhost:8080/api/medicine/test")
                    .postLogoutRedirectUri("http://127.0.0.1:8080/")
                    .scope(OidcScopes.OPENID)
                    .scope(OidcScopes.PROFILE)
                    .scope("articles.read")
                    /*.clientSettings(
                            ClientSettings.builder()
                                    .requireProofKey(true)
                                    .requireAuthorizationConsent(false)
                                    .build()
                    )*/ //For Android
                    .clientSettings(
                            ClientSettings.builder()
                                    .requireProofKey(false)
                                    .requireAuthorizationConsent(false) //TODO:
                                    .build()
                    )
                    .tokenSettings(TokenSettings.builder()
                            .accessTokenTimeToLive(Duration.ofDays(1))
                            .refreshTokenTimeToLive(Duration.ofDays(30))
                            .reuseRefreshTokens(false)
                            .build())
                    .build();

            repository.save(oidcClient);
        }
        return repository;
    }

    @Bean
    public JWKSource<SecurityContext> jwkSource() { //for generating JWT, every time the program is started, a new key pair is generated,so the old JWT could not be decoded with the new key pair
        KeyPair keyPair = generateRsaKey();
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
        RSAPrivateKey privateKey = (RSAPrivateKey) keyPair.getPrivate();
        RSAKey rsaKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(UUID.randomUUID().toString())
                .build();
        JWKSet jwkSet = new JWKSet(rsaKey);
        return new ImmutableJWKSet<>(jwkSet);
    }

    private static KeyPair generateRsaKey() {
        KeyPair keyPair;
        try {
            KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
            keyPairGenerator.initialize(2048);
            keyPair = keyPairGenerator.generateKeyPair();
        }
        catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        return keyPair;
    }

    @Bean
    public JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwkSource) {
        return OAuth2AuthorizationServerConfiguration.jwtDecoder(jwkSource);
    }


    /*@Bean
    public AuthorizationServerSettings authorizationServerSettings() {
        return AuthorizationServerSettings.builder().build();
    }*/

    @Bean
    public OAuth2AuthorizationService authorizationService(
            JdbcTemplate jdbcTemplate,
            RegisteredClientRepository registeredClientRepository) {

        return new JdbcOAuth2AuthorizationService(
                jdbcTemplate,
                registeredClientRepository
        );
    }

    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService(
            JdbcTemplate jdbcTemplate,
            RegisteredClientRepository registeredClientRepository) {

        return new JdbcOAuth2AuthorizationConsentService(
                jdbcTemplate,
                registeredClientRepository
        );
    }

    @Bean
    public JwtEncoder jwtEncoder( //generate a JWT
            JWKSource<SecurityContext> jwkSource) {
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public OAuth2TokenGenerator<?> tokenGenerator(JwtEncoder jwtEncoder) {
        JwtGenerator jwtGenerator = new JwtGenerator(jwtEncoder);
        jwtGenerator.setJwtCustomizer(jwtTokenCustomizer());
        OAuth2AccessTokenGenerator accessTokenGenerator = new OAuth2AccessTokenGenerator();
        OAuth2RefreshTokenGenerator refreshTokenGenerator = new OAuth2RefreshTokenGenerator();
        return new DelegatingOAuth2TokenGenerator(
                jwtGenerator, accessTokenGenerator, refreshTokenGenerator);
    }

    /*Add authorities to the access token*/
    @Bean
    public OAuth2TokenCustomizer<JwtEncodingContext> jwtTokenCustomizer() {

        return context -> {

            if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {

                Authentication principal = context.getPrincipal();

                List<String> authorities = principal.getAuthorities()
                        .stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(Collectors.toCollection(ArrayList::new));

                context.getClaims().claim("authorities", authorities);
            }
        };
    }


    @Bean
    ApplicationRunner inspectIssuer(
            AuthorizationServerSettings settings,
            Environment environment) {

        return args -> {
            System.out.println(
                    "Property issuer: " +
                            environment.getProperty(
                                    "spring.security.oauth2.authorizationserver.issuer"
                            )
            );

            System.out.println(
                    "AuthorizationServerSettings issuer: " +
                            settings.getIssuer()
            );
        };
    }
}
