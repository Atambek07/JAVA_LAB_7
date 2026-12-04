package kg.course.library.service;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ЛР 7, задание 3: 1000 задач в пуле из 50 потоков одновременно увеличивают счётчик
 * одной книги. На {@code HashMap} приращения теряются, {@link ViewCounter} на
 * {@code ConcurrentHashMap.merge} даёт ровно 1000.
 */
class ViewCounterRaceTest {

    private static final Logger log = LoggerFactory.getLogger(ViewCounterRaceTest.class);
    static final String ISBN = "9785446109149";

    /** Все задачи ждут общего старта, чтобы потоки действительно пересекались. */
    static void runConcurrently(Runnable increment) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(50);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 1000; i++) {
            pool.submit(() -> {
                start.await();
                increment.run();
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void hashMap_losesIncrements() throws InterruptedException {
        // код первой версии ViewCounter; гонка вероятностная — повторяем, пока не проявится
        int result = 1000;
        for (int round = 1; round <= 20 && result == 1000; round++) {
            Map<String, Integer> views = new HashMap<>();
            runConcurrently(() -> {
                Integer current = views.get(ISBN);
                views.put(ISBN, current == null ? 1 : current + 1);
            });
            result = views.getOrDefault(ISBN, 0);
            log.info("HashMap, попытка {}: {} из 1000", round, result);
        }
        assertThat(result).isLessThan(1000);
    }

    @Test
    void viewCounter_countsEveryIncrement() throws InterruptedException {
        for (int round = 1; round <= 5; round++) {
            ViewCounter counter = new ViewCounter();
            runConcurrently(() -> counter.increment(ISBN));
            assertThat(counter.get(ISBN)).as("попытка %d", round).isEqualTo(1000);
        }
    }

    @Test
    void snapshot_isSortedByIsbn() {
        ViewCounter counter = new ViewCounter();
        counter.increment("9785446111012");
        counter.increment("9785170906302");
        counter.increment("9785170906302");
        assertThat(counter.snapshot()).containsExactly(
                Map.entry("9785170906302", 2), Map.entry("9785446111012", 1));
    }
}
