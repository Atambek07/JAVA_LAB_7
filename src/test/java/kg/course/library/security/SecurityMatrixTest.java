package kg.course.library.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ЛР 6, задание 8: матрица «роль — эндпоинт — ожидаемый код» по всем строкам
 * таблицы правил доступа (задание 4). Токен формирует постпроцессор {@code jwt()}.
 * <p>
 * Запросы подобраны так, чтобы ничего не менять в БД: разрешённый доступ виден
 * по «бизнес-коду» (200, 400 на пустом теле, 404 на несуществующем объекте),
 * запрещённый — по 401 (нет токена) и 403 (не та роль). Данные — seed из V2
 * (книги, читатели R-00001…R-00003).
 * </p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityMatrixTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest(name = "{0} {1} {2} -> {3}")
    @CsvSource({
            // /api/auth/**, Swagger UI, /v3/api-docs/** — все
            "ANONYMOUS, POST,   /api/auth/login,                     400",
            "ANONYMOUS, POST,   /api/auth/register,                  400",
            "ANONYMOUS, GET,    /v3/api-docs,                        200",
            "ANONYMOUS, GET,    /swagger-ui/index.html,              200",
            "ANONYMOUS, POST,   /api/auth/logout,                    401",
            "READER,    POST,   /api/auth/logout,                    204",
            // GET /api/books/** — все
            "ANONYMOUS, GET,    /api/books,                          200",
            "READER,    GET,    /api/books/9785446109149,            200",
            "LIBRARIAN, GET,    /api/books/search,                   200",
            // ЛР 7: сведения Open Library — все (книги нет в каталоге → 404 до обращения наружу)
            "ANONYMOUS, GET,    /api/books/9780134685991/details,    404",
            "ANONYMOUS, POST,   /api/books/details/batch,            400",
            // ЛР 7: обложки и импорт — чтение всем, изменение LIBRARIAN/ADMIN (обложки у seed-книг нет → 404)
            "ANONYMOUS, GET,    /api/books/9785446109149/cover,      404",
            "READER,    PUT,    /api/books/9785446109149/cover,      403",
            "ANONYMOUS, DELETE, /api/books/9785446109149/cover,      401",
            "READER,    POST,   /api/books/import,                   403",
            "LIBRARIAN, POST,   /api/books/import,                   415",
            // ЛР 7, задание 5: файлы отчётов — LIBRARIAN, ADMIN (правило /api/reports/**)
            "ANONYMOUS, GET,    /api/reports/files,                  401",
            "READER,    GET,    /api/reports/files,                  403",
            "LIBRARIAN, GET,    /api/reports/files,                  200",
            "ADMIN,     GET,    /api/reports/files/nope.csv,         404",
            // POST, PUT, DELETE /api/books/** — LIBRARIAN, ADMIN
            "ANONYMOUS, POST,   /api/books,                          401",
            "READER,    POST,   /api/books,                          403",
            "LIBRARIAN, POST,   /api/books,                          400",
            "ADMIN,     POST,   /api/books,                          400",
            "READER,    PUT,    /api/books/9785446109149,            403",
            "LIBRARIAN, PUT,    /api/books/9785446109149,            400",
            "ANONYMOUS, DELETE, /api/books/9780134685991,            401",
            "READER,    DELETE, /api/books/9780134685991,            403",
            "ADMIN,     DELETE, /api/books/9780134685991,            404",
            // /api/readers/**, /api/loans/** — LIBRARIAN, ADMIN
            "ANONYMOUS, GET,    /api/readers,                        401",
            "READER,    GET,    /api/readers,                        403",
            "LIBRARIAN, GET,    /api/readers,                        200",
            "ADMIN,     GET,    /api/readers/R-00001,                200",
            "LIBRARIAN, POST,   /api/readers,                        400",
            "ANONYMOUS, GET,    /api/loans,                          401",
            "READER,    GET,    /api/loans,                          403",
            "LIBRARIAN, GET,    /api/loans,                          200",
            "READER,    POST,   /api/loans,                          403",
            "ADMIN,     POST,   /api/loans,                          400",
            "READER,    POST,   /api/loans/999999/return,            403",
            "LIBRARIAN, POST,   /api/loans/999999/return,            404",
            // GET /api/loans/{id} — ещё и владелец (задание 5): чужая/несуществующая — 403
            "ANONYMOUS, GET,    /api/loans/999999,                   401",
            "READER,    GET,    /api/loans/999999,                   403",
            "LIBRARIAN, GET,    /api/loans/999999,                   404",
            // /api/reports/** — LIBRARIAN, ADMIN
            "ANONYMOUS, GET,    /api/reports/top,                    401",
            "READER,    GET,    /api/reports/top,                    403",
            "LIBRARIAN, GET,    /api/reports/by-category,            200",
            "ADMIN,     GET,    /api/reports/authors,                200",
            // /api/admin/** — ADMIN
            "ANONYMOUS, POST,   /api/admin/librarians,               401",
            "READER,    POST,   /api/admin/librarians,               403",
            "LIBRARIAN, POST,   /api/admin/librarians,               403",
            "ADMIN,     POST,   /api/admin/librarians,               400",
            // /api/persons/** (фича ЛР 5) — ADMIN
            "LIBRARIAN, GET,    /api/persons,                        403",
            "ADMIN,     GET,    /api/persons,                        200",
            // /api/me/** — READER
            "ANONYMOUS, GET,    /api/me,                             401",
            "LIBRARIAN, GET,    /api/me,                             403",
            "ADMIN,     GET,    /api/me/loans,                       403",
            "READER,    GET,    /api/me,                             200",
            "READER,    GET,    /api/me/loans,                       200",
            // остальные запросы — аутентифицированные
            "ANONYMOUS, GET,    /api/unknown,                        401",
            "READER,    GET,    /api/unknown,                        404",
    })
    void accessMatrix(String role, String method, String url, int expectedStatus) throws Exception {
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), url);
        if (!method.equals("GET") && !method.equals("DELETE")) {
            request.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        if (!role.equals("ANONYMOUS")) {
            request.with(jwt()
                    .jwt(token -> {
                        token.subject("matrix-" + role.toLowerCase()).claim("roles", List.of(role));
                        if (role.equals("READER")) {
                            token.claim("cardNumber", "R-00001");
                        }
                    })
                    .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
        }
        mockMvc.perform(request).andExpect(status().is(expectedStatus));
    }
}
