package kg.course.library.service;

import kg.course.library.Isbn;
import kg.course.library.LibraryService;
import kg.course.library.NotFoundException;
import kg.course.library.ReaderCategory;
import kg.course.library.entity.Book;
import kg.course.library.entity.Loan;
import kg.course.library.entity.Reader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ЛР 7, задание 5: формат отчёта о просрочках, список файлов и защита от обхода каталогов. */
class OverdueReportServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    @TempDir
    Path storage;

    private final LibraryService library = mock(LibraryService.class);
    private OverdueReportService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(TODAY.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        service = new OverdueReportService(library, clock, storage);
    }

    @Test
    void scheduledRun_writesReportInLab2Format() throws Exception {
        Book book = new Book(new Isbn("9785446109606"), "Чистый код", List.of("Роберт Мартин"), 2019, 3);
        Reader reader = new Reader("R-00001", "Иванов Иван", ReaderCategory.STUDENT);
        when(library.overdueLoans(TODAY)).thenReturn(List.of(
                new Loan(book, reader, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 20), null)));

        service.generateDaily();

        Path file = storage.resolve("reports/overdue-2026-12-05.csv");
        assertThat(Files.readAllLines(file)).containsExactly(
                "cardNumber;fullName;title;dueOn;daysOverdue",
                "R-00001;Иванов Иван;Чистый код;2026-11-20;15");
        assertThat(service.listFiles()).containsExactly("overdue-2026-12-05.csv");
        assertThat(service.resolveFile("overdue-2026-12-05.csv")).isEqualTo(file);
    }

    @Test
    void noReportsYet_emptyList() {
        assertThat(service.listFiles()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"../application.properties", "../../pom.xml", "..", ".", "/etc/passwd", "../reports-evil/x.csv"})
    void pathOutsideReportsDir_rejected(String name) throws Exception {
        Files.writeString(storage.resolve("application.properties"), "secret=1");

        assertThatThrownBy(() -> service.resolveFile(name)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingFile_notFound() {
        assertThatThrownBy(() -> service.resolveFile("overdue-2000-01-01.csv")).isInstanceOf(NotFoundException.class);
    }
}
