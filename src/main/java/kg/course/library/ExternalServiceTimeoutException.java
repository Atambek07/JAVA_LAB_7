package kg.course.library;

/** ЛР 7: внешний сервис не ответил за отведённое время — 504 Gateway Timeout. */
public class ExternalServiceTimeoutException extends RuntimeException {

    public ExternalServiceTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
