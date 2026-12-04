package kg.course.library.service;

import kg.course.library.Isbn;
import kg.course.library.config.OpenLibraryConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * ЛР 7, задание 1: повторный запрос того же ISBN берётся из кэша и наружу не уходит.
 * Сервер ожидает ровно один запрос — второй обращение к нему провалило бы {@code verify()}.
 */
@SpringJUnitConfig(OpenLibraryCacheTest.Config.class)
class OpenLibraryCacheTest {

    @Configuration
    @EnableCaching
    static class Config {
        final RestClient.Builder builder = RestClient.builder().baseUrl("https://openlibrary.org");
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        @Bean
        MockRestServiceServer server() {
            return server;
        }

        @Bean
        OpenLibraryClient openLibraryClient() {
            return new OpenLibraryClient(builder.build());
        }

        @Bean
        CacheManager cacheManager() {
            return new OpenLibraryConfig().cacheManager(Duration.ofMinutes(10));
        }
    }

    @Autowired
    private OpenLibraryClient client;
    @Autowired
    private MockRestServiceServer server;

    @Test
    void secondCall_isServedFromCache_includingNotFound() {
        server.expect(ExpectedCount.once(), requestTo("https://openlibrary.org/isbn/9780134685991.json"))
                .andRespond(withSuccess("{\"number_of_pages\":416}", MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(), requestTo("https://openlibrary.org/isbn/9785170906302.json"))
                .andRespond(withResourceNotFound());

        Isbn known = new Isbn("9780134685991");
        Isbn unknown = new Isbn("9785170906302");
        assertThat(client.findByIsbn(known)).isPresent();
        assertThat(client.findByIsbn(known)).isPresent();
        assertThat(client.findByIsbn(unknown)).isEmpty();
        assertThat(client.findByIsbn(unknown)).isEmpty();

        server.verify();
    }
}
