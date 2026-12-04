package kg.course.library.service;

import kg.course.library.LibraryService;
import kg.course.library.NotFoundException;
import kg.course.library.entity.Loan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

/**
 * ЛР 7, задание 5: ежедневный отчёт о просроченных выдачах в {@code <app.storage.dir>/reports}
 * и безопасная выдача сформированных файлов.
 * <p>
 * Формат файла — задание 7 ЛР 2 ({@code ReportWriter}): заголовок
 * {@code cardNumber;fullName;title;dueOn;daysOverdue}, разделитель «;», UTF-8.
 * </p>
 */
@Service
public class OverdueReportService {

    private static final Logger log = LoggerFactory.getLogger(OverdueReportService.class);
    static final String HEADER = "cardNumber;fullName;title;dueOn;daysOverdue";

    private final LibraryService library;
    private final Clock clock;
    private final Path reportsDir;

    public OverdueReportService(LibraryService library, Clock clock, @Value("${app.storage.dir}") Path storageDir) {
        this.library = library;
        this.clock = clock;
        this.reportsDir = storageDir.toAbsolutePath().normalize().resolve("reports");
    }

    /** Запуск по расписанию: cron из {@code app.reports.overdue-cron} (по умолчанию каждый день в 08:00). */
    @Scheduled(cron = "${app.reports.overdue-cron}")
    public void generateDaily() {
        Path file = writeReport(LocalDate.now(clock));
        log.info("Сформирован отчёт о просрочках: {}", file);
    }

    /** Пишет {@code reports/overdue-ГГГГ-ММ-ДД.csv}; повторный запуск в тот же день перезаписывает файл. */
    public Path writeReport(LocalDate today) {
        List<Loan> overdue = library.overdueLoans(today);
        Path target = reportsDir.resolve("overdue-" + today + ".csv");
        try {
            Files.createDirectories(reportsDir);
            // пишем во временный файл и переносим: скачивание не увидит недописанный отчёт
            Path temp = Files.createTempFile(reportsDir, "overdue-", ".tmp");
            try (BufferedWriter writer = Files.newBufferedWriter(temp)) {
                writer.write(HEADER);
                writer.newLine();
                for (Loan loan : overdue) {
                    writer.write(String.join(";",
                            loan.getReader().getCardNumber(),
                            loan.getReader().getFullName(),
                            loan.getBook().getTitle(),
                            loan.getDueOn().toString(),
                            Long.toString(ChronoUnit.DAYS.between(loan.getDueOn(), today))));
                    writer.newLine();
                }
            }
            return Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось записать отчёт " + target, e);
        }
    }

    /** Имена сформированных отчётов по алфавиту (то есть по дате); каталога ещё нет — пустой список. */
    public List<String> listFiles() {
        if (!Files.isDirectory(reportsDir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(reportsDir)) {
            return files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".csv"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось прочитать каталог отчётов", e);
        }
    }

    /**
     * Защита от обхода каталогов: путь строится через {@code resolve} + {@code normalize}
     * и должен остаться внутри каталога отчётов, иначе 400 (IllegalArgumentException).
     * Файла нет — 404.
     */
    public Path resolveFile(String name) {
        Path file = reportsDir.resolve(name).normalize();
        if (!file.startsWith(reportsDir) || file.equals(reportsDir)) {
            throw new IllegalArgumentException("Недопустимое имя файла отчёта: " + name);
        }
        if (!Files.isRegularFile(file)) {
            throw new NotFoundException("Файл отчёта " + name + " не найден");
        }
        return file;
    }
}
