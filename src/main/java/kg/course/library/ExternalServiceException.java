package kg.course.library;

/** ЛР 7: внешний сервис ответил ошибкой (5xx) или недоступен — 502 Bad Gateway. */
public class ExternalServiceException extends RuntimeException {

    public ExternalServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
