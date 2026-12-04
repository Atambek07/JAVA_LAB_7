# API_EXAMPLES — ЛР 7: все эндпоинты проекта «Библиотека»

Документ описывает **все** эндпоинты проекта на момент ЛР 7. Разделы 1–11 перенесены из
ЛР 6: эти контракты в ЛР 7 не менялись (подтверждено тестами `SecurityMatrixTest`,
`AuthIntegrationTest`, `LibraryApiIntegrationTest` — все зелёные), ответы сняты 2026-12-04 на
порту 8086. Разделы 12–14 — новые эндпоинты ЛР 7, ответы сняты 2026-12-05 с jar ЛР 7 на
порту 8097 (временная PostgreSQL 17, настоящий Open Library). Единственное изменение старых
ответов: `GET /api/books/{isbn}` теперь увеличивает счётчик просмотров (в теле не видно).

---


Все ответы ниже **сняты с работающего приложения** (`java -jar target/library-1.0-SNAPSHOT.jar`
на временной пустой БД PostgreSQL 17, 2026-12-04). Служебные заголовки `Date`, `Keep-Alive`,
`Connection`, `Vary`, `Cache-Control`, `Pragma`, `Expires`, `Transfer-Encoding`,
`Content-Length` убраны для краткости. Каждый ответ содержит заголовки безопасности,
которые добавляет Spring Security: `X-Content-Type-Options: nosniff`, `X-XSS-Protection: 0`,
`X-Frame-Options: DENY`, а также `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`.

Порт в примерах — `8086` (так запускалась проверка); по умолчанию приложение слушает `8080`.
Токены в ответах сокращены, пароли в командах заменены на `***`: реальные значения
в документацию не попадают.

## Содержание

1. [Как получить токен и под какой ролью](#1-как-получить-токен-и-под-какой-ролью)
2. [Права доступа](#2-права-доступа)
3. [Аутентификация `/api/auth/**`](#3-аутентификация-apiauth)
4. [Администрирование `/api/admin/**`](#4-администрирование-apiadmin)
5. [Текущий читатель `/api/me/**`](#5-текущий-читатель-apime)
6. [Книги `/api/books/**`](#6-книги-apibooks)
7. [Читатели `/api/readers/**`](#7-читатели-apireaders)
8. [Выдачи `/api/loans/**`](#8-выдачи-apiloans)
9. [Отчёты `/api/reports/**`](#9-отчёты-apireports)
10. [Персоны `/api/persons/**` (доп. фича ЛР 5)](#10-персоны-apipersons-доп-фича-лр-5)
11. [Ошибки 401 и 403](#11-ошибки-401-и-403)
12. [ЛР 7: сведения Open Library](#12-лр-7-сведения-open-library)
13. [ЛР 7: обложки и импорт CSV](#13-лр-7-обложки-и-импорт-csv)
14. [ЛР 7: просмотры и файлы отчётов](#14-лр-7-просмотры-и-файлы-отчётов)

## 1. Как получить токен и под какой ролью

| Роль | Как получить учётку | Как войти |
|---|---|---|
| `READER` | `POST /api/auth/register` (сам) | `POST /api/auth/login` |
| `LIBRARIAN` | создаёт администратор: `POST /api/admin/librarians` | `POST /api/auth/login` |
| `ADMIN` | создаётся при старте из `ADMIN_USERNAME` / `ADMIN_PASSWORD` | `POST /api/auth/login` |

```bash
# вход и сохранение токена в переменную (нужен jq)
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -r .accessToken)

# запрос с токеном
curl http://localhost:8080/api/readers -H "Authorization: Bearer $TOKEN"
```

Access-токен живёт 15 минут (`expiresIn: 900`). Новую пару даёт
`POST /api/auth/refresh` с `refreshToken` из ответа входа (живёт 7 дней, одноразовый).

В Swagger UI (`/swagger-ui.html`): нажмите **Authorize**, вставьте `accessToken` без слова
`Bearer` — защищённые операции (отмечены замком) будут выполняться с заголовком
`Authorization: Bearer <токен>`.

## 2. Права доступа

| Запрос | Аноним | READER | LIBRARIAN | ADMIN |
|---|:-:|:-:|:-:|:-:|
| `/api/auth/register`, `/login`, `/refresh` | ✅ | ✅ | ✅ | ✅ |
| `POST /api/auth/logout` | 401 | ✅ | ✅ | ✅ |
| Swagger UI, `/v3/api-docs/**` | ✅ | ✅ | ✅ | ✅ |
| `GET /api/books/**` (в т. ч. ЛР 7: `…/details`, `…/cover`) | ✅ | ✅ | ✅ | ✅ |
| `POST /api/books/details/batch` (ЛР 7) | ✅ | ✅ | ✅ | ✅ |
| `POST/PUT/DELETE /api/books/**` (в т. ч. ЛР 7: `PUT/DELETE …/cover`, `POST /api/books/import`) | 401 | 403 | ✅ | ✅ |
| `/api/readers/**` | 401 | 403 | ✅ | ✅ |
| `GET /api/loans/{id}` | 401 | только своя, иначе 403 | ✅ | ✅ |
| остальные `/api/loans/**` | 401 | 403 | ✅ | ✅ |
| `/api/reports/**` (в т. ч. ЛР 7: `/views`, `/files`, `/files/{name}`) | 401 | 403 | ✅ | ✅ |
| `/api/admin/**` | 401 | 403 | 403 | ✅ |
| `/api/persons/**` | 401 | 403 | 403 | ✅ |
| `/api/me/**` | 401 | ✅ | 403 | 403 |
| любой другой путь | 401 | по существованию (404) | … | … |

## 3. Аутентификация `/api/auth/**`

### Регистрация читателя

```bash
curl -X POST http://localhost:8086/api/auth/register -H "Content-Type: application/json" -d '{"username":"aibek","password":"***","fullName":"Айбек Токтоматов","category":"STUDENT"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/me
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":2,"username":"aibek","role":"READER","cardNumber":"R-00004"}
```

### Регистрация: слабый пароль

```bash
curl -X POST http://localhost:8086/api/auth/register -H "Content-Type: application/json" -d '{"username":"weak","password":"***","fullName":"X","category":"GUEST"}'
```

Ответ:

```http
HTTP/1.1 400 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Переданные данные не прошли проверку","instance":"/api/auth/register","status":400,"title":"Bad Request","errors":[{"field":"password","message":"Пароль: не менее 8 символов, должен содержать буквы и цифры"}]}
```

### Регистрация: имя занято

```bash
curl -X POST http://localhost:8086/api/auth/register -H "Content-Type: application/json" -d '{"username":"aibek","password":"***","fullName":"Другой","category":"GUEST"}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Имя пользователя aibek уже занято","instance":"/api/auth/register","status":409,"title":"Conflict"}
```

### Вход читателя

```bash
curl -X POST http://localhost:8086/api/auth/login -H "Content-Type: application/json" -d '{"username":"aibek","password":"***"}'
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 329

{"accessToken":"eyJ...(сокращено)","tokenType":"Bearer","expiresIn":900,"refreshToken":"(43 символа base64url)","refreshExpiresIn":604800}
```

### Вход: неверный пароль

```bash
curl -X POST http://localhost:8086/api/auth/login -H "Content-Type: application/json" -d '{"username":"aibek","password":"***"}'
```

Ответ:

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Неверное имя пользователя или пароль","instance":"/api/auth/login","status":401,"title":"Unauthorized"}
```

### Вход: неизвестный пользователь

```bash
curl -X POST http://localhost:8086/api/auth/login -H "Content-Type: application/json" -d '{"username":"ghost","password":"***"}'
```

Ответ:

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Неверное имя пользователя или пароль","instance":"/api/auth/login","status":401,"title":"Unauthorized"}
```

### Обновление токенов

```bash
curl -X POST http://localhost:8086/api/auth/refresh -H "Content-Type: application/json" -d '{"refreshToken":"<refresh>"}'
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 329

{"accessToken":"eyJ...(сокращено)","tokenType":"Bearer","expiresIn":900,"refreshToken":"(43 символа base64url)","refreshExpiresIn":604800}
```

### Повторное использование refresh-токена

```bash
curl -X POST http://localhost:8086/api/auth/refresh -H "Content-Type: application/json" -d '{"refreshToken":"<refresh>"}'
```

Ответ:

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Токен обновления недействителен или истёк","instance":"/api/auth/refresh","status":401,"title":"Unauthorized"}
```

### Выход

```bash
curl -X POST http://localhost:8086/api/auth/logout -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 204 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
```


## 4. Администрирование `/api/admin/**`

### Админ создаёт библиотекаря

```bash
curl -X POST http://localhost:8086/api/admin/librarians -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d '{"username":"librarian1","password":"***"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/admin/librarians/3
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":3,"username":"librarian1","role":"LIBRARIAN","cardNumber":null}
```

### Читатель пытается создать библиотекаря

```bash
curl -X POST http://localhost:8086/api/admin/librarians -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d '{"username":"x123","password":"***"}'
```

Ответ:

```http
HTTP/1.1 403 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/admin/librarians","status":403,"title":"Forbidden"}
```


## 5. Текущий читатель `/api/me/**`

Номер билета берётся из утверждения `cardNumber` токена — параметра запроса нет,
чужие данные запросить невозможно.

### GET /api/me (читатель)

```bash
curl http://localhost:8086/api/me -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 90

{"cardNumber":"R-00004","fullName":"Айбек Токтоматов","category":"STUDENT"}
```

### GET /api/me библиотекарем

```bash
curl http://localhost:8086/api/me -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 403 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/me","status":403,"title":"Forbidden"}
```

### GET /api/me/loans (читатель)

```bash
curl http://localhost:8086/api/me/loans -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 135

[{"id":1,"isbn":"9785446109149","cardNumber":"R-00004","issuedOn":"2026-12-04","dueOn":"2026-12-18","returnedOn":null,"overdue":false}]
```


## 6. Книги `/api/books/**`

`GET` — без токена; изменение — токен LIBRARIAN или ADMIN (`$TOKEN`).

### GET /api/books (страница)

```bash
curl http://localhost:8086/api/books?size=2&sort=title
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"content":[{"isbn":"9785446111012","title":"Java. Библиотека профессионала","authors":["Кей Хорстманн","Гари Корнелл"],"year":2022,"totalCopies":3,"availableCopies":3,"version":0},{"isbn":"9785446109149","title":"Java. Эффективное программирование","authors":["Джошуа Блох"],"year":2019,"totalCopies":2,"availableCopies":2,"version":0}],"page":0,"size":2,"totalElements":4,"totalPages":2}
```

### GET /api/books?q=java

```bash
curl http://localhost:8086/api/books?q=java&size=5
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"content":[{"isbn":"9785446109149","title":"Java. Эффективное программирование","authors":["Джошуа Блох"],"year":2019,"totalCopies":2,"availableCopies":2,"version":0},{"isbn":"9785446111012","title":"Java. Библиотека профессионала","authors":["Кей Хорстманн","Гари Корнелл"],"year":2022,"totalCopies":3,"availableCopies":3,"version":0}],"page":0,"size":5,"totalElements":2,"totalPages":1}
```

### GET /api/books/search

```bash
curl -G http://localhost:8086/api/books/search --data-urlencode "author=Блох" -d available=true -d size=5
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"content":[],"page":0,"size":5,"totalElements":0,"totalPages":0}
```

### GET /api/books/{isbn}

```bash
curl http://localhost:8086/api/books/978-5-4461-0914-9
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"isbn":"9785446109149","title":"Java. Эффективное программирование","authors":["Джошуа Блох"],"year":2019,"totalCopies":2,"availableCopies":2,"version":0}
```

### GET /api/books/{isbn} — нет книги

```bash
curl http://localhost:8086/api/books/9780134685991
```

Ответ:

```http
HTTP/1.1 404 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Книга с ISBN 9780134685991 не найдена в каталоге","instance":"/api/books/9780134685991","status":404,"title":"Not Found"}
```

### POST /api/books

```bash
curl -X POST http://localhost:8086/api/books -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"isbn":"978-0-13-468599-1","title":"Effective Java","authors":["Joshua Bloch"],"year":2018,"copies":2}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/books/9780134685991
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"isbn":"9780134685991","title":"Effective Java","authors":["Joshua Bloch"],"year":2018,"totalCopies":2,"availableCopies":2,"version":0}
```

### POST /api/books — ошибки валидации

```bash
curl -X POST http://localhost:8086/api/books -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"isbn":"","title":"","authors":[],"year":1000,"copies":0}'
```

Ответ:

```http
HTTP/1.1 400 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Переданные данные не прошли проверку","instance":"/api/books","status":400,"title":"Bad Request","errors":[{"field":"isbn","message":"ISBN обязателен"},{"field":"title","message":"Название книги обязательно"},{"field":"authors","message":"Список авторов не может быть пустым"},{"field":"year","message":"Год издания должен быть не меньше 1450"},{"field":"copies","message":"Количество экземпляров должно быть не меньше 1"}]}
```

### PUT /api/books/{isbn}

```bash
curl -X PUT http://localhost:8086/api/books/9780134685991 -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"title":"Effective Java, 3rd","year":2018,"copies":3,"version":0}'
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"isbn":"9780134685991","title":"Effective Java, 3rd","authors":["Joshua Bloch"],"year":2018,"totalCopies":3,"availableCopies":3,"version":1}
```

### PUT /api/books/{isbn} — устаревшая версия

```bash
curl -X PUT http://localhost:8086/api/books/9780134685991 -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"title":"X","year":2018,"copies":3,"version":0}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Данные были изменены другим пользователем: версия устарела. Получите актуальные данные и повторите попытку.","instance":"/api/books/9780134685991","status":409,"title":"Conflict"}
```

### DELETE /api/books/{isbn}

```bash
curl -X DELETE http://localhost:8086/api/books/9780134685991 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 204 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
```

### Читатель создаёт книгу

```bash
curl -X POST http://localhost:8086/api/books -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d '{"isbn":"978-0-13-468599-1","title":"Effective Java","authors":["Joshua Bloch"],"year":2018,"copies":1}'
```

Ответ:

```http
HTTP/1.1 403 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/books","status":403,"title":"Forbidden"}
```

### Анонимный GET /api/books?size=1

```bash
curl http://localhost:8086/api/books?size=1
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 257

{"content":[{"isbn":"9785446109149","title":"Java. Эффективное программирование","authors":["Джошуа Блох"],"year":2019,"totalCopies":2,"availableCopies":1,"version":0}],"page":0,"size":1,"totalElements":4,"totalPages":4}
```


## 7. Читатели `/api/readers/**`

### GET /api/readers

```bash
curl http://localhost:8086/api/readers -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

[{"cardNumber":"R-00001","fullName":"Нуртилек Калыгулов","category":"STUDENT"},{"cardNumber":"R-00002","fullName":"Алексей Смирнов","category":"GUEST"},{"cardNumber":"R-00003","fullName":"Иван Петров","category":"TEACHER"}]
```

### GET /api/readers/{cardNumber}

```bash
curl http://localhost:8086/api/readers/R-00001 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"cardNumber":"R-00001","fullName":"Нуртилек Калыгулов","category":"STUDENT"}
```

### POST /api/readers

```bash
curl -X POST http://localhost:8086/api/readers -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00100","fullName":"Мария Иванова","category":"TEACHER"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/readers/R-00100
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"cardNumber":"R-00100","fullName":"Мария Иванова","category":"TEACHER"}
```

### POST /api/readers — номер занят

```bash
curl -X POST http://localhost:8086/api/readers -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00100","fullName":"Мария Иванова","category":"TEACHER"}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Читатель с номером билета R-00100 уже зарегистрирован","instance":"/api/readers","status":409,"title":"Conflict"}
```

### GET /api/readers/{cardNumber}/loans

```bash
curl http://localhost:8086/api/readers/R-00003/loans -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

[{"id":2,"isbn":"9785446109149","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false},{"id":3,"isbn":"9785446109606","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false}]
```


## 8. Выдачи `/api/loans/**`

### POST /api/loans

```bash
curl -X POST http://localhost:8086/api/loans -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00002","isbn":"9785170906302"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/loans/1
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":1,"isbn":"9785170906302","cardNumber":"R-00002","issuedOn":"2026-12-04","dueOn":"2026-12-11","returnedOn":null,"overdue":false}
```

### POST /api/loans — лимит GUEST (1 книга)

```bash
curl -X POST http://localhost:8086/api/loans -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00002","isbn":"9785446109606"}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Превышен лимит книг на руках (1) для читателя R-00002","instance":"/api/loans","status":409,"title":"Conflict"}
```

### POST /api/loans — нет экземпляров

```bash
curl -X POST http://localhost:8086/api/loans -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00001","isbn":"9785170906302"}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Нет свободных экземпляров книги Война и мир ","instance":"/api/loans","status":409,"title":"Conflict"}
```

### POST /api/loans/batch

```bash
curl -X POST http://localhost:8086/api/loans/batch -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"cardNumber":"R-00003","isbns":["9785446109149","9785446109606"]}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/loans/batch
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

[{"id":2,"isbn":"9785446109149","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false},{"id":3,"isbn":"9785446109606","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false}]
```

### GET /api/loans

```bash
curl http://localhost:8086/api/loans?status=active&size=5 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"content":[{"id":2,"isbn":"9785446109149","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false},{"id":1,"isbn":"9785170906302","cardNumber":"R-00002","issuedOn":"2026-12-04","dueOn":"2026-12-11","returnedOn":null,"overdue":false},{"id":3,"isbn":"9785446109606","cardNumber":"R-00003","issuedOn":"2026-12-04","dueOn":"2027-01-03","returnedOn":null,"overdue":false}],"page":0,"size":5,"totalElements":3,"totalPages":1}
```

### GET /api/loans/{id}

```bash
curl http://localhost:8086/api/loans/1 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":1,"isbn":"9785170906302","cardNumber":"R-00002","issuedOn":"2026-12-04","dueOn":"2026-12-11","returnedOn":null,"overdue":false}
```

### POST /api/loans/{id}/return

```bash
curl -X POST http://localhost:8086/api/loans/1/return -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":1,"isbn":"9785170906302","cardNumber":"R-00002","issuedOn":"2026-12-04","dueOn":"2026-12-11","returnedOn":"2026-12-04","overdue":false}
```

### POST /api/loans/{id}/return — нет выдачи

```bash
curl -X POST http://localhost:8086/api/loans/999/return -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 404 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Выдача с номером 999 не найдена","instance":"/api/loans/999/return","status":404,"title":"Not Found"}
```

### Библиотекарь выдаёт книгу читателю R-00004

```bash
curl -X POST http://localhost:8086/api/loans -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d '{"cardNumber":"R-00004","isbn":"9785446109149"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/loans/1
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":1,"isbn":"9785446109149","cardNumber":"R-00004","issuedOn":"2026-12-04","dueOn":"2026-12-18","returnedOn":null,"overdue":false}
```

### Библиотекарь выдаёт книгу читателю R-00001

```bash
curl -X POST http://localhost:8086/api/loans -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d '{"cardNumber":"R-00001","isbn":"9785446111012"}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/loans/2
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":2,"isbn":"9785446111012","cardNumber":"R-00001","issuedOn":"2026-12-04","dueOn":"2026-12-18","returnedOn":null,"overdue":false}
```

### GET /api/loans/1 — своя выдача

```bash
curl http://localhost:8086/api/loans/1 -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json
Content-Length: 133

{"id":1,"isbn":"9785446109149","cardNumber":"R-00004","issuedOn":"2026-12-04","dueOn":"2026-12-18","returnedOn":null,"overdue":false}
```

### GET /api/loans/2 — чужая выдача

```bash
curl http://localhost:8086/api/loans/2 -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 403 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/loans/2","status":403,"title":"Forbidden"}
```


## 9. Отчёты `/api/reports/**`

### GET /api/reports/top

```bash
curl http://localhost:8086/api/reports/top?n=3 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

[{"title":"Java. Эффективное программирование","loans":1},{"title":"Война и мир","loans":1},{"title":"Чистый код","loans":1}]
```

### GET /api/reports/by-category

```bash
curl http://localhost:8086/api/reports/by-category -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"GUEST":1,"STUDENT":0,"TEACHER":2}
```

### GET /api/reports/authors

```bash
curl http://localhost:8086/api/reports/authors -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

["Joshua Bloch","Гари Корнелл","Джошуа Блох","Кей Хорстманн","Л. Н. Толстой","Роберт Мартин"]
```


## 10. Персоны `/api/persons/**` (доп. фича ЛР 5)

С ЛР 6 путь изменён: было `/api/users`, стало `/api/persons`; доступ — только ADMIN.

### GET /api/persons

```bash
curl http://localhost:8086/api/persons?size=5 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"content":[{"id":1,"name":"Atambek","age":19,"inn":22406200801061},{"id":2,"name":"Alina","age":21,"inn":12005200600845}],"page":0,"size":5,"totalElements":2,"totalPages":1}
```

### GET /api/persons/{id}

```bash
curl http://localhost:8086/api/persons/1 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":1,"name":"Atambek","age":19,"inn":22406200801061}
```

### POST /api/persons

```bash
curl -X POST http://localhost:8086/api/persons -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"name":"Бекзат","age":20,"inn":21234567890123}'
```

Ответ:

```http
HTTP/1.1 201 
Location: /api/persons/3
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":3,"name":"Бекзат","age":20,"inn":21234567890123}
```

### POST /api/persons — ИНН занят

```bash
curl -X POST http://localhost:8086/api/persons -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"name":"Бекзат","age":20,"inn":21234567890123}'
```

Ответ:

```http
HTTP/1.1 409 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Персона с ИНН 21234567890123 уже зарегистрирована","instance":"/api/persons","status":409,"title":"Conflict"}
```

### PUT /api/persons/{id}

```bash
curl -X PUT http://localhost:8086/api/persons/3 -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" -d '{"name":"Бекзат А.","age":21}'
```

Ответ:

```http
HTTP/1.1 200 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/json

{"id":3,"name":"Бекзат А.","age":21,"inn":21234567890123}
```

### DELETE /api/persons/{id}

```bash
curl -X DELETE http://localhost:8086/api/persons/3 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 204 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
```

### GET /api/persons/{id} — нет

```bash
curl http://localhost:8086/api/persons/3 -H "Authorization: Bearer $TOKEN"
```

Ответ:

```http
HTTP/1.1 404 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Персона с id 3 не найдена","instance":"/api/persons/3","status":404,"title":"Not Found"}
```

### Persons библиотекарем

```bash
curl http://localhost:8086/api/persons -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 403 
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/persons","status":403,"title":"Forbidden"}
```


## 11. Ошибки 401 и 403

Все отказы — `application/problem+json` (RFC 9457). 401 дополнительно содержит
заголовок `WWW-Authenticate: Bearer`.

| Код | Когда | `detail` |
|---|---|---|
| 401 | вход с неверным именем **или** паролем (ответ одинаковый) | `Неверное имя пользователя или пароль` |
| 401 | нет токена, токен истёк, подпись чужим ключом, мусор в заголовке | `Требуется аутентификация: токен отсутствует, недействителен или истёк` |
| 401 | refresh-токен неизвестен, уже использован, истёк, или был logout | `Токен обновления недействителен или истёк` |
| 403 | роль не подходит (URL-правило) или `@PreAuthorize` отказал (чужая выдача) | `Недостаточно прав для выполнения операции` |

### GET /api/me без токена

```bash
curl http://localhost:8086/api/me
```

Ответ:

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/me","status":401,"title":"Unauthorized"}
```

### GET /api/me с испорченной подписью

```bash
curl http://localhost:8086/api/me -H "Authorization: Bearer <token>"
```

Ответ:

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
X-Content-Type-Options: nosniff
X-XSS-Protection: 0
X-Frame-Options: DENY
Content-Type: application/problem+json

{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/me","status":401,"title":"Unauthorized"}
```


## 12. ЛР 7: сведения Open Library

Ниже `B=http://localhost:8097`. Токен администратора — как в разделе 1 (`$TOKEN`), токен
читателя `reader1` — `$RT`.

### GET /api/books/{isbn}/details

Книга добавлена в каталог импортом (раздел 13), Open Library её знает.

```bash
curl -i $B/api/books/9780134685991/details
```

```http
HTTP/1.1 200 
Content-Type: application/json
Content-Length: 153

{"publisher":"Addison-Wesley Professional","pages":416,"publishDate":"December 27, 2017","coverUrl":"https://covers.openlibrary.org/b/id/12420356-L.jpg"}
```

### GET /api/books/{isbn}/details — повтор (из кэша)

```bash
curl -s -o /dev/null -w '%{http_code} %{time_total}s\n' $B/api/books/9780134685991/details
```

```
200 0.005920s
```

В журнале приложения по этому ISBN только одна строка `Запрос к Open Library: ISBN 9780134685991`.

### GET /api/books/{isbn}/details — книги нет в каталоге

```bash
curl -i $B/api/books/9781111111113/details
```

```http
HTTP/1.1 404 
Content-Type: application/problem+json

{"detail":"Книга с ISBN 9781111111113 не найдена в каталоге","instance":"/api/books/9781111111113/details","status":404,"title":"Not Found"}
```

### GET /api/books/{isbn}/details — Open Library не знает книгу

Книга `9781617294545` есть в каталоге, Open Library отвечает 404. Текст ошибки снят из
пакетного ответа ниже; одиночный запрос возвращает его в ProblemDetail со статусом 404:

```http
HTTP/1.1 404 
Content-Type: application/problem+json

{"detail":"Open Library не знает книгу с ISBN 9781617294545","instance":"/api/books/9781617294545/details","status":404,"title":"Not Found"}
```

### GET /api/books/{isbn}/details — 502 и 504

Вживую не воспроизводились (Open Library был доступен). Формат — из
`BookDetailsControllerTest.externalError_returns502` и `timeout_returns504`:

```http
HTTP/1.1 502 
Content-Type: application/problem+json

{"detail":"Open Library ответил ошибкой 503","instance":"/api/books/9780134685991/details","status":502,"title":"Bad Gateway"}
```

```http
HTTP/1.1 504 
Content-Type: application/problem+json

{"detail":"Open Library не ответил вовремя","instance":"/api/books/9780134685991/details","status":504,"title":"Gateway Timeout"}
```

При 5xx и тайм-аутах клиент сначала делает до 3 попыток (доп. задание), и только потом
отвечает 502/504. Отказ соединения/DNS — 502 сразу.

### POST /api/books/details/batch

Открыт без токена.

```bash
curl -i -X POST $B/api/books/details/batch -H 'Content-Type: application/json' \
  -d '{"isbns":["9780134685991","9781617294545"]}'
```

```http
HTTP/1.1 200 
Content-Type: application/json
Content-Length: 315

[{"isbn":"9780134685991","details":{"publisher":"Addison-Wesley Professional","pages":416,"publishDate":"December 27, 2017","coverUrl":"https://covers.openlibrary.org/b/id/12420356-L.jpg"},"error":null},{"isbn":"9781617294545","details":null,"error":"Open Library не знает книгу с ISBN 9781617294545"}]
```

Возможные тексты `error`: `Книга с ISBN … не найдена в каталоге`, `Open Library не знает книгу
с ISBN …`, `Open Library ответил ошибкой 503`, `Open Library не ответил вовремя`,
`Превышено время ожидания (5 с)`, сообщение о неверном формате ISBN.

### POST /api/books/details/batch — пустой список или больше 20

`{"isbns":[]}` или 21 ISBN → 400 `application/problem+json` с массивом `errors`
(`Список ISBN не должен быть пустым` / `Не более 20 ISBN за один запрос`) —
`BookDetailsControllerTest.batch_empty_returns400`, `batch_moreThan20_returns400`.

## 13. ЛР 7: обложки и импорт CSV

### PUT /api/books/{isbn}/cover (администратор, PNG 400×300)

```bash
curl -i -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $TOKEN" -F file=@cover.png
```

```http
HTTP/1.1 204 
```

### GET /api/books/{isbn}/cover (без токена)

```bash
curl -s -o /dev/null -w '%{http_code} %{content_type} %{size_download} bytes\n' $B/api/books/9785446109606/cover
```

```
200 image/png 164892 bytes
```

### GET /api/books/{isbn}/cover?size=small

Через секунду после загрузки миниатюра готова:

```bash
curl -s -o small.png -w '%{http_code} %{content_type} %{size_download} bytes\n' "$B/api/books/9785446109606/cover?size=small"
```

```
200 image/png 25341 bytes
```

Размер — 200×150 (журнал: `[cover-1] … Миниатюра обложки готова: 9785446109606-small.png (200x150)`).
Пока миниатюры нет (или её не удалось построить), отдаётся исходный файл.

### PUT …/cover — текст под видом PNG → 415

```bash
echo 'это не картинка' > fake.png
curl -i -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $TOKEN" -F "file=@fake.png;type=image/png"
```

```http
HTTP/1.1 415 
Content-Type: application/problem+json

{"detail":"Допускаются только изображения PNG и JPEG (тип определяется по содержимому файла)","instance":"/api/books/9785446109606/cover","status":415,"title":"Unsupported Media Type"}
```

### PUT …/cover — файл 3 МБ → 413

```bash
head -c 3000000 /dev/zero > big.png
curl -i -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $TOKEN" -F "file=@big.png;type=image/png"
```

```http
HTTP/1.1 100 

HTTP/1.1 413 
Content-Type: application/problem+json

{"detail":"Файл слишком большой: допускается не более 2 МБ","instance":"/api/books/9785446109606/cover","status":413,"title":"Content Too Large"}
```

### PUT …/cover — читатель → 403

```bash
curl -i -X PUT $B/api/books/9785446109606/cover -H "Authorization: Bearer $RT" -F file=@cover.png
```

```http
HTTP/1.1 403 
Content-Type: application/problem+json

{"detail":"Недостаточно прав для выполнения операции","instance":"/api/books/9785446109606/cover","status":403,"title":"Forbidden"}
```

### DELETE …/cover — без токена → 401

```bash
curl -i -X DELETE $B/api/books/9785446109606/cover
```

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
Content-Type: application/problem+json

{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/books/9785446109606/cover","status":401,"title":"Unauthorized"}
```

### DELETE …/cover (библиотекарь/администратор)

```bash
curl -i -X DELETE $B/api/books/9785446109606/cover -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 204 
```

Этот ответ в живой проверке не снимался — он из `BookFilesIntegrationTest`. Удаляются исходный
файл и миниатюра; повторный DELETE — тоже 204; книги нет — 404
(`BookFilesIntegrationTest.coverLifecycle_uploadGetReplaceDelete`).

### GET …/cover — обложки нет → 404

```bash
curl -i $B/api/books/9785446109149/cover
```

```http
HTTP/1.1 404 
Content-Type: application/problem+json

{"detail":"У книги с ISBN 9785446109149 нет обложки","instance":"/api/books/9785446109149/cover","status":404,"title":"Not Found"}
```

### POST /api/books/import

```bash
printf 'isbn;title;authors;year;copies\n978-1-61729-454-5;Spring in Action;Craig Walls;2022;1\n978-5-4461-0914-9;Дубль;Автор;2019;1\n978-0-00-000000-0;Без года;Автор;abc;1\n' > books.csv
curl -i $B/api/books/import -H "Authorization: Bearer $TOKEN" -F file=@books.csv
```

```http
HTTP/1.1 200 
Content-Type: application/json
Content-Length: 143

{"added":1,"errors":["Строка 4: нечисловой год 'abc'","ISBN 9785446109149: книга уже есть в каталоге"]}
```

Читатель → 403; запрос не `multipart/form-data` → 415 (`SecurityMatrixTest`).

## 14. ЛР 7: просмотры и файлы отчётов

### GET /api/reports/views

```bash
curl -i $B/api/reports/views -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 200 
Content-Type: application/json
Content-Length: 2

{}
```

Пусто: в этом запуске `GET /api/books/{isbn}` не вызывался. После двух просмотров книги:
`{"9785446109606":2}`. Ключи отсортированы по ISBN.

### GET /api/reports/files

Приложение запущено с `APP_OVERDUE_CRON="0 * * * * *"`; отчёт сформирован в 03:31:00 потоком `scheduling-1`.

```bash
curl -i $B/api/reports/files -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 200 
Content-Type: application/json
Content-Length: 26

["overdue-2026-12-05.csv"]
```

### GET /api/reports/files/{name}

```bash
curl -i $B/api/reports/files/overdue-2026-12-05.csv -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 200 
Content-Disposition: attachment; filename="overdue-2026-12-05.csv"; filename*=UTF-8''overdue-2026-12-05.csv
Accept-Ranges: bytes
Content-Type: text/csv;charset=UTF-8
Content-Length: 44

cardNumber;fullName;title;dueOn;daysOverdue
```

(Просроченных выдач во временной БД не было — только заголовок. Пример строки:
`R-00001;Иванов Иван;Чистый код;2026-11-20;15`.)

### GET /api/reports/files/{name} — обход каталогов → 400

```bash
curl -i --path-as-is $B/api/reports/files/../application.properties -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 400 
Content-Type: application/json

{"timestamp":"2026-12-04T21:31:46.314Z","status":400,"error":"Bad Request","path":"/api/reports/files/../application.properties"}
```

```bash
curl -i $B/api/reports/files/..%2F..%2Fpom.xml -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 400 
Content-Type: text/html;charset=utf-8
Content-Language: en
Content-Length: 435

<!doctype html><html lang="en"><head><title>HTTP Status 400 – Bad Request</title>…</head><body><h1>HTTP Status 400 – Bad Request</h1></body></html>
```

```bash
curl -i $B/api/reports/files/%2E%2E -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 400 
Content-Type: application/json

{"timestamp":"2026-12-04T21:31:46.338Z","status":400,"error":"Bad Request","path":"/api/reports/files/%2E%2E"}
```

Первый и третий запросы отклоняет firewall Spring Security (`..` и закодированная точка в
пути), второй — Tomcat (закодированный `/`). Проверка `resolve` + `normalize` + `startsWith`
в `OverdueReportService` — второй рубеж (тест `OverdueReportServiceTest.pathOutsideReportsDir_rejected`);
если запрос до неё доходит, ответ — 400 в ProblemDetail
(`{"detail":"Недопустимое имя файла отчёта: …","status":400,"title":"Bad Request",…}`).

### GET /api/reports/files/{name} — нет файла → 404

```bash
curl -i $B/api/reports/files/overdue-1999-01-01.csv -H "Authorization: Bearer $TOKEN"
```

```http
HTTP/1.1 404 
Content-Type: application/problem+json

{"detail":"Файл отчёта overdue-1999-01-01.csv не найден","instance":"/api/reports/files/overdue-1999-01-01.csv","status":404,"title":"Not Found"}
```

### GET /api/reports/files — без токена → 401

```bash
curl -i $B/api/reports/files
```

```http
HTTP/1.1 401 
WWW-Authenticate: Bearer
Content-Type: application/problem+json

{"detail":"Требуется аутентификация: токен отсутствует, недействителен или истёк","instance":"/api/reports/files","status":401,"title":"Unauthorized"}
```

Читатель → 403 (`SecurityMatrixTest`).
