package kg.course.library.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.course.library.Isbn;
import kg.course.library.service.BatchDetailsResult;
import kg.course.library.service.BookDetails;
import kg.course.library.service.BookDetailsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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

    /**
     * Задание 2: до 20 ISBN параллельно, общий предел 5 с. На каждый ISBN — сведения
     * или текст ошибки; отказ одного не влияет на остальные. Открыт всем, как GET details
     * (решение пользователя): запрос только читает данные.
     */
    @PostMapping("/details/batch")
    @Operation(summary = "Сведения Open Library для списка ISBN (параллельно)")
    public List<BatchDetailsResult> detailsBatch(@Valid @RequestBody BatchDetailsRequest request) {
        return detailsService.detailsBatch(request.isbns());
    }
}
