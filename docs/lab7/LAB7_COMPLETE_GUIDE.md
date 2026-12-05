# ЛР 7 — Интеграция с внешними сервисами, многопоточность, файлы и фоновые задачи

Полное руководство по лабораторной работе № 7 проекта «Библиотека». По нему можно защитить
лабу, не открывая код: для каждого задания здесь есть требование, файлы, ключевой код с
построчным разбором, что происходит «под капотом», реальные запросы и ответы, а также тесты.

Ответы в главах сняты с работающего приложения 2026-12-05 (jar из `mvn clean verify`,
временная PostgreSQL 17, настоящий Open Library). Проверка шла на порту 8097, в примерах
указан порт по умолчанию 8080. Заголовки `Date`, `Cache-Control`, `X-Frame-Options` и
подобные служебные в примерах опущены.

## Содержание

1. [Общая информация](#1-общая-информация)
2. [Архитектура и ключевые решения](#2-архитектура-и-ключевые-решения)
3. [Задание 1. Обращение к внешнему сервису](#3-задание-1-обращение-к-внешнему-сервису)
4. [Задание 2. Параллельные запросы](#4-задание-2-параллельные-запросы)
5. [Задание 3. Состояние гонки](#5-задание-3-состояние-гонки)
6. [Задание 4. Загрузка и выдача файлов](#6-задание-4-загрузка-и-выдача-файлов)
7. [Задание 5. Задачи по расписанию](#7-задание-5-задачи-по-расписанию)
8. [Задание 6. Асинхронная обработка](#8-задание-6-асинхронная-обработка)
9. [Дополнительное задание. Повторные попытки](#9-дополнительное-задание-повторные-попытки)
10. [Миграции БД](#10-миграции-бд)
11. [Конфигурация](#11-конфигурация)
12. [Тесты](#12-тесты)
13. [Запуск с нуля](#13-запуск-с-нуля)
14. [Известные ограничения, проблемы и долги](#14-известные-ограничения-проблемы-и-долги)

---

## 1. Общая информация

### 1.1. Название и цель

**Тема:** интеграция с внешними сервисами, многопоточность, работа с файлами и фоновые задачи.

**Цель (из методички):** научиться обращаться к внешним HTTP-сервисам с помощью `RestClient`
и обрабатывать их отказы; освоить кэширование результатов; изучить средства параллельного
выполнения задач (`CompletableFuture`, виртуальные потоки); научиться выявлять и устранять
состояние гонки; освоить загрузку и выдачу файлов с защитой от обхода каталогов; научиться
выполнять задачи по расписанию и асинхронно.

Работа выполнена в копии проекта ЛР 6 (`LibraryProject_Lab7/library`), репозиторий
[`Atambek07/JAVA_LAB_7`](https://github.com/Atambek07/JAVA_LAB_7). Внешний сервис —
открытый API Open Library `https://openlibrary.org/isbn/{isbn}.json`.

### 1.2. Что реализовано

| Задание | Что сделано | Коммиты |
|---|---|---|
| 1 | `RestClient` (2 с / 3 с), `OpenLibraryClient.findByIsbn`, `BookDetails`, `GET /api/books/{isbn}/details` (200/404/404/502/504), кэш Caffeine 10 мин | `fac6e59` |
| 2 | `POST /api/books/details/batch` (≤ 20 ISBN), `CompletableFuture.supplyAsync` на виртуальных потоках, `orTimeout` 5 с, замер «последовательно / параллельно» в журнал | `6601eff` |
| 3 | `ViewCounter` на `HashMap` (гонка, тест < 1000) → `ConcurrentHashMap.merge` (ровно 1000); `GET /api/reports/views`; гонка выдачи последнего экземпляра → `@Lock(PESSIMISTIC_WRITE)`, тест на PostgreSQL в Testcontainers | `689493e`, `2b8c32c`, `d28633b`, `1dec491` |
| 4 | `PUT/GET/DELETE /api/books/{isbn}/cover`, тип по сигнатуре (415), лимит 2 МБ (413 ProblemDetail), каталог `app.storage.dir`; `POST /api/books/import` через `BookCsvImporter` | `c3cad08` |
| 5 | `@EnableScheduling`, ежедневный `reports/overdue-ГГГГ-ММ-ДД.csv` (cron 08:00 из properties), `GET /api/reports/files`, `GET /api/reports/files/{name}` (attachment), защита от обхода каталогов (400) | `b3e8028` |
| 6 | `@EnableAsync` + пул `coverExecutor`, `@Async` миниатюра 200 px (`ImageIO`), `GET …/cover?size=small`, ошибки только в журнал | `125d10d` |
| Доп. | `@EnableResilientMethods` + `@Retryable` на `findByIsbn`: ≤ 3 попыток, задержка 500 мс ×2, только 5xx и тайм-ауты; тесты `MockRestServiceServer` | `1575d96` |

### 1.3. Технологии и точные версии

Версии — из `mvn dependency:list` собранного проекта.

| Компонент | Версия |
|---|---|
| Java | 21 (`/home/atambek/.jdks/ms-21.0.12.1`) |
| Spring Boot | 4.1.2 |
| Spring Framework | 7.0.10 (`RestClient`, `@Retryable`, `@EnableResilientMethods`) |
| Spring Security | 7.1.2 |
| Hibernate ORM | 7.4.13.Final |
| Flyway | 11.10.1 |
| PostgreSQL / JDBC | 17 (Docker) / 42.7.14 |
| Tomcat (встроенный) | 11.0.27 |
| Caffeine | 3.2.4 |
| springdoc-openapi | 3.1.1 |
| Testcontainers | 2.0.5 |
| JUnit Jupiter | 6.0.3 |
| JaCoCo | 0.8.12 |

### 1.4. Новые зависимости в `pom.xml`

| Зависимость | Зачем |
|---|---|
| `org.springframework.boot:spring-boot-starter-cache` | абстракция кэша Spring: `@EnableCaching`, `@Cacheable`, `CacheManager` |
| `com.github.ben-manes.caffeine:caffeine` | кэш в памяти с вытеснением по времени (`expireAfterWrite`) и по размеру |

Остальное уже есть в подключённых стартерах: `RestClient` и `MockRestServiceServer` — в
`spring-web` и `spring-test`; `@Scheduled`, `@Async`, `@Retryable` — в `spring-context`;
`ImageIO` — в JDK (модуль `java.desktop`).

### 1.5. Изменения REST-контрактов (было → стало)

Существующие пути, форматы JSON и коды ответа ЛР 3–6 **не менялись**. Добавлены:

| Метод и путь | Доступ | Ответы |
|---|---|---|
| `GET /api/books/{isbn}/details` | все | 200, 400, 404, 502, 504 |
| `POST /api/books/details/batch` | все (решение пользователя) | 200, 400 |
| `PUT /api/books/{isbn}/cover` | LIBRARIAN, ADMIN | 204, 400, 401, 403, 404, 413, 415 |
| `GET /api/books/{isbn}/cover[?size=small]` | все | 200, 400, 404 |
| `DELETE /api/books/{isbn}/cover` | LIBRARIAN, ADMIN | 204, 401, 403, 404 |
| `POST /api/books/import` | LIBRARIAN, ADMIN | 200, 401, 403, 415 |
| `GET /api/reports/views` | LIBRARIAN, ADMIN | 200, 401, 403 |
| `GET /api/reports/files` | LIBRARIAN, ADMIN | 200, 401, 403 |
| `GET /api/reports/files/{name}` | LIBRARIAN, ADMIN | 200, 400, 401, 403, 404 |

Правило доступа изменено в одном месте: `POST /api/books/details/batch` открыт всем
(`permitAll`). По таблице ЛР 6 все POST на `/api/books/**` требуют персонал, но этот
запрос только читает данные, как `GET …/details` (решение пользователя).

Побочный эффект задания 3: `GET /api/books/{isbn}` теперь увеличивает счётчик просмотров
найденной книги (в ответе этого не видно).

### 1.6. Карта изменений

Пути — от `src/main/java/kg/course/library/`, если не указано иное.

| Файл | Статус | Что в нём и зачем |
|---|---|---|
| `pom.xml` | изменён | `spring-boot-starter-cache`, `caffeine` |
| `.gitignore` | изменён | `storage/` (файлы приложения), `.handoffs/` |
| `src/main/resources/application.properties` | изменён | `app.openlibrary.*`, `app.storage.dir`, multipart 2 МБ, `server.tomcat.max-swallow-size`, `app.reports.overdue-cron`, `app.openlibrary.retry-delay` |
| `config/OpenLibraryConfig.java` | новый | бин `RestClient` с тайм-аутами, `ExecutorService` на виртуальных потоках, `CacheManager` Caffeine; `@EnableCaching`, `@EnableResilientMethods` |
| `config/BackgroundConfig.java` | новый | `@EnableScheduling`, `@EnableAsync`, пул `coverExecutor` |
| `config/SecurityConfig.java` | изменён | `permitAll` для `POST /api/books/details/batch` |
| `ExternalServiceException.java` | новый | ошибка внешнего сервиса → 502 |
| `ExternalServiceTimeoutException.java` | новый | тайм-аут внешнего сервиса → 504 |
| `UnsupportedFileTypeException.java` | новый | файл не PNG/JPEG → 415 |
| `LibraryService.java` | изменён | выдача берёт книгу через `findByIsbnForUpdate` (блокировка строки) |
| `repository/BookRepository.java` | изменён | `findByIsbnForUpdate` с `@Lock(PESSIMISTIC_WRITE)` |
| `service/BookDetails.java` | новый | record `publisher, pages, publishDate, coverUrl` |
| `service/OpenLibraryClient.java` | новый | запрос к Open Library, разбор ответа, перевод ошибок, `@Cacheable`, `@Retryable`, предикат повторов |
| `service/BookDetailsService.java` | новый | сведения по одному ISBN и пакетом параллельно; последовательный вариант для замера |
| `service/BatchDetailsResult.java` | новый | результат одного ISBN пакета: `details` или `error` |
| `service/ViewCounter.java` | новый | счётчик просмотров на `ConcurrentHashMap.merge` |
| `service/CoverService.java` | новый | сохранение, поиск, удаление обложек; тип по сигнатуре |
| `service/CoverThumbnailer.java` | новый | `@Async` миниатюра 200 px через `ImageIO` |
| `service/BookImportService.java` | новый | импорт CSV через `BookCsvImporter` |
| `service/OverdueReportService.java` | новый | `@Scheduled` отчёт о просрочках, список файлов, безопасное разрешение имени |
| `web/BookDetailsController.java` | новый | `GET …/details`, `POST …/details/batch` |
| `web/BatchDetailsRequest.java` | новый | тело пакетного запроса, 1–20 ISBN |
| `web/BookFilesController.java` | новый | обложки и импорт |
| `web/BookController.java` | изменён | `viewCounter.increment` в `GET /api/books/{isbn}` |
| `web/ReportController.java` | изменён | `/views`, `/files`, `/files/{name}` |
| `web/ApiExceptionHandler.java` | изменён | 502, 504, 415, 413 в формате ProblemDetail |
| тесты: 12 новых классов, 3 изменённых | — | см. [главу 12](#12-тесты) |

Удалённых файлов нет. Новых миграций нет.

---

## 2. Архитектура и ключевые решения

### 2.1. Слои и потоки

```mermaid
flowchart TD
    C[Клиент] -->|HTTP| SEC[Spring Security: JWT, правила URL]
    SEC --> CTRL[web: BookDetailsController, BookFilesController, ReportController]
    CTRL --> SVC[service: BookDetailsService, CoverService, BookImportService, OverdueReportService]
    SVC -->|прокси: @Cacheable, @Retryable| OL[OpenLibraryClient]
    OL -->|RestClient, JDK HttpClient 2 с / 3 с| EXT[(openlibrary.org)]
    SVC -->|CompletableFuture.supplyAsync| VT[виртуальные потоки]
    VT --> OL
    SVC -->|@Async coverExecutor| TH[CoverThumbnailer: ImageIO]
    SCHED[планировщик scheduling-1] -->|@Scheduled cron| REP[OverdueReportService]
    SVC --> FS[(app.storage.dir: covers/, reports/)]
    TH --> FS
    REP --> FS
    SVC --> LIB[LibraryService] --> DB[(PostgreSQL 17)]
```

В приложении теперь работают **четыре вида потоков**:

| Потоки | Имя в журнале | Кто запускает | Что делают |
|---|---|---|---|
| потоки Tomcat | `http-nio-8080-exec-N` | входящий HTTP-запрос | контроллеры; `findByIsbn` одиночного запроса |
| виртуальные | `virtual-N` | `BookDetailsService.detailsBatch` | по одному ISBN пакета |
| пул `coverExecutor` | `cover-1`, `cover-2` … | `@Async` после загрузки обложки | миниатюры |
| планировщик | `scheduling-1` | `@Scheduled` | ежедневный отчёт |

Выдержка из журнала ручной проверки, где видны все четыре вида потоков:

```
[nio-8097-exec-5] k.c.library.service.OpenLibraryClient : Запрос к Open Library: ISBN 9780134685991
[        cover-1] k.c.library.service.CoverThumbnailer  : Миниатюра обложки готова: 9785446109606-small.png (200x150)
[     virtual-62] k.c.library.service.OpenLibraryClient : Запрос к Open Library: ISBN 9781617294545
[   scheduling-1] k.c.l.service.OverdueReportService    : Сформирован отчёт о просрочках: …/storage/reports/overdue-2026-12-05.csv
```

### 2.2. Почему сделано именно так

- **`OpenLibraryClient` переводит ошибки HTTP в свои исключения** (`ExternalServiceException`,
  `ExternalServiceTimeoutException`), а `ApiExceptionHandler` превращает их в 502/504. Контроллер
  и сервис не знают про `RestClient`, коды ответа задаются в одном месте.
- **404 Open Library — это `Optional.empty()`, а не исключение.** «Книги нет» — нормальный
  ответ, а не сбой: его можно кэшировать (повторный запрос неизвестного ISBN тоже не уходит
  наружу), и его не нужно повторять (доп. задание).
- **JDK `HttpClient` под `RestClient`.** Open Library отвечает на `/isbn/{isbn}.json`
  переадресацией 302 на `/books/OL…M.json`. У `HttpClient` переадресации включаются явно
  (`Redirect.NORMAL`), там же задаётся тайм-аут подключения; тайм-аут чтения — у
  `JdkClientHttpRequestFactory`.
- **Отдельный бин `CoverThumbnailer`.** `@Async` работает через прокси, поэтому вызов
  `this.createSmall()` изнутри `CoverService` выполнился бы синхронно. Отдельный бин —
  самый простой способ пройти через прокси.
- **Свой пул для `@Async`, а не виртуальные потоки.** Масштабирование изображения нагружает
  процессор, а не ждёт сеть. Ограниченный пул (2–4 потока, очередь 100) не даст сотне
  одновременных загрузок занять все ядра. Виртуальные потоки выгодны при ожидании ввода-вывода,
  поэтому они использованы для пакетного запроса к Open Library (задание 2).
- **Запись файлов через временный файл и `ATOMIC_MOVE`** (отчёт и миниатюра): тот, кто
  читает файл, никогда не увидит его недописанным.
- **Имя файла обложки = ISBN + расширение.** Исходное имя от клиента не используется вообще,
  поэтому `../../evil.png` не может увести запись из каталога (проверено тестом).

### 2.3. Отвергнутые альтернативы

| Альтернатива | Почему нет |
|---|---|
| `SELECT … FOR UPDATE` нативным SQL | `@Lock` на методе репозитория — требование методички; JPQL переносим между СУБД |
| `synchronized` в `LibraryService.issueBook` | работает только в одной JVM; два экземпляра приложения (ЛР 9) снова дадут гонку |
| `@Version` (оптимистическая блокировка ЛР 5) для выдачи | при выдаче строка книги не меняется (свободные экземпляры считаются по `loans`), версия не растёт — гонку не ловит |
| `Collections.synchronizedMap` для счётчика | блокирует всю карту на каждую операцию; `merge` у `ConcurrentHashMap` блокирует только корзину ключа |
| `spring-retry` (`@EnableRetry`) | доп. задание требует встроенные средства Spring Framework 7: `@EnableResilientMethods` |
| Тип файла по `Content-Type` или расширению | обоими управляет клиент; методичка требует определять тип только по первым байтам |
| Хранить обложки в БД (`bytea`) | методичка требует каталог `app.storage.dir`; файлы проще отдавать и монтировать томом в ЛР 9 |

### 2.4. Отклонения от методички и допущения

| Что | Решение | Кто решил |
|---|---|---|
| `POST /api/books/details/batch` по таблице ЛР 6 был бы только для персонала | открыт всем, как `GET …/details` | пользователь |
| Недоступность Open Library (DNS, отказ соединения) — в методичке не описана | 502, **без повторов** | 502 — пользователь; «без повторов» — допущение агента: методичка разрешает повторы только для 5xx и тайм-аутов |
| `DELETE …/cover`, когда обложки нет | 204 (идемпотентно); книги нет — 404 | пользователь |
| Значение `size`, отличное от `small` | отдаётся исходная обложка (не 400) | допущение агента |
| Обложка уже́ 200 px | растягивается до 200 px (методичка: «шириной 200 пикселей») | допущение агента |
| Обход каталогов в реальном Tomcat | 400 возвращают слои **до** контроллера (firewall Spring Security, сам Tomcat), тело ответа — не ProblemDetail; своя проверка `startsWith` — второй рубеж, её подтверждают модульные тесты | факт, см. [главу 7.5](#75-обход-каталогов-что-происходит-на-самом-деле) |
| Отчёт «формата задания 7 ЛР 2» | тот же заголовок и столбцы, что у `ReportWriter`, но данные из JPA: `ReportWriter` работает со старым in-memory `Library` | допущение агента |
| Повторы при тайм-ауте | одиночный запрос при «висящем» сервисе может длиться до ≈ 3 × (2 с + 3 с) + 1,5 с ≈ 16,5 с | следствие требований, см. [главу 14](#14-известные-ограничения-проблемы-и-долги) |

---

## 3. Задание 1. Обращение к внешнему сервису

### 3.1. Требование своими словами

Объявить бин `RestClient` с базовым адресом из `app.openlibrary.base-url`, тайм-аут
подключения 2 с, чтения 3 с. Класс `OpenLibraryClient` с методом
`Optional<BookDetails> findByIsbn(Isbn isbn)`; из ответа берутся только `publisher`, `pages`,
`publishDate`, `coverUrl`. Эндпоинт `GET /api/books/{isbn}/details`: книги нет в каталоге — 404;
Open Library её не знает — 404 со своим сообщением; 5xx — 502; тайм-аут — 504. Кэш Caffeine
на 10 минут через `@Cacheable`; по журналу показать, что повторный запрос не уходит наружу.

### 3.2. Файлы

- `src/main/java/kg/course/library/config/OpenLibraryConfig.java` — бины `RestClient`, `CacheManager`
- `src/main/java/kg/course/library/service/OpenLibraryClient.java` — клиент
- `src/main/java/kg/course/library/service/BookDetails.java` — record ответа
- `src/main/java/kg/course/library/service/BookDetailsService.java` — метод `details`
- `src/main/java/kg/course/library/web/BookDetailsController.java` — эндпоинт
- `src/main/java/kg/course/library/ExternalServiceException.java`, `ExternalServiceTimeoutException.java`
- `src/main/java/kg/course/library/web/ApiExceptionHandler.java` — 502 и 504

### 3.3. Бин `RestClient`

```java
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
```

- `@Bean` — метод создаёт бин; имя бина = имя метода `openLibraryRestClient`. По нему клиент
  берёт именно этот `RestClient` (`@Qualifier("openLibraryRestClient")`).
- `@Value("${app.openlibrary.base-url}")` — значение из `application.properties`
  (`https://openlibrary.org`). `Duration` Spring разбирает из строк `2s`, `3s`.
- `HttpClient.newBuilder().connectTimeout(…)` — сколько ждать установки TCP-соединения (2 с).
  Если сервер не отвечает на SYN, бросается `HttpConnectTimeoutException`.
- `.followRedirects(Redirect.NORMAL)` — следовать переадресациям, кроме перехода с HTTPS на HTTP.
  Нужно: Open Library отвечает `302 Found` → `/books/OL…M.json`.
- `JdkClientHttpRequestFactory` — адаптер Spring поверх `java.net.http.HttpClient`.
- `setReadTimeout(readTimeout)` — сколько ждать ответа после отправки запроса (3 с), иначе
  `HttpTimeoutException`.
- `RestClient.builder().baseUrl(…)` — относительный URI `/isbn/{isbn}.json` дописывается к базе.

### 3.4. Клиент `OpenLibraryClient.findByIsbn`

```java
@Cacheable(cacheNames = OpenLibraryConfig.DETAILS_CACHE, key = "#isbn.value()")
@Retryable(predicate = OpenLibraryClient.ServerErrorOrTimeout.class, maxRetries = 2,
        delayString = "${app.openlibrary.retry-delay}", multiplier = 2, maxDelay = 5000)
public Optional<BookDetails> findByIsbn(Isbn isbn) {
    log.info("Запрос к Open Library: ISBN {}", isbn.value());
    try {
        OpenLibraryBook body = restClient.get()
                .uri("/isbn/{isbn}.json", isbn.value())
                .retrieve()
                .body(OpenLibraryBook.class);
        return Optional.ofNullable(body).map(OpenLibraryBook::toDetails);
    } catch (HttpClientErrorException.NotFound e) {
        return Optional.empty();
    } catch (HttpServerErrorException e) {
        throw new ExternalServiceException("Open Library ответил ошибкой " + e.getStatusCode().value(), e);
    } catch (RestClientResponseException e) {
        throw new ExternalServiceException("Open Library вернул неожиданный ответ " + e.getStatusCode().value(), e);
    } catch (ResourceAccessException e) {
        if (isTimeout(e)) {
            throw new ExternalServiceTimeoutException("Open Library не ответил вовремя", e);
        }
        throw new ExternalServiceException("Open Library недоступен: " + e.getMostSpecificCause().getMessage(), e);
    }
}
```

Построчно:

- `@Cacheable(cacheNames = "openLibraryDetails", key = "#isbn.value()")` — перед вызовом прокси
  ищет в кэше `openLibraryDetails` запись с ключом «13 цифр ISBN» (выражение SpEL). Нашёл —
  метод не вызывается. Не нашёл — вызывает и кладёт результат (`Optional` целиком, в том числе
  пустой). Исключение не кэшируется.
- `@Retryable(…)` — доп. задание, см. [главу 9](#9-дополнительное-задание-повторные-попытки).
- `log.info("Запрос к Open Library …")` — по этой строке видно, ушёл ли запрос наружу.
- `restClient.get().uri("/isbn/{isbn}.json", isbn.value())` — GET, `{isbn}` подставляется и
  кодируется. `isbn.value()` — нормализованные 13 цифр (дефисы убирает класс `Isbn` ЛР 2).
- `.retrieve().body(OpenLibraryBook.class)` — при 4xx/5xx `retrieve()` бросает
  `HttpClientErrorException`/`HttpServerErrorException`; при 2xx Jackson разбирает JSON в record.
- `catch (HttpClientErrorException.NotFound e)` — 404 → пустой `Optional`.
- `catch (HttpServerErrorException e)` — любой 5xx → `ExternalServiceException` (→ 502).
- `catch (RestClientResponseException e)` — прочие ответы (400, 429…) → тоже 502.
- `catch (ResourceAccessException e)` — ошибка ввода-вывода: тайм-аут (→ 504) или
  недоступность (DNS, отказ соединения → 502). `isTimeout` проходит по цепочке причин и
  ищет `HttpTimeoutException` или `SocketTimeoutException`.

Разбор ответа — только нужные поля:

```java
@JsonIgnoreProperties(ignoreUnknown = true)
record OpenLibraryBook(List<String> publishers,
                       @JsonProperty("number_of_pages") Integer numberOfPages,
                       @JsonProperty("publish_date") String publishDate,
                       List<Long> covers) {
    BookDetails toDetails() {
        String publisher = publishers == null || publishers.isEmpty() ? null : publishers.getFirst();
        String coverUrl = covers == null || covers.isEmpty() || covers.getFirst() <= 0
                ? null : COVER_URL.formatted(covers.getFirst());
        return new BookDetails(publisher, numberOfPages, publishDate, coverUrl);
    }
}
```

- `@JsonIgnoreProperties(ignoreUnknown = true)` — десятки полей ответа (`works`, `isbn_13`,
  `revision`…) пропускаются без ошибки.
- `@JsonProperty("number_of_pages")` — имя поля JSON в стиле snake_case.
- `publishers.getFirst()` — у книги может быть несколько издателей; берём первого.
- `covers` — идентификаторы обложек; URL строится по шаблону
  `https://covers.openlibrary.org/b/id/%d-L.jpg`. Отрицательный id у Open Library означает
  «нет обложки».

### 3.5. Сервис и контроллер

```java
public BookDetails details(Isbn isbn) {
    library.getBook(isbn);                                     // нет в каталоге → NotFoundException → 404
    return openLibrary.findByIsbn(isbn).orElseThrow(() ->
            new NotFoundException("Open Library не знает книгу с ISBN " + isbn.value()));   // 404
}
```

Порядок важен: сначала каталог, потом внешний сервис — на запрос неизвестной книги наружу
ничего не уходит.

```java
@GetMapping("/{isbn}/details")
public BookDetails details(@PathVariable String isbn) {
    return detailsService.details(new Isbn(isbn));   // неверный формат ISBN → IllegalArgumentException → 400
}
```

Обработчики в `ApiExceptionHandler`:

```java
@ExceptionHandler(ExternalServiceException.class)
public ResponseEntity<Object> handleExternalService(ExternalServiceException ex, WebRequest request) {
    log.warn("Ошибка внешнего сервиса: {}", ex.getMessage());
    return toResponse(ex, HttpStatus.BAD_GATEWAY, ex.getMessage(), request);          // 502
}

@ExceptionHandler(ExternalServiceTimeoutException.class)
public ResponseEntity<Object> handleExternalTimeout(ExternalServiceTimeoutException ex, WebRequest request) {
    log.warn("Тайм-аут внешнего сервиса: {}", ex.getMessage());
    return toResponse(ex, HttpStatus.GATEWAY_TIMEOUT, ex.getMessage(), request);      // 504
}
```

### 3.6. Кэш Caffeine

```java
@Bean
public CacheManager cacheManager(@Value("${app.openlibrary.cache-ttl}") Duration ttl) {
    CaffeineCacheManager manager = new CaffeineCacheManager(DETAILS_CACHE);
    manager.setCaffeine(Caffeine.newBuilder().expireAfterWrite(ttl).maximumSize(10_000));
    return manager;
}
```

- `@EnableCaching` на `OpenLibraryConfig` — включает прокси для `@Cacheable`.
- `new CaffeineCacheManager(DETAILS_CACHE)` — кэш с фиксированным именем; опечатка в имени
  в `@Cacheable` даст ошибку, а не тихо создаст новый кэш.
- `expireAfterWrite(10m)` — запись живёт 10 минут с момента записи, потом запрос снова уйдёт наружу.
- `maximumSize(10_000)` — защита памяти: при переполнении вытесняются редко используемые записи.

### 3.7. Что происходит «под капотом»

1. Запрос → `BookDetailsController.details` (поток Tomcat).
2. `LibraryService.getBook` — `SELECT … FROM books … WHERE isbn = ?` (транзакция только для чтения).
3. Вызов `openLibrary.findByIsbn` идёт через прокси: `CacheInterceptor` ищет ключ
   `9780134685991` в Caffeine; промах → `RetryAnnotationInterceptor` → метод.
4. HTTP: `GET https://openlibrary.org/isbn/9780134685991.json` → `302 Found`,
   `Location: /books/OL…M.json` → JDK `HttpClient` сам делает второй GET → `200`, JSON ≈ 2 КБ.
5. Jackson берёт 4 поля, остальные пропускает; результат кладётся в кэш.

Реальная проверка кэша (журнал приложения): после двух запросов одного ISBN в журнале **одна**
строка `Запрос к Open Library: ISBN 9780134685991`. Время ответа:

```
первый запрос  — ≈ 3,5 с (два HTTP-запроса к Open Library с переадресацией)
второй запрос  — 200 0.005920s (из кэша, наружу не ходили)
```

Автоматически то же проверяет `OpenLibraryCacheTest`: `MockRestServiceServer` ждёт **ровно
один** запрос на каждый ISBN (`ExpectedCount.once()`), клиент вызывается дважды — второй
обращение к серверу провалило бы `server.verify()`. Проверяется и кэширование 404.

### 3.8. Примеры запросов и ответов

```bash
curl -i localhost:8080/api/books/9780134685991/details
```
```
HTTP/1.1 200
Content-Type: application/json

{"publisher":"Addison-Wesley Professional","pages":416,"publishDate":"December 27, 2017","coverUrl":"https://covers.openlibrary.org/b/id/12420356-L.jpg"}
```

Книги нет в каталоге:
```
HTTP/1.1 404
Content-Type: application/problem+json

{"detail":"Книга с ISBN 9781111111113 не найдена в каталоге","instance":"/api/books/9781111111113/details","status":404,"title":"Not Found"}
```

Книга в каталоге есть, но Open Library её не знает (из пакетного ответа живой проверки; одиночный
запрос даёт тот же текст в ProblemDetail со статусом 404):
```
"error":"Open Library не знает книгу с ISBN 9781617294545"
```

502 и 504 при живой проверке не воспроизводились (Open Library был доступен). Формат
подтверждён тестами `BookDetailsControllerTest.externalError_returns502` и `timeout_returns504`:
```
HTTP/1.1 502
Content-Type: application/problem+json

{"detail":"Open Library ответил ошибкой 503","instance":"/api/books/9780134685991/details","status":502,"title":"Bad Gateway"}
```
```
HTTP/1.1 504
Content-Type: application/problem+json

{"detail":"Open Library не ответил вовремя","instance":"/api/books/9780134685991/details","status":504,"title":"Gateway Timeout"}
```

Неверный ISBN — 400 (проверка класса `Isbn` из ЛР 2, обработчик `IllegalArgumentException` ЛР 3).

### 3.9. Как проверить и чем покрыто

```bash
curl -s localhost:8080/api/books/9780134685991/details        # 404 — книги нет в seed
# добавить книгу (импорт, глава 6) и повторить; затем ещё раз — в журнале одна строка «Запрос к Open Library»
```

| Тест | Что проверяет |
|---|---|
| `OpenLibraryClientTest.success_extractsOnlyNeededFields` | разбор реального фрагмента ответа с лишними полями |
| `…missingFields_becomeNull` | отсутствующие поля → `null` |
| `…notFound_returnsEmpty` | 404 → `Optional.empty()` |
| `…serverError_throwsExternalServiceException` | 503 → `ExternalServiceException` с кодом в сообщении |
| `…timeout_throwsExternalServiceTimeoutException` | `SocketTimeoutException` → 504-исключение |
| `…connectionRefused_throwsExternalServiceException` | отказ соединения → 502-исключение |
| `OpenLibraryCacheTest.secondCall_isServedFromCache_includingNotFound` | повторный запрос и повторный 404 — из кэша |
| `BookDetailsControllerTest.found_returns200 / notFound_returns404ProblemDetail / externalError_returns502 / timeout_returns504` | коды ответа эндпоинта |
| `SecurityMatrixTest` (строка `ANONYMOUS GET …/details → 404`) | эндпоинт открыт без токена |

---

## 4. Задание 2. Параллельные запросы

### 4.1. Требование

`POST /api/books/details/batch` принимает до 20 ISBN и возвращает на каждый ISBN либо
`BookDetails`, либо текст ошибки. Запросы — параллельно через `CompletableFuture.supplyAsync`
на бине `Executor` из `Executors.newVirtualThreadPerTaskExecutor()`. Общее ожидание — не больше
5 с (`orTimeout`); не успевший ISBN возвращается с ошибкой. Отказ одного ISBN не влияет на
остальные. Сравнить время для 10 ISBN последовательно и параллельно, вывести в журнал.

### 4.2. Файлы

- `config/OpenLibraryConfig.java` — бин `virtualThreadExecutor`
- `service/BookDetailsService.java` — `detailsBatch`, `detailsSequential`
- `service/BatchDetailsResult.java`, `web/BatchDetailsRequest.java`, `web/BookDetailsController.java`

### 4.3. Код

Исполнитель:

```java
@Bean(destroyMethod = "close")
public ExecutorService virtualThreadExecutor() {
    return Executors.newVirtualThreadPerTaskExecutor();
}
```

- Каждая задача получает **новый виртуальный поток**. Пула нет и не нужно: виртуальный поток
  стоит сотни байт, а во время ожидания сети он отпускает поток-носитель ОС.
- `destroyMethod = "close"` — при остановке контекста `ExecutorService.close()` дожидается
  начатых задач (Java 19+).

Тело запроса и его проверка:

```java
public record BatchDetailsRequest(
        @NotEmpty(message = "Список ISBN не должен быть пустым")
        @Size(max = 20, message = "Не более 20 ISBN за один запрос")
        List<@NotBlank(message = "ISBN не может быть пустым") String> isbns) { }
```

`@NotEmpty` и `@Size(max = 20)` проверяют список, `@NotBlank` у параметра типа — каждый
элемент. Нарушение → `MethodArgumentNotValidException` → 400 с массивом `errors`.

Параллельная обработка:

```java
public List<BatchDetailsResult> detailsBatch(List<String> isbns) {
    long start = System.nanoTime();
    List<CompletableFuture<BatchDetailsResult>> futures = isbns.stream()
            .map(raw -> CompletableFuture.supplyAsync(() -> detailsOf(raw), executor)
                    .orTimeout(batchTimeout.toMillis(), TimeUnit.MILLISECONDS)
                    .exceptionally(ex -> BatchDetailsResult.failed(raw, errorText(ex))))
            .toList();
    List<BatchDetailsResult> results = futures.stream().map(CompletableFuture::join).toList();
    log.info("Пакет {} ISBN параллельно: {} мс", isbns.size(), elapsedMillis(start));
    return results;
}
```

- `isbns.stream().map(…).toList()` — **сначала** запускаются все задачи (терминальная операция
  `toList()` материализует список future), и только потом начинается ожидание. Если бы `join`
  стоял в той же цепочке `map`, задачи шли бы по одной.
- `CompletableFuture.supplyAsync(() -> detailsOf(raw), executor)` — задача в отдельном
  виртуальном потоке. Без второго аргумента использовался бы `ForkJoinPool.commonPool()`.
- `detailsOf(raw)` — `new Isbn(raw)` (неверный формат → исключение) → `details(isbn)` из задания 1
  (каталог, кэш, Open Library).
- `.orTimeout(5000, MILLISECONDS)` — если задача не завершилась за 5 с, future завершается
  `TimeoutException`. Все задачи стартовали одновременно, поэтому 5 с на каждой означают и
  общий предел ожидания всего пакета.
- `.exceptionally(ex -> failed(raw, errorText(ex)))` — любое исключение этой задачи
  превращается в результат с текстом ошибки. Так отказ одного ISBN не роняет `join` и не
  влияет на остальные.
- `errorText` разворачивает `CompletionException` до причины; для `TimeoutException` пишет
  `Превышено время ожидания (5 с)`.
- `futures.stream().map(CompletableFuture::join)` — ждём все в исходном порядке; порядок
  результатов совпадает с порядком ISBN в запросе.

Важная деталь: `orTimeout` не прерывает сам HTTP-запрос — опоздавший виртуальный поток
дорабатывает в фоне (до тайм-аута чтения 3 с, с повторами доп. задания — дольше), но ответ
клиенту уже ушёл.

### 4.4. Замер «последовательно / параллельно»

Метод `detailsSequential` делает то же самое циклом в текущем потоке и пишет в журнал
`Пакет N ISBN последовательно: … мс`. Тест `BookDetailsServiceTest.tenIsbns_parallelIsMuchFasterThanSequential`
подменяет клиент ответом с задержкой 200 мс и сравнивает:

| Режим | Ожидание | Проверка в тесте |
|---|---|---|
| последовательно | 10 × 200 мс ≈ 2000 мс | `sequentialMs >= 2000` |
| параллельно | ≈ 200 мс + накладные расходы | `parallelMs < 1000` |

Обе строки выводятся в журнал (`Пакет 10 ISBN последовательно: … мс`, `Пакет 10 ISBN
параллельно: … мс`). Настоящий Open Library в тестах не вызывается (AGENT.md п. 9).

### 4.5. Пример (живая проверка)

```bash
curl -i -X POST localhost:8080/api/books/details/batch -H 'Content-Type: application/json' \
  -d '{"isbns":["9780134685991","9781617294545"]}'
```
```
HTTP/1.1 200
Content-Type: application/json

[{"isbn":"9780134685991","details":{"publisher":"Addison-Wesley Professional","pages":416,"publishDate":"December 27, 2017","coverUrl":"https://covers.openlibrary.org/b/id/12420356-L.jpg"},"error":null},{"isbn":"9781617294545","details":null,"error":"Open Library не знает книгу с ISBN 9781617294545"}]
```

Первый ISBN взят из кэша (запрошен раньше), второй ушёл наружу в потоке `virtual-62` (журнал
в главе 2.1). Пустой список или 21 ISBN → 400 (`BookDetailsControllerTest.batch_empty_returns400`,
`batch_moreThan20_returns400`).

### 4.6. Тесты

| Тест | Что проверяет |
|---|---|
| `BookDetailsServiceTest.tenIsbns_parallelIsMuchFasterThanSequential` | замер и порядок результатов |
| `…oneFailure_doesNotAffectOthers` | 503 у одного, нет в каталоге у другого, мусор вместо ISBN у третьего — четвёртый успешен |
| `…slowIsbn_timesOut_othersSucceed` | медленный ISBN получает ошибку тайм-аута, остальные — данные |
| `BookDetailsControllerTest.batch_anonymous_returnsResultPerIsbn` | без токена 200, результат на каждый ISBN |
| `…batch_moreThan20_returns400`, `…batch_empty_returns400` | валидация тела |

---

## 5. Задание 3. Состояние гонки

### 5.1. Требование

1. `ViewCounter` на `HashMap<String, Integer>`: +1 на каждый `GET /api/books/{isbn}`;
   `GET /api/reports/views`. Тест: 1000 задач в пуле из 50 потоков увеличивают счётчик одной
   книги — итог меньше 1000. Исправить через `ConcurrentHashMap.merge` (или `LongAdder`) —
   тест проходит.
2. Воспроизвести гонку выдачи последнего экземпляра: два параллельных запроса на одну книгу с
   одним экземпляром должны дать не больше одной выдачи. Исправить `@Lock(PESSIMISTIC_WRITE)`
   в методе репозитория. Тест — на PostgreSQL в контейнере.

### 5.2. Файлы

- `service/ViewCounter.java`, `web/BookController.java` (вызов `increment`), `web/ReportController.java` (`/views`)
- `repository/BookRepository.java` (`findByIsbnForUpdate`), `LibraryService.java` (`lockBook`)
- тесты `service/ViewCounterRaceTest.java`, `LastCopyRaceTest.java`

### 5.3. Гонка счётчика: было

Первая версия (коммит `689493e`, нарочно с гонкой):

```java
private final Map<String, Integer> views = new HashMap<>();

public void increment(String isbn) {
    Integer current = views.get(isbn);                 // 1. прочитать
    views.put(isbn, current == null ? 1 : current + 1); // 2. прибавить и 3. записать
}
```

Три шага не атомарны. Потоки A и B одновременно читают `5`, оба пишут `6` — одно приращение
потеряно. Кроме того, `HashMap` не рассчитан на одновременную запись: при расширении таблицы
возможна порча структуры. Тест `ViewCounterRaceTest.hashMap_losesIncrements` гоняет этот код
(1000 задач, `Executors.newFixedThreadPool(50)`, общий старт по `CountDownLatch`) и ждёт
результат `< 1000`; гонка вероятностная, поэтому до 20 попыток, пока не проявится. На этом
компьютере при первом прогоне получилось **890 из 1000**.

### 5.4. Гонка счётчика: стало

```java
private final ConcurrentHashMap<String, Integer> views = new ConcurrentHashMap<>();

public void increment(String isbn) {
    views.merge(isbn, 1, Integer::sum);
}

public Map<String, Integer> snapshot() {
    return new TreeMap<>(views);
}
```

- `merge(key, 1, Integer::sum)` — если ключа нет, записывает `1`; если есть — `старое + 1`.
  `ConcurrentHashMap` выполняет это **атомарно для ключа**: блокируется только корзина этого
  ключа, чтение и запись других ключей идут параллельно.
- `snapshot()` — копия в `TreeMap` (сортировка по ISBN) для ответа `/views`; итерация
  `ConcurrentHashMap` не бросает `ConcurrentModificationException`.

`ViewCounterRaceTest.viewCounter_countsEveryIncrement` прогоняет тот же сценарий 5 раз и
требует ровно 1000 каждый раз.

`BookController.get`:
```java
viewCounter.increment(book.getIsbn().value()); // считаются только найденные книги
```
Инкремент стоит после успешного `getBook`, поэтому 404 счётчик не засоряют.

### 5.5. Гонка выдачи последнего экземпляра

Без блокировки: два запроса читают книгу (1 экземпляр) и число выдач на руках (0), оба
проходят проверку «есть свободный экземпляр», оба делают `INSERT INTO loans`. Тест
`LastCopyRaceTest` на PostgreSQL до исправления получал **2 выдачи на 1 экземпляр уже в первом
раунде** (записано в сообщении коммита `d28633b`).

Исправление в репозитории:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select b from Book b where b.isbn = :isbn")
Optional<Book> findByIsbnForUpdate(@Param("isbn") Isbn isbn);
```

- `@Lock(PESSIMISTIC_WRITE)` — Hibernate добавляет к запросу блокировку строки до конца транзакции.
- `@Query` — свой JPQL: без авторов (для проверок выдачи они не нужны) и с явным именем метода,
  чтобы было видно, что здесь блокировка.

Использование в сервисе (`issueBook` и `issueBooksBatch`, оба `@Transactional`):

```java
private Book lockBook(Isbn isbn) {
    return bookRepository.findByIsbnForUpdate(isbn).orElseThrow(() ->
            new NotFoundException("Книга с ISBN … не найдена в каталоге"));
}
```

**SQL, который реально генерирует Hibernate 7.4 для PostgreSQL** (снят с `show-sql` в тесте):

```sql
select b1_0.isbn, b1_0.copies, b1_0.title, b1_0.version, b1_0.year
from books b1_0
where b1_0.isbn=?
for no key update of b1_0
```

`FOR NO KEY UPDATE` — немного более слабая блокировка, чем `FOR UPDATE`: она так же не даёт
второй транзакции взять эту строку под `FOR NO KEY UPDATE`/`FOR UPDATE` (вторая выдача ждёт),
но не мешает вставке строк, которые ссылаются на книгу по внешнему ключу (`loans.book_isbn`
берёт `FOR KEY SHARE`). Так диалект PostgreSQL в Hibernate реализует `PESSIMISTIC_WRITE`.

Что происходит по времени:

| Время | Транзакция A | Транзакция B |
|---|---|---|
| t1 | `SELECT … FOR NO KEY UPDATE` — строка заблокирована | |
| t2 | считает выдачи: 0 на руках, проходит | `SELECT … FOR NO KEY UPDATE` — **ждёт** |
| t3 | `INSERT INTO loans`, `COMMIT` — блокировка снята | |
| t4 | | получает строку, считает: 1 на руках → `BookUnavailableException` (409) |

### 5.6. Тест на PostgreSQL

`LastCopyRaceTest.twoConcurrentIssuesOfLastCopy_createAtMostOneLoan` (Testcontainers, `postgres:17`):
10 раундов; в каждом — новая книга с `copies = 1` и два читателя; два потока ждут общий
`CountDownLatch` и одновременно вызывают `library.issueBook`. Проверка: строк в `loans` ровно 1
и успешных вызовов ровно 1. Каждый поток ставит себе `SecurityContext` библиотекаря —
`issueBook` защищён `@PreAuthorize` (ЛР 6), а контекст безопасности не переходит в потоки пула.

### 5.7. Пример `/views`

```bash
curl -s localhost:8080/api/books/9785446109606 >/dev/null; curl -s localhost:8080/api/books/9785446109606 >/dev/null
curl -s localhost:8080/api/reports/views -H "Authorization: Bearer $LIB"
# {"9785446109606":2}
```

Счётчик живёт в памяти и обнуляется при перезапуске. В живой проверке `GET /api/books/{isbn}`
не вызывался, поэтому ответ был `200 {}`.

### 5.8. Тесты

| Тест | Что проверяет |
|---|---|
| `ViewCounterRaceTest.hashMap_losesIncrements` | код первой версии теряет приращения (< 1000) — намеренно «красная» логика, тест зелёный |
| `…viewCounter_countsEveryIncrement` | `ConcurrentHashMap.merge`: ровно 1000, 5 повторов |
| `…snapshot_isSortedByIsbn` | сортировка снимка |
| `LastCopyRaceTest.twoConcurrentIssuesOfLastCopy_createAtMostOneLoan` | ≤ 1 выдачи последнего экземпляра, 10 раундов, PostgreSQL |
| `LibraryServiceTest` (изменён, коммит `1dec491`) | модульные тесты выдачи мокают `findByIsbnForUpdate` вместо `findByIsbn` |
| `BookControllerTest` (изменён) | `@MockitoBean ViewCounter` в срезе контроллера |

---

## 6. Задание 4. Загрузка и выдача файлов

### 6.1. Требование

| Метод и путь | Что делает | Ответ |
|---|---|---|
| `PUT /api/books/{isbn}/cover` | загрузка изображения (`multipart/form-data`, поле `file`) | 204 |
| `GET /api/books/{isbn}/cover` | изображение с верным `Content-Type` | 200 или 404 |
| `DELETE /api/books/{isbn}/cover` | удаление | 204 |

Только PNG (`89 50 4E 47`) и JPEG (`FF D8 FF`), тип — по первым байтам, не по имени и не по
заголовку, иначе 415. Не больше 2 МБ (`spring.servlet.multipart.max-file-size`), иначе 413 в
формате ProblemDetail. Каталог — `app.storage.dir` вне ресурсов приложения; имя файла = ISBN +
расширение. Плюс `POST /api/books/import`: CSV формата ЛР 2 через `BookCsvImporter`, в ответе
число добавленных книг и список ошибок.

### 6.2. Файлы

- `service/CoverService.java`, `service/BookImportService.java`, `web/BookFilesController.java`
- `UnsupportedFileTypeException.java`, `web/ApiExceptionHandler.java` (415, 413)
- `src/main/resources/application.properties` (`app.storage.dir`, multipart, `max-swallow-size`)

### 6.3. Определение типа по содержимому

```java
private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47};
private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

public static ImageType detectType(byte[] content) {
    if (startsWith(content, PNG)) return ImageType.PNG;
    if (startsWith(content, JPEG)) return ImageType.JPEG;
    throw new UnsupportedFileTypeException("Допускаются только изображения PNG и JPEG (тип определяется по содержимому файла)");
}

private static boolean startsWith(byte[] content, byte[] signature) {
    return content != null && content.length >= signature.length
            && Arrays.equals(content, 0, signature.length, signature, 0, signature.length);
}
```

- `(byte) 0x89` — в Java `byte` знаковый (−128…127), значения больше 127 приводятся явно.
- `Arrays.equals(a, from, to, b, from, to)` — сравнение диапазонов без копирования массива.
- Проверка длины — файл короче сигнатуры не вызовет `ArrayIndexOutOfBoundsException`.
- `ImageType` — enum с расширением (`png`/`jpg`) и `MediaType` (`image/png`/`image/jpeg`) для ответа.

### 6.4. Сохранение, поиск, удаление

```java
public CoverService(LibraryService library, CoverThumbnailer thumbnailer,
                    @Value("${app.storage.dir}") Path storageDir) {
    this.coversDir = storageDir.toAbsolutePath().normalize().resolve("covers");
}

public StoredImage save(Isbn isbn, byte[] content) {
    library.getBook(isbn);                       // книги нет → 404 (до записи на диск)
    ImageType type = detectType(content);        // не PNG/JPEG → 415
    Files.createDirectories(coversDir);
    deleteFiles(isbn);                           // прежняя обложка любого формата и её миниатюра
    Path target = original(isbn, type);          // covers/<13 цифр>.png|jpg
    Files.write(target, content);
    thumbnailer.createSmall(target, small(isbn, type), type.extension());   // задание 6, в фоне
    return new StoredImage(target, type);
}
```

- `Path storageDir` — Spring сам преобразует строку свойства в `Path`.
- `toAbsolutePath().normalize()` — относительный `./storage` превращается в абсолютный путь без `.`/`..`.
- `deleteFiles` — замена PNG на JPEG не оставит старый `.png` (иначе `GET` нашёл бы его первым).
- Имя файла строится только из `isbn.value()` — это 13 цифр, проверенные классом `Isbn`, поэтому
  выйти из каталога через имя невозможно.

`GET` ищет файл по всем форматам (`find`), `DELETE` удаляет все варианты; удаление
несуществующей обложки — 204 (повторный DELETE безопасен), несуществующей книги — 404.

Контроллер:

```java
@PutMapping(value = "/{isbn}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
public ResponseEntity<Void> uploadCover(@PathVariable String isbn,
                                        @RequestParam("file") MultipartFile file) throws IOException {
    covers.save(new Isbn(isbn), file.getBytes());
    return ResponseEntity.noContent().build();
}

@GetMapping("/{isbn}/cover")
public ResponseEntity<Resource> cover(@PathVariable String isbn,
                                      @RequestParam(value = "size", required = false) String size) {
    Isbn id = new Isbn(isbn);
    CoverService.StoredImage image = covers.find(id, "small".equals(size))
            .orElseThrow(() -> new NotFoundException("У книги с ISBN " + id.value() + " нет обложки"));
    return ResponseEntity.ok().contentType(image.type().mediaType()).body(new FileSystemResource(image.path()));
}
```

- `consumes = multipart/form-data` — другой `Content-Type` запроса → 415 от Spring MVC ещё до метода.
- `@RequestParam("file") MultipartFile` — часть формы с именем `file`; нет части → 400.
- `file.getBytes()` — содержимое (≤ 2 МБ, поэтому чтение в память допустимо).
- `.contentType(image.type().mediaType())` — `Content-Type` по **определённому** типу, а не по
  тому, что прислал клиент.
- `FileSystemResource` — Spring отдаёт файл потоком и сам ставит `Content-Length` и `Accept-Ranges`.

### 6.5. Лимит 2 МБ и ответ 413

```properties
spring.servlet.multipart.max-file-size=2MB
spring.servlet.multipart.max-request-size=3MB
server.tomcat.max-swallow-size=10MB
```

- `max-file-size` — предел одного файла; превышение → `MaxUploadSizeExceededException`.
- `max-request-size` — предел всего тела; чуть больше файла из-за заголовков частей multipart.
- `max-swallow-size` — сколько Tomcat «дочитывает» тела отклонённого запроса. По умолчанию 2 МБ:
  при файле 3 МБ Tomcat обрывал соединение, и клиент видел ошибку сети вместо 413.

Обработчик (переопределён метод базового `ResponseEntityExceptionHandler`, который иначе
отдаёт 413 с текстом по умолчанию):

```java
@Override
protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
        MaxUploadSizeExceededException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    return handleExceptionInternal(ex, problemDetail(HttpStatus.CONTENT_TOO_LARGE,
            "Файл слишком большой: допускается не более 2 МБ", request), headers, HttpStatus.CONTENT_TOO_LARGE, request);
}
```

`HttpStatus.CONTENT_TOO_LARGE` — 413 по RFC 9110 (раньше называлось «Payload Too Large»).

### 6.6. Импорт CSV

```java
public Result importCsv(byte[] csv) {
    temp = Files.createTempFile("library-import-", ".csv");      // BookCsvImporter из ЛР 2 читает файл
    Files.write(temp, csv);
    ImportResult parsed = new BookCsvImporter().importBooks(temp);
    List<String> errors = new ArrayList<>(parsed.errors());       // ошибки разбора строк
    for (ImportedBook imported : parsed.imported()) {
        if (library.findBook(source.isbn()).isPresent()) { errors.add("ISBN …: книга уже есть в каталоге"); continue; }
        try { library.addBook(new Book(…)); added++; }
        catch (RuntimeException e) { errors.add("ISBN …: " + e.getMessage()); }
    }
    return new Result(added, errors);                              // finally: временный файл удаляется
}
```

- Формат строки ЛР 2: `isbn;title;authors;year;copies`, первая строка — заголовок.
- Каждая книга — отдельная транзакция `LibraryService.addBook` (`@PreAuthorize` персонала):
  одна плохая книга не откатывает остальные.
- Книга, уже имеющаяся в каталоге, — ошибка, а не обновление (импорт не меняет существующие данные).

### 6.7. Примеры (живая проверка)

Загрузка PNG 400×300 (администратор):
```bash
curl -i -X PUT localhost:8080/api/books/9785446109606/cover -H "Authorization: Bearer $ADMIN" -F file=@cover.png
```
```
HTTP/1.1 204
```

Получение (без токена):
```bash
curl -s -o /dev/null -w '%{http_code} %{content_type} %{size_download} bytes\n' localhost:8080/api/books/9785446109606/cover
# 200 image/png 164892 bytes
```

Текст с именем `.png` и заголовком `image/png` → 415:
```
HTTP/1.1 415
Content-Type: application/problem+json

{"detail":"Допускаются только изображения PNG и JPEG (тип определяется по содержимому файла)","instance":"/api/books/9785446109606/cover","status":415,"title":"Unsupported Media Type"}
```

Файл 3 МБ → 413 (curl сначала получает `100 Continue`):
```
HTTP/1.1 100

HTTP/1.1 413
Content-Type: application/problem+json

{"detail":"Файл слишком большой: допускается не более 2 МБ","instance":"/api/books/9785446109606/cover","status":413,"title":"Content Too Large"}
```

Читатель загружает обложку → 403; удаление без токена → 401 (`WWW-Authenticate: Bearer`):
```
{"detail":"Недостаточно прав для выполнения операции","instance":"/api/books/9785446109606/cover","status":403,"title":"Forbidden"}
{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/books/9785446109606/cover","status":401,"title":"Unauthorized"}
```

Нет обложки → 404:
```
{"detail":"У книги с ISBN 9785446109149 нет обложки","instance":"/api/books/9785446109149/cover","status":404,"title":"Not Found"}
```

Импорт (`books.csv`: новая книга, дубль seed-книги, строка с годом `abc`):
```bash
curl -i localhost:8080/api/books/import -H "Authorization: Bearer $ADMIN" -F file=@books.csv
```
```
HTTP/1.1 200
Content-Type: application/json

{"added":1,"errors":["Строка 4: нечисловой год 'abc'","ISBN 9785446109149: книга уже есть в каталоге"]}
```

### 6.8. Тесты

| Тест | Что проверяет |
|---|---|
| `CoverServiceTest.pngSignature_isPng / jpegSignature_isJpeg / otherContent_isRejected` | сигнатуры |
| `BookFilesIntegrationTest.coverLifecycle_uploadGetReplaceDelete` | загрузка с именем `../../evil.png` пишет `covers/<ISBN>.png`; GET; замена на JPEG удаляет PNG; DELETE; повторный DELETE 204 |
| `…textFileNamedPng_returns415` | 415 ProblemDetail |
| `…unknownBook_returns404` | PUT и GET для книги не из каталога |
| `…fileOver2Mb_returns413ProblemDetail` | 413 на **настоящем Tomcat** (`RANDOM_PORT`): MockMvc не применяет лимиты multipart |
| `…importCsv_addsNewBooks_andReportsErrors` | 2 добавлены, 3 ошибки, книга доступна через API |
| `SecurityMatrixTest` (5 строк ЛР 7, задание 4) | GET открыт, PUT читателю 403, DELETE анониму 401, импорт читателю 403, импорт без multipart библиотекарю 415 |

---

## 7. Задание 5. Задачи по расписанию

### 7.1. Требование

`@EnableScheduling`. Ежедневная задача пишет отчёт о просроченных выдачах (формат задания 7
ЛР 2) в `reports/overdue-ГГГГ-ММ-ДД.csv` в каталоге хранения; cron — в properties, по
умолчанию 08:00. `GET /api/reports/files` — список файлов, `GET /api/reports/files/{name}` —
скачивание с `Content-Disposition: attachment`. Защита от обхода каталогов: `resolve` +
`normalize` + `startsWith`, иначе 400; проверить `../application.properties` и `..%2F..%2Fpom.xml`.

### 7.2. Файлы

- `config/BackgroundConfig.java` — `@EnableScheduling`
- `service/OverdueReportService.java` — задача, список, разрешение имени
- `web/ReportController.java` — `/files`, `/files/{name}`
- `application.properties` — `app.reports.overdue-cron`

### 7.3. Задача по расписанию

```java
@Scheduled(cron = "${app.reports.overdue-cron}")
public void generateDaily() {
    Path file = writeReport(LocalDate.now(clock));
    log.info("Сформирован отчёт о просрочках: {}", file);
}
```

- `@Scheduled(cron = …)` — планировщик Spring (поток `scheduling-1`) вызывает метод по
  выражению cron. Формат Spring — **6 полей**: секунды, минуты, часы, день месяца, месяц, день
  недели. `0 0 8 * * *` — каждый день в 08:00:00 по часовому поясу JVM.
- `${app.reports.overdue-cron}` — значение из properties (`${APP_OVERDUE_CRON:0 0 8 * * *}`).
- `LocalDate.now(clock)` — дата через бин `Clock` (правило проекта с ЛР 3; в тестах `Clock.fixed`).
- Метод вызывается вне HTTP-запроса и без `SecurityContext`, поэтому использует только
  `LibraryService.overdueLoans` — метод чтения без `@PreAuthorize`.

Запись файла:

```java
public Path writeReport(LocalDate today) {
    List<Loan> overdue = library.overdueLoans(today);
    Path target = reportsDir.resolve("overdue-" + today + ".csv");     // LocalDate.toString() = ГГГГ-ММ-ДД
    Files.createDirectories(reportsDir);
    Path temp = Files.createTempFile(reportsDir, "overdue-", ".tmp");
    try (BufferedWriter writer = Files.newBufferedWriter(temp)) {       // UTF-8
        writer.write("cardNumber;fullName;title;dueOn;daysOverdue");
        for (Loan loan : overdue) {
            writer.write(String.join(";", card, fullName, title, dueOn, ChronoUnit.DAYS.between(dueOn, today)));
        }
    }
    return Files.move(temp, target, REPLACE_EXISTING, ATOMIC_MOVE);
}
```

- `overdueLoans` — `@EntityGraph(attributePaths = {"book", "reader"})`: книга и читатель
  загружаются одним `JOIN`-запросом, поэтому обращение к ним после закрытия транзакции не
  даёт `LazyInitializationException`.
- Временный файл в том же каталоге + `ATOMIC_MOVE` — скачивание никогда не увидит
  недописанный отчёт; повторный запуск в тот же день перезаписывает файл.

Пример строки: `R-00001;Иванов Иван;Чистый код;2026-11-20;15`.

### 7.4. Эндпоинты и защита от обхода каталогов

```java
public Path resolveFile(String name) {
    Path file = reportsDir.resolve(name).normalize();
    if (!file.startsWith(reportsDir) || file.equals(reportsDir)) {
        throw new IllegalArgumentException("Недопустимое имя файла отчёта: " + name);   // → 400
    }
    if (!Files.isRegularFile(file)) {
        throw new NotFoundException("Файл отчёта " + name + " не найден");              // → 404
    }
    return file;
}
```

- `reportsDir.resolve("../application.properties")` → `…/reports/../application.properties`.
- `.normalize()` убирает `..` → `…/storage/application.properties`.
- `startsWith(reportsDir)` сравнивает **элементы пути**, а не строки: `…/reports-evil/x.csv`
  не начинается с `…/reports`, хотя строка начинается.
- Абсолютное имя (`/etc/passwd`): `resolve` абсолютного пути возвращает его самого → не внутри → 400.
- `file.equals(reportsDir)` — имена `.` и `..`-в-ноль указывают на сам каталог → 400.

Скачивание:

```java
@GetMapping("/files/{name}")
public ResponseEntity<Resource> file(@PathVariable String name) {
    Path file = overdueReports.resolveFile(name);
    return ResponseEntity.ok()
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                    .filename(file.getFileName().toString(), StandardCharsets.UTF_8).build().toString())
            .body(new FileSystemResource(file));
}
```

`ContentDisposition.attachment().filename(name, UTF_8)` формирует оба варианта имени:
`filename="…"` и `filename*=UTF-8''…` (RFC 6266) — браузер предложит сохранить файл.

### 7.5. Обход каталогов: что происходит на самом деле

Живая проверка на встроенном Tomcat показала, что до контроллера такие запросы не доходят —
их раньше отклоняют другие слои. Все три ответа — 400, как требует методичка:

| Запрос | Кто вернул 400 | Тело ответа |
|---|---|---|
| `curl --path-as-is …/api/reports/files/../application.properties` | `StrictHttpFirewall` Spring Security (`..` в пути) → `/error` Spring Boot | JSON Boot: `{"timestamp":…,"status":400,"error":"Bad Request","path":"/api/reports/files/../application.properties"}` |
| `…/api/reports/files/..%2F..%2Fpom.xml` | сам Tomcat: закодированный `/` по умолчанию запрещён | HTML-страница Tomcat `HTTP Status 400 – Bad Request` |
| `…/api/reports/files/%2E%2E` | `StrictHttpFirewall` (закодированная точка) | JSON Boot, как в первой строке |

Без `--path-as-is` curl сам схлопывает `../` и отправляет `/api/reports/application.properties`
— это другой путь (404/401), а не обход.

Проверка `resolve` + `normalize` + `startsWith` в `OverdueReportService` — **второй рубеж**: она
защищает, даже если firewall ослабят или метод вызовут не из HTTP. Её проверяет модульный тест
`OverdueReportServiceTest.pathOutsideReportsDir_rejected` на именах `../application.properties`,
`../../pom.xml`, `..`, `.`, `/etc/passwd`, `../reports-evil/x.csv` (рядом с каталогом отчётов
специально лежит `application.properties`).

Ограничение: тело ответа от первых двух слоёв — не ProblemDetail. Для ЛР 10 («все ошибки —
ProblemDetail») можно добавить бин `RequestRejectedHandler`, пишущий ProblemDetail; страницу
Tomcat для `%2F` изменить сложнее (см. главу 14).

### 7.6. Примеры (живая проверка, cron временно «каждую минуту»)

Для проверки приложение запускалось с `APP_OVERDUE_CRON="0 * * * * *"`; в журнале в 03:31:00:
```
[   scheduling-1] k.c.l.service.OverdueReportService : Сформирован отчёт о просрочках: …/storage/reports/overdue-2026-12-05.csv
```

```bash
curl -i localhost:8080/api/reports/files -H "Authorization: Bearer $ADMIN"
```
```
HTTP/1.1 200
Content-Type: application/json

["overdue-2026-12-05.csv"]
```

```bash
curl -i localhost:8080/api/reports/files/overdue-2026-12-05.csv -H "Authorization: Bearer $ADMIN"
```
```
HTTP/1.1 200
Content-Disposition: attachment; filename="overdue-2026-12-05.csv"; filename*=UTF-8''overdue-2026-12-05.csv
Accept-Ranges: bytes
Content-Type: text/csv;charset=UTF-8
Content-Length: 44

cardNumber;fullName;title;dueOn;daysOverdue
```
(во временной БД просроченных выдач не было — только заголовок).

Нет файла → 404; без токена → 401:
```
{"detail":"Файл отчёта overdue-1999-01-01.csv не найден","instance":"/api/reports/files/overdue-1999-01-01.csv","status":404,"title":"Not Found"}
{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/reports/files","status":401,"title":"Unauthorized"}
```

### 7.7. Тесты

| Тест | Что проверяет |
|---|---|
| `OverdueReportServiceTest.scheduledRun_writesReportInLab2Format` | `generateDaily` с `Clock.fixed` пишет файл с нужным именем, заголовком и строкой (15 дней просрочки) |
| `…noReportsYet_emptyList` | каталога ещё нет — пустой список |
| `…pathOutsideReportsDir_rejected` (6 имён) | обход каталогов → `IllegalArgumentException` |
| `…missingFile_notFound` | нет файла → `NotFoundException` |
| `ReportFilesControllerTest.generatedReport_listedAndDownloadedAsAttachment` | список и скачивание: `attachment`, `text/csv`, тело |
| `…encodedTraversal_returns400` | `..%2F..%2Fpom.xml` и `..%2Fapplication.properties` → 400 |
| `…dotDotName_returns400`, `…missingFile_returns404` | имя `..` и отсутствующий файл |
| `SecurityMatrixTest` (4 строки) | аноним 401, читатель 403, библиотекарь 200, админ — 404 на несуществующий файл |

---

## 8. Задание 6. Асинхронная обработка

### 8.1. Требование

`@EnableAsync` и свой пул потоков. После загрузки обложки асинхронно (`@Async`) делается
копия шириной 200 px (`javax.imageio.ImageIO`); ответ на загрузку её не ждёт.
`GET /api/books/{isbn}/cover?size=small` — уменьшенная копия, если готова, иначе исходная.
Ошибки асинхронной обработки — в журнал, на загрузку исходного файла не влияют.

### 8.2. Файлы

- `config/BackgroundConfig.java` — `@EnableAsync`, бин `coverExecutor`
- `service/CoverThumbnailer.java` — `@Async` метод
- `service/CoverService.java` — вызов после записи; `find(isbn, small)`; удаление миниатюры
- `web/BookFilesController.java` — параметр `size`

### 8.3. Пул потоков

```java
@Bean(name = COVER_EXECUTOR)                    // "coverExecutor"
public ThreadPoolTaskExecutor coverExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(2);                // постоянно живут 2 потока
    executor.setMaxPoolSize(4);                 // до 4, когда очередь заполнена
    executor.setQueueCapacity(100);             // задачи ждут здесь, пока потоки заняты
    executor.setThreadNamePrefix("cover-");     // имена cover-1, cover-2 в журнале
    executor.setWaitForTasksToCompleteOnShutdown(true);
    executor.setAwaitTerminationSeconds(10);    // при остановке приложения доделать начатое до 10 с
    return executor;
}
```

Порядок у `ThreadPoolExecutor`: сначала заняты 2 основных потока, затем задачи копятся в
очереди (до 100), и только при полной очереди создаются потоки 3–4. Если заняты 4 потока и
очередь полна — `TaskRejectedException` у вызывающего (политика по умолчанию `AbortPolicy`).

### 8.4. Асинхронный метод

```java
@Async(BackgroundConfig.COVER_EXECUTOR)
public void createSmall(Path source, Path target, String format) {
    Path temp = null;
    try {
        BufferedImage original = ImageIO.read(source.toFile());
        if (original == null) throw new IOException("ImageIO не распознал изображение");
        int height = Math.max(1, Math.round(original.getHeight() * (float) WIDTH / original.getWidth()));
        int imageType = "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage small = new BufferedImage(WIDTH, height, imageType);
        Graphics2D g = small.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(original, 0, 0, WIDTH, height, null);
        } finally {
            g.dispose();
        }
        temp = Files.createTempFile(target.getParent(), "small-", ".tmp");
        if (!ImageIO.write(small, format, temp.toFile())) throw new IOException("Нет кодировщика ImageIO для формата " + format);
        Files.move(temp, target, REPLACE_EXISTING, ATOMIC_MOVE);
        log.info("Миниатюра обложки готова: {} ({}x{})", target.getFileName(), WIDTH, height);
    } catch (IOException | RuntimeException e) {
        log.warn("Не удалось сделать миниатюру {}: {}", source.getFileName(), e.toString());
        deleteQuietly(temp);
    }
}
```

- `@Async("coverExecutor")` — прокси кладёт вызов в очередь пула и **сразу возвращается**;
  `void` — результат вызывающему не нужен.
- `ImageIO.read` возвращает `null`, если формат не распознан (например, PNG-сигнатура, а дальше
  мусор) — это превращается в ошибку и попадает в журнал.
- Высота — пропорционально: 400×300 → 200×150; `Math.max(1, …)` — защита от нулевой высоты.
- `TYPE_INT_ARGB` для PNG (сохраняет прозрачность); для JPEG — `TYPE_INT_RGB`: кодировщик JPEG
  в `ImageIO` не пишет изображения с альфа-каналом.
- Билинейная интерполяция — сглаживание при уменьшении (без неё «лесенки»).
- `g.dispose()` в `finally` — освобождает ресурсы графического контекста.
- `ImageIO.write` возвращает `false`, если нет кодировщика для формата.
- `catch (IOException | RuntimeException e)` — любая ошибка только в журнал; исходный файл уже
  записан до вызова и не трогается; временный файл удаляется.

Вызов из `CoverService.save` стоит **после** `Files.write` оригинала — ответ 204 уходит, пока
миниатюра строится в потоке `cover-N`.

Поиск с учётом `size`:

```java
public Optional<StoredImage> find(Isbn isbn, boolean small) {
    return find(isbn).map(image -> {
        Path smallPath = small(isbn, image.type());          // covers/<ISBN>-small.png|jpg
        return small && Files.isRegularFile(smallPath) ? new StoredImage(smallPath, image.type()) : image;
    });
}
```

Миниатюра ищется **того же формата, что текущая обложка** — после замены PNG на JPEG старая
PNG-миниатюра не отдаётся (её и так удаляет `deleteFiles`).

### 8.5. Что происходит «под капотом»

| Шаг | Поток | Действие |
|---|---|---|
| 1 | `http-nio-8080-exec-1` | `PUT …/cover`: проверка книги, сигнатуры, запись `covers/9785446109606.png` |
| 2 | `http-nio-8080-exec-1` | вызов `thumbnailer.createSmall` → прокси `AsyncExecutionInterceptor` ставит задачу в очередь `coverExecutor` |
| 3 | `http-nio-8080-exec-1` | ответ `204` клиенту |
| 4 | `cover-1` | чтение, масштабирование, запись `small-….tmp`, переименование в `9785446109606-small.png` |

В живой проверке ответ 204 ушёл в 03:31:34, миниатюра готова в 03:31:35.027 (поток `cover-1`).

### 8.6. Примеры (живая проверка)

```bash
curl -s -o small.png -w '%{http_code} %{content_type} %{size_download} bytes\n' \
  'localhost:8080/api/books/9785446109606/cover?size=small'
# 200 image/png 25341 bytes
file small.png
# PNG image data, 200 x 150, 8-bit/color RGBA, non-interlaced
```
Исходный файл — `PNG image data, 400 x 300, 8-bit/color RGB` (164892 байта).

### 8.7. Тесты

| Тест | Что проверяет |
|---|---|
| `CoverThumbnailerTest.jpeg_scaledTo200pxKeepingProportions` | JPEG 1000×500 → 200×100 |
| `…png_scaledTo200px` | PNG 100×300 → 200×600 (узкий растягивается) |
| `…brokenImage_loggedOnly_originalUntouched_noLeftovers` | испорченный файл: исключения нет, оригинал не изменён, временных файлов не осталось |
| `BookFilesIntegrationTest.realPng_smallCopyBuiltAsync_andServed` | после загрузки миниатюра появляется в фоне (ожидание до 5 с), `?size=small` → 200×150, без параметра — исходные байты, DELETE удаляет и миниатюру |
| `…brokenImage_smallFallsBackToOriginal` | миниатюры нет — `?size=small` отдаёт исходный файл |

Методы `CoverThumbnailerTest` вызывают объект без прокси — синхронно, поэтому результат можно
проверить сразу; асинхронность проверяет интеграционный тест.

---

## 9. Дополнительное задание. Повторные попытки

### 9.1. Требование

Включить повторные попытки Spring Framework (`@EnableResilientMethods`), отметить
`findByIsbn` аннотацией `@Retryable`: не более 3 попыток с растущей задержкой, только для 5xx
и тайм-аутов. 404 повторно не запрашивается. Тесты клиента на `MockRestServiceServer`: успех,
404, серия 503, успех после двух ошибок.

### 9.2. Файлы

- `config/OpenLibraryConfig.java` — `@EnableResilientMethods`
- `service/OpenLibraryClient.java` — `@Retryable`, класс `ServerErrorOrTimeout`
- `application.properties` — `app.openlibrary.retry-delay`
- `src/test/java/kg/course/library/service/OpenLibraryRetryTest.java`

### 9.3. Код

```java
@Retryable(predicate = OpenLibraryClient.ServerErrorOrTimeout.class, maxRetries = 2,
        delayString = "${app.openlibrary.retry-delay}", multiplier = 2, maxDelay = 5000)
public Optional<BookDetails> findByIsbn(Isbn isbn) { … }

public static class ServerErrorOrTimeout implements MethodRetryPredicate {
    @Override
    public boolean shouldRetry(Method method, Throwable error) {
        return error instanceof ExternalServiceTimeoutException
                || error instanceof ExternalServiceException && error.getCause() instanceof HttpServerErrorException;
    }
}
```

- `@EnableResilientMethods` (Spring Framework 7, пакет `org.springframework.resilience.annotation`)
  регистрирует `RetryAnnotationBeanPostProcessor`: бины с `@Retryable` оборачиваются прокси.
- `maxRetries = 2` — **повторов** два, то есть всего не более **3 попыток**.
- `delayString = "${app.openlibrary.retry-delay}"` — первая задержка из properties (500 мс;
  в тесте — 10 мс). Строка поддерживает плейсхолдеры и формат `Duration` (`500ms`).
- `multiplier = 2` — каждая следующая задержка вдвое больше: 500 мс, затем 1 с.
- `maxDelay = 5000` — потолок задержки 5 с.
- `predicate` — решает, повторять ли **это** исключение. Повторяются:
  - `ExternalServiceTimeoutException` — тайм-аут подключения или чтения;
  - `ExternalServiceException` с причиной `HttpServerErrorException` — ответ 5xx.
  Не повторяются: другие 4xx (повтор не изменит ответ), отказ соединения/DNS (сервис недоступен,
  повтор через полсекунды почти наверняка бесполезен — допущение), и 404 — он вообще не
  исключение, а `Optional.empty()`.
- После исчерпания попыток выбрасывается последнее исключение метода — коды 502/504 не меняются.

Совместно с кэшем: исключения не кэшируются, а в кэш попадает только успешный ответ (в том
числе полученный после повторов), поэтому порядок прокси `@Cacheable` и `@Retryable` на
результат не влияет.

### 9.4. Под капотом: серия 503

```
попытка 1 → 503 → ExternalServiceException(cause=HttpServerErrorException) → предикат: true → пауза 500 мс
попытка 2 → 503 → … → пауза 1000 мс
попытка 3 → 503 → попыток больше нет → ExternalServiceException → 502 клиенту
```
В журнале три строки `Запрос к Open Library: ISBN …` — по одной на попытку.

### 9.5. Тесты

`OpenLibraryRetryTest` поднимает маленький контекст Spring (`@SpringJUnitConfig`) с
`@EnableResilientMethods` — повторы работают только через прокси, поэтому клиент — бин, а не
`new`. `MockRestServiceServer` с `ExpectedCount` проверяет **точное число запросов**:

| Тест | Сценарий | Ожидание |
|---|---|---|
| `success_singleRequest` | 200 | 1 запрос, данные |
| `notFound_notRetried` | 404 | 1 запрос, пустой `Optional` |
| `series503_threeAttemptsThenError` | 503 × 3 | ровно 3 запроса, `ExternalServiceException` с «503» |
| `successAfterTwoErrors` | 503, 502, 200 | 3 запроса, данные |
| `timeout_retried` | `SocketTimeoutException` × 3 | 3 запроса, `ExternalServiceTimeoutException` |
| `clientError400_notRetried` | 400 | 1 запрос, `ExternalServiceException` |

Живая проверка повторов не проводилась: настоящий Open Library отвечал 200/404.

---

## 10. Миграции БД

**В ЛР 7 новых миграций нет.** Счётчик просмотров живёт в памяти, обложки и отчёты — файлы в
`app.storage.dir`, блокировка строки не требует изменения схемы.

Применённые миграции (без изменений с ЛР 6):

| № | Файл | Что делает |
|---|---|---|
| V1 | `V1__init.sql` | `authors`, `books`, `book_authors`, `readers`, `loans` |
| V2 | `V2__seed.sql` | 4 книги, 5 авторов, читатели R-00001…R-00003 |
| V3 | `V3__add.sql` | доп. фича ЛР 5: `users` с ИНН |
| V4 | `V4__book_version.sql` | `books.version` |
| V5 | `V5__rename_users_to_persons.sql` | `users` → `persons` |
| V6 | `V6__auth_users.sql` | учётные записи `users`, `reader_card_seq` |
| V7 | `V7__refresh_tokens.sql` | `refresh_tokens` |

Следующий свободный номер — **V8**. Схема таблиц после ЛР 7 совпадает с ЛР 6 (диаграмма — в
`README.md`, раздел «База данных»).

Файловое хранилище (новое в ЛР 7):

```
${app.storage.dir}/                 по умолчанию ./storage (в .gitignore)
├── covers/
│   ├── 9785446109606.png           исходная обложка: <ISBN>.png | <ISBN>.jpg
│   └── 9785446109606-small.png     миниатюра 200 px (задание 6)
└── reports/
    └── overdue-2026-12-05.csv      ежедневный отчёт (задание 5)
```

---

## 11. Конфигурация

Новые параметры `application.properties`:

| Параметр | Переменная окружения | Умолчание | Смысл |
|---|---|---|---|
| `app.openlibrary.base-url` | — | `https://openlibrary.org` | базовый адрес Open Library |
| `app.openlibrary.connect-timeout` | — | `2s` | тайм-аут подключения |
| `app.openlibrary.read-timeout` | — | `3s` | тайм-аут чтения ответа |
| `app.openlibrary.cache-ttl` | — | `10m` | время жизни записи кэша Caffeine |
| `app.openlibrary.batch-timeout` | — | `5s` | `orTimeout` пакетного запроса |
| `app.openlibrary.retry-delay` | `APP_OPENLIBRARY_RETRY_DELAY` | `500ms` | первая задержка перед повтором (далее ×2) |
| `app.storage.dir` | `APP_STORAGE_DIR` | `./storage` | каталог обложек и отчётов (вне ресурсов) |
| `spring.servlet.multipart.max-file-size` | — | `2MB` | предел файла (больше — 413) |
| `spring.servlet.multipart.max-request-size` | — | `3MB` | предел всего multipart-запроса |
| `server.tomcat.max-swallow-size` | — | `10MB` | сколько Tomcat дочитывает отклонённого тела (без этого вместо 413 обрыв) |
| `app.reports.overdue-cron` | `APP_OVERDUE_CRON` | `0 0 8 * * *` | расписание отчёта (cron Spring, 6 полей) |

Параметры ЛР 3–6 (`DB_PORT`, `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`,
`app.jwt.*`) не менялись. Все `app.*` читаются через `@Value`; в ЛР 9 их нужно перевести в
`AppProperties` (`@ConfigurationProperties(prefix = "app")`).

Каталог `./storage` относителен к **рабочему каталогу процесса**: при `mvn spring-boot:run` из
`library/` это `library/storage`. Для запуска из IDEA или jar из другого места задайте
`APP_STORAGE_DIR` абсолютным путём.

---

## 12. Тесты

### 12.1. Запуск

```bash
export JAVA_HOME=/home/atambek/.jdks/ms-21.0.12.1
mvn clean verify        # нужен Docker: Testcontainers поднимает postgres:17
```

Результат последнего прогона (2026-12-05):

```
[INFO] Tests run: 245, Failures: 0, Errors: 0, Skipped: 0
[INFO] All coverage checks have been met.
[INFO] BUILD SUCCESS
```

Предупреждений компилятора (`[WARNING]` в выводе Maven) — 0.

### 12.2. Все тестовые классы

Жирным — новые или изменённые в ЛР 7.

| Класс | Вид | Тестов | Что проверяет |
|---|---|---:|---|
| **`service/OpenLibraryClientTest`** | unit + `MockRestServiceServer` | 7 | разбор ответа, 404, 503, тайм-аут, отказ соединения, нечитаемое тело (HTML, битый JSON) → 502 |
| **`service/OpenLibraryCacheTest`** | `@SpringJUnitConfig` + Caffeine | 1 | повтор и повторный 404 — из кэша |
| **`service/OpenLibraryRetryTest`** | `@SpringJUnitConfig` + `@EnableResilientMethods` | 6 | число попыток: успех, 404, 503×3, 503-502-200, тайм-аут×3, 400 |
| **`service/BookDetailsServiceTest`** | unit + Mockito | 3 | параллельно vs последовательно, отказ одного, тайм-аут одного |
| **`web/BookDetailsControllerTest`** | `@WebMvcTest` | 7 | 200/404/502/504, пакет без токена, валидация пакета |
| **`service/ViewCounterRaceTest`** | unit, 50 потоков | 3 | гонка `HashMap` (< 1000), `ConcurrentHashMap` (= 1000), снимок |
| **`LastCopyRaceTest`** | `@SpringBootTest` + Testcontainers | 1 | ≤ 1 выдачи последнего экземпляра, 10 раундов |
| **`service/CoverServiceTest`** | unit | 3 | сигнатуры PNG/JPEG/прочее |
| **`service/CoverThumbnailerTest`** | unit | 4 | масштабирование JPEG/PNG, испорченный файл, PNG с заголовком 20000×20000 не распаковывается |
| **`BookFilesIntegrationTest`** | `@SpringBootTest(RANDOM_PORT)` + Testcontainers | 8 | обложки, 415, 404, 413 на Tomcat, импорт, миниатюра в фоне, откат на исходник, удаление книги удаляет обложку |
| **`service/OverdueReportServiceTest`** | unit + `@TempDir` | 9 | формат отчёта, список, 6 вариантов обхода каталогов, нет файла |
| **`web/ReportFilesControllerTest`** | `@WebMvcTest` + настоящий сервис | 4 | список и скачивание, `%2F`-обход, `..`, 404 |
| **`security/SecurityMatrixTest`** | `@ParameterizedTest` + `@CsvSource` | 61 | матрица «роль — эндпоинт — код» (+11 строк ЛР 7) |
| **`LibraryServiceTest`** | unit + Mockito | 14 | бизнес-правила выдачи (мок `findByIsbnForUpdate`) |
| **`web/BookControllerTest`** | `@WebMvcTest` | 10 | контроллер книг (`@MockitoBean ViewCounter`) |
| `repository/RepositoryTest` | `@DataJpaTest` + Testcontainers | 20 | репозитории, 7 миграций |
| `LibraryApiIntegrationTest` | `@SpringBootTest` + Testcontainers | 24 | сценарии REST ЛР 3–5 |
| `entity/EntitiesValidationTest` | unit | 20 | инварианты сущностей |
| `LibraryLab2Test`, `LibraryTest` | unit | 8 + 5 | классы ЛР 1–2 |
| `security/AuthIntegrationTest` | `@SpringBootTest` + JWT | 22 | вход, токены, 401/403, refresh/logout |
| `security/JwtRolesConverterTest` | unit | 1 | `roles` → `ROLE_*` |
| `security/AdminInitializerTest` | unit + Mockito | 4 | администратор при старте |
| **Итого** | | **245** | было 178 в ЛР 6, +67 |

### 12.3. Покрытие JaCoCo

Порог `pom.xml`: инструкции ≥ 60 % и ветви ≥ 60 % (исключены DTO, исключения, `config/*`,
`LibraryApplication`). Отчёт: `target/site/jacoco/index.html`.

| Пакет | Строки | Инструкции |
|---|---:|---:|
| `kg.course.library` | 68,8 % | 69,0 % |
| `kg.course.library.entity` | 92,8 % | 91,3 % |
| `kg.course.library.repository` | 98,8 % | 99,7 % |
| `kg.course.library.service` | 90,4 % | 92,4 % |
| `kg.course.library.web` | 92,0 % | 89,6 % |
| **Всего** | **84,8 %** (1103/1301) | **84,3 %** |

Ветви — 72,2 %. Новые классы ЛР 7 по строкам: `OpenLibraryClient`, `ViewCounter`,
`BookDetailsController`, `BookFilesController` — 100 %; `ReportController` 94,4 %;
`BookDetailsService`, `OverdueReportService` 90,9 %; `CoverService` 90,7 %;
`BookImportService` 82,1 %; `CoverThumbnailer` 80,0 % (не покрыты ветки «нет кодировщика» и
ошибка удаления временного файла).

---

## 13. Запуск с нуля

```bash
git clone git@github.com:Atambek07/JAVA_LAB_7.git && cd JAVA_LAB_7
export JAVA_HOME=/home/atambek/.jdks/ms-21.0.12.1     # любой JDK 21
export DB_PASSWORD='<пароль БД>'
export JWT_SECRET="$(openssl rand -base64 48)"
export ADMIN_USERNAME=admin
export ADMIN_PASSWORD='<≥ 8 символов, буквы и цифры>'
# необязательно: export APP_STORAGE_DIR=/abs/path/storage  APP_OVERDUE_CRON='0 * * * * *'
docker compose up -d                                   # PostgreSQL 17 на ${DB_PORT:-6767}
mvn clean verify                                       # 245 тестов, BUILD SUCCESS
mvn spring-boot:run                                    # http://localhost:8080
```

| Что | Адрес |
|---|---|
| REST API | `http://localhost:8080/api/...` |
| Swagger UI | `http://localhost:8080/swagger-ui.html` |
| OpenAPI JSON | `http://localhost:8080/v3/api-docs` |
| Файлы приложения | `./storage/covers`, `./storage/reports` |

Если `openlibrary.org` не разрешается локальным DNS (так было на этом компьютере), JVM можно
запустить с собственным файлом хостов, не трогая `/etc/hosts`:

```bash
printf '207.241.239.14 openlibrary.org\n127.0.0.1 localhost\n' > /tmp/ol-hosts
java -Djdk.net.hosts.file=/tmp/ol-hosts -jar target/library-1.0-SNAPSHOT.jar
```

Полный пошаговый сценарий проверки всех заданий — в `README.md` (раздел «Сценарий проверки лабы»).

---

## 14. Известные ограничения, проблемы и долги

После ревью `/critique` (2026-12-05, коммит `cf26d91`) исправлено: нечитаемое тело ответа Open Library → 502 (было 500), `@Cacheable(sync = true)`, защита миниатюры от «бомбы распаковки» (> 25 Мп не декодируется), устаревшая миниатюра не перезаписывает новую, переполненный пул миниатюр не ломает загрузку, удаление книги удаляет её обложку.

| # | Что | Почему так / что делать |
|---|---|---|
| 1 | Обход каталогов на настоящем Tomcat отклоняется firewall Spring Security и самим Tomcat — тело ответа **не ProblemDetail** (JSON Boot или HTML Tomcat) | код 400 соответствует методичке; для ЛР 10 добавить бин `RequestRejectedHandler`, пишущий ProblemDetail; страницу Tomcat для `%2F` можно заменить через `ErrorReportValve` |
| 2 | Повторы при тайм-аутах: одиночный `GET …/details` к «висящему» сервису длится до ≈ 3 × (2 с подключение + 3 с чтение) + 0,5 с + 1 с ≈ 16,5 с; в пакете `orTimeout` (5 с) отвечает клиенту, но задача продолжает повторы в фоне | следствие требований (тайм-ауты и 3 попытки); можно ограничить `timeout` у `@Retryable` |
| 3 | В пакете `orTimeout` (5 с) не прерывает запрос: опоздавший виртуальный поток дорабатывает в фоне (с повторами — дольше) | клиенту уже ушла ошибка тайм-аута; ресурс — один виртуальный поток |
| 4 | Счётчик просмотров в памяти: обнуляется при перезапуске и не общий для нескольких экземпляров | требование методички — компонент на `Map`; для ЛР 9 с одним контейнером достаточно |
| 5 | Миниатюра от предыдущей загрузки того же формата видна, пока не готова новая | запоздавшая задача старой загрузки свою миниатюру не записывает (сверка времени изменения исходника, после `/critique`) |
| 6 | Отчёт пишется по часовому поясу JVM; если приложение не работало в 08:00, отчёт за день не создаётся (пропущенные запуски cron не догоняются) | для ЛР 9: задать `TZ` в контейнере |
| 7 | Отказ соединения/DNS не повторяется | допущение (глава 2.4) |
| 8 | Обложку можно загрузить только для книги из каталога; при удалении книги файл обложки остаётся | удаление книги в ЛР 7 не менялось; можно добавить очистку при `DELETE /api/books/{isbn}` |
| 9 | `JwtService` использует `Instant.now()`, а не бин `Clock` | намеренно с ЛР 6 (иначе токены в тестах «просрочены») |
| 10 | В истории есть коммит `d28633b`, после которого модульные тесты `LibraryServiceTest` падали (мокали старый метод) | исправлено следующим коммитом `1dec491`; force-push запрещён правилами проекта |
| 11 | Значения `app.*` читаются через `@Value` | ЛР 9: `AppProperties` с проверками |
| 12 | Нет Maven Wrapper | нужен к ЛР 9 (Dockerfile) |
| 14 | `ViewCounterRaceTest.hashMap_losesIncrements` ждёт, что гонка проявится за 20 раундов; на машине с 1 CPU потоки могут не пересечься и тест упадёт | демонстрационный тест; на 4+ CPU гонка видна с первого раунда (890–908 из 1000) |
| 15 | Открытый пакетный запрос при недоступном Open Library даёт до 20 × 3 исходящих запросов (ошибки не кэшируются) | решение пользователя открыть batch всем; смягчение — `@ConcurrencyLimit` или короткий кэш ошибок |
| 13 | Ручная проверка повторов `@Retryable` и ответов 502/504 на настоящем сервисе не проводилась | Open Library отвечал 200/404; поведение подтверждено тестами |
