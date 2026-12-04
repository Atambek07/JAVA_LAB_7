package kg.course.library.service;

import kg.course.library.Isbn;
import kg.course.library.LibraryService;
import kg.course.library.NotFoundException;
import org.springframework.stereotype.Service;

/**
 * ЛР 7: сведения о книгах каталога из Open Library.
 */
@Service
public class BookDetailsService {

    private final LibraryService library;
    private final OpenLibraryClient openLibrary;

    public BookDetailsService(LibraryService library, OpenLibraryClient openLibrary) {
        this.library = library;
        this.openLibrary = openLibrary;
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
}
