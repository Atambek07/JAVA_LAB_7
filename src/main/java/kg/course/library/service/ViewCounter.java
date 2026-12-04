package kg.course.library.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ЛР 7, задание 3: счётчик просмотров книг (GET /api/books/{isbn}).
 * <p>
 * {@link ConcurrentHashMap#merge} выполняет «прочитать — прибавить — записать» атомарно
 * для ключа (блокируется только корзина этого ключа), поэтому приращения не теряются.
 * Первая версия на {@code HashMap} теряла их: 890 из 1000 (см. историю git и ViewCounterRaceTest).
 * </p>
 */
@Component
public class ViewCounter {

    private final ConcurrentHashMap<String, Integer> views = new ConcurrentHashMap<>();

    public void increment(String isbn) {
        views.merge(isbn, 1, Integer::sum);
    }

    public int get(String isbn) {
        return views.getOrDefault(isbn, 0);
    }

    /** Снимок счётчиков, отсортированный по ISBN. */
    public Map<String, Integer> snapshot() {
        return new TreeMap<>(views);
    }
}
