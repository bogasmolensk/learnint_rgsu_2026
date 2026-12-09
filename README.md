# Equipment Request Service

Сервис заявок на оборудование. Сотрудники создают заявки, ответственные рассматривают их и принимают решение об одобрении или отклонении.

## Технологии

- Java 17
- Spring Boot 3.3.5
- Maven
- PostgreSQL
- Spring Data JPA
- Bean Validation
- Spring Security (HTTP Basic, bcrypt)
- Flyway (миграции схемы БД)
- Testcontainers (интеграционные тесты)
- Spring Boot Actuator (проверка состояния)
- springdoc OpenAPI / Swagger UI
- Docker / Docker Compose

## Требования

Основной способ запуска — Docker:
- Docker Desktop (запущен)
- Git

Для локальной сборки и тестов дополнительно:
- JDK 17
- Maven

Локальный сервер PostgreSQL нужен только для запуска без Docker.
Для тестов локальная база не требуется — она поднимается в контейнере автоматически.

## Быстрый запуск (Docker, рекомендуется)

```bash
git clone <адрес репозитория>
cd learnint_rgsu_2026
copy .env.example .env        # Linux/macOS: cp .env.example .env
docker compose up --build -d --wait
```

Первый запуск занимает несколько минут: скачиваются образы и собирается приложение.
База данных создаётся автоматически, миграции Flyway накатываются при старте приложения.
Приложение ждёт готовности PostgreSQL (healthcheck), поэтому порядок запуска соблюдать вручную не нужно.

Проверка готовности:
```bash
docker compose ps                              # db: healthy, app: running
curl http://localhost:8080/actuator/health     # {"status":"UP"}
```

Данные хранятся в именованном томе `pgdata` и переживают пересоздание контейнеров.

## Ссылки после запуска

- Swagger UI: http://localhost:8080/swagger-ui.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs
- Health: http://localhost:8080/actuator/health
- Ping: http://localhost:8080/ping

Health возвращает `{"status":"UP"}` и учитывает доступность базы:
если PostgreSQL остановить, ответ станет `DOWN` (HTTP 503).
Подробности конфигурации и внутренние компоненты наружу не раскрываются.

В Swagger нажать **Authorize** и ввести логин/пароль демо-пользователя,
после этого можно выполнять запросы через «Try it out».

## Переменные окружения

Все настройки передаются через окружение. Пример конфигурации — `.env.example`.
Реальный `.env` исключён из Git (`.gitignore`) и не попадает в образ (`.dockerignore`).

Обязательные переменные (файл `.env`, используются Docker Compose):

| Переменная | Назначение | Пример |
|---|---|---|
| POSTGRES_DB | Имя базы данных | equipment_service |
| POSTGRES_USER | Пользователь БД | app_user |
| POSTGRES_PASSWORD | Пароль БД | change_me_local_only |
| APP_PORT | Порт приложения на хосте | 8080 |

Compose сам передаёт приложению `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
собранные из этих значений.

Для запуска без Docker используются:

| Переменная | Описание |
|-------------|----------|
| DB_USERNAME | Пользователь PostgreSQL |
| DB_PASSWORD | Пароль пользователя PostgreSQL |
| DB_URL | Необязательно, по умолчанию `jdbc:postgresql://localhost:5432/equipment_service` |

Значения по умолчанию для учётных данных отсутствуют: приложение не запустится без их установки.

## Сборка и тесты

Сборка jar:
```bash
mvn clean package              # тесты выполняются
mvn clean package -DskipTests  # только сборка
```

Тесты (требуется запущенный Docker; локальная БД не нужна):
```bash
mvn clean test
mvn test -Dtest=EquipmentRequestApiTest   # отдельный класс
```

Интеграционные тесты поднимают PostgreSQL в контейнере через Testcontainers,
схема накатывается миграциями, данные очищаются перед каждым тестом —
проверки не зависят от порядка запуска и вручную подготовленных данных.

## Остановка и удаление

```bash
docker compose stop      # остановить контейнеры, данные сохраняются
docker compose down      # удалить контейнеры, том с данными сохраняется
docker compose down -v   # удалить контейнеры И данные (осторожно)
```

## Демонстрационные данные

Создаются миграциями автоматически, ручная подготовка не нужна:
- V2 — тестовые пользователи (включая автора id=1 для заглушки в тестах)
- V3 — демо-заявки с разными датами и статусами
- V4 — колонка пароля
- V5 — пользователи для входа, пароли только как bcrypt-хеши

Пользователи для входа:

| Логин | Пароль | Роль |
|---|---|---|
| emp_one | demo-emp1 | EMPLOYEE |
| emp_two | demo-emp2 | EMPLOYEE |
| appr_one | demo-appr1 | APPROVER |

Создать дополнительную заявку:
```bash
curl -u emp_one:demo-emp1 -H "Content-Type: application/json" -X POST http://localhost:8080/api/v1/requests -d "{\"equipmentName\":\"Monitor\",\"quantity\":1,\"justification\":\"Need for work\"}"
```

## Проверка сохранности данных

```bash
# 1. Создать заявку и запомнить id из ответа
curl -u emp_one:demo-emp1 -H "Content-Type: application/json" -X POST http://localhost:8080/api/v1/requests -d "{\"equipmentName\":\"Persistence check\",\"quantity\":1,\"justification\":\"Survives restart\"}"

# 2. Пересоздать контейнеры, НЕ удаляя том
docker compose down
docker compose up -d

# 3. Убедиться, что заявка на месте (подставить свой id)
curl -u emp_one:demo-emp1 http://localhost:8080/api/v1/requests/1
```

Ожидаемо: 200 и то же название заявки. Миграции повторно не применяются —
в логах будет `Schema is up to date. No migration necessary`.

## Локальный запуск без Docker (альтернатива)

Требуется свой PostgreSQL. Перед первым запуском создайте базу данных `equipment_service`:

1. Откройте pgAdmin 4.
2. Раскройте Servers → PostgreSQL.
3. Правой кнопкой по Databases → Create → Database.
4. Введите имя: `equipment_service`.
5. Нажмите Save.

Откройте терминал в корне проекта и выполните команды последовательно:

```bash
set DB_USERNAME=<ваше_имя_пользователя>
set DB_PASSWORD=<ваш_пароль>
mvn spring-boot:run
```

Приложение стартует на порту 8080. О готовности свидетельствует сообщение
`Started EquipmentRequestServiceApplication` в логах.
Миграции накатываются автоматически при старте; после старта в
pgAdmin → Schemas → public → Tables появятся три таблицы + `flyway_schema_history`.

### Проверка работоспособности

После запуска выполните запрос к техническому эндпоинту:

```bash
curl http://localhost:8080/ping
```

Или откройте в браузере: http://localhost:8080/ping

Ожидаемый ответ: OK

## Схема БД и API-контракт

### Структура базы данных

Создаётся автоматически миграциями Flyway при первом запуске на пустой БД:
V1__init_schema.sql (таблицы и ограничения),
V2__seed_test_users.sql (тестовые пользователи, включая автора id=1 для TestCurrentUserProvider),
V3__seed_demo_requests.sql (демо-заявки с разными датами и статусами для списка и жизненного цикла),
V4__add_user_password.sql (колонка пароля),
V5__seed_security_users.sql (пользователи для входа с bcrypt-хешами).

Повторный запуск безопасен (журнал в flyway_schema_history);
seed-миграции идемпотентны (ON CONFLICT ... DO NOTHING и ссылки на пользователей по login, а не по жёсткому id).

Таблицы: `users`, `equipment_requests`, `request_status_history`.

Ограничения в БД: уникальный логин (`UNIQUE`), внешние ключи на автора/заявку/исполнителя
(`FOREIGN KEY`), `CHECK` на положительное количество и на допустимые статусы/роли,
обязательные даты (`NOT NULL DEFAULT now()`). История статусов — event-log:
каждый переход отдельной строкой (`previous_status` / `new_status` / `changed_by` / `comment` / `время`).

Hibernate работает в режиме `validate` — только сверяет схему, не меняет её.

## Схема связей (ERD)

![ERD](docs/erd.png)

## API

Контракт всех 9 операций с разделением клиентских/серверных полей и примерами JSON —
в файле [`API_CONTRACT.md`](API_CONTRACT.md). Формат дат в API — ISO 8601 UTC (`...Z`).

Интерактивная документация с назначением операций, ограничениями полей, примерами,
кодами ошибок и способом авторизации доступна в Swagger UI после запуска.

## CI

`.github/workflows/ci.yml` — сборка и все тесты при каждом pull request и push в main/master.
Тесты на сервере поднимают базу в контейнере, поэтому дополнительная подготовка окружения не требуется.

## Журналы

В логах видны старт приложения, применение миграций и ошибки с кодами.
Пароли, заголовки авторизации и избыточные пользовательские данные не логируются;
в ответах об ошибках не раскрываются стектрейсы и внутренности конфигурации.

## Безопасность

HTTP Basic используется **только для учебного окружения**: учётные данные
передаются в base64, это кодирование, а не шифрование.
При размещении вне учебного окружения обязателен HTTPS, а лучше переход на токены.

Пароли в базе хранятся только как bcrypt-хеши, в ответах API не возвращаются.
Реальный `.env` исключён из Git, в репозитории только `.env.example` с учебными значениями.
Actuator открыт только на `health` и `info`, подробности конфигурации скрыты.

## Частые проблемы

- **Порт 8080 занят** — остановите локальный `mvn spring-boot:run` или задайте `APP_PORT=8081` в `.env`.
- **Docker не запущен** — команды compose и тесты упадут; запустите Docker Desktop и дождитесь «Engine running».
- **Сменили пароль в `.env` после первого запуска** — пользователь создаётся только при инициализации пустого тома.
  Для учебной среды: `docker compose down -v` и поднять заново (данные удалятся).