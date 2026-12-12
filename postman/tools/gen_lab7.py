"""Postman-коллекция ЛР 7 по заданиям 1–6 + тестовые файлы для загрузки."""
import json, struct, sys, zlib
from pathlib import Path

out = Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)

def png(w, h, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * w for _ in range(h))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")

(out / "cover.png").write_bytes(png(400, 300, (40, 90, 160)))
(out / "fake.png").write_text("это текст, а не картинка\n")                       # .png по имени, но не PNG по байтам
(out / "big.png").write_bytes(b"\x89PNG\r\n\x1a\n" + b"\x00" * (3 * 1024 * 1024))  # 3 МБ > лимита 2 МБ
(out / "broken.png").write_bytes(b"\x89PNG\r\n\x1a\n" + b"garbage" * 50)          # сигнатура PNG, но картинку не прочитать
(out / "lab7-import.csv").write_text(
    "isbn;title;authors;year;copies\n"
    "978-1-61729-454-5;Spring in Action;Craig Walls;2022;1\n"
    "978-5-4461-0914-9;Дубль;Автор;2019;1\n"
    "978-0-00-000000-0;Без года;Автор;abc;1\n")

def script(kind, *lines): return {"listen": kind, "script": {"exec": list(lines), "type": "text/javascript"}}
def save(var, expr): return f"if (pm.response.code < 300) pm.collectionVariables.set('{var}', {expr});"
def codes(*c): return f"pm.test('статус {'/'.join(map(str, c))}', () => pm.expect(pm.response.code).to.be.oneOf({list(c)}));"

ANON = ('Регистрация', 'Вход', 'refresh', 'Обновление токенов', 'без токена', 'Без токена')

def req(name, method, path, desc, token=None, body=None, file=None, tests=(), pre=()):
    r = {"method": method, "header": [], "url": "{{baseUrl}}" + path, "description": desc,
         }
    if token:
        r["auth"] = {"type": "bearer", "bearer": [{"key": "token", "value": "{{" + token + "}}", "type": "string"}]}
    elif any(w in name for w in ANON):  # вход/регистрация — токена ещё нет
        r["auth"] = {"type": "noauth"}
    # иначе auth не задан: запрос наследует Bearer {{adminToken}} от коллекции
    if body is not None:
        r["header"].append({"key": "Content-Type", "value": "application/json"})
        r["body"] = {"mode": "raw", "raw": json.dumps(body, ensure_ascii=False, indent=2), "options": {"raw": {"language": "json"}}}
    if file:
        r["body"] = {"mode": "formdata", "formdata": [{"key": "file", "type": "file", "src": file}]}
    ev = [script("test", *tests)]
    if pre: ev.insert(0, script("prerequest", *pre))
    return {"name": name, "request": r, "event": ev}

def folder(name, desc, *items): return {"name": name, "description": desc, "item": list(items)}

# ожидание внутри скрипта: Postman ждёт завершения таймера перед следующим запросом
wait = lambda ms: f"setTimeout(() => {{}}, {ms});"
ADMIN = "adminToken"
broken_size = (out / "broken.png").stat().st_size

col = {
    "info": {"name": "Library — ЛР 7 (задания 1–6)",
             "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json",
             "description": "Запросы по заданиям ЛР 7. Запускать целиком (Run collection) или по папкам, начиная с «0. Подготовка». "
                            "У каждого запроса во вкладке Docs написано, что он проверяет. Логи приложения (имена потоков, обращения к Open Library) смотри в консоли IDEA."},
    "auth": {"type": "bearer", "bearer": [{"key": "token", "value": "{{adminToken}}", "type": "string"}]},
    "event": [script("prerequest",
        "if (!pm.collectionVariables.get('runId') || pm.info.requestName.startsWith('00')) {",
        "  pm.collectionVariables.set('runId', String(Date.now() % 100000).padStart(5, '0'));",
        "}")],
    "variable": [{"key": k, "value": ""} for k in
                 ["runId", "adminToken", "readerToken", "readerCard", "firstDetailsMs", "viewsBefore", "raceIsbn", "coverBytes", "reportFile"]],
    "item": [
        folder("0. Подготовка", "Токены администратора и читателя, книги для запросов details.",
            req("00 Вход админа", "POST", "/api/auth/login", "Получает токен ADMIN (логин и пароль берутся из окружения Library local).",
                body={"username": "{{adminUsername}}", "password": "{{adminPassword}}"},
                tests=[codes(200), save(ADMIN, "pm.response.json().accessToken")]),
            req("01 Регистрация читателя", "POST", "/api/auth/register", "Создаёт читателя, нужен для гонки за последний экземпляр (задание 3).",
                body={"username": "lab7_{{runId}}", "password": "Reader12345", "fullName": "Читатель ЛР7", "category": "STUDENT"},
                tests=[codes(201), save("readerCard", "pm.response.json().cardNumber")]),
            req("02 Вход читателя", "POST", "/api/auth/login", "Токен READER: им проверяем, что загрузка файлов закрыта для читателя.",
                body={"username": "lab7_{{runId}}", "password": "Reader12345"},
                tests=[codes(200), save("readerToken", "pm.response.json().accessToken")]),
            req("03 Книга Effective Java в каталоге", "POST", "/api/books",
                "Добавляет книгу 9780134685991, Open Library её знает. 409 тоже нормально: книга уже есть.", ADMIN,
                body={"isbn": "9780134685991", "title": "Effective Java", "authors": ["Joshua Bloch"], "year": 2018, "copies": 3},
                tests=[codes(201, 409)]),
            req("04 Книга, которой нет в Open Library", "POST", "/api/books",
                "Книга есть в нашем каталоге, но Open Library её не знает (выдуманный ISBN). Нужна для проверки 404 от внешнего сервиса.", ADMIN,
                body={"isbn": "9781111111110", "title": "Выдуманная книга", "authors": ["Никто"], "year": 2020, "copies": 1},
                tests=[codes(201, 409)]),
            req("05 Второй читатель", "POST", "/api/readers",
                "Второй читатель для гонки за последний экземпляр: два разных читателя одновременно берут одну книгу.", ADMIN,
                body={"cardNumber": "R-{{runId}}", "fullName": "Второй читатель ЛР7", "category": "TEACHER"},
                tests=[codes(201)]),
        ),
        folder("Задание 1. Внешний сервис и кэш",
               "RestClient → Open Library, коды ошибок, @Cacheable на 10 минут. "
               "Смотри консоль IDEA: строка «Запрос к Open Library: ISBN …» появляется только при реальном обращении к Open Library. "
               "502 и 504 из Postman не вызвать: Open Library должен упасть или зависнуть. Они проверены тестами OpenLibraryClientTest и BookDetailsControllerTest. "
               "Чтобы увидеть 504 вручную, запусти приложение с переменной APP_OPENLIBRARY_BASEURL=http://10.255.255.1 (адрес не отвечает → тайм-аут).",
            req("1.1 Details — первый запрос (идёт в Open Library)", "GET", "/api/books/9780134685991/details",
                "Первый запрос: кэш пуст, приложение обращается к openlibrary.org (в логе «Запрос к Open Library»). "
                "Возвращает publisher, pages, publishDate, coverUrl, остальные поля ответа отбрасываются. Время запомним для сравнения. "
                "Если приложение уже запрашивало эту книгу за последние 10 минут, ответ придёт из кэша — это нормально.",
                tests=[codes(200),
                       "pm.test('есть поля BookDetails', () => pm.expect(pm.response.json()).to.include.keys('publisher','pages','publishDate','coverUrl'));",
                       "pm.collectionVariables.set('firstDetailsMs', pm.response.responseTime);"]),
            req("1.2 Details — повтор (из кэша)", "GET", "/api/books/9780134685991/details",
                "Тот же ISBN: ответ из кэша Caffeine, без обращения к Open Library (в логе НЕТ новой строки «Запрос к Open Library»). "
                "Ответ быстрый, единицы миллисекунд.",
                tests=[codes(200),
                       "pm.test('ответ из кэша быстрый (< 100 мс)', () => pm.expect(pm.response.responseTime).to.be.below(100));",
                       "console.log('первый запрос:', pm.collectionVariables.get('firstDetailsMs'), 'мс, из кэша:', pm.response.responseTime, 'мс');"]),
            req("1.3 Книги нет в каталоге → 404", "GET", "/api/books/9789999999990/details",
                "Книги нет в нашей БД: 404 сразу, к Open Library не обращаемся.",
                tests=[codes(404), "pm.test('сообщение: нет в каталоге', () => pm.expect(pm.response.json().detail).to.match(/не найдена|каталог/i));"]),
            req("1.4 Open Library не знает книгу → 404", "GET", "/api/books/9781111111110/details",
                "Книга в каталоге есть, а Open Library отвечает 404: возвращаем 404 со своим сообщением. Ответ 404 повторно не запрашивается (доп. задание, @Retryable только для 5xx и тайм-аутов).",
                tests=[codes(404), "pm.test('сообщение: Open Library не знает', () => pm.expect(pm.response.json().detail).to.include('Open Library'));"]),
        ),
        folder("Задание 2. Параллельные запросы",
               "POST /api/books/details/batch: каждый ISBN обрабатывается в своём виртуальном потоке (CompletableFuture.supplyAsync + newVirtualThreadPerTaskExecutor), "
               "общий предел 5 с (orTimeout). В логе IDEA: потоки [virtual-NN] и строка «Пакет N ISBN параллельно: X мс». "
               "Сравнение с последовательной обработкой на 10 ISBN: тест BookDetailsServiceTest.tenIsbns_parallelIsMuchFasterThanSequential.",
            req("2.1 Пакет из 10 ISBN", "POST", "/api/books/details/batch",
                "10 ISBN параллельно. Каждый результат содержит isbn и либо details, либо error. Общее время близко к времени самого медленного запроса, а не к их сумме.",
                body={"isbns": ["9780134685991", "9785446109149", "9785446109606", "9785170906302", "9785446111012",
                                "9781617294545", "9780596009205", "9780132350884", "9780201633610", "9781111111110"]},
                tests=[codes(200),
                       "const r = pm.response.json();",
                       "pm.test('10 результатов в исходном порядке', () => { pm.expect(r).to.have.length(10); pm.expect(r[0].isbn).to.eql('9780134685991'); });",
                       "pm.test('у каждого либо details, либо error', () => r.forEach(x => pm.expect(!!x.details !== !!x.error).to.be.true));",
                       "pm.test('уложились в 5 с', () => pm.expect(pm.response.responseTime).to.be.below(5500));"]),
            req("2.2 Ошибка одного ISBN не ломает остальные", "POST", "/api/books/details/batch",
                "Второй ISBN некорректный, третьего нет в каталоге. У них error, у первого нормальные details: ошибка одной задачи не влияет на остальные (exceptionally).",
                body={"isbns": ["9780134685991", "12345", "9789999999990"]},
                tests=[codes(200),
                       "const r = pm.response.json();",
                       "pm.test('первый ISBN с данными', () => pm.expect(r[0].details).to.be.an('object'));",
                       "pm.test('некорректный ISBN — ошибка', () => pm.expect(r[1].error).to.be.a('string'));",
                       "pm.test('ISBN не из каталога — ошибка', () => pm.expect(r[2].error).to.be.a('string'));"]),
            req("2.3 Пустой список → 400", "POST", "/api/books/details/batch", "Валидация: список не может быть пустым.",
                body={"isbns": []}, tests=[codes(400)]),
            req("2.4 Больше 20 ISBN → 400", "POST", "/api/books/details/batch", "Валидация: не более 20 ISBN за один запрос.",
                body={"isbns": [f"97800000000{i:02d}" for i in range(21)]}, tests=[codes(400)]),
        ),
        folder("Задание 3. Состояние гонки",
               "Postman выполняет запросы по очереди, поэтому параллельность сделана в скриптах: pm.sendRequest отправляет запросы одновременно. "
               "Полная проверка с 1000 задачами в 50 потоках — тесты ViewCounterRaceTest и LastCopyRaceTest.",
            req("3.1 Просмотры до теста", "GET", "/api/reports/views", "Запоминаем счётчик просмотров книги 9780134685991 (ConcurrentHashMap в ViewCounter).", ADMIN,
                tests=[codes(200), "pm.collectionVariables.set('viewsBefore', pm.response.json()['9780134685991'] || 0);"]),
            req("3.2 100 одновременных просмотров книги", "GET", "/api/books/9780134685991",
                "Этот запрос плюс 99 параллельных GET из скрипта (итого 100). С HashMap часть увеличений терялась бы, с ConcurrentHashMap.merge — ни одного.",
                tests=[codes(200),
                       "const url = pm.variables.replaceIn('{{baseUrl}}/api/books/9780134685991');",
                       "const all = Array.from({length: 99}, () => new Promise(res => pm.sendRequest({url, header: {Authorization: 'Bearer ' + pm.collectionVariables.get('adminToken')}}, (e, r) => res(r ? r.code : 0))));",
                       "Promise.all(all).then(c => pm.test('99 параллельных GET вернули 200', () => pm.expect(c.every(x => x === 200)).to.be.true));"]),
            req("3.3 Просмотры после: ровно +100", "GET", "/api/reports/views",
                "Счётчик вырос ровно на 100: ни одно увеличение не потерялось.", ADMIN,
                tests=[codes(200),
                       "const before = Number(pm.collectionVariables.get('viewsBefore'));",
                       "const after = pm.response.json()['9780134685991'];",
                       "pm.test(`было ${before}, стало ${after}: +100`, () => pm.expect(after - before).to.eql(100));"]),
            req("3.4 Книга с одним экземпляром", "POST", "/api/books",
                "Создаёт книгу с copies=1 и уникальным ISBN на каждый прогон.", ADMIN,
                pre=["pm.collectionVariables.set('raceIsbn', '9789' + pm.collectionVariables.get('runId') + String(Math.floor(Math.random()*10000)).padStart(4,'0'));"],
                body={"isbn": "{{raceIsbn}}", "title": "Последний экземпляр {{runId}}", "authors": ["Гонка"], "year": 2024, "copies": 1},
                tests=[codes(201)]),
            req("3.5 Две выдачи последнего экземпляра одновременно", "GET", "/api/books/{{raceIsbn}}",
                "Скрипт одновременно отправляет 2 запроса POST /api/loans на одну книгу с одним экземпляром (двум разным читателям). "
                "Благодаря @Lock(PESSIMISTIC_WRITE) (SELECT … FOR UPDATE) второй ждёт первого: ровно одна выдача 201, вторая — 409 «Нет свободных экземпляров». "
                "Сам GET здесь только показывает книгу до выдачи (availableCopies = 1).",
                tests=[codes(200),
                       "const base = pm.variables.replaceIn('{{baseUrl}}');",
                       "const tok = pm.collectionVariables.get('adminToken');",
                       "const send = (card) => new Promise(res => pm.sendRequest({url: base + '/api/loans', method: 'POST',",
                       "  header: {'Content-Type': 'application/json', Authorization: 'Bearer ' + tok},",
                       "  body: {mode: 'raw', raw: JSON.stringify({cardNumber: card, isbn: pm.collectionVariables.get('raceIsbn')})}}, (e, r) => res(r ? r.code : 0)));",
                       "Promise.all([send(pm.collectionVariables.get('readerCard')), send('R-' + pm.collectionVariables.get('runId'))]).then(c => {",
                       "  console.log('коды двух параллельных выдач:', c);",
                       "  pm.test(`одна выдача создана, вторая отклонена: ${c}`, () => pm.expect(c.slice().sort()).to.eql([201, 409]));",
                       "});"]),
            req("3.6 Книга после гонки: 0 свободных", "GET", "/api/books/{{raceIsbn}}",
                "availableCopies = 0, а не −1: двойной выдачи не случилось.",
                tests=[codes(200), "pm.test('свободных экземпляров 0', () => pm.expect(pm.response.json().availableCopies).to.eql(0));"]),
        ),
        folder("Задание 4. Загрузка и выдача файлов",
               "Обложки (PUT/GET/DELETE /api/books/{isbn}/cover) и импорт CSV. Файлы для загрузки лежат в рабочей папке Postman (~/snap/postman/current/Postman/files). "
               "Сохраняются в app.storage.dir (./storage/covers), имя файла = ISBN + расширение.",
            req("4.1 Загрузить PNG → 204", "PUT", "/api/books/9785446109606/cover",
                "Загрузка multipart, поле file. Тип определяется по первым байтам (89 50 4E 47), а не по имени и не по заголовку.", ADMIN,
                file="cover.png", tests=[codes(204)]),
            req("4.2 Получить обложку → 200 image/png", "GET", "/api/books/9785446109606/cover",
                "С токеном администратора. Content-Type соответствует содержимому файла.",
                tests=[codes(200), "pm.test('Content-Type image/png', () => pm.expect(pm.response.headers.get('Content-Type')).to.include('image/png'));"]),
            req("4.3 Текст под видом .png → 415", "PUT", "/api/books/9785446109606/cover",
                "Файл fake.png: расширение .png, но внутри текст. Первые байты не PNG и не JPEG → 415 Unsupported Media Type.", ADMIN,
                file="fake.png", tests=[codes(415)]),
            req("4.4 Файл 3 МБ → 413 ProblemDetail", "PUT", "/api/books/9785446109606/cover",
                "Больше лимита spring.servlet.multipart.max-file-size=2MB → 413 в формате ProblemDetail (application/problem+json).", ADMIN,
                file="big.png",
                tests=[codes(413), "pm.test('ProblemDetail', () => pm.expect(pm.response.headers.get('Content-Type')).to.include('problem+json'));"]),
            req("4.5 Читатель грузит обложку → 403", "PUT", "/api/books/9785446109606/cover",
                "Загрузка доступна только LIBRARIAN и ADMIN.", "readerToken", file="cover.png", tests=[codes(403)]),
            req("4.6 Удалить обложку → 204", "DELETE", "/api/books/9785446109606/cover", "Удаляет файл обложки и миниатюру.", ADMIN, tests=[codes(204)]),
            req("4.7 Обложки нет → 404", "GET", "/api/books/9785446109606/cover", "После удаления файла нет.", tests=[codes(404)]),
            req("4.8 Импорт CSV → added + errors", "POST", "/api/books/import",
                "Файл в формате ЛР 2 (BookCsvImporter). Ответ: сколько книг добавлено и список ошибок по строкам "
                "(дубль ISBN, нечисловой год). При повторном запуске added=0: Spring in Action уже есть.", ADMIN,
                file="lab7-import.csv",
                tests=[codes(200),
                       "const r = pm.response.json();",
                       "pm.test('есть added и errors', () => pm.expect(r).to.include.keys('added', 'errors'));",
                       "pm.test('ошибка про нечисловой год', () => pm.expect(r.errors.join(' ')).to.include('abc'));"]),
        ),
        folder("Задание 5. Задачи по расписанию",
               "@Scheduled(cron = app.reports.overdue-cron) пишет storage/reports/overdue-ГГГГ-ММ-ДД.csv. По умолчанию в 08:00. "
               "Чтобы увидеть сразу, в library/.env стоит APP_OVERDUE_CRON=0 * * * * * (каждую минуту); в логе IDEA: [scheduling-1] «Сформирован отчёт о просрочках». "
               "Убери эту строку, чтобы вернуть 08:00.",
            req("5.1 Список файлов отчётов", "GET", "/api/reports/files", "Имена сформированных файлов в каталоге отчётов.", ADMIN,
                tests=[codes(200), "pm.test('это список', () => pm.expect(pm.response.json()).to.be.an('array'));",
                       save("reportFile", "pm.response.json()[0] || 'overdue-1999-01-01.csv'")]),
            req("5.2 Скачать отчёт → attachment", "GET", "/api/reports/files/{{reportFile}}",
                "Отдаёт CSV с заголовком Content-Disposition: attachment. 404, если планировщик ещё ни разу не срабатывал.", ADMIN,
                tests=[codes(200, 404),
                       "if (pm.response.code === 200) pm.test('Content-Disposition: attachment', () => pm.expect(pm.response.headers.get('Content-Disposition')).to.include('attachment'));"]),
            req("5.3 Обход каталогов ..%2Fapplication.properties → 400", "GET", "/api/reports/files/..%2Fapplication.properties",
                "Путь собирается resolve().normalize(), затем проверяется startsWith(каталог отчётов). Выход наружу → 400.", ADMIN, tests=[codes(400)]),
            req("5.4 Обход каталогов ..%2F..%2Fpom.xml → 400", "GET", "/api/reports/files/..%2F..%2Fpom.xml",
                "Второй вариант из методички: попытка прочитать pom.xml проекта.", ADMIN, tests=[codes(400)]),
            req("5.5 Нет файла → 404", "GET", "/api/reports/files/overdue-1999-01-01.csv", "Имя корректное, но такого отчёта нет.", ADMIN, tests=[codes(404)]),
        ),
        folder("Задание 6. Асинхронная обработка",
               "@Async на пуле coverExecutor (потоки cover-1…cover-4): после загрузки обложки миниатюра шириной 200 px делается в фоне. "
               "В логе IDEA: [cover-1] «Миниатюра обложки готова …» уже ПОСЛЕ ответа 204.",
            req("6.1 Загрузить обложку 400×300", "PUT", "/api/books/9785446109606/cover",
                "Ответ 204 приходит сразу, миниатюра ещё не готова: загрузка не ждёт фоновую задачу.", ADMIN,
                file="cover.png", tests=[codes(204), "pm.test('ответ не ждёт обработку (< 500 мс)', () => pm.expect(pm.response.responseTime).to.be.below(500));"]),
            req("6.2 Исходник: запоминаем размер", "GET", "/api/books/9785446109606/cover", "Размер исходной картинки в байтах.",
                tests=[codes(200), "pm.collectionVariables.set('coverBytes', pm.response.stream.length);"]),
            req("6.3 ?size=small → миниатюра 200 px", "GET", "/api/books/9785446109606/cover?size=small",
                "Через секунду миниатюра готова: ответ меньше исходника. Если миниатюры ещё нет, отдаётся исходник.",
                pre=[wait(1000)],
                tests=[codes(200),
                       "pm.test('миниатюра меньше исходника', () => pm.expect(pm.response.stream.length).to.be.below(Number(pm.collectionVariables.get('coverBytes'))));"]),
            req("6.4 Битая картинка с сигнатурой PNG → 204", "PUT", "/api/books/9785446109606/cover",
                "Первые байты PNG, проверку типа файл проходит, исходник сохраняется. В фоне ImageIO не может её прочитать: "
                "ошибка только пишется в лог (поток cover-N) и не влияет на загрузку.", ADMIN,
                file="broken.png", tests=[codes(204)]),
            req("6.5 ?size=small у битой → отдаётся исходник", "GET", "/api/books/9785446109606/cover?size=small",
                "Миниатюры нет (фоновая задача упала), поэтому отдаётся исходный файл: размер совпадает с broken.png.",
                pre=[wait(1000)],
                tests=[codes(200), f"pm.test('отдан исходник ({broken_size} байт)', () => pm.expect(pm.response.stream.length).to.eql({broken_size}));"]),
            req("6.6 Убрать тестовую обложку", "DELETE", "/api/books/9785446109606/cover", "Уборка после проверки.", ADMIN, tests=[codes(204)]),
        ),
    ],
}

(out / "Library-Lab7.postman_collection.json").write_text(json.dumps(col, ensure_ascii=False, indent=2))
print("ok", sum(len(f["item"]) for f in col["item"]), "requests in", len(col["item"]), "folders")
