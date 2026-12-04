package kg.course.library.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Конфигурация Spring Security (ЛР 6): REST API без сессий, аутентификация по JWT
 * в заголовке {@code Authorization: Bearer ...}, правила доступа по таблице задания 4,
 * защита методов ({@code @PreAuthorize}), ответы 401/403 в формате ProblemDetail.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String LIBRARIAN = "LIBRARIAN";
    private static final String ADMIN = "ADMIN";

    /** Задание 4: цепочка фильтров безопасности и правила доступа. */
    @Bean
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
                                                      JwtAuthenticationConverter jwtAuthenticationConverter,
                                                      AuthenticationEntryPoint problemAuthenticationEntryPoint,
                                                      AccessDeniedHandler problemAccessDeniedHandler) throws Exception {
        http
                // токен в заголовке не отправляется браузером автоматически — CSRF для API не нужен
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // выход требует токен: по нему определяется, чьи refresh-токены отзывать
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/books/**").permitAll()
                        // ЛР 7: пакетный запрос сведений только читает данные — открыт всем, как GET details
                        .requestMatchers(HttpMethod.POST, "/api/books/details/batch").permitAll()
                        .requestMatchers("/api/books/**").hasAnyRole(LIBRARIAN, ADMIN)
                        // задание 5: чтение одной выдачи — ещё и владельцу; проверка в @PreAuthorize контроллера
                        .requestMatchers(HttpMethod.GET, "/api/loans/{id}").authenticated()
                        .requestMatchers("/api/readers/**", "/api/loans/**").hasAnyRole(LIBRARIAN, ADMIN)
                        .requestMatchers("/api/reports/**").hasAnyRole(LIBRARIAN, ADMIN)
                        .requestMatchers("/api/admin/**").hasRole(ADMIN)
                        // доп. фича ЛР 5 (персоны с ИНН) — только администратор (решение пользователя)
                        .requestMatchers("/api/persons/**").hasRole(ADMIN)
                        .requestMatchers("/api/me/**").hasRole("READER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(problemAuthenticationEntryPoint)
                        .accessDeniedHandler(problemAccessDeniedHandler))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problemAuthenticationEntryPoint)
                        .accessDeniedHandler(problemAccessDeniedHandler));
        return http.build();
    }

    /** Задание 1: пароли хранятся только как BCrypt-хеш (соль внутри хеша, стоимость 10). */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Задание 3: проверка логина/пароля через UserDetailsService из БД.
     * DaoAuthenticationProvider скрывает «пользователь не найден» за BadCredentialsException,
     * поэтому неверное имя и неверный пароль неразличимы для клиента.
     */
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /** Симметричный ключ HMAC SHA-256 из JWT_SECRET; короче 32 байт — приложение не стартует. */
    @Bean
    public SecretKey jwtSecretKey(@Value("${app.jwt.secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "Переменная окружения JWT_SECRET должна быть не короче 32 байт (сейчас " + bytes.length + ")");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    /** Задание 3: подпись токенов (NimbusJwtEncoder, HS256). */
    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSecretKey));
    }

    /** Задание 3: проверка подписи и срока действия (exp) входящих токенов. */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
        return NimbusJwtDecoder.withSecretKey(jwtSecretKey).macAlgorithm(MacAlgorithm.HS256).build();
    }

    /** Задание 3: утверждение roles → полномочия ROLE_READER / ROLE_LIBRARIAN / ROLE_ADMIN. */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    /**
     * Задание 6: 401. Исключение передаётся в общий обработчик MVC ({@code ApiExceptionHandler}),
     * поэтому формат ProblemDetail единый для ошибок фильтров и контроллеров.
     */
    @Bean
    public AuthenticationEntryPoint problemAuthenticationEntryPoint(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        return (request, response, ex) -> {
            // запасной путь: если обработчик не записал ответ, клиент всё равно получит 401, а не пустой 200
            if (resolver.resolveException(request, response, null, ex) == null && !response.isCommitted()) {
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            }
        };
    }

    /** Задание 6: 403 — тем же способом, что и 401. */
    @Bean
    public AccessDeniedHandler problemAccessDeniedHandler(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        return (request, response, ex) -> {
            if (resolver.resolveException(request, response, null, ex) == null && !response.isCommitted()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
            }
        };
    }
}
