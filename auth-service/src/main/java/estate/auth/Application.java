package estate.auth;

import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    static final String ISSUER = "estate-auth";

    @Bean
    SecretKey signingKey(@Value("${app.jwt-secret}") String secret) {
        if (secret.isBlank() || secret.codePointCount(0, secret.length()) < 32) {
            throw new IllegalArgumentException("JWT_SECRET должен содержать не менее 32 символов");
        }
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtDecoder decoder(SecretKey key, JdbcClient db) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var standard = JwtValidators.createDefaultWithIssuer(ISSUER);
        decoder.setJwtValidator(jwt -> {
            var result = standard.validate(jwt);
            if (result.hasErrors()) return result;
            return checkSession(jwt, db);
        });
        return decoder;
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    PasswordEncoder passwords() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    private OAuth2TokenValidatorResult checkSession(Jwt jwt, JdbcClient db) {
        var invalid = OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        if (jwt.getExpiresAt() == null || jwt.getSubject() == null) return invalid;
        long agentId;
        try {
            agentId = Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            return invalid;
        }
        // Токены первой версии проекта не содержат ver и относятся к версии 0.
        String version = jwt.hasClaim("ver") ? jwt.getClaimAsString("ver") : "0";
        var stored = db.sql("SELECT token_version FROM agents WHERE id = ?")
            .param(agentId).query(Long.class).optional();
        if (stored.isPresent() && stored.get().toString().equals(version)) return OAuth2TokenValidatorResult.success();
        return invalid;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(r -> r
                .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/recover",
                    "/api/auth/email/request", "/api/auth/email/reset").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()))
            .build();
    }
}
