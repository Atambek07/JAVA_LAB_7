package kg.course.library.service;

/**
 * ЛР 7, задание 2: результат по одному ISBN пакетного запроса — либо {@code details},
 * либо {@code error} (второе поле тогда {@code null}).
 */
public record BatchDetailsResult(String isbn, BookDetails details, String error) {

    public static BatchDetailsResult ok(String isbn, BookDetails details) {
        return new BatchDetailsResult(isbn, details, null);
    }

    public static BatchDetailsResult failed(String isbn, String error) {
        return new BatchDetailsResult(isbn, null, error);
    }
}
