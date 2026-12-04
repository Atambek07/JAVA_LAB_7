package kg.course.library;

/** ЛР 7, задание 4: содержимое файла не PNG и не JPEG — 415 Unsupported Media Type. */
public class UnsupportedFileTypeException extends RuntimeException {

    public UnsupportedFileTypeException(String message) {
        super(message);
    }
}
