package kg.course.library.service;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * ЛР 7, задание 3: счётчик просмотров книг (GET /api/books/{isbn}).
 * <p>
 * Первая версия — на обычном {@link HashMap}: операция «прочитать — прибавить 1 — записать»
 * не атомарна, и при одновременных запросах приращения теряются (см. ViewCounterRaceTest).
 * </p>
 */
@Component
public class ViewCounter {

    private final Map<String, Integer> views = new HashMap<>();

    public void increment(String isbn) {
        Integer current = views.get(isbn);
        views.put(isbn, current == null ? 1 : current + 1);
    }

    public int get(String isbn) {
        return views.getOrDefault(isbn, 0);
    }

    /** Снимок счётчиков, отсортированный по ISBN. */
    public Map<String, Integer> snapshot() {
        return new TreeMap<>(views);
    }
}
