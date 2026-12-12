"""Генерирует Postman-коллекцию, окружение и тестовую обложку для LibraryProject."""
import json, struct, sys, zlib
from pathlib import Path

out = Path(sys.argv[1]); env_file = Path(sys.argv[2])
out.mkdir(exist_ok=True)
env = dict(l.split("=", 1) for l in env_file.read_text().split("\n") if "=" in l)
proj = out.parent

# PNG 400x300 без сторонних библиотек
w, h = 400, 300
raw = b"".join(b"\x00" + bytes([40, 90, 160]) * w for _ in range(h))
def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
(out / "cover.png").write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                                + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))

def script(kind, *lines): return {"listen": kind, "script": {"exec": list(lines), "type": "text/javascript"}}
def status(*codes):
    c = list(codes)
    return f"pm.test('статус {'/'.join(map(str, c))}', () => pm.expect(pm.response.code).to.be.oneOf({c}));"

ANON = ('Регистрация', 'Вход', 'refresh', 'Обновление токенов', 'без токена', 'Без токена')

def req(name, method, path, token=None, body=None, code=200, extra=(), form=None, pre=None, raw_token=None):
    r = {"method": method, "header": [], "url": "{{baseUrl}}" + path}
    t = raw_token or ("{{" + token + "}}" if token else None)
    if t:
        r["auth"] = {"type": "bearer", "bearer": [{"key": "token", "value": t, "type": "string"}]}
    elif any(w in name for w in ANON):  # вход/регистрация и проверки «без токена» — без авторизации
        r["auth"] = {"type": "noauth"}
    # иначе auth не задан: запрос наследует Bearer {{adminToken}} от коллекции
    if body is not None:
        r["header"].append({"key": "Content-Type", "value": "application/json"})
        txt = json.dumps(body, ensure_ascii=False, indent=2)
        for v in ("bookVersion", "personInn"):  # должны уйти числом, а не строкой
            txt = txt.replace('"{{%s}}"' % v, "{{%s}}" % v)
        r["body"] = {"mode": "raw", "raw": txt, "options": {"raw": {"language": "json"}}}
    if form:
        r["body"] = {"mode": "formdata", "formdata": [{"key": "file", "type": "file", "src": str(form)}]}
    codes = code if isinstance(code, tuple) else (code,)
    ev = [script("test", status(*codes), *extra)]
    if pre:
        ev.insert(0, script("prerequest", *pre))
    return {"name": name, "request": r, "event": ev}

def folder(name, *items): return {"name": name, "item": list(items)}
def save(var, expr): return f"if (pm.response.code < 300) pm.collectionVariables.set('{var}', {expr});"

col = {
    "info": {"name": "Library API (Lab 7)", "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json",
             "description": "Все эндпоинты LibraryProject. Запускать по порядку (Run collection): запросы сохраняют токены и id в переменные коллекции."},
    "auth": {"type": "bearer", "bearer": [{"key": "token", "value": "{{adminToken}}", "type": "string"}]},
    "event": [script("prerequest",
        "// уникальный суффикс на каждый прогон, чтобы повторный запуск не ловил 409",
        "if (!pm.collectionVariables.get('runId') || pm.info.requestName.startsWith('01')) {",
        "  const id = String(Date.now() % 100000).padStart(5, '0');",
        "  pm.collectionVariables.set('runId', id);",
        "  pm.collectionVariables.set('personInn', String(20000000000000 + Number(id) * 100000 + Math.floor(Math.random() * 100000)));",
        "}")],
    "variable": [{"key": k, "value": ""} for k in
                 ["runId", "personInn", "adminToken", "adminRefresh", "readerToken", "libToken", "readerCard",
                  "bookVersion", "loanId", "batchLoanIds", "personId", "reportFile"]],
    "item": [
        folder("1. Auth",
            req("01 Регистрация читателя", "POST", "/api/auth/register",
                body={"username": "reader_{{runId}}", "password": "Reader12345", "fullName": "Тестовый Читатель", "category": "STUDENT"},
                code=201, extra=[save("readerCard", "pm.response.json().cardNumber")]),
            req("02 Регистрация: слабый пароль → 400", "POST", "/api/auth/register",
                body={"username": "weak_{{runId}}", "password": "123", "fullName": "X", "category": "GUEST"}, code=400),
            req("03 Регистрация: имя занято → 409", "POST", "/api/auth/register",
                body={"username": "reader_{{runId}}", "password": "Reader12345", "fullName": "Другой", "category": "GUEST"}, code=409),
            req("04 Вход админа", "POST", "/api/auth/login", body={"username": "{{adminUsername}}", "password": "{{adminPassword}}"},
                extra=[save("adminToken", "pm.response.json().accessToken"), save("adminRefresh", "pm.response.json().refreshToken")]),
            req("05 Вход читателя", "POST", "/api/auth/login", body={"username": "reader_{{runId}}", "password": "Reader12345"},
                extra=[save("readerToken", "pm.response.json().accessToken")]),
            req("06 Вход: неверный пароль → 401", "POST", "/api/auth/login",
                body={"username": "reader_{{runId}}", "password": "Wrong12345"}, code=401),
            req("07 Админ создаёт библиотекаря", "POST", "/api/admin/librarians", "adminToken",
                body={"username": "lib_{{runId}}", "password": "Librarian123"}, code=201),
            req("08 Читатель создаёт библиотекаря → 403", "POST", "/api/admin/librarians", "readerToken",
                body={"username": "x_{{runId}}", "password": "Librarian123"}, code=403),
            req("09 Вход библиотекаря", "POST", "/api/auth/login", body={"username": "lib_{{runId}}", "password": "Librarian123"},
                extra=[save("libToken", "pm.response.json().accessToken")]),
            req("10 Обновление токенов (refresh)", "POST", "/api/auth/refresh", body={"refreshToken": "{{adminRefresh}}"},
                extra=[save("adminToken", "pm.response.json().accessToken")]),
            req("11 Повторный refresh → 401", "POST", "/api/auth/refresh", body={"refreshToken": "{{adminRefresh}}"}, code=401),
        ),
        folder("2. Books",
            req("Импорт CSV (books.csv)", "POST", "/api/books/import", "libToken", form="books.csv", code=(200, 201)),
            req("Список книг (страница)", "GET", "/api/books?size=10&sort=title"),
            req("Поиск ?q=java", "GET", "/api/books?q=java&size=5"),
            req("Поиск по автору /search", "GET", "/api/books/search?author=Блох&available=true&size=5"),
            req("Книга по ISBN", "GET", "/api/books/978-5-4461-0914-9"),
            req("Создать книгу", "POST", "/api/books", "libToken",
                body={"isbn": "978-0-13-468599-1", "title": "Effective Java", "authors": ["Joshua Bloch"], "year": 2018, "copies": 2},
                code=(201, 409)),
            req("Получить созданную книгу", "GET", "/api/books/9780134685991",
                extra=[save("bookVersion", "pm.response.json().version")]),
            req("Обновить книгу (PUT, version)", "PUT", "/api/books/9780134685991", "libToken",
                body={"title": "Effective Java, 3rd ({{runId}})", "year": 2018, "copies": 3, "version": "{{bookVersion}}"}),
            req("Обновить устаревшей версией → 409", "PUT", "/api/books/9780134685991", "libToken",
                body={"title": "X", "year": 2018, "copies": 3, "version": "{{bookVersion}}"}, code=409),
            req("Создать книгу: ошибки валидации → 400", "POST", "/api/books", "libToken",
                body={"isbn": "", "title": "", "authors": [], "year": 1000, "copies": 0}, code=400),
            req("Читатель создаёт книгу → 403", "POST", "/api/books", "readerToken",
                body={"isbn": "978-0-13-468599-1", "title": "X", "authors": ["Y"], "year": 2018, "copies": 1}, code=403),
            req("Сведения Open Library", "GET", "/api/books/9780134685991/details", code=(200, 404, 502, 504)),
            req("Сведения пачкой (batch)", "POST", "/api/books/details/batch", body={"isbns": ["9780134685991", "9785446109149"]}),
            req("Сведения пачкой: пустой список → 400", "POST", "/api/books/details/batch", body={"isbns": []}, code=400),
            req("Книги нет → 404", "GET", "/api/books/9781111111113", code=404),
        ),
        folder("3. Covers",
            req("Загрузить обложку (PNG)", "PUT", "/api/books/9785446109606/cover", "libToken", form="cover.png", code=(200, 201, 204)),
            req("Обложка", "GET", "/api/books/9785446109606/cover"),
            req("Обложка ?size=small", "GET", "/api/books/9785446109606/cover?size=small"),
            req("Читатель грузит обложку → 403", "PUT", "/api/books/9785446109606/cover", "readerToken", form="cover.png", code=403),
            req("Удалить обложку без токена → 401", "DELETE", "/api/books/9785446109606/cover", code=401),
            req("Удалить обложку", "DELETE", "/api/books/9785446109606/cover", "libToken", code=204),
            req("Обложки нет → 404", "GET", "/api/books/9785446109606/cover", code=404),
        ),
        folder("4. Readers",
            req("Список читателей", "GET", "/api/readers", "libToken"),
            req("Читатель по номеру билета", "GET", "/api/readers/{{readerCard}}", "libToken"),
            req("Создать читателя", "POST", "/api/readers", "libToken",
                body={"cardNumber": "R-{{runId}}", "fullName": "Мария Иванова", "category": "TEACHER"}, code=201),
            req("Создать читателя: номер занят → 409", "POST", "/api/readers", "libToken",
                body={"cardNumber": "R-{{runId}}", "fullName": "Мария Иванова", "category": "TEACHER"}, code=409),
        ),
        folder("5. Loans",
            req("Выдать книгу читателю", "POST", "/api/loans", "libToken",
                body={"cardNumber": "{{readerCard}}", "isbn": "9785446111012"}, code=201, extra=[save("loanId", "pm.response.json().id")]),
            req("Выдать пачкой (batch)", "POST", "/api/loans/batch", "libToken",
                body={"cardNumber": "R-{{runId}}", "isbns": ["9785170906302", "9785446109606"]}, code=201,
                extra=[save("batchLoanIds", "pm.response.json().map(l => l.id).join(',')")]),
            req("Активные выдачи", "GET", "/api/loans?status=active&size=5", "libToken"),
            req("Выдача по id (библиотекарь)", "GET", "/api/loans/{{loanId}}", "libToken"),
            req("Своя выдача (читатель)", "GET", "/api/loans/{{loanId}}", "readerToken"),
            req("Выдачи читателя", "GET", "/api/readers/{{readerCard}}/loans", "libToken"),
            req("Мой профиль /api/me", "GET", "/api/me", "readerToken"),
            req("Мои выдачи /api/me/loans", "GET", "/api/me/loans", "readerToken"),
            req("Вернуть книгу", "POST", "/api/loans/{{loanId}}/return", "libToken"),
            req("Вернуть книги из batch", "POST", "/api/loans/{{batchFirst}}/return", "libToken",
                pre=["pm.variables.set('batchFirst', pm.collectionVariables.get('batchLoanIds').split(',')[0]);"],
                extra=["// возвращаем остальные выдачи пачки, чтобы экземпляры не кончались между прогонами",
                       "pm.collectionVariables.get('batchLoanIds').split(',').slice(1).filter(Boolean).forEach(id =>",
                       "  pm.sendRequest({url: pm.variables.replaceIn('{{baseUrl}}') + '/api/loans/' + id + '/return', method: 'POST',",
                       "    header: {Authorization: 'Bearer ' + pm.collectionVariables.get('libToken')}},",
                       "    (e, r) => pm.test('возврат ' + id, () => pm.expect(r.code).to.eql(200))));"]),
            req("Вернуть несуществующую → 404", "POST", "/api/loans/999999/return", "libToken", code=404),
        ),
        folder("6. Reports",
            req("Топ книг", "GET", "/api/reports/top?n=3", "libToken"),
            req("По категориям", "GET", "/api/reports/by-category", "libToken"),
            req("Авторы", "GET", "/api/reports/authors", "libToken"),
            req("Просмотры", "GET", "/api/reports/views", "libToken"),
            req("Файлы отчётов", "GET", "/api/reports/files", "libToken",
                extra=[save("reportFile", "pm.response.json()[0] || 'overdue-1999-01-01.csv'")]),
            req("Скачать файл отчёта", "GET", "/api/reports/files/{{reportFile}}", "libToken", code=(200, 404)),
            req("Обход каталогов → 400", "GET", "/api/reports/files/..%2F..%2Fpom.xml", "libToken", code=400),
        ),
        folder("7. Persons (ADMIN)",
            req("Список персон", "GET", "/api/persons?size=5", "adminToken"),
            req("Создать персону", "POST", "/api/persons", "adminToken",
                body={"name": "Бекзат", "age": 20, "inn": "{{personInn}}"}, code=201, extra=[save("personId", "pm.response.json().id")]),
            req("ИНН занят → 409", "POST", "/api/persons", "adminToken", body={"name": "Бекзат", "age": 20, "inn": "{{personInn}}"}, code=409),
            req("Персона по id", "GET", "/api/persons/{{personId}}", "adminToken"),
            req("Обновить персону", "PUT", "/api/persons/{{personId}}", "adminToken", body={"name": "Бекзат А.", "age": 21}),
            req("Удалить персону", "DELETE", "/api/persons/{{personId}}", "adminToken", code=204),
            req("Персоны нет → 404", "GET", "/api/persons/{{personId}}", "adminToken", code=404),
        ),
        folder("8. Security errors",
            req("Без токена → 401", "GET", "/api/readers", code=401),
            req("Битый токен → 401", "GET", "/api/me", raw_token="eyJhbGciOiJIUzI1NiJ9.e30.bad", code=401),
            req("Читатель → /api/persons 403", "GET", "/api/persons", "readerToken", code=403),
            req("Библиотекарь → /api/me 403", "GET", "/api/me", "libToken", code=403),
            req("Выход (logout) читателя", "POST", "/api/auth/logout", "readerToken", code=204),
        ),
    ],
}

(out / "Library.postman_collection.json").write_text(json.dumps(col, ensure_ascii=False, indent=2))
(out / "Library-local.postman_environment.json").write_text(json.dumps({
    "name": "Library local", "values": [
        {"key": "baseUrl", "value": "http://localhost:8080", "enabled": True},
        {"key": "adminUsername", "value": env["ADMIN_USERNAME"], "enabled": True},
        {"key": "adminPassword", "value": env["ADMIN_PASSWORD"], "type": "secret", "enabled": True}]}, ensure_ascii=False, indent=2))
print("ok", sum(len(f["item"]) for f in col["item"]), "requests")
