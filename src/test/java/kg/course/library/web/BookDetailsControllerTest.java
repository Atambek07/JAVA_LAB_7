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

import static org.mockito.Mockito.when;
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
    void timeout_returns504() throws Exception {
        when(detailsService.details(ISBN)).thenThrow(new ExternalServiceTimeoutException("Open Library не ответил вовремя", null));

        mockMvc.perform(get("/api/books/9780134685991/details"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504));
    }
}
