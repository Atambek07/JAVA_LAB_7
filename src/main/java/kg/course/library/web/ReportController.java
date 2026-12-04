package kg.course.library.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import kg.course.library.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.course.library.BookStat;
import kg.course.library.ReaderCategory;
import kg.course.library.repository.ReportRepository;
import kg.course.library.service.OverdueReportService;
import kg.course.library.service.ViewCounter;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;

/**
 * REST-контроллер отчётов. Расчёты выполняются SQL-запросами через
 * {@link ReportRepository} (Spring JDBC / {@code JdbcClient}).
 */
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/reports")
@Tag(name = "Отчёты", description = "Статистика и отчёты по каталогу")
public class ReportController {

    private final ReportRepository reports;
    private final ViewCounter viewCounter;
    private final OverdueReportService overdueReports;

    public ReportController(ReportRepository reports, ViewCounter viewCounter, OverdueReportService overdueReports) {
        this.reports = reports;
        this.viewCounter = viewCounter;
        this.overdueReports = overdueReports;
    }

    /** ЛР 7, задание 5: сформированные по расписанию отчёты (имена файлов). */
    @GetMapping("/files")
    @Operation(summary = "Файлы отчётов", description = "Имена файлов overdue-ГГГГ-ММ-ДД.csv в каталоге отчётов")
    public List<String> files() {
        return overdueReports.listFiles();
    }

    /** ЛР 7, задание 5: скачивание отчёта; выход за каталог отчётов — 400, нет файла — 404. */
    @GetMapping("/files/{name}")
    @Operation(summary = "Скачать файл отчёта", description = "Content-Disposition: attachment")
    public ResponseEntity<Resource> file(@PathVariable String name) {
        Path file = overdueReports.resolveFile(name);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.getFileName().toString(), StandardCharsets.UTF_8).build().toString())
                .body(new FileSystemResource(file));
    }

    /** ЛР 7, задание 3: число просмотров каждой книги (GET /api/books/{isbn}) с момента запуска. */
    @GetMapping("/views")
    @Operation(summary = "Просмотры книг", description = "ISBN → число просмотров карточки с момента запуска приложения")
    public Map<String, Integer> views() {
        return viewCounter.snapshot();
    }

    /** N самых популярных книг по числу выдач. */
    @GetMapping("/top")
    @Operation(summary = "Топ книг", description = "n самых популярных книг по числу выдач; значение по умолчанию 5")
    public List<BookStat> topBooks(@RequestParam(value = "n", defaultValue = "5") int n) {
        if (n < 1) {
            throw new IllegalArgumentException("Параметр n должен быть не меньше 1, получено: " + n);
        }
        return reports.topBooks(n);
    }

    /** Количество выдач по категориям читателей. */
    @GetMapping("/by-category")
    @Operation(summary = "Выдачи по категориям")
    public Map<ReaderCategory, Long> loansByCategory() {
        return reports.loansByCategory();
    }

    /** Все авторы каталога в алфавитном порядке. */
    @GetMapping("/authors")
    @Operation(summary = "Все авторы")
    public SortedSet<String> allAuthors() {
        return reports.allAuthors();
    }
}
