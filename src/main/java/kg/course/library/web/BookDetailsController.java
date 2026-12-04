package kg.course.library.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.course.library.Isbn;
import kg.course.library.service.BookDetails;
import kg.course.library.service.BookDetailsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ЛР 7: сведения о книгах из внешнего сервиса Open Library.
 */
@RestController
@RequestMapping("/api/books")
@Tag(name = "Сведения о книгах", description = "Данные Open Library: издатель, страницы, дата, обложка")
public class BookDetailsController {

    private final BookDetailsService detailsService;

    public BookDetailsController(BookDetailsService detailsService) {
        this.detailsService = detailsService;
    }

    /** Задание 1: 200 / 404 (нет в каталоге или в Open Library) / 502 / 504. */
    @GetMapping("/{isbn}/details")
    @Operation(summary = "Сведения о книге из Open Library")
    public BookDetails details(@PathVariable String isbn) {
        return detailsService.details(new Isbn(isbn));
    }
}
