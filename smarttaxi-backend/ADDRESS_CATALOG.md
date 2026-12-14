# Каталог адресов OSM

Backend предоставляет авторизованный API поиска по локальному каталогу:

- `GET /api/geocoding/addresses?q=...` — до 25 совпадений;
- `GET /api/geocoding/addresses/{id}` — запись каталога с координатами и OSM ID.

Для загрузки каталога сначала применяется additive SQL-схема из
`src/main/resources/db/address_catalog.sql`, затем импорт из
`src/main/resources/db/import_address_catalog.psql`. Импорт выполняется через
временную staging-таблицу и `ON CONFLICT (osm_type, osm_id) DO UPDATE`, поэтому
повторный запуск обновляет существующие OSM-объекты и не очищает таблицу.
Исходный CSV ожидается в `/private/tmp/smarttaxi-osm/bishkek-address-catalog.csv`.

Команды ниже используют локальный файл окружения, не помещая значения паролей
в командную строку или файлы проекта:

```zsh
set -a
source "$HOME/.config/smarttaxi/backend.env"
set +a
export PGPASSWORD="$DB_PASSWORD"
PG_URI="${DB_URL#jdbc:}"
psql "$PG_URI" -U "$DB_USERNAME" -v ON_ERROR_STOP=1 \
  -f smarttaxi-backend/src/main/resources/db/address_catalog.sql
psql "$PG_URI" -U "$DB_USERNAME" -v ON_ERROR_STOP=1 \
  -f smarttaxi-backend/src/main/resources/db/import_address_catalog.psql
unset PGPASSWORD PG_URI
```

После запуска импорт можно проверить запросом `SELECT count(*) FROM
public.address_catalog;`. Каталог получен из OpenStreetMap; отображение карты и
адресов должно сохранять атрибуцию `© OpenStreetMap contributors`.
