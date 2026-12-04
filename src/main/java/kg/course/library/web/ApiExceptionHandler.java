package kg.course.library.web;

import kg.course.library.BookUnavailableException;
import kg.course.library.ExternalServiceException;
import kg.course.library.ExternalServiceTimeoutException;
import kg.course.library.InvalidRefreshTokenException;
import kg.course.library.LibraryException;
import kg.course.library.LimitExceededException;
import kg.course.library.NotFoundException;
import kg.course.library.OverdueException;
import kg.course.library.UnsupportedFileTypeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.List;

/**
 * Централизованная обработка ошибок REST API в формате Problem Details (RFC 9457).
 * <p>
 * Ответ имеет Content-Type {@code application/problem+json} и стандартные поля:
 * {@code type}, {@code title}, {@code status}, {@code detail}, {@code instance}.
 * Для ошибок валидации дополнительно добавляется свойство {@code errors} —
 * список объектов {@code {field, message}}.
 * </p>
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * ЛР 6, задание 6: 401 Unauthorized. Сюда попадают и ошибки входа (из контроллера),
     * и ошибки фильтров (нет токена, истёк, чужая подпись) через AuthenticationEntryPoint.
     * Причина отказа при входе не раскрывается: неверное имя, неверный пароль и
     * отключённая учётка дают одинаковый текст.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> handleAuthentication(AuthenticationException ex, WebRequest request) {
        String detail;
        if (ex instanceof BadCredentialsException || ex instanceof AccountStatusException) {
            detail = "Неверное имя пользователя или пароль";
        } else if (ex instanceof InvalidRefreshTokenException) {
            detail = ex.getMessage();
        } else {
            detail = "Требуется аутентификация: токен отсутствует, недействителен или истёк";
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return handleExceptionInternal(ex, problemDetail(HttpStatus.UNAUTHORIZED, detail, request),
                headers, HttpStatus.UNAUTHORIZED, request);
    }

    /**
     * ЛР 6, задание 6: 403 Forbidden — пользователь известен, но прав не хватает
     * (URL-правило через AccessDeniedHandler или {@code @PreAuthorize} в сервисе/контроллере).
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.FORBIDDEN, "Недостаточно прав для выполнения операции", request);
    }

    /** ЛР 7, задание 4: файл не PNG и не JPEG (по содержимому) — 415 Unsupported Media Type. */
    @ExceptionHandler(UnsupportedFileTypeException.class)
    public ResponseEntity<Object> handleUnsupportedFile(UnsupportedFileTypeException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.UNSUPPORTED_MEDIA_TYPE, ex.getMessage(), request);
    }

    /**
     * ЛР 7, задание 4: файл больше spring.servlet.multipart.max-file-size — 413 в формате ProblemDetail
     * (без этого переопределения базовый обработчик отдаёт 413 с текстом по умолчанию).
     */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
            org.springframework.web.multipart.MaxUploadSizeExceededException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex, problemDetail(HttpStatus.CONTENT_TOO_LARGE,
                "Файл слишком большой: допускается не более 2 МБ", request), headers, HttpStatus.CONTENT_TOO_LARGE, request);
    }

    /** ЛР 7: внешний сервис ответил ошибкой или недоступен — 502 Bad Gateway. */
    @ExceptionHandler(ExternalServiceException.class)
    public ResponseEntity<Object> handleExternalService(ExternalServiceException ex, WebRequest request) {
        log.warn("Ошибка внешнего сервиса: {}", ex.getMessage());
        return toResponse(ex, HttpStatus.BAD_GATEWAY, ex.getMessage(), request);
    }

    /** ЛР 7: внешний сервис не ответил вовремя — 504 Gateway Timeout. */
    @ExceptionHandler(ExternalServiceTimeoutException.class)
    public ResponseEntity<Object> handleExternalTimeout(ExternalServiceTimeoutException ex, WebRequest request) {
        log.warn("Тайм-аут внешнего сервиса: {}", ex.getMessage());
        return toResponse(ex, HttpStatus.GATEWAY_TIMEOUT, ex.getMessage(), request);
    }

    /** Книга/читатель/выдача не найдены — 404 Not Found. */
    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Object> handleNotFound(NotFoundException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    /** Конфликт бизнес-правил (нет экземпляров, превышен лимит, просрочка) — 409 Conflict. */
    @ExceptionHandler({BookUnavailableException.class, LimitExceededException.class, OverdueException.class})
    public ResponseEntity<Object> handleConflict(LibraryException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /**
     * Сортировка по недопустимому полю — 400 Bad Request (Задание 1).
     */
    @ExceptionHandler(InvalidSortException.class)
    public ResponseEntity<Object> handleInvalidSort(InvalidSortException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    /**
     * Оптимистическая блокировка: версия объекта устарела (Задание 4) — 409 Conflict.
     * Возникает, когда клиент отправляет PUT с версией, не совпадающей с текущей
     * в базе, или когда конкурентное обновление уже произошло.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimisticLock(ObjectOptimisticLockingFailureException ex, WebRequest request) {
        log.warn("Конфликт версий (оптимистическая блокировка): {}", ex.getMessage());
        return toResponse(ex, HttpStatus.CONFLICT,
                "Данные были изменены другим пользователем: версия устарела. "
                        + "Получите актуальные данные и повторите попытку.", request);
    }

    /** Общий конфликт (повторное создание, удаление с активными выдачами) — 409 Conflict. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Object> handleIllegalState(IllegalStateException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /** Некорректные входные данные (например, неверный ISBN) — 400 Bad Request. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Object> handleIllegalArgument(IllegalArgumentException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    /**
     * Нарушение целостности на уровне БД (например, гонка при создании
     * дубликата) — 409 Conflict. Появляется, когда наличие значения уже
     * проверено в сервисе, но параллельный запрос успел вставить дубликат.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, WebRequest request) {
        return toResponse(ex, HttpStatus.CONFLICT,
                "Такое значение уже существует в базе данных (конфликт целостности)", request);
    }

    /**
     * Ошибки валидации {@code @Valid} — 400 Bad Request. В ProblemDetail
     * добавляется свойство {@code errors} со списком полей и сообщений.
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        List<FieldErrorItem> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fieldError -> new FieldErrorItem(
                        fieldError.getField(),
                        fieldError.getDefaultMessage() == null ? "Недопустимое значение" : fieldError.getDefaultMessage()))
                .toList();

        ProblemDetail problemDetail = problemDetail(HttpStatus.BAD_REQUEST,
                "Переданные данные не прошли проверку", request);
        problemDetail.setProperty("errors", errors);

        return handleExceptionInternal(ex, problemDetail, headers, status, request);
    }

    /**
     * Любое необработанное исключение — 500 Internal Server Error.
     * Клиенту не раскрываются текст и трассировка стека, подробности пишутся в журнал.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleGeneric(Exception ex, WebRequest request) {
        log.error("Необработанное исключение: {}", ex.getMessage(), ex);
        ProblemDetail problemDetail = problemDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Внутренняя ошибка сервера", request);
        return handleExceptionInternal(ex, problemDetail, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    private ResponseEntity<Object> toResponse(Exception ex, HttpStatus status, String detail, WebRequest request) {
        return handleExceptionInternal(ex, problemDetail(status, detail, request), new HttpHeaders(), status, request);
    }

    /** Формирует ProblemDetail со стандартными полями и корректным instance. */
    private ProblemDetail problemDetail(HttpStatus status, String detail, WebRequest request) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setTitle(status.getReasonPhrase());
        problemDetail.setInstance(URI.create(instancePath(request)));
        return problemDetail;
    }

    /** Извлекает путь запроса для поля {@code instance}, например {@code /api/loans}. */
    private String instancePath(WebRequest request) {
        String description = request.getDescription(false);
        return description.startsWith("uri=") ? description.substring(4) : description;
    }

    /** Элемент списка {@code errors} в ответе на ошибку валидации. */
    public record FieldErrorItem(String field, String message) {
    }
}
