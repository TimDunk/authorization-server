Your separate Spring Boot Resource Server project needs its own `JwtDecoder`, but it does not need its own RSA key pair.

The key principle is:

- Authorization Server: owns the RSA private key and signs JWTs.
- Resource Server: obtains the corresponding public key and verifies JWT signatures.
- Both projects do not need to share the private key.

## 1. How the two projects work together
### Authorization Server
#### RSA Private Key
Keep secret

>Signs access tokens using JwtEncoder

#### JWK Set endpoint

>Publishes the RSA public key, not the private key

>Resource Server retrieves the public key

### Resource Server

JwtDecoder

Public key
>Verifies the JWT signature and validates claims

API endpoint

>Accepts requests carrying a valid Bearer access token

## 2. Configure the Resource Server

Add this dependency to the Resource Server project's `build.gradle.kts`:

```
implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
```

Then configure `application.yml`:

```
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://auth-server:9000
```

Spring Boot will automatically configure a `JwtDecoder` for you.

You generally do not need to declare a `JwtDecoder` bean manually.

Here's what happens:

1. Resource Server reads the issuer URI.
2. It retrieves the Authorization Server's OpenID Connect discovery metadata.
>   http://auth-server:9000/.well-known/openid-configuration
3. It obtains the JWK Set URI from that metadata.
> http://auth-server:9000/oauth2/jwks
4. It retrieves the public RSA key.
5. It uses that key to verify incoming JWT signatures.
6. It validates the issuer and token timestamps.

The default JWK Set endpoint in your Spring Authorization Server configuration is normally:

```
http://auth-server:9000/oauth2/jwks
```

## 3. Configure Spring Security

In your Resource Server project:

```
@Bean
public SecurityFilterChain securityFilterChain(HttpSecurity http)
        throws Exception {

    http
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers("/api/public/**").permitAll()
            .anyRequest().authenticated()
        )
        .oauth2ResourceServer(oauth2 -> oauth2
            .jwt(Customizer.withDefaults())
        );

    return http.build();
}
```

Now, when a client sends:

```
GET /api/medicine
Authorization: Bearer YOUR_ACCESS_TOKEN
```

Spring Security automatically extracts the JWT, verifies its signature and validates its claims before allowing access.

You can also access the authenticated JWT in a controller:

```
@GetMapping("/api/medicine")
public String getMedicine(@AuthenticationPrincipal Jwt jwt) {

    String username = jwt.getSubject();

    return "Authenticated user: " + username;
}
```

## 4. Important: Your current `aud` claim

Looking at the access token you shared earlier:

```
{
  "sub": "sarah1",
  "aud": "medilog-client",
  "iss": "http://auth-server:9000"
}
```

Notice that:

```
aud = medilog-client
```

This identifies the intended audience of the token. It is currently your OAuth client ID, not necessarily your Resource Server.

For MediLog, I recommend using a dedicated audience:

```
{
  "sub": "sarah1",
  "aud": "medilog-api",
  "iss": "http://auth-server:9000"
}
```

You can configure your Authorization Server to add this audience when generating access tokens, and configure your Resource Server to reject tokens that do not contain `medilog-api`.

One subtle point: Spring Security's default issuer-based JWT validation does not automatically enforce a particular audience. You need to add an audience validator if you want this protection.

## 5. One more consideration: Docker networking

Your current issuer is:

```
http://auth-server:9000
```

This hostname must be resolvable from the Resource Server when it retrieves the JWK Set and discovery metadata.

If both projects run as containers on the same Docker network, `auth-server` can work as the hostname.

If the Resource Server runs directly on Windows while the Authorization Server runs inside Docker, you need to make the issuer hostname resolvable from Windows too. Simply changing the issuer to `localhost` is not sufficient because the token's `iss` claim must match the configured issuer.

My recommendation for MediLog: Use `issuer-uri` auto-configuration rather than manually managing RSA public keys in your Resource Server. This keeps the Authorization Server responsible for key management and allows the Resource Server to retrieve updated public keys automatically.