package kg.course.library.web;

import kg.course.library.LibraryService;
import kg.course.library.config.SecurityConfig;
import kg.course.library.config.TestClockConfig;
import kg.course.library.repository.ReportRepository;
import kg.course.library.service.OverdueReportService;
import kg.course.library.service.ViewCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.util.List;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ЛР 7, задание 5: GET /api/reports/files и /files/{name} с настоящим {@link OverdueReportService}
 * и каталогом хранения во временной папке.
 */
@WebMvcTest(ReportController.class)
@Import({SecurityConfig.class, OverdueReportService.class, TestClockConfig.class})
@WithMockUser(roles = "LIBRARIAN")
class ReportFilesControllerTest {

    @TempDir
    static Path storage;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.storage.dir", () -> storage.toString());
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private OverdueReportService reportService;
    @MockitoBean
    private LibraryService library;
    @MockitoBean
    private ReportRepository reportRepository;
    @MockitoBean
    private ViewCounter viewCounter;
    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void generatedReport_listedAndDownloadedAsAttachment() throws Exception {
        when(library.overdueLoans(any())).thenReturn(List.of());
        reportService.generateDaily();
        String name = "overdue-" + TestClockConfig.FIXED_DATE + ".csv";

        mockMvc.perform(get("/api/reports/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(name));

        mockMvc.perform(get("/api/reports/files/{name}", name))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment; filename=")))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string("cardNumber;fullName;title;dueOn;daysOverdue\n"));
    }

    @Test
    void encodedTraversal_returns400() throws Exception {
        // шаблон кодирует «/» → ..%2F..%2Fpom.xml и ..%2Fapplication.properties
        mockMvc.perform(get("/api/reports/files/{name}", "../../pom.xml")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reports/files/{name}", "../application.properties")).andExpect(status().isBadRequest());
    }

    @Test
    void dotDotName_returns400() throws Exception {
        mockMvc.perform(get("/api/reports/files/..")).andExpect(status().isBadRequest());
    }

    @Test
    void missingFile_returns404() throws Exception {
        mockMvc.perform(get("/api/reports/files/overdue-1999-01-01.csv"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}
