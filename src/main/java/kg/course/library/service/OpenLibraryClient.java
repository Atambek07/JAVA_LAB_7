package kg.course.library.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import kg.course.library.ExternalServiceException;
import kg.course.library.ExternalServiceTimeoutException;
import kg.course.library.Isbn;
import kg.course.library.config.OpenLibraryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.resilience.retry.MethodRetryPredicate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.lang.reflect.Method;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Optional;

/**
 * ЛР 7, задание 1: клиент открытого API Open Library ({@code GET /isbn/{isbn}.json}).
 * <ul>
 *   <li>404 внешнего сервиса — {@link Optional#empty()};</li>
 *   <li>5xx и прочие ошибки ответа, недоступность сервиса — {@link ExternalServiceException} (502);</li>
 *   <li>тайм-аут подключения или чтения — {@link ExternalServiceTimeoutException} (504).</li>
 * </ul>
 * Результат кэшируется на 10 минут; исключения не кэшируются.
 * Доп. задание: 5xx и тайм-ауты повторяются — всего не более 3 попыток с растущей задержкой.
 */
@Component
public class OpenLibraryClient {

    private static final Logger log = LoggerFactory.getLogger(OpenLibraryClient.class);
    private static final String COVER_URL = "https://covers.openlibrary.org/b/id/%d-L.jpg";

    private final RestClient restClient;

    public OpenLibraryClient(@Qualifier("openLibraryRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * Кэш и повторы совместимы при любом порядке прокси: исключения не кэшируются,
     * в кэш попадает только успешный ответ (в том числе после повторов).
     * Задержки: retry-delay, затем ×2 (500 мс, 1 с), не больше 5 с.
     */
    // sync: одновременные промахи по одному ISBN (дубли в пакете) ждут один запрос, а не шлют каждый свой
    @Cacheable(cacheNames = OpenLibraryConfig.DETAILS_CACHE, key = "#isbn.value()", sync = true)
    @Retryable(predicate = OpenLibraryClient.ServerErrorOrTimeout.class, maxRetries = 2,
            delayString = "${app.openlibrary.retry-delay}", multiplier = 2, maxDelay = 5000)
    public Optional<BookDetails> findByIsbn(Isbn isbn) {
        log.info("Запрос к Open Library: ISBN {}", isbn.value());
        try {
            OpenLibraryBook body = restClient.get()
                    .uri("/isbn/{isbn}.json", isbn.value())
                    .retrieve()
                    .body(OpenLibraryBook.class);
            return Optional.ofNullable(body).map(OpenLibraryBook::toDetails);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (HttpServerErrorException e) {
            throw new ExternalServiceException(
                    "Open Library ответил ошибкой " + e.getStatusCode().value(), e);
        } catch (RestClientResponseException e) {
            throw new ExternalServiceException(
                    "Open Library вернул неожиданный ответ " + e.getStatusCode().value(), e);
        } catch (ResourceAccessException e) {
            if (isTimeout(e)) {
                throw new ExternalServiceTimeoutException("Open Library не ответил вовремя", e);
            }
            throw new ExternalServiceException("Open Library недоступен: " + e.getMostSpecificCause().getMessage(), e);
        } catch (RestClientException e) {
            // ответ 2xx, но тело не прочитать: не JSON (страница обслуживания), битый JSON, обрыв при чтении
            if (isTimeout(e)) {
                throw new ExternalServiceTimeoutException("Open Library не ответил вовремя", e);
            }
            throw new ExternalServiceException("Open Library вернул ответ, который не удалось разобрать", e);
        }
    }

    /**
     * Доп. задание: повторять только 5xx (ExternalServiceException с причиной HttpServerErrorException)
     * и тайм-ауты. 404 сюда не доходит (это пустой Optional), прочие 4xx и отказ соединения не повторяются.
     */
    public static class ServerErrorOrTimeout implements MethodRetryPredicate {
        @Override
        public boolean shouldRetry(Method method, Throwable error) {
            return error instanceof ExternalServiceTimeoutException
                    || error instanceof ExternalServiceException && error.getCause() instanceof HttpServerErrorException;
        }
    }

    /** Тайм-аут JDK HttpClient — HttpTimeoutException (и HttpConnectTimeoutException), у сокетов — SocketTimeoutException. */
    static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof HttpTimeoutException || t instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** Только нужные поля ответа Open Library; остальные игнорируются. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record OpenLibraryBook(List<String> publishers,
                           @JsonProperty("number_of_pages") Integer numberOfPages,
                           @JsonProperty("publish_date") String publishDate,
                           List<Long> covers) {

        BookDetails toDetails() {
            String publisher = publishers == null || publishers.isEmpty() ? null : publishers.getFirst();
            String coverUrl = covers == null || covers.isEmpty() || covers.getFirst() <= 0
                    ? null : COVER_URL.formatted(covers.getFirst());
            return new BookDetails(publisher, numberOfPages, publishDate, coverUrl);
        }
    }
}
