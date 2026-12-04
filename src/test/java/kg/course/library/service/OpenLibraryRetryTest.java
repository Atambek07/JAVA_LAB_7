package kg.course.library.service;

import kg.course.library.ExternalServiceException;
import kg.course.library.ExternalServiceTimeoutException;
import kg.course.library.Isbn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * ЛР 7, доп. задание: {@code @Retryable} на {@link OpenLibraryClient#findByIsbn}.
 * Клиент — бин Spring-контекста с {@code @EnableResilientMethods} (повторы работают только через прокси),
 * внешний сервис заменён {@link MockRestServiceServer}; задержка сокращена до 10 мс.
 */
@SpringJUnitConfig(OpenLibraryRetryTest.Config.class)
@TestPropertySource(properties = "app.openlibrary.retry-delay=10ms")
class OpenLibraryRetryTest {

    static final String URL = "https://openlibrary.org/isbn/9780134685991.json";
    static final Isbn ISBN = new Isbn("9780134685991");

    @Configuration
    @EnableResilientMethods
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
    }

    @Autowired
    private OpenLibraryClient client;
    @Autowired
    private MockRestServiceServer server;

    @BeforeEach
    void reset() {
        server.reset();
    }

    @Test
    void success_singleRequest() {
        server.expect(once(), requestTo(URL)).andRespond(withSuccess("{\"number_of_pages\":416}", MediaType.APPLICATION_JSON));

        assertThat(client.findByIsbn(ISBN)).map(BookDetails::pages).contains(416);
        server.verify();
    }

    @Test
    void notFound_notRetried() {
        server.expect(once(), requestTo(URL)).andRespond(withResourceNotFound());

        assertThat(client.findByIsbn(ISBN)).isEmpty();
        server.verify();
    }

    @Test
    void series503_threeAttemptsThenError() {
        server.expect(times(3), requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.findByIsbn(ISBN))
                .isInstanceOf(ExternalServiceException.class)
                .hasMessageContaining("503");
        server.verify();
    }

    @Test
    void successAfterTwoErrors() {
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(once(), requestTo(URL)).andRespond(withSuccess("{\"number_of_pages\":416}", MediaType.APPLICATION_JSON));

        assertThat(client.findByIsbn(ISBN)).map(BookDetails::pages).contains(416);
        server.verify();
    }

    @Test
    void timeout_retried() {
        server.expect(times(3), requestTo(URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceTimeoutException.class);
        server.verify();
    }

    @Test
    void clientError400_notRetried() {
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceException.class);
        server.verify();
    }
}
