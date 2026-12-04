package kg.course.library.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * ЛР 7: фоновые задачи. Задание 5 — выполнение по расписанию ({@code @Scheduled}),
 * задание 6 — асинхронные методы ({@code @Async}) на собственном пуле потоков.
 */
@Configuration
@EnableScheduling
@EnableAsync
public class BackgroundConfig {

    /** Имя пула для {@code @Async(COVER_EXECUTOR)}. */
    public static final String COVER_EXECUTOR = "coverExecutor";

    /**
     * Пул обработки обложек: 2 постоянных потока, до 4 при заполненной очереди на 100 задач.
     * Переполнение — {@code TaskRejectedException} у вызывающего (по умолчанию AbortPolicy).
     * При остановке приложения начатые задачи дорабатывают до 10 с.
     */
    @Bean(name = COVER_EXECUTOR)
    public ThreadPoolTaskExecutor coverExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("cover-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }
}
