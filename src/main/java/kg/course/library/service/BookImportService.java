package kg.course.library.service;

import kg.course.library.BookCsvImporter;
import kg.course.library.ImportResult;
import kg.course.library.ImportedBook;
import kg.course.library.LibraryService;
import kg.course.library.entity.Book;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * ЛР 7, задание 4: импорт книг из CSV формата ЛР 2 через {@link BookCsvImporter}.
 * Ошибочные строки и книги, уже имеющиеся в каталоге, попадают в список ошибок;
 * остальные добавляются (каждая — своей транзакцией {@code LibraryService.addBook}).
 */
@Service
public class BookImportService {

    /** Ответ импорта: сколько книг добавлено и почему не добавлены остальные. */
    public record Result(int added, List<String> errors) {
    }

    private final LibraryService library;

    public BookImportService(LibraryService library) {
        this.library = library;
    }

    public Result importCsv(byte[] csv) {
        Path temp = null;
        try {
            // BookCsvImporter из ЛР 2 читает файл — содержимое загрузки пишется во временный файл
            temp = Files.createTempFile("library-import-", ".csv");
            Files.write(temp, csv);
            ImportResult parsed = new BookCsvImporter().importBooks(temp);

            List<String> errors = new ArrayList<>(parsed.errors());
            int added = 0;
            for (ImportedBook imported : parsed.imported()) {
                var source = imported.book();
                String isbn = source.isbn().value();
                if (library.findBook(source.isbn()).isPresent()) {
                    errors.add("ISBN " + isbn + ": книга уже есть в каталоге");
                    continue;
                }
                try {
                    library.addBook(new Book(source.isbn(), source.title(), source.authors(), source.year(), imported.copies()));
                    added++;
                } catch (RuntimeException e) {
                    errors.add("ISBN " + isbn + ": " + e.getMessage());
                }
            }
            return new Result(added, errors);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось прочитать загруженный CSV", e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // временный файл в /tmp удалит ОС; на результат импорта это не влияет
                }
            }
        }
    }
}
