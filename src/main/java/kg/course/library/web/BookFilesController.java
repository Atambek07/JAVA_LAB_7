package kg.course.library.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.course.library.Isbn;
import kg.course.library.NotFoundException;
import kg.course.library.config.OpenApiConfig;
import kg.course.library.service.BookImportService;
import kg.course.library.service.CoverService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * ЛР 7, задание 4: обложки книг и импорт каталога из CSV.
 * Чтение обложки открыто всем (GET /api/books/**), загрузка, удаление и импорт —
 * LIBRARIAN и ADMIN (правило POST/PUT/DELETE /api/books/** из ЛР 6).
 */
@RestController
@RequestMapping("/api/books")
@Tag(name = "Файлы книг", description = "Обложки и импорт каталога из CSV")
public class BookFilesController {

    private final CoverService covers;
    private final BookImportService importService;

    public BookFilesController(CoverService covers, BookImportService importService) {
        this.covers = covers;
        this.importService = importService;
    }

    /** Загрузка обложки: PNG/JPEG по содержимому, иначе 415; больше 2 МБ — 413. */
    @PutMapping(value = "/{isbn}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @Operation(summary = "Загрузить обложку (multipart, поле file)")
    public ResponseEntity<Void> uploadCover(@PathVariable String isbn,
                                            @RequestParam("file") MultipartFile file) throws IOException {
        covers.save(new Isbn(isbn), file.getBytes());
        return ResponseEntity.noContent().build();
    }

    /**
     * Обложка с Content-Type по её формату; нет книги или обложки — 404.
     * ЛР 7, задание 6: {@code ?size=small} — миниатюра 200 px, если готова, иначе исходная.
     */
    @GetMapping("/{isbn}/cover")
    @Operation(summary = "Получить обложку", description = "size=small — уменьшенная копия шириной 200 px, если она уже готова")
    public ResponseEntity<Resource> cover(@PathVariable String isbn,
                                          @RequestParam(value = "size", required = false) String size) {
        Isbn id = new Isbn(isbn);
        CoverService.StoredImage image = covers.find(id, "small".equals(size))
                .orElseThrow(() -> new NotFoundException("У книги с ISBN " + id.value() + " нет обложки"));
        return ResponseEntity.ok()
                .contentType(image.type().mediaType())
                .body(new FileSystemResource(image.path()));
    }

    @DeleteMapping("/{isbn}/cover")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @Operation(summary = "Удалить обложку")
    public ResponseEntity<Void> deleteCover(@PathVariable String isbn) {
        covers.delete(new Isbn(isbn));
        return ResponseEntity.noContent().build();
    }

    /** Импорт CSV формата ЛР 2 (isbn;title;authors;year;copies): число добавленных и ошибки. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @Operation(summary = "Импорт книг из CSV (multipart, поле file)")
    public BookImportService.Result importBooks(@RequestParam("file") MultipartFile file) throws IOException {
        return importService.importCsv(file.getBytes());
    }
}
