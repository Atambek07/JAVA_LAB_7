# LAB8_AGENT_HANDOFF — передача проекта от ЛР 7 к ЛР 8

Факты отделены от предположений; предположения помечены **[предположение]**.
Дата: 2026-12-05.

## 1. Текущее состояние

- Путь: `/home/atambek/Workspace/02_UNIVERSITY_LABS/01_Java_Course/LibraryProject_Lab7/library`
- Репозиторий: `git@github.com:Atambek07/JAVA_LAB_7.git`, ветка `main`, всё запушено.
- Статус: задания 1–6 и доп. задание ЛР 7 выполнены, документация `docs/lab7/` и README готовы.
- `mvn clean verify`: **245 тестов, 0 падений**, `BUILD SUCCESS`, 0 предупреждений компилятора.
- Покрытие JaCoCo: строки **84,8 %**, инструкции 84,3 %, ветви 72,2 % (порог 60 % по
  инструкциям и ветвям).
- **Проект ещё не перенесён в `LibraryProject_Lab8`** — перенос по AGENT.md п. 6 только после
  подтверждения пользователя.

## 2. Стек и точные версии

Java 21 (`JAVA_HOME=/home/atambek/.jdks/ms-21.0.12.1`), Maven 3.8+ (системный, **wrapper нет**),
Spring Boot 4.1.2, Spring Framework 7.0.10, Spring Security 7.1.2, Nimbus JOSE+JWT 10.9.1,
Hibernate 7.4.13.Final, Flyway 11.10.1, PostgreSQL 17 (Docker), JDBC 42.7.14, springdoc 3.1.1,
Tomcat 11.0.27, Caffeine 3.2.4, Testcontainers 2.0.5, JUnit Jupiter 6.0.3, JaCoCo 0.8.12.
В classpath две версии Jackson (2.21.7 и 3.1.7) — Boot 4 по умолчанию Jackson 3.

Новые в ЛР 7 зависимости: `spring-boot-starter-cache`, `com.github.ben-manes.caffeine:caffeine`.

## 3. Как поднять окружение на этом компьютере

```bash
cd ~/Workspace/02_UNIVERSITY_LABS/01_Java_Course/LibraryProject_Lab7/library
export JAVA_HOME=/home/atambek/.jdks/ms-21.0.12.1
export DB_PASSWORD=<…>                          # DB_PORT по умолчанию 6767
export JWT_SECRET="$(openssl rand -base64 48)"  # ≥ 32 байт, обязательно
export ADMIN_USERNAME=admin ADMIN_PASSWORD=<≥8, буквы и цифры>   # обязательно
docker compose up -d
mvn clean verify       # Testcontainers + env из surefire в pom.xml; compose тестам не нужен
mvn spring-boot:run    # :8080
```

Факты об окружении:

- Порт 5432 занят локальным PostgreSQL 16; хост-порт БД — `DB_PORT`, умолчание 6767.
- **Локальный DNS (10.40.20.122) не разрешает `openlibrary.org`.** Сервер доступен по IP
  `207.241.239.14`. Для ручной проверки JVM запускалась с
  `-Djdk.net.hosts.file=<файл со строками "207.241.239.14 openlibrary.org" и "127.0.0.1 localhost">`;
  `/etc/hosts` не трогали. Первый ответ Open Library ≈ 3,5 с (302 → второй запрос).
- Ручная проверка ЛР 7 шла на **временном** контейнере `lab7-manual-pg` (`--rm`, порт 6799),
  уже остановлен и удалён. Контейнер `library-postgres` (общий том ЛР 5–7) не трогали.
- Каталог файлов по умолчанию — `./storage` относительно рабочего каталога процесса (в `.gitignore`).
- В `library/` есть каталог `.handoffs/` (в `.gitignore`) — служебные передачи между сессиями,
  в репозиторий не попадает.
- В git есть устаревший `stash@{0}: lab6-wip` (дубль ЛР 6, всё уже в коммитах) — удалить только
  с разрешения пользователя.

## 4. Схема БД

**В ЛР 7 миграций не добавлялось.** Применённые:

| № | Файл | Содержание |
|---|---|---|
| V1 | `V1__init.sql` | `authors`, `books`, `book_authors`, `readers`, `loans` |
| V2 | `V2__seed.sql` | 4 книги, 5 авторов, читатели R-00001…R-00003 |
| V3 | `V3__add.sql` | доп. фича ЛР 5: `users` с ИНН |
| V4 | `V4__book_version.sql` | `books.version` |
| V5 | `V5__rename_users_to_persons.sql` | `users` → `persons` |
| V6 | `V6__auth_users.sql` | учётные записи `users`, sequence `reader_card_seq` |
| V7 | `V7__refresh_tokens.sql` | `refresh_tokens` |

**Следующий свободный номер — V8.** `RepositoryTest` проверяет точное число миграций (7) —
при V8 обновить.

Таблицы (без изменений с ЛР 6): `books(isbn PK, title, year ≥ 1450, copies ≥ 1, version)`,
`authors`, `book_authors`, `readers(card_number 'R-\d{5}', full_name, category)`,
`loans(id, book_isbn FK, card_number FK, issued_on, due_on, returned_on)`, `persons`,
`users(… role, card_number только у READER)`, `refresh_tokens`.

Файловое хранилище ЛР 7: `${app.storage.dir}/covers/<ISBN>.png|jpg`,
`covers/<ISBN>-small.png|jpg` (миниатюра 200 px), `reports/overdue-ГГГГ-ММ-ДД.csv`.

## 5. Пакеты и классы

```
kg.course.library
├── LibraryService          — книги, читатели, выдачи; @PreAuthorize(STAFF); выдача через lockBook → findByIsbnForUpdate
├── *Exception              — + ExternalServiceException (502), ExternalServiceTimeoutException (504), UnsupportedFileTypeException (415)
├── BookCsvImporter, ImportResult, ImportedBook — импорт ЛР 2 (используется BookImportService)
├── Library, LibraryReports, ReportWriter, Loan, Reader, Book … — старые классы ЛР 2 (не удалять без вопроса, AGENT.md п. 9)
├── config/
│   ├── LibraryConfig       — бин Clock
│   ├── SecurityConfig      — одна SecurityFilterChain без securityMatcher (ЛР 8: добавить!)
│   ├── OpenApiConfig       — bearerAuth
│   ├── OpenLibraryConfig   — RestClient (2 с / 3 с, редиректы), virtualThreadExecutor, CacheManager Caffeine; @EnableCaching, @EnableResilientMethods
│   └── BackgroundConfig    — @EnableScheduling, @EnableAsync, пул coverExecutor (2–4 потока, очередь 100)
├── entity/ repository/     — без изменений, кроме BookRepository.findByIsbnForUpdate (@Lock PESSIMISTIC_WRITE)
├── service/
│   ├── OpenLibraryClient   — findByIsbn: @Cacheable + @Retryable (предикат ServerErrorOrTimeout)
│   ├── BookDetailsService  — details (каталог → Open Library), detailsBatch (виртуальные потоки), detailsSequential (замер)
│   ├── BookDetails, BatchDetailsResult
│   ├── ViewCounter         — ConcurrentHashMap.merge
│   ├── CoverService        — save/find(isbn[, small])/delete, detectType по сигнатуре
│   ├── CoverThumbnailer    — @Async("coverExecutor") миниатюра 200 px
│   ├── BookImportService   — импорт CSV
│   ├── OverdueReportService — @Scheduled отчёт, listFiles, resolveFile (path traversal → 400)
│   └── AuthService, JwtService, … (ЛР 6)
└── web/
    ├── BookDetailsController — GET …/details, POST …/details/batch
    ├── BookFilesController   — PUT/GET/DELETE …/cover, POST /api/books/import
    ├── ReportController      — + /views, /files, /files/{name}
    ├── BookController        — + viewCounter.increment в GET /api/books/{isbn}
    └── ApiExceptionHandler   — + 502, 504, 415, 413 (переопределён handleMaxUploadSizeExceededException)
```

Для ЛР 8 полезно: страницы должны ходить в **сервисный слой** (не в REST): каталог —
`LibraryService.findBooks(Pageable)` / `searchBooks(Specification, Pageable)` (ЛР 5), карточка — `LibraryService.getBook` +
`CoverService.find(isbn)` (есть ли обложка) + URL `GET /api/books/{isbn}/cover?size=small`.

## 6. Неприкасаемые контракты REST API и правила доступа

Полный список с ответами — `docs/lab7/API_EXAMPLES.md`.

| Запрос | Доступ |
|---|---|
| `POST /api/auth/register`, `/login`, `/refresh` | все |
| `POST /api/auth/logout` | аутентифицированные |
| Swagger UI, `/v3/api-docs/**`, `/error` | все |
| `GET /api/books/**` (в т. ч. `…/details`, `…/cover`) | все |
| `POST /api/books/details/batch` | **все** (решение пользователя в ЛР 7) |
| `POST/PUT/DELETE /api/books/**` (в т. ч. обложки, импорт) | LIBRARIAN, ADMIN |
| `GET /api/loans/{id}` | LIBRARIAN, ADMIN, владелец |
| `/api/readers/**`, `/api/loans/**`, `/api/reports/**` (в т. ч. `/views`, `/files/**`) | LIBRARIAN, ADMIN |
| `/api/admin/**`, `/api/persons/**` | ADMIN |
| `/api/me/**` | READER |
| остальное | аутентифицированные |

Коды ЛР 7: details 200/404/502/504; batch 200/400; cover PUT 204/404/413/415, GET 200/404,
DELETE 204/404 (повторный DELETE — 204); import 200 (`{added, errors}`); files 200/400/404.
Ошибки — `application/problem+json`, кроме 400 от firewall/Tomcat при обходе каталогов (п. 8).

## 7. Тесты

| Класс | Тестов | Покрывает |
|---|---:|---|
| `service/OpenLibraryClientTest` | 7 | разбор ответа, 404, 503, тайм-аут, отказ соединения (без прокси) |
| `service/OpenLibraryCacheTest` | 1 | кэш (в т. ч. 404) — `@SpringJUnitConfig` |
| `service/OpenLibraryRetryTest` | 6 | число попыток `@Retryable` (`retry-delay=10ms`) |
| `service/BookDetailsServiceTest` | 3 | параллельно/последовательно, отказ и тайм-аут одного |
| `web/BookDetailsControllerTest` | 7 | коды details/batch |
| `service/ViewCounterRaceTest` | 3 | гонка `HashMap` (намеренно < 1000), `ConcurrentHashMap` = 1000 |
| `LastCopyRaceTest` | 1 | ≤ 1 выдачи последнего экземпляра, Testcontainers |
| `service/CoverServiceTest` | 3 | сигнатуры |
| `service/CoverThumbnailerTest` | 4 | масштабирование, испорченный файл |
| `BookFilesIntegrationTest` | 8 | обложки, 413 на настоящем Tomcat (`RANDOM_PORT`), импорт, миниатюра в фоне |
| `service/OverdueReportServiceTest` | 9 | отчёт, список, 6 вариантов обхода |
| `web/ReportFilesControllerTest` | 4 | `/files`, `/files/{name}` |
| `security/SecurityMatrixTest` | 61 | матрица (+11 строк ЛР 7) |
| остальные (ЛР 3–6) | 128 | `LibraryServiceTest` 14, `BookControllerTest` 10, `RepositoryTest` 20, `LibraryApiIntegrationTest` 24, `EntitiesValidationTest` 20, ЛР 2 — 13, `AuthIntegrationTest` 22, `JwtRolesConverterTest` 1, `AdminInitializerTest` 4 |
| **Итого** | **245** | |

`src/test/resources` нет. Тестовые env — в `pom.xml` (`maven-surefire-plugin` → `environmentVariables`).
`BookFilesIntegrationTest`, `ReportFilesControllerTest` задают `app.storage.dir` во временную
папку через `@DynamicPropertySource`.

## 8. Известные особенности, ловушки, долги

- **`@Scheduled` и `@Async` выполняются без `SecurityContext`.** Методы с `@PreAuthorize` из них
  вызывать нельзя (`AuthenticationCredentialsNotFoundException`). Касается ежедневной задачи
  уведомлений ЛР 8 (доп. задание) — используйте методы чтения без `@PreAuthorize` или задайте
  контекст явно.
- **`@TransactionalEventListener` ЛР 8**: `LibraryService.issueBook`/`returnBook` уже
  `@Transactional` — публиковать событие внутри них, слушатель `AFTER_COMMIT`.
- Обход каталогов на реальном Tomcat отклоняется **до** контроллера: `..` и `%2E` —
  `StrictHttpFirewall` (ответ — JSON Boot `/error`, не ProblemDetail), `%2F` — Tomcat (HTML).
  Для ЛР 10 («все ошибки — ProblemDetail») нужен `RequestRejectedHandler`.
- **Веб-цепочка ЛР 8**: в `SecurityConfig` одна цепочка **без `securityMatcher`**, CSRF
  игнорируется только для `/api/**`. Для ЛР 8: API-цепочке — `securityMatcher("/api/**")` и
  `@Order(1)`; новая веб-цепочка с formLogin, сессией, CSRF. `/error` сейчас `permitAll` в API-цепочке.
- Новый `@WebMvcTest` должен `@Import(SecurityConfig.class)` и мокать `UserDetailsService`;
  контроллеру книг теперь нужен ещё `@MockitoBean ViewCounter`.
- `BookController.get` увеличивает `ViewCounter` — если веб-страница карточки (ЛР 8) пойдёт
  через сервис напрямую, просмотры страниц **не** будут считаться. **[предположение]** Решить с
  пользователем, считать ли просмотры веб-карточки.
- Повторы `@Retryable` + тайм-аут чтения 3 с: `GET …/details` к «висящему» Open Library длится
  до ≈ 16,5 с (3 попытки × (2 с подключение + 3 с чтение) + задержки). В карточке книги ЛР 8 не вызывать Open Library синхронно при рендере, или
  использовать HTMX-подгрузку блока.
- `orTimeout` пакета не прерывает HTTP-запрос — поток дорабатывает в фоне.
- Счётчик просмотров — в памяти (обнуляется при перезапуске).
- При удалении книги файл обложки остаётся в `storage/covers`.
- `JwtService` использует `Instant.now()`, а не `Clock` — намеренно.
- Коммит `d28633b` в истории «красный» (модульные тесты), исправлен `1dec491`; force-push запрещён.
- Тест `hashMap_losesIncrements` намеренно ждёт < 1000 — демонстрация гонки, не «чинить».
- Maven Wrapper отсутствует (нужен к ЛР 9).
- Все `app.*` через `@Value` — в ЛР 9 перевести в `AppProperties`.
- Внешний сервис Open Library в тестах не дёргать (AGENT.md п. 9).

## 9. Что следующая лаба берёт из этой

| Что из ЛР 7 | Где дальше | Состояние |
|---|---|---|
| Обложка (`CoverService`, `GET …/cover?size=small`) | карточка книги ЛР 8, демонстрация ЛР 10 | готово |
| Сведения Open Library | карточка книги ЛР 8 (по желанию), демонстрация ЛР 10 | готово |
| `@EnableScheduling` (`BackgroundConfig`) | ежедневная задача уведомлений ЛР 8 (доп.), снятие закреплений брони ЛР 10 | готово |
| `app.openlibrary.base-url`, `app.storage.dir`, `app.reports.overdue-cron` | `AppProperties` ЛР 9 | через `@Value`, перевести |
| Каталог хранения | именованный том в Compose ЛР 9 | `./storage`, задаётся `APP_STORAGE_DIR` |
| Пакетный запрос | проверка graceful shutdown ЛР 9 | готово |
| Open Library | `HealthIndicator` и Timer-метрика ЛР 9 | клиент готов; метрик нет |
| Пессимистическая блокировка | контрольный вопрос ЛР 10 о последнем экземпляре; бронирование ЛР 10 | готово |
| Импорт CSV | наполнение каталога для демонстрации | готово |

## 10. Жёсткие правила для агента ЛР 8

1. Перенос в `LibraryProject_Lab8` — по AGENT.md п. 6, **после подтверждения пользователя**;
   сразу сменить origin на `JAVA_LAB_8` (п. 11.3) — иначе код уйдёт в `JAVA_LAB_7`.
2. Папку ЛР 7 после переноса не менять.
3. Перед изменениями — `mvn clean verify` (ожидается 245 зелёных).
4. Контракты из п. 6 не менять; новые эндпоинты — в `SecurityConfig` и строками в `SecurityMatrixTest`.
5. Новые миграции — с V8.
6. Секреты только из env; в код, документацию и handoff — без реальных значений.
7. Коммит на задание (Conventional Commits по-русски), пуш после каждого; без `--force`;
   `docker compose down -v` — только по просьбе.
8. Всё неясное — спросить пользователя (AGENT.md п. 0).

## 11. Документация

- `docs/lab7/LAB7_COMPLETE_GUIDE.md` — полное руководство ЛР 7
- `docs/lab7/API_EXAMPLES.md` — все эндпоинты с реальными ответами
- `docs/lab7/LAB7_ANSWERS.md` — ответы на контрольные вопросы
- `docs/lab7/LAB8_AGENT_HANDOFF.md` — этот файл
- `docs/lab6/…`, `docs/lab5/…`, `docs/lab4/…`, `docs/lab3/…` — документация прошлых лаб
- `README.md` — описание проекта на момент ЛР 7
