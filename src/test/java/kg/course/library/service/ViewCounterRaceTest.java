package kg.course.library.service;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ЛР 7, задание 3: 1000 задач в пуле из 50 потоков одновременно увеличивают счётчик
 * одной книги.
 */
class ViewCounterRaceTest {

    private static final Logger log = LoggerFactory.getLogger(ViewCounterRaceTest.class);
    static final String ISBN = "9785446109149";

    /** Все задачи ждут общего старта, чтобы потоки действительно пересекались. */
    static int incrementConcurrently(ViewCounter counter) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(50);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 1000; i++) {
            pool.submit(() -> {
                start.await();
                counter.increment(ISBN);
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        return counter.get(ISBN);
    }

    @Test
    void hashMapCounter_losesIncrements() throws InterruptedException {
        // гонка вероятностная: повторяем, пока потеря приращений не проявится (обычно с первого раза)
        int result = 1000;
        for (int round = 1; round <= 20 && result == 1000; round++) {
            result = incrementConcurrently(new ViewCounter());
            log.info("HashMap, попытка {}: {} из 1000", round, result);
        }
        assertThat(result).isLessThan(1000);
    }
}
