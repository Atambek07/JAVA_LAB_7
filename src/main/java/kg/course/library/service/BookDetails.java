package kg.course.library.service;

/**
 * ЛР 7, задание 1: сведения о книге из Open Library. Любое поле может быть {@code null},
 * если внешний сервис его не знает.
 *
 * @param publisher   первый издатель из списка {@code publishers}
 * @param pages       {@code number_of_pages}
 * @param publishDate {@code publish_date} как есть (формат у Open Library не единый)
 * @param coverUrl    ссылка на обложку по первому идентификатору из {@code covers}
 */
public record BookDetails(String publisher, Integer pages, String publishDate, String coverUrl) {
}
