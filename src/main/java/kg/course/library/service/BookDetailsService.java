package kg.course.library.service;

import kg.course.library.Isbn;
import kg.course.library.LibraryService;
import kg.course.library.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * ЛР 7: сведения о книгах каталога из Open Library — по одной (задание 1)
 * и пакетом параллельно (задание 2).
 */
@Service
public class BookDetailsService {

    private static final Logger log = LoggerFactory.getLogger(BookDetailsService.class);

    private final LibraryService library;
    private final OpenLibraryClient openLibrary;
    private final ExecutorService executor;
    private final Duration batchTimeout;

    public BookDetailsService(LibraryService library, OpenLibraryClient openLibrary,
                              @Qualifier("virtualThreadExecutor") ExecutorService executor,
                              @Value("${app.openlibrary.batch-timeout}") Duration batchTimeout) {
        this.library = library;
        this.openLibrary = openLibrary;
        this.executor = executor;
        this.batchTimeout = batchTimeout;
    }

    /**
     * Задание 1: книги нет в каталоге — 404; Open Library её не знает — 404 со своим
     * сообщением; ошибки внешнего сервиса — 502/504 (исключения клиента).
     */
    public BookDetails details(Isbn isbn) {
        library.getBook(isbn);
        return openLibrary.findByIsbn(isbn).orElseThrow(() ->
                new NotFoundException("Open Library не знает книгу с ISBN " + isbn.value()));
    }

    /**
     * Задание 2: все ISBN запрашиваются одновременно, каждый — в своём виртуальном потоке.
     * Задачи стартуют вместе, поэтому {@code orTimeout} на каждой ограничивает и общее
     * ожидание. Ошибка или тайм-аут одного ISBN превращаются в текст ошибки только у него.
     */
    public List<BatchDetailsResult> detailsBatch(List<String> isbns) {
        long start = System.nanoTime();
        List<CompletableFuture<BatchDetailsResult>> futures = isbns.stream()
                .map(raw -> CompletableFuture.supplyAsync(() -> detailsOf(raw), executor)
                        .orTimeout(batchTimeout.toMillis(), TimeUnit.MILLISECONDS)
                        .exceptionally(ex -> BatchDetailsResult.failed(raw, errorText(ex))))
                .toList();
        List<BatchDetailsResult> results = futures.stream().map(CompletableFuture::join).toList();
        log.info("Пакет {} ISBN параллельно: {} мс", isbns.size(), elapsedMillis(start));
        return results;
    }

    /** Задание 2: тот же пакет по очереди — только для сравнения времени с параллельной обработкой. */
    public List<BatchDetailsResult> detailsSequential(List<String> isbns) {
        long start = System.nanoTime();
        List<BatchDetailsResult> results = isbns.stream().map(raw -> {
            try {
                return detailsOf(raw);
            } catch (RuntimeException e) {
                return BatchDetailsResult.failed(raw, errorText(e));
            }
        }).toList();
        log.info("Пакет {} ISBN последовательно: {} мс", isbns.size(), elapsedMillis(start));
        return results;
    }

    private BatchDetailsResult detailsOf(String raw) {
        return BatchDetailsResult.ok(raw, details(new Isbn(raw)));
    }

    private String errorText(Throwable ex) {
        Throwable cause = ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
        if (cause instanceof TimeoutException) {
            return "Превышено время ожидания (" + batchTimeout.toSeconds() + " с)";
        }
        return cause.getMessage();
    }

    private static long elapsedMillis(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
