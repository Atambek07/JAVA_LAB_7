package kg.course.library.service;

import kg.course.library.ExternalServiceException;
import kg.course.library.ExternalServiceTimeoutException;
import kg.course.library.Isbn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * ЛР 7, задание 1: разбор ответа Open Library и обработка отказов.
 * Внешний сервис не вызывается — его заменяет {@link MockRestServiceServer}.
 */
class OpenLibraryClientTest {

    static final String URL = "https://openlibrary.org/isbn/9780134685991.json";
    static final Isbn ISBN = new Isbn("978-0-13-468599-1");

    /** Фрагмент реального ответа (2026-12-05) с лишними полями — они должны игнорироваться. */
    static final String BODY = """
            {"works":[{"key":"/works/OL6223299W"}],"title":"Effective Java",
             "publishers":["Addison-Wesley Professional"],"publish_date":"December 27, 2017",
             "number_of_pages":416,"covers":[12420356],"isbn_13":["9780134685991"],"revision":6}
            """;

    private MockRestServiceServer server;
    private OpenLibraryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://openlibrary.org");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OpenLibraryClient(builder.build());
    }

    @Test
    void success_extractsOnlyNeededFields() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        assertThat(client.findByIsbn(ISBN)).contains(new BookDetails(
                "Addison-Wesley Professional", 416, "December 27, 2017",
                "https://covers.openlibrary.org/b/id/12420356-L.jpg"));
        server.verify();
    }

    @Test
    void missingFields_becomeNull() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"title\":\"x\"}", MediaType.APPLICATION_JSON));

        assertThat(client.findByIsbn(ISBN)).contains(new BookDetails(null, null, null, null));
    }

    /** 200, но не JSON (страница обслуживания) или битый JSON — 502, а не 500. */
    @Test
    void unreadableBody_throwsExternalServiceException() {
        server.expect(requestTo(URL)).andRespond(withSuccess("<html>Maintenance</html>", MediaType.TEXT_HTML));
        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceException.class)
                .hasMessageContaining("не удалось разобрать");

        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"publishers\": [", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void notFound_returnsEmpty() {
        server.expect(requestTo(URL)).andRespond(withResourceNotFound());

        assertThat(client.findByIsbn(ISBN)).isEmpty();
    }

    @Test
    void serverError_throwsExternalServiceException() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.findByIsbn(ISBN))
                .isInstanceOf(ExternalServiceException.class)
                .hasMessageContaining("503");
    }

    @Test
    void timeout_throwsExternalServiceTimeoutException() {
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceTimeoutException.class);
    }

    @Test
    void connectionRefused_throwsExternalServiceException() {
        server.expect(requestTo(URL)).andRespond(withException(new ConnectException("Connection refused")));

        assertThatThrownBy(() -> client.findByIsbn(ISBN)).isInstanceOf(ExternalServiceException.class);
    }
}
