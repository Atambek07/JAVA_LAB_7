package kg.course.library;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ЛР 7, задание 4: обложки и импорт CSV на PostgreSQL (Testcontainers) с каталогом
 * хранения во временной папке. Лимит 2 МБ проверяется на настоящем Tomcat (RANDOM_PORT):
 * MockMvc не применяет ограничения multipart.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@WithMockUser(roles = "LIBRARIAN")
class BookFilesIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @TempDir
    static Path storage;

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.storage.dir", () -> storage.toString());
    }

    static final String ISBN = "9785446109606";   // «Чистый код» из seed V2
    static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 4, 5, 6};

    @Autowired
    private MockMvc mockMvc;
    @LocalServerPort
    private int port;

    private org.springframework.test.web.servlet.ResultActions upload(String isbn, String name, String type, byte[] bytes)
            throws Exception {
        return mockMvc.perform(multipart("/api/books/" + isbn + "/cover")
                .file(new MockMultipartFile("file", name, type, bytes))
                .with(request -> {
                    request.setMethod("PUT");
                    return request;
                }));
    }

    @Test
    void coverLifecycle_uploadGetReplaceDelete() throws Exception {
        upload(ISBN, "../../evil.png", "image/png", PNG).andExpect(status().isNoContent());
        // имя на диске — ISBN + расширение; исходное «../../evil.png» не используется
        assertThat(storage.resolve("covers/" + ISBN + ".png")).exists();
        assertThat(storage.getParent().resolve("evil.png")).doesNotExist();

        mockMvc.perform(get("/api/books/" + ISBN + "/cover"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(PNG));

        // замена на JPEG удаляет прежний PNG
        upload(ISBN, "photo.png", "image/png", JPEG).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/books/" + ISBN + "/cover"))
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(JPEG));
        assertThat(storage.resolve("covers/" + ISBN + ".png")).doesNotExist();

        mockMvc.perform(delete("/api/books/" + ISBN + "/cover")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/books/" + ISBN + "/cover")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/books/" + ISBN + "/cover")).andExpect(status().isNoContent());
    }

    /** После удаления книги её обложка удаляется: созданная заново книга с тем же ISBN без обложки. */
    @Test
    void deletingBook_removesItsCover() throws Exception {
        String isbn = "9781617294945";
        String body = "{\"isbn\":\"" + isbn + "\",\"title\":\"Временная\",\"authors\":[\"Автор\"],\"year\":2020,\"copies\":1}";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/books")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        upload(isbn, "c.png", "image/png", PNG).andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/books/" + isbn)).andExpect(status().isNoContent());
        assertThat(storage.resolve("covers/" + isbn + ".png")).doesNotExist();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/books")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mockMvc.perform(get("/api/books/" + isbn + "/cover")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/books/" + isbn)).andExpect(status().isNoContent());
    }

    @Test
    void textFileNamedPng_returns415() throws Exception {
        upload(ISBN, "cover.png", "image/png", "это не картинка".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void unknownBook_returns404() throws Exception {
        upload("9780134685991", "c.png", "image/png", PNG).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/books/9780134685991/cover")).andExpect(status().isNotFound());
    }

    @Test
    void fileOver2Mb_returns413ProblemDetail() {
        RestClient http = RestClient.create("http://localhost:" + port);
        String token = JsonPath.read(http.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .body("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(
                        System.getenv("ADMIN_USERNAME"), System.getenv("ADMIN_PASSWORD")))
                .retrieve().body(String.class), "$.accessToken");

        byte[] big = Arrays.copyOf(PNG, 2 * 1024 * 1024 + 1);
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new ByteArrayResource(big) {
            @Override
            public String getFilename() {
                return "big.png";
            }
        });
        ResponseEntity<String> response = http.put().uri("/api/books/" + ISBN + "/cover")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .exchange((request, resp) -> ResponseEntity.status(resp.getStatusCode())
                        .headers(resp.getHeaders())
                        .body(new String(resp.getBody().readAllBytes(), StandardCharsets.UTF_8)));

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("не более 2 МБ");
    }

    @Test
    void importCsv_addsNewBooks_andReportsErrors() throws Exception {
        String csv = """
                isbn;title;authors;year;copies
                978-0-13-468599-1;Effective Java;Joshua Bloch;2018;2
                978-1-61729-454-5;Spring in Action;Craig Walls;2022;1
                978-5-4461-0914-9;Java. Эффективное программирование;Джошуа Блох;2019;2
                978-0-00-000000-0;Без года;Автор;abc;1
                неверная строка
                """;
        mockMvc.perform(multipart("/api/books/import")
                        .file(new MockMultipartFile("file", "books.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors", hasItem("ISBN 9785446109149: книга уже есть в каталоге")))
                .andExpect(jsonPath("$.errors", hasItem("Строка 5: нечисловой год 'abc'")));

        mockMvc.perform(get("/api/books/9780134685991")).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Effective Java"));
        mockMvc.perform(delete("/api/books/9780134685991")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/books/9781617294545")).andExpect(status().isNoContent());
        assertThat(Files.exists(storage)).isTrue();
    }

    /** ЛР 7, задание 6: миниатюра строится в фоне; ?size=small отдаёт её, когда готова. */
    @Test
    void realPng_smallCopyBuiltAsync_andServed() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "png", png);
        upload(ISBN, "cover.png", "image/png", png.toByteArray()).andExpect(status().isNoContent());

        Path small = storage.resolve("covers/" + ISBN + "-small.png");
        for (int i = 0; i < 50 && !Files.exists(small); i++) {
            Thread.sleep(100);
        }
        assertThat(small).exists();

        byte[] body = mockMvc.perform(get("/api/books/" + ISBN + "/cover").param("size", "small"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage served = ImageIO.read(new ByteArrayInputStream(body));
        assertThat(served.getWidth()).isEqualTo(200);
        assertThat(served.getHeight()).isEqualTo(150);
        mockMvc.perform(get("/api/books/" + ISBN + "/cover"))
                .andExpect(content().bytes(png.toByteArray()));

        mockMvc.perform(delete("/api/books/" + ISBN + "/cover")).andExpect(status().isNoContent());
        assertThat(small).doesNotExist();
    }

    /** Испорченная картинка: загрузка успешна, миниатюры нет — ?size=small отдаёт исходный файл. */
    @Test
    void brokenImage_smallFallsBackToOriginal() throws Exception {
        String isbn = "9785446109149";
        upload(isbn, "c.png", "image/png", PNG).andExpect(status().isNoContent());
        Thread.sleep(300);

        mockMvc.perform(get("/api/books/" + isbn + "/cover").param("size", "small"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG));
        assertThat(storage.resolve("covers/" + isbn + "-small.png")).doesNotExist();
        mockMvc.perform(delete("/api/books/" + isbn + "/cover")).andExpect(status().isNoContent());
    }
}
