package kg.course.library.service;

import kg.course.library.ExternalServiceException;
import kg.course.library.Isbn;
import kg.course.library.LibraryService;
import kg.course.library.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ЛР 7, задание 2: параллельный пакетный запрос. Внешний сервис заменён заглушкой
 * с задержкой 200 мс на ISBN — так сравнение «последовательно / параллельно» повторяемо.
 */
class BookDetailsServiceTest {

    static final BookDetails DETAILS = new BookDetails("Издатель", 100, "2020", null);
    static final List<String> TEN_ISBNS = IntStream.range(10, 20).mapToObj(i -> "97800000000" + i).toList();

    private final LibraryService library = mock(LibraryService.class);
    private final OpenLibraryClient client = mock(OpenLibraryClient.class);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final BookDetailsService service = new BookDetailsService(library, client, executor, Duration.ofSeconds(1));

    @AfterEach
    void close() {
        executor.close();
    }

    private void respondAfter(long millis) {
        when(client.findByIsbn(any(Isbn.class))).thenAnswer(call -> {
            Thread.sleep(millis);
            return Optional.of(DETAILS);
        });
    }

    @Test
    void tenIsbns_parallelIsMuchFasterThanSequential() {
        respondAfter(200);

        long t0 = System.nanoTime();
        List<BatchDetailsResult> sequential = service.detailsSequential(TEN_ISBNS);
        long sequentialMs = Duration.ofNanos(System.nanoTime() - t0).toMillis();

        long t1 = System.nanoTime();
        List<BatchDetailsResult> parallel = service.detailsBatch(TEN_ISBNS);
        long parallelMs = Duration.ofNanos(System.nanoTime() - t1).toMillis();

        assertThat(sequential).allSatisfy(r -> assertThat(r.details()).isEqualTo(DETAILS));
        assertThat(parallel).extracting(BatchDetailsResult::isbn).containsExactlyElementsOf(TEN_ISBNS);
        assertThat(parallel).allSatisfy(r -> assertThat(r.error()).isNull());
        assertThat(sequentialMs).isGreaterThanOrEqualTo(2000);   // 10 × 200 мс
        assertThat(parallelMs).isLessThan(1000);                  // ≈ 200 мс + накладные расходы
    }

    @Test
    void oneFailure_doesNotAffectOthers() {
        when(client.findByIsbn(any(Isbn.class))).thenReturn(Optional.of(DETAILS));
        when(client.findByIsbn(new Isbn("9780000000011")))
                .thenThrow(new ExternalServiceException("Open Library ответил ошибкой 503", null));
        when(library.getBook(new Isbn("9780000000012"))).thenThrow(new NotFoundException("Книга не найдена в каталоге"));

        List<BatchDetailsResult> results = service.detailsBatch(
                List.of("9780000000010", "9780000000011", "9780000000012", "not-an-isbn"));

        assertThat(results.get(0).details()).isEqualTo(DETAILS);
        assertThat(results.get(1).error()).isEqualTo("Open Library ответил ошибкой 503");
        assertThat(results.get(2).error()).isEqualTo("Книга не найдена в каталоге");
        assertThat(results.get(3).error()).startsWith("Некорректный ISBN");
        assertThat(results.subList(1, 4)).allSatisfy(r -> assertThat(r.details()).isNull());
    }

    @Test
    void slowIsbn_timesOut_othersSucceed() {
        Isbn slow = new Isbn("9780000000013");
        when(client.findByIsbn(any(Isbn.class))).thenReturn(Optional.of(DETAILS));
        when(client.findByIsbn(slow)).thenAnswer(call -> {
            Thread.sleep(3000);
            return Optional.of(DETAILS);
        });

        long t0 = System.nanoTime();
        List<BatchDetailsResult> results = service.detailsBatch(List.of("9780000000010", slow.value()));
        long elapsedMs = Duration.ofNanos(System.nanoTime() - t0).toMillis();

        assertThat(results.get(0).details()).isEqualTo(DETAILS);
        assertThat(results.get(1).error()).isEqualTo("Превышено время ожидания (1 с)");
        assertThat(elapsedMs).isLessThan(2500);                   // ждём предел (1 с), а не 3 с
    }
}
