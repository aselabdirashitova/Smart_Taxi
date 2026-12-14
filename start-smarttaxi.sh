
#!/bin/bash

set -Eeuo pipefail

cd "$(dirname "$0")"
ROOT="$(pwd)"

echo "================================"
echo "       SMART TAXI"
echo "================================"

# Проверяем Java и Maven
java -version
mvn -version

# Загружаем настройки
if [[ -f .env ]]; then
    set -a
    source .env
    set +a
fi

export DB_URL="${DB_URL:-jdbc:postgresql://localhost:5432/smarttaxi_db}"
export DB_USERNAME="${DB_USERNAME:-smarttaxi_user}"

if [[ -z "${DB_PASSWORD:-}" ]]; then
    read -s -p "PostgreSQL password: " DB_PASSWORD
    echo
    export DB_PASSWORD
fi

if [[ -z "${JWT_SECRET:-}" ]]; then
    export JWT_SECRET="$(openssl rand -base64 48 | tr -d '\n')"
fi

# Проверяем структуру
for module in smarttaxi-backend smarttaxi-client smarttaxi-driver smarttaxi-admin; do
    [[ -f "$module/pom.xml" ]] || {
        echo "Module not found: $module"
        exit 1
    }
done

echo "Building all modules..."

mvn clean install -DskipTests

echo "Build completed!"

# Безопасно передаём настройки в отдельное окно Terminal
printf -v ENV_ARGS 'export DB_URL=%q DB_USERNAME=%q DB_PASSWORD=%q JWT_SECRET=%q' \
    "$DB_URL" "$DB_USERNAME" "$DB_PASSWORD" "$JWT_SECRET"

launch_terminal() {
    local name="$1"
    local command="$2"

    osascript - "$name" "$command" <<'APPLESCRIPT'
on run argv
    tell application "Terminal"
        activate
        do script ("echo '=== " & item 1 of argv & " ==='; " & item 2 of argv)
    end tell
end run
APPLESCRIPT
}

echo "Starting Backend..."

launch_terminal "SMART TAXI BACKEND" \
    "cd '$ROOT' && $ENV_ARGS && mvn -f smarttaxi-backend/pom.xml spring-boot:run"

# Ждём реального HTTP-ответа Backend
echo "Waiting for Backend..."

READY=0

for i in {1..120}; do
    if curl -sS --max-time 2 -o /dev/null http://localhost:8080/; then
        READY=1
        break
    fi
    sleep 1
done

if [[ "$READY" -ne 1 ]]; then
    echo "ERROR: Backend did not start."
    echo "Check the Backend Terminal window."
    exit 1
fi

echo "Backend is responding!"

echo "Starting Passenger..."
launch_terminal "SMART TAXI PASSENGER" \
    "cd '$ROOT' && mvn -f smarttaxi-client/pom.xml javafx:run"

sleep 3

echo "Starting Driver..."
launch_terminal "SMART TAXI DRIVER" \
    "cd '$ROOT' && mvn -f smarttaxi-driver/pom.xml javafx:run"

sleep 3

echo "Starting Admin Panel..."
launch_terminal "SMART TAXI ADMIN" \
    "cd '$ROOT' && mvn -f smarttaxi-admin/pom.xml javafx:run"

echo "Launch commands sent. Check all four Terminal windows."
