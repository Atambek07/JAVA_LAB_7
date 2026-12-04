package kg.course.library.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ЛР 7, задание 1: HTTP-клиент внешнего сервиса Open Library и кэш его ответов.
 * Доп. задание: {@code @EnableResilientMethods} включает {@code @Retryable} Spring Framework 7.
 */
@Configuration
@EnableCaching
@EnableResilientMethods
public class OpenLibraryConfig {

    /** Имя кэша ответов Open Library (используется в {@code @Cacheable}). */
    public static final String DETAILS_CACHE = "openLibraryDetails";

    /**
     * RestClient с базовым адресом и тайм-аутами из properties.
     * Переадресации включены: /isbn/{isbn}.json отвечает 302 на /books/OL…M.json,
     * а HttpClient JDK по умолчанию их не выполняет.
     */
    @Bean
    public RestClient openLibraryRestClient(@Value("${app.openlibrary.base-url}") String baseUrl,
                                            @Value("${app.openlibrary.connect-timeout}") Duration connectTimeout,
                                            @Value("${app.openlibrary.read-timeout}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * ЛР 7, задание 2: исполнитель параллельных запросов — новый виртуальный поток на задачу.
     * Виртуальные потоки дёшевы и не держат поток ОС во время ожидания ответа по сети.
     * {@code close()} при остановке контекста дожидается завершения начатых задач.
     */
    @Bean(destroyMethod = "close")
    public ExecutorService virtualThreadExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Кэш Caffeine: записи живут {@code app.openlibrary.cache-ttl} (10 минут) с момента записи. */
    @Bean
    public CacheManager cacheManager(@Value("${app.openlibrary.cache-ttl}") Duration ttl) {
        CaffeineCacheManager manager = new CaffeineCacheManager(DETAILS_CACHE);
        manager.setCaffeine(Caffeine.newBuilder().expireAfterWrite(ttl).maximumSize(10_000));
        return manager;
    }
}
