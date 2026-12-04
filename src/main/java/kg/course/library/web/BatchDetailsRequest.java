package kg.course.library.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** ЛР 7, задание 2: тело POST /api/books/details/batch — от 1 до 20 ISBN. */
public record BatchDetailsRequest(
        @NotEmpty(message = "Список ISBN не должен быть пустым")
        @Size(max = 20, message = "Не более 20 ISBN за один запрос")
        List<@NotBlank(message = "ISBN не может быть пустым") String> isbns
) {
}
