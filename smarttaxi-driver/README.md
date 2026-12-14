# Кабинет водителя

Java 21+, Maven, JavaFX. Используется существующая схема PostgreSQL, без миграций.

## Сборка и запуск

Из корня проекта:

```sh
mvn install
```

Настройте `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` в окружении backend.

Backend использует одну конфигурацию подключения из `smarttaxi-backend/src/main/resources/application.properties`.
Локальное имя по умолчанию — `smarttaxi_db`; для запуска можно переопределить
только `DB_URL`, `DB_USERNAME` и `DB_PASSWORD`. Клиентские JavaFX-модули к PostgreSQL
напрямую не подключаются. Интеграционные тесты используют отдельные
`SMARTTAXI_TEST_DB_*` параметры и требуют имя БД с `test`.
`JWT_SECRET` — Base64-ключ длиной не менее 32 байт после декодирования; используйте
существующий ключ сервера. Не записывайте пароль или JWT в исходники и параметры команд.

```sh
java -jar smarttaxi-backend/target/smarttaxi-backend-1.0-SNAPSHOT.jar
```

В другом терминале:

```sh
mvn -pl smarttaxi-driver javafx:run
```

Адрес по умолчанию: `http://localhost:8080`. Для другого сервера:

```sh
SMARTTAXI_API=http://localhost:8081 mvn -pl smarttaxi-driver javafx:run
```

Войдите под существующим пользователем с ролью `DRIVER` и профилем
`driver_profiles`. Создание водителя и активного автомобиля уже доступно администратору.

## Проверка сценария

1. Передайте координаты приёмника GPS либо выберите реальную точку в Бишкеке на карте
   и нажмите «Передать MANUAL». Ручной ввод сохраняется именно как `MANUAL`, не `GPS`.
2. Нажмите «Выйти на линию». Статус сохраняется в `driver_profiles`.
3. В пассажирском приложении создайте заказ рядом с водителем, выбрав совместимый тариф.
   Дождитесь загрузки графа дорог. При нескольких доступных водителях сервер выбирает
   ближайшего по времени подачи, поэтому заказ может получить другой водитель.
4. В кабинете появятся реальные адреса, пассажир, стоимость и маршрут. Последовательно
   нажмите «Принять» → «Прибыл» → «Начать поездку» → «Завершить поездку».
5. Пассажир увидит изменения статусов. После завершения обновятся количество поездок,
   заработок за день после комиссии и доступность водителя. День определяется временем БД.
6. «Завершить смену» сохраняет `OFFLINE`. При обычном выходе приложение также пытается
   завершить смену. При активном заказе или недоступном сервере выход только из приложения
   требует подтверждения и честно предупреждает о сохранении серверного состояния.

Профиль и заказ обновляются каждые 3 секунды; параллельные команды не накапливаются.
После сетевой ошибки выполняется повторное подключение. Ответы старой сессии игнорируются.
При HTTP 401/403 приложение прекращает опрос, очищает JWT и возвращает экран входа.
JWT хранится только в памяти. При закрытии останавливаются опрос, GPS и загрузчики карты.
Выход очищает локальную сессию; ранее выданный JWT остаётся действителен до истечения,
как предусмотрено существующей stateless-архитектурой сервера.

## Настоящий GPS

JavaFX не предоставляет системную геолокацию. Поддерживается GPS-приёмник через gpsd
(JSON TPV). Подключите реальный приёмник к gpsd и запустите:

```sh
JAVA_TOOL_OPTIONS='-Dsmarttaxi.gpsd=true -Dsmarttaxi.gpsd.host=localhost -Dsmarttaxi.gpsd.port=2947' mvn -pl smarttaxi-driver javafx:run
```

Приложение отправляет полученные фиксации не чаще раза в 5 секунд. Потеря фиксации,
старые TPV с меткой времени старше 30 секунд и отключение приёмника обрабатываются;
устаревшая локальная фиксация не отправляется спустя 15 секунд после получения.
Если приёмник не подключён, используется только явно выбранный пользователем ручной ввод.
GPS может передаваться и непосредственно внешним клиентом в защищённый API.

## API

Все пути начинаются с `/api/driver/me`, требуется `Authorization: Bearer …` и роль `DRIVER`.
Идентификатор пользователя берётся из JWT; клиент не может указать другого водителя.

| Метод | Путь | Назначение |
|---|---|---|
| GET | `/api/driver/me` | Профиль, активный автомобиль, рейтинг, статистика, последние координаты |
| PUT | `/shift` | `{"online":true}` либо `false` |
| POST | `/location` | `{"latitude":42.87,"longitude":74.57,"source":"GPS"}`; также разрешён `MANUAL` |
| GET | `/order` | Назначенный активный заказ; HTTP 204 при отсутствии |
| POST | `/orders/{id}/accept` | Принять предложение |
| POST | `/orders/{id}/arrive` | Прибыть |
| POST | `/orders/{id}/start` | Начать поездку |
| POST | `/orders/{id}/complete` | Завершить поездку |

Принятие создаёт `trips` с активным автомобилем. Переходы выполняются транзакционно,
повтор того же действия безопасен, пропуск этапа возвращает HTTP 409.
Триггеры БД обслуживают историю статусов, счётчик завершённых поездок и освобождение
водителя. Завершение рассчитывает итоговую стоимость по согласованной оценке заказа
и комиссию по тарифу; фактическое расстояние не подменяется расчётным.
Рейтинг читается из БД; новый интерфейс выставления оценок не добавлялся.

Назначения сохраняются в `dispatch_runs`, активные поездки восстанавливаются из БД
после перезапуска backend. Старые заказы, созданные предыдущей версией без сохранённого
назначения, автоматически привязать к водителю нельзя — приложение не угадывает эти связи.

## Совместимость с симуляцией

По умолчанию поездкой управляет водитель. `SMARTTAXI_SIMULATION_ENABLED=true` на backend
включает прежнюю симуляцию движения с сохранением назначений и поездок в БД. В этом режиме
ручные переходы и отправка координат отключены, в профиле возвращается `simulation=true`.
A* и поиск ближайшего водителя сохранены; добавлена проверка совместимости машины с тарифом
через существующую функцию PostgreSQL `fn_vehicle_suits_tariff`.

Пассажирские пути API и DTO сохранены. `OrderTracking.remainingSeconds=-1` означает, что
для ручной поездки надёжный ETA пока неизвестен; пассажирское приложение показывает это
без ложного отсчёта и пометки «симуляция». Автоматический ETA для реальных поездок —
отдельная будущая функция.

## Тесты

```sh
mvn verify
```

По умолчанию интеграционные проверки PostgreSQL пропускаются. Для их запуска задайте
`SMARTTAXI_TEST_DB_URL` (JDBC URL), `SMARTTAXI_TEST_DB_USER`, `SMARTTAXI_TEST_DB_PASSWORD`
через окружение и повторите `mvn verify`. Нужны существующая схема с триггерами и активный
тариф `ECONOMY`. Все тестовые данные создаются в откатываемых транзакциях, реальные
записи не изменяются; последовательности PostgreSQL могут получить обычные пропуски ID.

Проверяются JWT/роли, ошибки и DTO HTTP-клиента, GPS, допустимость переходов, реальные
триггеры, повторные команды, отмена, восстановление из БД, совместимость с пассажирским
созданием заказа и симуляцией. Для тестов HTTP-клиента нужен доступ к localhost.

## Файлы реализации

Новые файлы (пути относительно корня):

- `smarttaxi-common/src/main/java/kg/smarttaxi/common/driver/DriverProfile.java`
- `smarttaxi-common/src/main/java/kg/smarttaxi/common/driver/DriverOrder.java`
- `smarttaxi-common/src/main/java/kg/smarttaxi/common/driver/DriverLocationRequest.java`
- `smarttaxi-common/src/main/java/kg/smarttaxi/common/driver/DriverShiftRequest.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DriverAccountController.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DriverAccountService.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DriverOrderService.java`
- `smarttaxi-driver/src/main/java/kg/smarttaxi/driver/api/DriverApiClient.java`
- `smarttaxi-driver/src/main/java/kg/smarttaxi/driver/location/GpsdLocationSource.java`
- `smarttaxi-common/src/test/java/kg/smarttaxi/common/driver/DriverLocationRequestTest.java`
- `smarttaxi-backend/src/test/java/kg/smarttaxi/backend/driver/DriverLifecycleTest.java`
- `smarttaxi-backend/src/test/java/kg/smarttaxi/backend/driver/DriverSecurityTest.java`
- `smarttaxi-backend/src/test/java/kg/smarttaxi/backend/driver/DriverPostgresTest.java`
- `smarttaxi-backend/src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`
- `smarttaxi-driver/src/test/java/kg/smarttaxi/driver/api/DriverApiClientTest.java`
- `smarttaxi-driver/src/test/java/kg/smarttaxi/driver/location/GpsdLocationSourceTest.java`
- `smarttaxi-driver/README.md`

Изменённые файлы:

- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/auth/SecurityConfig.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/error/ApiExceptionHandler.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DriverService.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DispatchService.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/driver/DriverMatch.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/order/OrderService.java`
- `smarttaxi-backend/src/main/java/kg/smarttaxi/backend/simulation/SimulationService.java`
- `smarttaxi-backend/src/main/resources/application.properties`
- `smarttaxi-common/src/main/java/kg/smarttaxi/common/order/OrderTracking.java`
- `smarttaxi-client/src/main/java/kg/smarttaxi/client/SmartTaxiClient.java`
- `smarttaxi-map/src/main/java/kg/smarttaxi/map/TaxiMapCanvas.java`
- `smarttaxi-driver/pom.xml`
- `smarttaxi-driver/src/main/java/kg/smarttaxi/driver/SmartTaxiDriver.java`
- `smarttaxi-driver/src/main/java/kg/smarttaxi/driver/DriverLoginView.java`
- `smarttaxi-driver/src/main/java/kg/smarttaxi/driver/auth/DriverAuthApiClient.java`

Ресурс Mockito выбирает mock maker без обязательного динамического Java-agent для
совместимости тестов с ограниченными окружениями. Пароли и JWT в этот список файлов
не записываются; значения в тестовых ответах синтетические.
