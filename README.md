# Smart Taxi

Модульная система заказа такси на Java. Репозиторий содержит приложения пассажира, водителя и администратора, REST backend и общие модули.

## Состав проекта

| Модуль | Назначение |
|---|---|
| `smarttaxi-client` | Клиентское приложение пассажира (JavaFX) |
| `smarttaxi-driver` | Приложение водителя (JavaFX) |
| `smarttaxi-admin` | Административное приложение (JavaFX) |
| `smarttaxi-backend` | REST API, авторизация, заказы, тарифы и серверная логика (Spring Boot) |
| `smarttaxi-common` | Общие классы и компоненты |
| `smarttaxi-map` | Компоненты карты и маршрутизации |

## Технологии

- Java 21
- Maven (multi-module project)
- Spring Boot 3.5.7
- JavaFX 21
- PostgreSQL
- JWT authentication
- OpenStreetMap-related geocoding/routing components

## Требования

- JDK 21
- Maven 3.9+
- PostgreSQL
- Доступ к интернету при первой сборке для загрузки Maven-зависимостей

## Настройка

Backend читает параметры подключения и JWT из переменных окружения:

```bash
export DB_URL="jdbc:postgresql://localhost:5432/smarttaxi_db"
export DB_USERNAME="smarttaxi_user"
export DB_PASSWORD="change_me"
export JWT_SECRET="BASE64_ENCODED_SECRET_AT_LEAST_32_BYTES"
```

`JWT_SECRET` должен быть Base64-ключом, который после декодирования содержит не менее 32 байт. Не добавляйте реальные пароли, токены или секреты в Git.

Дополнительные параметры (например, `SMARTTAXI_SIMULATION_ENABLED`) можно задать через окружение. Настройки backend находятся в `smarttaxi-backend/src/main/resources/application.properties`.

Перед запуском убедитесь, что PostgreSQL установлен, база данных создана и необходимые таблицы/миграции подготовлены. Файл `application.properties` использует `ddl-auto=none`, поэтому Hibernate сам не создаёт схему базы данных.

## Сборка

Из корня репозитория:

```bash
mvn clean install
```

## Запуск

Сначала соберите все модули:

```bash
mvn install
```

Запустите backend:

```bash
mvn -pl smarttaxi-backend spring-boot:run
```

В отдельных терминалах можно запустить клиентские приложения:

```bash
mvn -pl smarttaxi-client javafx:run
mvn -pl smarttaxi-driver javafx:run
mvn -pl smarttaxi-admin javafx:run
```

Backend по умолчанию доступен на `http://localhost:8080`. Для клиентских приложений при необходимости задайте адрес API в соответствии с настройками конкретного модуля.

## Документация

- `smarttaxi-admin/API_CONTRACTS.md` — описание контрактов административного API.
- `smarttaxi-backend/ADDRESS_CATALOG.md` — описание каталога адресов OpenStreetMap.
- `smarttaxi-driver/README.md` — инструкции и сценарии работы приложения водителя.

## Безопасность

- Не публикуйте `.env`, локальные конфигурации, пароли PostgreSQL, JWT-секреты и реальные токены.
- Используйте отдельную тестовую базу данных для тестов.
- Перед публичным запуском проверьте настройки CORS, аутентификации, ограничения доступа и конфигурацию production-среды.

## Статус

Проект подготовлен как исходный код модульной системы Smart Taxi. Сборка и запуск в чистом окружении должны быть проверены отдельно после настройки PostgreSQL и переменных окружения.


## 👥 Project Team

Smart Taxi is a collaborative project developed by:

| Contributor | GitHub |
|---|---|
| Asel Abdirashitova | [@aselabdirashitova](https://github.com/aselabdirashitova) |
| Айша Шабданова | [@meow27meow37](https://github.com/meow27meow37) |

### Collaboration

Both contributors participated in the development of the Smart Taxi project, working together on its applications, backend and functionality.

**Repository:** [Smart_Taxi](https://github.com/aselabdirashitova/Smart_Taxi)

