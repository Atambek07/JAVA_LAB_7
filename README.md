# ЛР 7 — Внешние сервисы, многопоточность, файлы и фоновые задачи

**Курс Java** · Кыргызский государственный технический университет им. И. Раззакова

![Java 21](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot 4.1.2](https://img.shields.io/badge/Spring%20Boot-4.1.2-6DB33F?logo=springboot)
![Spring Security 7.1.2](https://img.shields.io/badge/Spring%20Security-7.1.2-6DB33F?logo=springsecurity)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql)
![Tests 245](https://img.shields.io/badge/tests-245%20passed-brightgreen)
![Coverage 84.8%](https://img.shields.io/badge/coverage-84.8%25-brightgreen)

## Содержание

1. [О проекте](#о-проекте)
2. [Что нового в ЛР 7](#что-нового-в-лр-7)
3. [Все возможности системы](#все-возможности-системы)
4. [Технологии и версии](#технологии-и-версии)
5. [Архитектура](#архитектура)
6. [Структура проекта](#структура-проекта)
7. [База данных и файлы](#база-данных-и-файлы)
8. [Требования к окружению](#требования-к-окружению)
9. [Запуск с нуля — пошагово](#запуск-с-нуля--пошагово)
10. [Переменные окружения и конфигурация](#переменные-окружения-и-конфигурация)
11. [Адреса](#адреса)
12. [Роли и права доступа](#роли-и-права-доступа)
13. [API](#api)
14. [Формат ошибок](#формат-ошибок)
15. [Тесты](#тесты)
16. [Сценарий проверки лабы](#сценарий-проверки-лабы)
17. [Решение проблем](#решение-проблем)
18. [Документация](#документация)
19. [История лаб](#история-лаб)
20. [Автор](#автор)

---

## О проекте

**«Библиотека»** — REST API для учёта каталога книг, читателей и выдач: выдача и возврат
книг с проверкой бизнес-правил (лимит книг по категории читателя, просрочки, свободные
экземпляры), поиск с пагинацией, отчёты, учётные записи с ролями и JWT. С ЛР 7 — сведения о
книгах из Open Library, обложки, импорт каталога, ежедневные отчёты-файлы.

**Цель ЛР 7** (из методички): научиться обращаться к внешним HTTP-сервисам с помощью
`RestClient` и обрабатывать их отказы; освоить кэширование результатов; изучить средства
параллельного выполнения задач (`CompletableFuture`, виртуальные потоки); научиться выявлять и
устранять состояние гонки; освоить загрузку и выдачу файлов с защитой от обхода каталогов;
научиться выполнять задачи по расписанию и асинхронно.

**Место в цепочке:** основано на ЛР 6 ([`JAVA_LAB_6`](https://github.com/Atambek07/JAVA_LAB_6)),
следующая — ЛР 8 (веб-интерфейс Thymeleaf + HTMX, WebSocket).

## Что нового в ЛР 7

| Задание | Что сделано | Где в коде | Как проверить |
|---|---|---|---|
| 1. Внешний сервис | `RestClient` (подключение 2 с, чтение 3 с), `OpenLibraryClient.findByIsbn` → `BookDetails`, `GET /api/books/{isbn}/details` (200 / 404 / 404 / 502 / 504), кэш Caffeine 10 мин | `config/OpenLibraryConfig.java`, `service/OpenLibraryClient.java`, `service/BookDetailsService.java`, `web/BookDetailsController.java` | `OpenLibraryClientTest`, `OpenLibraryCacheTest`, `BookDetailsControllerTest`; повторный запрос — одна строка «Запрос к Open Library» в журнале |
| 2. Параллельные запросы | `POST /api/books/details/batch` (≤ 20 ISBN), `CompletableFuture.supplyAsync` на виртуальных потоках, `orTimeout` 5 с, замер в журнал | `BookDetailsService.detailsBatch/detailsSequential`, `web/BatchDetailsRequest.java` | `BookDetailsServiceTest` (10 × 200 мс: ≥ 2000 мс против < 1000 мс) |
| 3. Состояние гонки | `ViewCounter`: `HashMap` (890 из 1000) → `ConcurrentHashMap.merge` (1000); `GET /api/reports/views`; выдача последнего экземпляра под `@Lock(PESSIMISTIC_WRITE)` | `service/ViewCounter.java`, `repository/BookRepository.findByIsbnForUpdate`, `LibraryService.lockBook` | `ViewCounterRaceTest`, `LastCopyRaceTest` (PostgreSQL в Testcontainers) |
| 4. Файлы | `PUT/GET/DELETE /api/books/{isbn}/cover`: PNG/JPEG по первым байтам (иначе 415), ≤ 2 МБ (413 ProblemDetail), каталог `app.storage.dir`, имя = ISBN; `POST /api/books/import` (CSV ЛР 2) | `service/CoverService.java`, `service/BookImportService.java`, `web/BookFilesController.java` | `BookFilesIntegrationTest`, `CoverServiceTest` |
| 5. Расписание | `@EnableScheduling`, ежедневный `reports/overdue-ГГГГ-ММ-ДД.csv` (cron 08:00), `GET /api/reports/files`, `GET /api/reports/files/{name}` (attachment), обход каталогов → 400 | `config/BackgroundConfig.java`, `service/OverdueReportService.java`, `web/ReportController.java` | `OverdueReportServiceTest`, `ReportFilesControllerTest` |
| 6. Асинхронность | `@EnableAsync` + пул `coverExecutor`; после загрузки `@Async` строит миниатюру 200 px (`ImageIO`); `GET …/cover?size=small` | `service/CoverThumbnailer.java`, `CoverService.find(isbn, small)` | `CoverThumbnailerTest`, `BookFilesIntegrationTest.realPng_smallCopyBuiltAsync_andServed` |
| **Доп. задание** | `@EnableResilientMethods` + `@Retryable` на `findByIsbn`: ≤ 3 попыток, задержка 500 мс ×2, только 5xx и тайм-ауты; 404 не повторяется | `OpenLibraryClient.ServerErrorOrTimeout`, `OpenLibraryConfig` | `OpenLibraryRetryTest` (`MockRestServiceServer`: успех, 404, серия 503, успех после двух ошибок, тайм-ауты, 400) |

Изменения контракта: новые эндпоинты (выше); `POST /api/books/details/batch` открыт всем
(только читает данные — решение пользователя). Старые пути, форматы и коды ЛР 3–6 не менялись.

## Все возможности системы

**ЛР 1–2 — основы Java, коллекции, файлы:** доменные классы (книга, журнал, читатель,
выдача), `Isbn` с проверкой формата (ISBN-10/13, дефисы и пробелы убираются), категории
читателей с лимитами и сроками, импорт каталога из CSV, отчёты (`Library`, `LibraryReports`,
`BookCsvImporter`, `ReportWriter`).

**ЛР 3 — REST API:** CRUD книг, регистрация читателей, выдача и возврат книг, DTO и
валидация, ошибки в формате ProblemDetail (RFC 9457), Swagger UI.

**ЛР 4 — PostgreSQL и JPA:** схема и начальные данные через Flyway, сущности JPA, Spring
Data репозитории, отчёты через `JdbcClient`, транзакции, пакетная выдача с полным откатом.

**ЛР 5 — поиск, пагинация, тесты:** пагинация и сортировка (`PageResponse`), динамический
поиск книг и выдач (`Specification`), оптимистическая блокировка (`@Version`), тесты
Mockito / `@WebMvcTest` / `@DataJpaTest` / Testcontainers, JaCoCo ≥ 60 %; доп. фича — персоны с ИНН.

**ЛР 6 — безопасность:** учётные записи и роли, BCrypt, JWT, refresh-токены, правила
доступа по URL и методам, читатель видит только свои данные, 401/403 в ProblemDetail.

**ЛР 7 — интеграция и многопоточность:** сведения о книгах из Open Library с тайм-аутами,
кэшем и повторными попытками; параллельный пакетный запрос на виртуальных потоках; счётчик
просмотров без гонок; пессимистическая блокировка выдачи; обложки PNG/JPEG с миниатюрами в
фоне; импорт каталога из CSV; ежедневный отчёт о просрочках и его безопасное скачивание.

## Технологии и версии

Версии — из `mvn dependency:list` собранного проекта.

| Компонент | Версия | Зачем |
|---|---|---|
| Java | 21 | язык, records, виртуальные потоки |
| Spring Boot (`spring-boot-starter-web`) | 4.1.2 | REST API, встроенный Tomcat 11.0.27, `RestClient` (Spring Framework 7.0.10) |
| `spring-boot-starter-validation` | 4.1.2 | Jakarta Bean Validation для DTO |
| `spring-boot-starter-data-jpa` | 4.1.2 | Spring Data JPA + Hibernate 7.4.13.Final |
| `spring-boot-starter-flyway` + `flyway-database-postgresql` | Flyway 11.10.1 | миграции схемы |
| `postgresql` (JDBC) | 42.7.14 | драйвер PostgreSQL 17 |
| `springdoc-openapi-starter-webmvc-ui` | 3.1.1 | OpenAPI и Swagger UI |
| `spring-boot-starter-security` | Spring Security 7.1.2 | фильтры безопасности, BCrypt, `@PreAuthorize` |
| `spring-boot-starter-oauth2-resource-server` | 7.1.2, Nimbus JOSE+JWT 10.9.1 | выпуск и проверка JWT |
| **`spring-boot-starter-cache`** (ЛР 7) | 4.1.2 | `@EnableCaching`, `@Cacheable` |
| **`com.github.ben-manes.caffeine:caffeine`** (ЛР 7) | 3.2.4 | кэш в памяти с TTL 10 мин |
| `spring-context` (в составе Boot) | 7.0.10 | `@Scheduled`, `@Async`, `@Retryable`, `@EnableResilientMethods` |
| `spring-boot-starter-webmvc-test` (test) | 4.1.2 | MockMvc, JUnit 6.0.3, AssertJ, Mockito, `MockRestServiceServer` |
| `spring-boot-starter-data-jpa-test` (test) | 4.1.2 | `@DataJpaTest` |
| `spring-boot-starter-security-test` (test) | 7.1.2 | `jwt()`, `@WithMockUser` |
| `spring-boot-testcontainers`, `testcontainers-postgresql`, `testcontainers-junit-jupiter` (test) | Testcontainers 2.0.5 | PostgreSQL 17 в контейнере для тестов |
| `jacoco-maven-plugin` | 0.8.12 | покрытие, порог 60 % |
| PostgreSQL (Docker) | 17 | база данных |
| Open Library API | — | внешний сервис `https://openlibrary.org/isbn/{isbn}.json` |

## Архитектура

```mermaid
flowchart TD
    C[Клиент: curl / Swagger UI] -->|HTTP + Bearer JWT| F
    subgraph F[Spring Security FilterChain]
        F1[JwtDecoder: подпись HS256, exp] --> F2[роли → ROLE_*] --> F3[правила по URL]
    end
    F -->|401 / 403| E[ApiExceptionHandler<br/>ProblemDetail]
    F3 --> W[web: контроллеры + @Valid DTO]
    W --> S[service: LibraryService, BookDetailsService,<br/>CoverService, BookImportService, OverdueReportService]
    S --> R[repository: Spring Data JPA, JdbcClient] --> DB[(PostgreSQL 17)]
    S -->|@Cacheable → @Retryable| OL[OpenLibraryClient] -->|RestClient 2 с / 3 с| EXT[(openlibrary.org)]
    S -->|supplyAsync| VT[виртуальные потоки] --> OL
    S -->|@Async coverExecutor| TH[CoverThumbnailer]
    SCH[планировщик] -->|@Scheduled 08:00| S
    S --> FS[(app.storage.dir<br/>covers/ reports/)]
    TH --> FS
    W -.ошибки.-> E
    S -.ошибки.-> E
```

Путь запроса: фильтры безопасности (токен → роли → правило URL) → контроллер → валидация
DTO (`@Valid`) → сервис (проверка роли `@PreAuthorize`, затем транзакция; для выдачи —
блокировка строки книги) → репозиторий → БД / внешний сервис через кэш и повторы / файлы.
Любая ошибка превращается в ProblemDetail в `ApiExceptionHandler` (502/504 — сбои Open
Library, 413/415 — файлы). Фоновые потоки: виртуальные (пакетный запрос), `cover-N`
(миниатюры), `scheduling-1` (отчёт).

| Пакет | Назначение |
|---|---|
| `kg.course.library` | `LibraryApplication`, `LibraryService`, `PersonService`, исключения, классы ЛР 1–2 |
| `kg.course.library.config` | `SecurityConfig`, `OpenApiConfig`, `LibraryConfig` (`Clock`), `OpenLibraryConfig` (RestClient, виртуальные потоки, кэш, повторы), `BackgroundConfig` (расписание, `@Async`-пул) |
| `kg.course.library.entity` | JPA-сущности: `Book`, `Author`, `Reader`, `Loan`, `Person`, `User`, `Role`, `RefreshToken` |
| `kg.course.library.repository` | Spring Data репозитории, `Specification`, `ReportRepository` (`JdbcClient`) |
| `kg.course.library.service` | безопасность ЛР 6 + ЛР 7: `OpenLibraryClient`, `BookDetailsService`, `ViewCounter`, `CoverService`, `CoverThumbnailer`, `BookImportService`, `OverdueReportService` |
| `kg.course.library.web` | контроллеры, DTO, `ApiExceptionHandler` |

## Структура проекта

```
library/
├── pom.xml                         # зависимости, JaCoCo, тестовые env для surefire
├── compose.yaml                    # PostgreSQL 17 (контейнер library-postgres, порт ${DB_PORT:-6767})
├── books.csv                       # каталог для импорта (ЛР 2, подходит для POST /api/books/import)
├── README.md
├── docs/lab3 … lab7/               # документация по лабам
├── storage/                        # создаётся при работе: covers/, reports/ (в .gitignore)
└── src/
    ├── main/java/kg/course/library/
    │   ├── LibraryService.java     # книги, читатели, выдачи; блокировка строки при выдаче
    │   ├── PersonService.java      # CRUD персон с ИНН (только ADMIN)
    │   ├── config/                 # Security, OpenApi, Library (Clock), OpenLibrary, Background
    │   ├── entity/                 # JPA-сущности
    │   ├── repository/             # репозитории и спецификации
    │   ├── service/                # JWT (ЛР 6); Open Library, файлы, отчёты, счётчик (ЛР 7)
    │   └── web/                    # REST-контроллеры, DTO, обработчик ошибок
    ├── main/resources/
    │   ├── application.properties  # БД, JPA, JWT, Open Library, файлы, cron (секреты — из env)
    │   └── db/migration/V1…V7      # миграции Flyway
    └── test/java/kg/course/library/
        ├── service/                # Open Library (клиент, кэш, повторы), пакет, гонка, обложки, отчёт
        ├── security/               # SecurityMatrixTest, AuthIntegrationTest, …
        ├── web/                    # BookControllerTest, BookDetailsControllerTest, ReportFilesControllerTest
        ├── repository/             # RepositoryTest (@DataJpaTest)
        ├── entity/                 # EntitiesValidationTest
        └── *.java                  # LastCopyRaceTest, BookFilesIntegrationTest, LibraryServiceTest, …
```

## База данных и файлы

```mermaid
erDiagram
    authors ||--o{ book_authors : ""
    books ||--o{ book_authors : ""
    books ||--o{ loans : ""
    readers ||--o{ loans : ""
    readers |o--o| users : "card_number"
    users ||--o{ refresh_tokens : ""
    authors { bigint id PK "identity"
              varchar name UK }
    books { varchar isbn PK "13 цифр"
            varchar title
            int year "CHECK >= 1450"
            int copies "CHECK >= 1"
            int version "@Version" }
    book_authors { varchar book_isbn PK,FK "ON DELETE CASCADE"
                   bigint author_id PK,FK }
    readers { varchar card_number PK "R-00000"
              varchar full_name
              varchar category "STUDENT|TEACHER|GUEST" }
    loans { bigint id PK
            varchar book_isbn FK
            varchar card_number FK
            date issued_on
            date due_on "CHECK >= issued_on"
            date returned_on "NULL = на руках" }
    users { bigint id PK
            varchar username UK "≤ 50"
            varchar password_hash "BCrypt"
            varchar role "READER|LIBRARIAN|ADMIN"
            varchar card_number UK,FK "только у READER"
            boolean enabled }
    refresh_tokens { bigint id PK
                     bigint user_id FK "ON DELETE CASCADE"
                     varchar token_hash UK "SHA-256 hex"
                     timestamptz expires_at }
    persons { bigint id PK
              varchar name
              int age
              bigint inn UK "14 цифр" }
```

Ограничение `users`: `CHECK ((role = 'READER') = (card_number IS NOT NULL))`. Последовательность
`reader_card_seq` выдаёт номера билетов. При выдаче строка `books` блокируется
(`SELECT … FOR NO KEY UPDATE`) до конца транзакции.

| Миграция | Лаба | Что делает |
|---|---|---|
| `V1__init.sql` | 4 | `authors`, `books`, `book_authors`, `readers`, `loans`, индексы выдач |
| `V2__seed.sql` | 4 | 4 книги, 5 авторов, читатели R-00001…R-00003 |
| `V3__add.sql` | 5 | доп. фича: таблица `users` с ИНН + 2 записи |
| `V4__book_version.sql` | 5 | `books.version` для оптимистической блокировки |
| `V5__rename_users_to_persons.sql` | 6 | `users` → `persons` |
| `V6__auth_users.sql` | 6 | учётные записи `users`, `reader_card_seq` |
| `V7__refresh_tokens.sql` | 6 | `refresh_tokens` |

В ЛР 7 миграций нет. Следующий свободный номер — **V8**.

**Файлы (ЛР 7)** — в каталоге `app.storage.dir` (по умолчанию `./storage`):

```
storage/
├── covers/<ISBN>.png | <ISBN>.jpg          исходная обложка
├── covers/<ISBN>-small.png | .jpg          миниатюра шириной 200 px
└── reports/overdue-ГГГГ-ММ-ДД.csv          cardNumber;fullName;title;dueOn;daysOverdue
```

## Требования к окружению

| Что | Проверка |
|---|---|
| JDK 21 | `java -version` → `21…` |
| Maven 3.8+ (wrapper в проекте нет) | `mvn -v` |
| Docker + Docker Compose | `docker --version`, `docker compose version` |
| Docker без sudo (для Testcontainers) | `docker ps` выполняется без ошибки прав |
| Доступ к `openlibrary.org` (только для `…/details`; тестам не нужен) | `curl -sI https://openlibrary.org/isbn/9780134685991.json` → `302` |
| `curl`, `jq`, `file` (для примеров) | `curl --version`, `jq --version` |

## Запуск с нуля — пошагово

**1. Клонировать**

```bash
git clone git@github.com:Atambek07/JAVA_LAB_7.git
cd JAVA_LAB_7
```

**2. Переменные окружения** (значения придумайте сами, в файлы не записывайте)

```bash
export DB_PASSWORD='<пароль БД>'
export JWT_SECRET="$(openssl rand -base64 48)"      # не короче 32 байт
export ADMIN_USERNAME=admin
export ADMIN_PASSWORD='<≥ 8 символов, буквы и цифры, ≤ 72 байт>'
# необязательно:
# export DB_PORT=5433                               # если порт 6767 занят
# export APP_STORAGE_DIR="$PWD/storage"             # каталог обложек и отчётов
# export APP_OVERDUE_CRON='0 * * * * *'             # отчёт каждую минуту — для проверки
```

**3. Поднять PostgreSQL**

```bash
docker compose up -d
docker compose ps        # ожидается: library-postgres … Up … (healthy)
```

**4. Проверить БД**

```bash
docker exec library-postgres pg_isready -U library -d library
# ожидается: /var/run/postgresql:5432 - accepting connections
```

**5. Тесты и покрытие** (Testcontainers поднимет свой PostgreSQL; Open Library не вызывается)

```bash
mvn clean verify
# ожидается: Tests run: 245, Failures: 0 … All coverage checks have been met … BUILD SUCCESS
```

**6. Запуск приложения**

```bash
mvn spring-boot:run
# в логе: Successfully applied 7 migrations (на пустой БД) … Started LibraryApplication
```

В IntelliJ IDEA: открыть папку `library/`, Run → `LibraryApplication`, в Run Configuration →
Environment variables указать `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`
(и при желании `APP_STORAGE_DIR` абсолютным путём).

**7. Проверить, что всё поднялось**

```bash
curl -s 'localhost:8080/api/books?size=1' | jq .totalElements     # ожидается: 4
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/readers # ожидается: 401 (без токена)
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/books/9785446109606/cover   # 404 — обложки ещё нет
```

## Переменные окружения и конфигурация

| Переменная / параметр | Обязательна | Умолчание | Смысл |
|---|---|---|---|
| `DB_PORT` | нет | `6767` | порт PostgreSQL на хосте (`compose.yaml` и `spring.datasource.url`) |
| `DB_PASSWORD` | нет | значение из ЛР 4 | пароль пользователя `library` в PostgreSQL |
| `JWT_SECRET` → `app.jwt.secret` | **да** | — | ключ HMAC SHA-256 для JWT, ≥ 32 байт |
| `ADMIN_USERNAME` → `app.admin.username` | **да** | — | имя администратора, создаваемого при старте |
| `ADMIN_PASSWORD` → `app.admin.password` | **да** | — | пароль администратора (в БД — BCrypt-хеш) |
| `app.jwt.access-ttl` / `app.jwt.refresh-ttl` | — | `15m` / `7d` | время жизни токенов |
| `app.openlibrary.base-url` | — | `https://openlibrary.org` | адрес Open Library |
| `app.openlibrary.connect-timeout` / `read-timeout` | — | `2s` / `3s` | тайм-ауты подключения и чтения |
| `app.openlibrary.cache-ttl` | — | `10m` | время жизни записи кэша |
| `app.openlibrary.batch-timeout` | — | `5s` | предел ожидания пакетного запроса |
| `APP_OPENLIBRARY_RETRY_DELAY` → `app.openlibrary.retry-delay` | нет | `500ms` | первая задержка перед повтором (далее ×2, всего ≤ 3 попыток) |
| `APP_STORAGE_DIR` → `app.storage.dir` | нет | `./storage` | каталог обложек и отчётов (относительно рабочего каталога процесса) |
| `spring.servlet.multipart.max-file-size` / `max-request-size` | — | `2MB` / `3MB` | предел загрузки (больше — 413) |
| `server.tomcat.max-swallow-size` | — | `10MB` | Tomcat дочитывает тело отклонённого запроса — клиент получает 413, а не обрыв |
| `APP_OVERDUE_CRON` → `app.reports.overdue-cron` | нет | `0 0 8 * * *` | расписание отчёта (cron Spring: сек мин час день месяц день_недели) |
| `spring.jpa.hibernate.ddl-auto` | — | `validate` | схему меняет только Flyway |
| `spring.jpa.show-sql` | — | `true` | SQL в логе (видно `for no key update` при выдаче) |

Профилей Spring пока нет (появятся в ЛР 9).

## Адреса

| Что | Адрес |
|---|---|
| REST API | <http://localhost:8080/api/...> |
| Swagger UI | <http://localhost:8080/swagger-ui.html> |
| OpenAPI JSON | <http://localhost:8080/v3/api-docs> |
| Обложка книги | `http://localhost:8080/api/books/{isbn}/cover` (`?size=small` — миниатюра) |
| Файлы отчётов | на диске `./storage/reports/`; по API — `/api/reports/files` |
| Внешний сервис | `https://openlibrary.org/isbn/{isbn}.json` |

Веб-страниц, Actuator и WebSocket в ЛР 7 нет (ЛР 8 и ЛР 9).

## Роли и права доступа

| Запрос | Аноним | READER | LIBRARIAN | ADMIN |
|---|:-:|:-:|:-:|:-:|
| `POST /api/auth/register`, `/login`, `/refresh` | ✅ | ✅ | ✅ | ✅ |
| `POST /api/auth/logout` | 401 | ✅ | ✅ | ✅ |
| Swagger UI, `/v3/api-docs/**` | ✅ | ✅ | ✅ | ✅ |
| `GET /api/books/**` (в т. ч. `…/details`, `…/cover`) | ✅ | ✅ | ✅ | ✅ |
| `POST /api/books/details/batch` | ✅ | ✅ | ✅ | ✅ |
| `POST/PUT/DELETE /api/books/**` (в т. ч. обложки, импорт) | 401 | 403 | ✅ | ✅ |
| `/api/readers/**` | 401 | 403 | ✅ | ✅ |
| `GET /api/loans/{id}` | 401 | только своя | ✅ | ✅ |
| остальные `/api/loans/**` | 401 | 403 | ✅ | ✅ |
| `/api/reports/**` (в т. ч. `/views`, `/files/**`) | 401 | 403 | ✅ | ✅ |
| `/api/admin/**`, `/api/persons/**` | 401 | 403 | 403 | ✅ |
| `/api/me/**` | 401 | ✅ | 403 | 403 |
| остальные пути | 401 | ✅ (404, если пути нет) | ✅ | ✅ |

**Учётные записи.** Готовых демо-учёток в БД нет:

- администратор создаётся при старте из `ADMIN_USERNAME` / `ADMIN_PASSWORD`;
- читатель регистрируется сам: `POST /api/auth/register`;
- библиотекаря создаёт администратор: `POST /api/admin/librarians`.

**Как получить токен:**

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r .accessToken)
curl localhost:8080/api/readers -H "Authorization: Bearer $TOKEN"
```

В Swagger UI: **Authorize** → вставить `accessToken` (без слова `Bearer`).

## API

| Метод | Путь | Роль | Тело | Успех | Ошибки |
|---|---|---|---|---|---|
| POST | `/api/auth/register` | все | `username, password, fullName, category` | 201 | 400, 409 |
| POST | `/api/auth/login` | все | `username, password` | 200 | 400, 401 |
| POST | `/api/auth/refresh` | все | `refreshToken` | 200 | 400, 401 |
| POST | `/api/auth/logout` | вошедший | — | 204 | 401 |
| POST | `/api/admin/librarians` | ADMIN | `username, password` | 201 | 400, 401, 403, 409 |
| GET | `/api/me` | READER | — | 200 | 401, 403 |
| GET | `/api/me/loans` | READER | — | 200 | 401, 403 |
| GET | `/api/books?q&page&size&sort` | все | — | 200 | 400 |
| GET | `/api/books/search?title&author&yearFrom&yearTo&available` | все | — | 200 | 400 |
| GET | `/api/books/{isbn}` | все | — | 200 | 400, 404 |
| POST | `/api/books` | LIBRARIAN, ADMIN | `isbn, title, authors[], year, copies` | 201 | 400, 401, 403, 409 |
| PUT | `/api/books/{isbn}` | LIBRARIAN, ADMIN | `title, year, copies, version` | 200 | 400, 401, 403, 404, 409 |
| DELETE | `/api/books/{isbn}` | LIBRARIAN, ADMIN | — | 204 | 401, 403, 404, 409 |
| **GET** | **`/api/books/{isbn}/details`** | все | — | 200 | 400, 404, 502, 504 |
| **POST** | **`/api/books/details/batch`** | все | `isbns[]` (1–20) | 200 | 400 |
| **PUT** | **`/api/books/{isbn}/cover`** | LIBRARIAN, ADMIN | multipart, поле `file` | 204 | 400, 401, 403, 404, 413, 415 |
| **GET** | **`/api/books/{isbn}/cover?size=small`** | все | — | 200 | 400, 404 |
| **DELETE** | **`/api/books/{isbn}/cover`** | LIBRARIAN, ADMIN | — | 204 | 401, 403, 404 |
| **POST** | **`/api/books/import`** | LIBRARIAN, ADMIN | multipart, поле `file` (CSV) | 200 | 401, 403, 415 |
| GET | `/api/readers` | LIBRARIAN, ADMIN | — | 200 | 401, 403 |
| GET | `/api/readers/{cardNumber}` | LIBRARIAN, ADMIN | — | 200 | 401, 403, 404 |
| POST | `/api/readers` | LIBRARIAN, ADMIN | `cardNumber, fullName, category` | 201 | 400, 401, 403, 409 |
| GET | `/api/readers/{cardNumber}/loans` | LIBRARIAN, ADMIN | — | 200 | 401, 403, 404 |
| GET | `/api/loans?cardNumber&status&from&to&page&size` | LIBRARIAN, ADMIN | — | 200 | 400, 401, 403 |
| GET | `/api/loans/{id}` | LIBRARIAN, ADMIN, владелец | — | 200 | 401, 403, 404 |
| POST | `/api/loans` | LIBRARIAN, ADMIN | `cardNumber, isbn` | 201 | 400, 401, 403, 404, 409 |
| POST | `/api/loans/batch` | LIBRARIAN, ADMIN | `cardNumber, isbns[]` | 201 | 400, 401, 403, 404, 409 |
| POST | `/api/loans/{id}/return` | LIBRARIAN, ADMIN | — | 200 | 401, 403, 404, 409 |
| GET | `/api/reports/top?n=5` | LIBRARIAN, ADMIN | — | 200 | 400, 401, 403 |
| GET | `/api/reports/by-category` | LIBRARIAN, ADMIN | — | 200 | 401, 403 |
| GET | `/api/reports/authors` | LIBRARIAN, ADMIN | — | 200 | 401, 403 |
| **GET** | **`/api/reports/views`** | LIBRARIAN, ADMIN | — | 200 | 401, 403 |
| **GET** | **`/api/reports/files`** | LIBRARIAN, ADMIN | — | 200 | 401, 403 |
| **GET** | **`/api/reports/files/{name}`** | LIBRARIAN, ADMIN | — | 200 (attachment) | 400, 401, 403, 404 |
| GET | `/api/persons?page&size` | ADMIN | — | 200 | 401, 403 |
| GET | `/api/persons/{id}` | ADMIN | — | 200 | 401, 403, 404 |
| POST | `/api/persons` | ADMIN | `name, age, inn` | 201 | 400, 401, 403, 409 |
| PUT | `/api/persons/{id}` | ADMIN | `name, age` | 200 | 400, 401, 403, 404 |
| DELETE | `/api/persons/{id}` | ADMIN | — | 204 | 401, 403, 404 |

Основные сценарии ЛР 7 (ответы сняты с работающего приложения 2026-12-05):

```bash
# 1. Импорт CSV (администратор) → 200
curl -s localhost:8080/api/books/import -H "Authorization: Bearer $TOKEN" -F file=@books.csv
# {"added":1,"errors":["Строка 4: нечисловой год 'abc'","ISBN 9785446109149: книга уже есть в каталоге"]}

# 2. Сведения Open Library → 200 (повтор — из кэша за ~6 мс)
curl -s localhost:8080/api/books/9780134685991/details
# {"publisher":"Addison-Wesley Professional","pages":416,"publishDate":"December 27, 2017","coverUrl":"https://covers.openlibrary.org/b/id/12420356-L.jpg"}

# 3. Пакет (без токена) → 200, на каждый ISBN данные или ошибка
curl -s -X POST localhost:8080/api/books/details/batch -H 'Content-Type: application/json' \
  -d '{"isbns":["9780134685991","9781617294545"]}'
# [{"isbn":"9780134685991","details":{…},"error":null},{"isbn":"9781617294545","details":null,"error":"Open Library не знает книгу с ISBN 9781617294545"}]

# 4. Загрузка обложки → 204; миниатюра готова примерно через секунду
curl -s -o /dev/null -w '%{http_code}\n' -X PUT localhost:8080/api/books/9785446109606/cover \
  -H "Authorization: Bearer $TOKEN" -F file=@cover.png                      # 204
curl -s -o small.png -w '%{http_code} %{content_type}\n' 'localhost:8080/api/books/9785446109606/cover?size=small'
# 200 image/png   (200×150 для исходника 400×300)

# 5. Текст под видом PNG → 415
# {"detail":"Допускаются только изображения PNG и JPEG (тип определяется по содержимому файла)","instance":"/api/books/9785446109606/cover","status":415,"title":"Unsupported Media Type"}

# 6. Файл 3 МБ → 413
# {"detail":"Файл слишком большой: допускается не более 2 МБ","instance":"/api/books/9785446109606/cover","status":413,"title":"Content Too Large"}

# 7. Файлы отчётов → 200; скачивание с Content-Disposition: attachment
curl -s localhost:8080/api/reports/files -H "Authorization: Bearer $TOKEN"
# ["overdue-2026-12-05.csv"]
curl -sD - localhost:8080/api/reports/files/overdue-2026-12-05.csv -H "Authorization: Bearer $TOKEN"
# Content-Disposition: attachment; filename="overdue-2026-12-05.csv"; filename*=UTF-8''overdue-2026-12-05.csv

# 8. Обход каталогов → 400
curl -s -o /dev/null -w '%{http_code}\n' --path-as-is localhost:8080/api/reports/files/../application.properties -H "Authorization: Bearer $TOKEN"   # 400
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/reports/files/..%2F..%2Fpom.xml -H "Authorization: Bearer $TOKEN"                    # 400
```

Все эндпоинты с полными ответами (заголовки и тела, включая ошибки) —
[`docs/lab7/API_EXAMPLES.md`](docs/lab7/API_EXAMPLES.md).

## Формат ошибок

Ошибки — `application/problem+json` (RFC 9457):

```json
{"detail":"Файл слишком большой: допускается не более 2 МБ","instance":"/api/books/9785446109606/cover","status":413,"title":"Content Too Large"}
```

| Исключение | Код |
|---|---|
| `MethodArgumentNotValidException` (`@Valid`), `IllegalArgumentException` (неверный ISBN, номер билета, **имя файла отчёта вне каталога**), `InvalidSortException`, нечитаемый JSON | 400 |
| `AuthenticationException`: нет токена, истёк, чужая подпись, неверный вход, недействительный refresh (+ `WWW-Authenticate: Bearer`) | 401 |
| `AccessDeniedException`: не та роль, `@PreAuthorize` отказал | 403 |
| `NotFoundException` (в т. ч. нет обложки, нет файла отчёта, Open Library не знает книгу) | 404 |
| `BookUnavailableException`, `LimitExceededException`, `OverdueException`, `IllegalStateException`, `ObjectOptimisticLockingFailureException`, `DataIntegrityViolationException` | 409 |
| `MaxUploadSizeExceededException` — файл больше 2 МБ (ЛР 7) | 413 |
| `UnsupportedFileTypeException` — не PNG/JPEG по содержимому (ЛР 7); запрос не `multipart/form-data` | 415 |
| `ExternalServiceException` — Open Library ответил 5xx/неожиданно или недоступен (ЛР 7) | 502 |
| `ExternalServiceTimeoutException` — Open Library не ответил вовремя (ЛР 7) | 504 |
| любое другое (текст не раскрывается) | 500 |

Исключение из правила: запросы с `..` или закодированными `/` и `.` в пути отклоняются до
контроллера firewall'ом Spring Security и Tomcat — тоже 400, но тело не ProblemDetail
(подробности — `docs/lab7/LAB7_COMPLETE_GUIDE.md`, глава 7.5).

## Тесты

```bash
mvn clean verify     # тесты + отчёт JaCoCo + проверка порога; нужен Docker (Testcontainers)
```

| Класс | Вид | Тестов | Что проверяет |
|---|---|---:|---|
| `OpenLibraryClientTest` | unit + `MockRestServiceServer` | 7 | разбор ответа, 404, 503, тайм-аут, отказ соединения |
| `OpenLibraryCacheTest` | `@SpringJUnitConfig` + Caffeine | 1 | повтор и повторный 404 — из кэша |
| `OpenLibraryRetryTest` | `@SpringJUnitConfig` + `@EnableResilientMethods` | 6 | число попыток: успех, 404, 503×3, 503-502-200, тайм-аут, 400 |
| `BookDetailsServiceTest` | unit + Mockito | 3 | параллельно vs последовательно, отказ и тайм-аут одного ISBN |
| `BookDetailsControllerTest` | `@WebMvcTest` | 7 | 200/404/502/504, пакет без токена, валидация |
| `ViewCounterRaceTest` | unit, 50 потоков | 3 | гонка `HashMap` (< 1000), `ConcurrentHashMap` (= 1000) |
| `LastCopyRaceTest` | `@SpringBootTest` + Testcontainers | 1 | ≤ 1 выдачи последнего экземпляра, 10 раундов |
| `CoverServiceTest` | unit | 3 | сигнатуры PNG/JPEG |
| `CoverThumbnailerTest` | unit | 4 | масштабирование 200 px, испорченный файл |
| `BookFilesIntegrationTest` | `@SpringBootTest(RANDOM_PORT)` + Testcontainers | 8 | обложки, 415, 404, 413 на Tomcat, импорт, миниатюра в фоне |
| `OverdueReportServiceTest` | unit + `@TempDir` | 9 | формат отчёта, список, 6 вариантов обхода каталогов |
| `ReportFilesControllerTest` | `@WebMvcTest` | 4 | список и скачивание, обход, 404 |
| `SecurityMatrixTest` | `@ParameterizedTest` + `@CsvSource` | 61 | матрица «роль — эндпоинт — код» |
| `AuthIntegrationTest` | `@SpringBootTest` + настоящие JWT | 22 | вход, токены, 401/403, владелец выдачи, refresh/logout |
| `LibraryServiceTest` | unit + Mockito | 14 | бизнес-правила выдачи и возврата |
| `BookControllerTest` | `@WebMvcTest` | 10 | контроллер книг, ProblemDetail |
| `RepositoryTest` | `@DataJpaTest` + Testcontainers | 20 | репозитории, миграции V1–V7 |
| `LibraryApiIntegrationTest` | `@SpringBootTest` + Testcontainers | 24 | сценарии REST ЛР 3–5 |
| `EntitiesValidationTest` | unit | 20 | инварианты сущностей |
| `LibraryLab2Test`, `LibraryTest` | unit | 13 | классы ЛР 1–2 |
| `JwtRolesConverterTest`, `AdminInitializerTest` | unit | 1 + 4 | роли в JWT, администратор при старте |
| **Итого** | | **245** | |

Покрытие (JaCoCo): строки **84,8 %**, инструкции 84,3 %, ветви 72,2 %; порог — 60 % по
инструкциям и ветвям. Отчёт: `target/site/jacoco/index.html`. Open Library в тестах не
вызывается: `MockRestServiceServer` или Mockito.

## Сценарий проверки лабы

> Как объяснить преподавателю, что сделано и как это работает, — в [`docs/lab7/LAB7_DEFENSE.md`](docs/lab7/LAB7_DEFENSE.md).

Нужны запущенное приложение (шаг 6), `jq`, `file`, доступ к `openlibrary.org`, любая картинка
`cover.png` (PNG или JPEG до 2 МБ) в текущей папке и переменные `ADMIN_USERNAME`/`ADMIN_PASSWORD`.
Для задания 5 удобно запустить приложение с `APP_OVERDUE_CRON='0 * * * * *'` (отчёт каждую минуту).

```bash
B=localhost:8080; J='Content-Type: application/json'
ADMIN=$(curl -s -X POST $B/api/auth/login -H "$J" \
  -d "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r .accessToken)
curl -s -X POST $B/api/auth/register -H "$J" -d '{"username":"reader1","password":"Reader2026","fullName":"Читатель Один","category":"STUDENT"}' >/dev/null
READER=$(curl -s -X POST $B/api/auth/login -H "$J" -d '{"username":"reader1","password":"Reader2026"}' | jq -r .accessToken)

# Задание 4 (импорт) — добавить книгу, которую знает Open Library
printf 'isbn;title;authors;year;copies\n978-0-13-468599-1;Effective Java;Joshua Bloch;2018;2\n' > /tmp/ej.csv
curl -s $B/api/books/import -H "Authorization: Bearer $ADMIN" -F file=@/tmp/ej.csv          # {"added":1,"errors":[]}

# Задание 1: сведения, затем повтор из кэша (в журнале одна строка «Запрос к Open Library»)
curl -s $B/api/books/9780134685991/details | jq .
curl -s -o /dev/null -w '%{http_code} %{time_total}s\n' $B/api/books/9780134685991/details   # 200, миллисекунды
curl -s -o /dev/null -w '%{http_code}\n' $B/api/books/9781111111113/details                  # 404 — нет в каталоге

# Задание 2: пакет; в журнале «Пакет 3 ISBN параллельно: … мс»
curl -s -X POST $B/api/books/details/batch -H "$J" -d '{"isbns":["9780134685991","9785446109606","bad"]}' | jq .

# Задание 3: просмотры
curl -s $B/api/books/9785446109606 >/dev/null; curl -s $B/api/books/9785446109606 >/dev/null
curl -s $B/api/reports/views -H "Authorization: Bearer $ADMIN"                              # {"9785446109606":2}
# гонки — тестами: mvn test -Dtest='ViewCounterRaceTest,LastCopyRaceTest'

# Задание 4: обложка, 415, 413, 403
curl -s -o /dev/null -w '%{http_code}\n' -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $ADMIN" -F file=@cover.png   # 204
curl -s -o /dev/null -w '%{http_code} %{content_type}\n' $B/api/books/9785446109606/cover                                             # 200 image/png
echo 'не картинка' > /tmp/fake.png
curl -s -o /dev/null -w '%{http_code}\n' -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $ADMIN" -F "file=@/tmp/fake.png;type=image/png"  # 415
head -c 3000000 /dev/zero > /tmp/big.png
curl -s -o /dev/null -w '%{http_code}\n' -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $ADMIN" -F "file=@/tmp/big.png;type=image/png"   # 413
curl -s -o /dev/null -w '%{http_code}\n' -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $READER" -F file=@cover.png                     # 403

# Задание 6: миниатюра (в журнале «[cover-1] … Миниатюра обложки готова … (200x…)»)
sleep 1; curl -s -o /tmp/small.png "$B/api/books/9785446109606/cover?size=small" && file /tmp/small.png   # … 200 x …

# Задание 5: отчёт по расписанию (в журнале «[scheduling-1] Сформирован отчёт о просрочках»)
curl -s $B/api/reports/files -H "Authorization: Bearer $ADMIN"                                            # ["overdue-ГГГГ-ММ-ДД.csv"]
curl -sD - -o /dev/null $B/api/reports/files/overdue-$(date +%F).csv -H "Authorization: Bearer $ADMIN" | grep -i disposition
curl -s -o /dev/null -w '%{http_code}\n' --path-as-is $B/api/reports/files/../application.properties -H "Authorization: Bearer $ADMIN"   # 400
curl -s -o /dev/null -w '%{http_code}\n' $B/api/reports/files/..%2F..%2Fpom.xml -H "Authorization: Bearer $ADMIN"                          # 400

# Доп. задание: повторы — тестом (настоящий Open Library ошибок не даёт)
mvn test -Dtest=OpenLibraryRetryTest

# Итог: mvn clean verify → 245 тестов, BUILD SUCCESS
```

## Решение проблем

| Симптом | Причина и решение |
|---|---|
| `Could not resolve placeholder 'JWT_SECRET'` (или `ADMIN_USERNAME`, `ADMIN_PASSWORD`) при старте | переменная не задана (раздел «Запуск», шаг 2) |
| `JWT_SECRET должна быть не короче 32 байт` | `export JWT_SECRET="$(openssl rand -base64 48)"` |
| `Bind for 0.0.0.0:6767 failed: port is already allocated` | порт занят: `export DB_PORT=5433` и снова `docker compose up -d` |
| `Connection refused` к БД при старте | контейнер не запущен или не healthy: `docker compose ps` |
| `GET …/details` → 502 `Open Library недоступен: …` | DNS не разрешает `openlibrary.org` (так было на машине автора). Без правки `/etc/hosts`: `printf '207.241.239.14 openlibrary.org\n127.0.0.1 localhost\n' > /tmp/ol-hosts` и запуск `java -Djdk.net.hosts.file=/tmp/ol-hosts -jar target/library-1.0-SNAPSHOT.jar` |
| `GET …/details` отвечает 504 примерно через 10 с | Open Library не отвечает: 3 попытки по 3 с + задержки — ожидаемое поведение |
| Загрузка файла больше 2 МБ обрывается без ответа | не задан `server.tomcat.max-swallow-size` (в проекте 10 МБ) |
| Обложки или отчёты «пропали» после запуска из другой папки | `./storage` относителен к рабочему каталогу: задайте `APP_STORAGE_DIR` абсолютным путём |
| `/api/reports/files` пустой | отчёт пишется в 08:00; для проверки `APP_OVERDUE_CRON='0 * * * * *'` |
| `curl …/files/../application.properties` даёт 404/401, а не 400 | curl сам убирает `../`; добавьте `--path-as-is` |
| ЛР 5 не стартует после запуска ЛР 6/7 на том же томе | том `library-db-data` общий; ЛР 5 не переживёт V5–V7. Для чистой БД — `docker compose down -v` (**удалит данные**) |
| `permission denied … /var/run/docker.sock` | `sudo usermod -aG docker $USER`, перелогиниться |
| Тесты падают с `Could not find a valid Docker environment` | Testcontainers не видит Docker: запустить Docker, проверить `docker ps` |
| 401 на всех запросах с токеном | токен истёк (15 мин) — новый `POST /api/auth/login` или `/api/auth/refresh` |

## Документация

| Файл | О чём |
|---|---|
| [`docs/lab7/LAB7_DEFENSE.md`](docs/lab7/LAB7_DEFENSE.md) | **как защитить ЛР 7**: суть простыми словами, как работает каждое задание, план показа, вопросы преподавателя с ответами |
| [`docs/lab7/LAB7_COMPLETE_GUIDE.md`](docs/lab7/LAB7_COMPLETE_GUIDE.md) | полное руководство ЛР 7: по главе на задание, построчный разбор, SQL, потоки, тесты, ограничения |
| [`docs/lab7/API_EXAMPLES.md`](docs/lab7/API_EXAMPLES.md) | все эндпоинты проекта с реальными ответами и права доступа |
| [`docs/lab7/LAB7_ANSWERS.md`](docs/lab7/LAB7_ANSWERS.md) | ответы на контрольные вопросы ЛР 7 |
| [`docs/lab7/LAB8_AGENT_HANDOFF.md`](docs/lab7/LAB8_AGENT_HANDOFF.md) | передача проекта в ЛР 8 |
| [`docs/lab6/LAB6_COMPLETE_GUIDE.md`](docs/lab6/LAB6_COMPLETE_GUIDE.md) | полное руководство ЛР 6 |
| [`docs/lab6/API_EXAMPLES.md`](docs/lab6/API_EXAMPLES.md) | примеры API ЛР 6 |
| [`docs/lab6/LAB6_ANSWERS.md`](docs/lab6/LAB6_ANSWERS.md) | ответы на контрольные вопросы ЛР 6 |
| [`docs/lab6/LAB7_AGENT_HANDOFF.md`](docs/lab6/LAB7_AGENT_HANDOFF.md) | передача проекта в ЛР 7 |
| [`docs/lab5/LAB5_COMPLETE_GUIDE.md`](docs/lab5/LAB5_COMPLETE_GUIDE.md) | полное руководство ЛР 5 |
| [`docs/lab5/10_ЗАДАНИЙ_ЛАБА5_С_КОДОМ_И_ОБЪЯСНЕНИЕМ.md`](docs/lab5/10_ЗАДАНИЙ_ЛАБА5_С_КОДОМ_И_ОБЪЯСНЕНИЕМ.md) | задания ЛР 5 с кодом |
| [`docs/lab5/ВСЕ_ЗАДАНИЯ_ЛАБА5_КУДА_ПИСАТЬ_КОД.md`](docs/lab5/ВСЕ_ЗАДАНИЯ_ЛАБА5_КУДА_ПИСАТЬ_КОД.md) | где в коде каждое задание ЛР 5 |
| [`docs/lab5/КАК_ПИСАТЬ_КОД_ЛАБА5_SPRING_BOOT.md`](docs/lab5/КАК_ПИСАТЬ_КОД_ЛАБА5_SPRING_BOOT.md) | как писать код ЛР 5 |
| [`docs/lab5/ГАЙД_КУДА_ПИСАТЬ_КОД.md`](docs/lab5/ГАЙД_КУДА_ПИСАТЬ_КОД.md) | общий гайд по слоям проекта |
| [`docs/lab4/LAB4_COMPLETE_GUIDE.md`](docs/lab4/LAB4_COMPLETE_GUIDE.md) (+ PDF) | полное руководство ЛР 4 |
| [`docs/lab4/LAB5_AGENT_HANDOFF.md`](docs/lab4/LAB5_AGENT_HANDOFF.md) | передача проекта в ЛР 5 |
| [`docs/lab3/LAB3_COMPLETE_GUIDE.md`](docs/lab3/LAB3_COMPLETE_GUIDE.md) (+ PDF) | полное руководство ЛР 3 |
| [`docs/lab3/API_EXAMPLES.md`](docs/lab3/API_EXAMPLES.md) | примеры API ЛР 3 |
| [`docs/lab3/LAB4_AGENT_HANDOFF.md`](docs/lab3/LAB4_AGENT_HANDOFF.md) | передача проекта в ЛР 4 |

## История лаб

| ЛР | Тема | Репозиторий |
|---|---|---|
| 1–2 | Основы Java, классы и объекты; коллекции, исключения, Stream API, файлы | [`JAVA_LAB_2`](https://github.com/Atambek07/JAVA_LAB_2) |
| 3 | REST API на Spring Boot | [`JAVA_LAB_3`](https://github.com/Atambek07/JAVA_LAB_3) |
| 4 | PostgreSQL: SQL, JDBC и Spring Data JPA | [`JAVA_LAB_4`](https://github.com/Atambek07/JAVA_LAB_4) |
| 5 | Поиск, пагинация и тестирование | [`JAVA_LAB_5`](https://github.com/Atambek07/JAVA_LAB_5) |
| 6 | Spring Security и JWT | [`JAVA_LAB_6`](https://github.com/Atambek07/JAVA_LAB_6) |
| **7** | **Внешние сервисы, многопоточность, файлы, фоновые задачи** | [`JAVA_LAB_7`](https://github.com/Atambek07/JAVA_LAB_7) |

## Автор

Абдисаламов Атамбек
