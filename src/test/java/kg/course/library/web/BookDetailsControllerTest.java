package kg.course.library.web;

import kg.course.library.ExternalServiceException;
import kg.course.library.ExternalServiceTimeoutException;
import kg.course.library.Isbn;
import kg.course.library.NotFoundException;
import kg.course.library.config.SecurityConfig;
import kg.course.library.service.BookDetails;
import kg.course.library.service.BookDetailsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import kg.course.library.service.BatchDetailsResult;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ЛР 7, задание 1: коды ответа GET /api/books/{isbn}/details (без токена — эндпоинт открыт). */
@WebMvcTest(BookDetailsController.class)
@Import(SecurityConfig.class)
class BookDetailsControllerTest {

    static final Isbn ISBN = new Isbn("9780134685991");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private BookDetailsService detailsService;
    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void found_returns200() throws Exception {
        when(detailsService.details(ISBN)).thenReturn(new BookDetails("Addison-Wesley", 416, "2017", null));

        mockMvc.perform(get("/api/books/978-0-13-468599-1/details"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publisher").value("Addison-Wesley"))
                .andExpect(jsonPath("$.pages").value(416));
    }

    @Test
    void notFound_returns404ProblemDetail() throws Exception {
        when(detailsService.details(ISBN)).thenThrow(new NotFoundException("Open Library не знает книгу с ISBN 9780134685991"));

        mockMvc.perform(get("/api/books/9780134685991/details"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Open Library не знает книгу с ISBN 9780134685991"));
    }

    @Test
    void externalError_returns502() throws Exception {
        when(detailsService.details(ISBN)).thenThrow(new ExternalServiceException("Open Library ответил ошибкой 503", null));

        mockMvc.perform(get("/api/books/9780134685991/details"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502));
    }

    @Test
    void batch_anonymous_returnsResultPerIsbn() throws Exception {
        when(detailsService.detailsBatch(anyList())).thenReturn(List.of(
                BatchDetailsResult.ok("9780134685991", new BookDetails("Addison-Wesley", 416, "2017", null)),
                BatchDetailsResult.failed("bad", "Некорректный ISBN: bad")));

        mockMvc.perform(post("/api/books/details/batch").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isbns\":[\"9780134685991\",\"bad\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].details.pages").value(416))
                .andExpect(jsonPath("$[0].error").doesNotExist())
                .andExpect(jsonPath("$[1].error").value("Некорректный ISBN: bad"));
    }

    @Test
    void batch_moreThan20_returns400() throws Exception {
        String isbns = IntStream.range(0, 21).mapToObj(i -> "\"97800000000" + (10 + i) + "\"")
                .collect(Collectors.joining(","));
        mockMvc.perform(post("/api/books/details/batch").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isbns\":[" + isbns + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("isbns"));
    }

    @Test
    void batch_empty_returns400() throws Exception {
        mockMvc.perform(post("/api/books/details/batch").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isbns\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void timeout_returns504() throws Exception {
        when(detailsService.details(ISBN)).thenThrow(new ExternalServiceTimeoutException("Open Library не ответил вовремя", null));

        mockMvc.perform(get("/api/books/9780134685991/details"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504));
    }
}
