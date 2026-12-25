#!/usr/bin/env bash

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  echo "请通过 source 加载 scripts/env/common.sh。" >&2
  exit 1
fi

LEO_ENV_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LEO_SCRIPTS_DIR="$(cd "$LEO_ENV_DIR/.." && pwd)"
LEO_DIR="$(cd "$LEO_SCRIPTS_DIR/.." && pwd)"
WORKSPACE_DIR="$(cd "$LEO_DIR/.." && pwd)"

load_dotenv_file() {
  local dotenv_file="$1"
  if [[ ! -f "$dotenv_file" ]]; then
    return
  fi

  set -a
  # shellcheck disable=SC1090
  source "$dotenv_file"
  set +a
}

load_workspace_env() {
  load_dotenv_file "$WORKSPACE_DIR/.env"
  load_dotenv_file "$WORKSPACE_DIR/.env.local"
  if [[ -n "${LEO_RUNTIME_ENV:-}" ]]; then
    load_dotenv_file "$WORKSPACE_DIR/.env.${LEO_RUNTIME_ENV}"
    load_dotenv_file "$WORKSPACE_DIR/.env.${LEO_RUNTIME_ENV}.local"
  fi
}

resolve_default_java_home() {
  local candidate
  for candidate in /usr/lib/jvm/java-25-openjdk-amd64 /usr/lib/jvm/java-25-openjdk; do
    if [[ -x "$candidate/bin/java" ]]; then
      printf '%s\n' "$candidate"
      return
    fi
  done
  printf '%s\n' "/usr/lib/jvm/java-25-openjdk"
}

set_backend_common_defaults() {
  if [[ -z "${JAVA_HOME:-}" ]]; then
    JAVA_HOME="$(resolve_default_java_home)"
  fi
  export JAVA_HOME
  export SERVER_PORT="${SERVER_PORT:-11211}"

  export SPRING_DATASOURCE_HOST="${SPRING_DATASOURCE_HOST:-localhost}"
  export SPRING_DATASOURCE_PORT="${SPRING_DATASOURCE_PORT:-5432}"
  export SPRING_DATASOURCE_USERNAME="${SPRING_DATASOURCE_USERNAME:-leo}"
  export SPRING_DATASOURCE_PASSWORD="${SPRING_DATASOURCE_PASSWORD:-}"
  export LEO_DATABASE_HIKARI_LEAK_DETECTION_THRESHOLD="${LEO_DATABASE_HIKARI_LEAK_DETECTION_THRESHOLD:-0}"
  export LEO_POSTGRES_STATEMENT_TIMEOUT="${LEO_POSTGRES_STATEMENT_TIMEOUT:-60s}"
  export LEO_POSTGRES_IDLE_IN_TRANSACTION_SESSION_TIMEOUT="${LEO_POSTGRES_IDLE_IN_TRANSACTION_SESSION_TIMEOUT:-120s}"
  export LEO_POSTGRES_LOCK_TIMEOUT="${LEO_POSTGRES_LOCK_TIMEOUT:-10s}"

  export LEO_DB_ADMIN_HOST="${LEO_DB_ADMIN_HOST:-$SPRING_DATASOURCE_HOST}"
  export LEO_DB_ADMIN_PORT="${LEO_DB_ADMIN_PORT:-$SPRING_DATASOURCE_PORT}"
  export LEO_DB_ADMIN_DATABASE="${LEO_DB_ADMIN_DATABASE:-postgres}"
  export LEO_DB_ADMIN_USER="${LEO_DB_ADMIN_USER:-postgres}"
  export LEO_DB_ADMIN_PASSWORD="${LEO_DB_ADMIN_PASSWORD:-}"

  export SPRING_DATA_REDIS_HOST="${SPRING_DATA_REDIS_HOST:-127.0.0.1}"
  export SPRING_DATA_REDIS_PORT="${SPRING_DATA_REDIS_PORT:-16379}"
  export SPRING_DATA_REDIS_DATABASE="${SPRING_DATA_REDIS_DATABASE:-4}"
  export SPRING_DATA_REDIS_PASSWORD="${SPRING_DATA_REDIS_PASSWORD:-}"

  export LEO_ATTACHMENT_STORAGE_TYPE="${LEO_ATTACHMENT_STORAGE_TYPE:-local}"
  export LEO_ATTACHMENT_KEY_PREFIX="${LEO_ATTACHMENT_KEY_PREFIX:-attachments}"
  export LEO_ATTACHMENT_LOCAL_PATH="${LEO_ATTACHMENT_LOCAL_PATH:-/tmp/leo/uploads}"

  export LEO_DATABASE_BACKUP_PG_DUMP_COMMAND="${LEO_DATABASE_BACKUP_PG_DUMP_COMMAND:-/usr/pgsql-18/bin/pg_dump}"
  export LEO_DATABASE_BACKUP_PSQL_COMMAND="${LEO_DATABASE_BACKUP_PSQL_COMMAND:-/usr/pgsql-18/bin/psql}"

  export LEO_JWT_SECRET="${LEO_JWT_SECRET:-}"
  export LEO_MACHINE_ID="${LEO_MACHINE_ID:-0}"
}
