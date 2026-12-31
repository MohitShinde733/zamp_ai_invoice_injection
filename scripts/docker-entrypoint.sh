#!/usr/bin/env bash
# Container entrypoint. Render (and Neon/Supabase) hand out connection strings like
#   postgres://user:pass@host:5432/db?sslmode=require
# but Spring's JDBC driver needs jdbc:postgresql://host:5432/db with separate credentials.
set -euo pipefail

url="${DATABASE_URL:-}"
if [[ "$url" =~ ^postgres(ql)?:// ]]; then
  rest="${url#*://}"
  if [[ "$rest" == *@* ]]; then
    creds="${rest%@*}"
    rest="${rest##*@}"
    user="${creds%%:*}"
    pass=""
    [[ "$creds" == *:* ]] && pass="${creds#*:}"
    export DATABASE_USERNAME="${DATABASE_USERNAME:-$user}"
    export DATABASE_PASSWORD="${DATABASE_PASSWORD:-$pass}"
  fi
  export DATABASE_URL="jdbc:postgresql://${rest}"
fi

if [ -z "${OPENROUTER_API_KEY:-}" ]; then
  echo "WARNING: OPENROUTER_API_KEY is not set; AI extraction will fail and fall back to rule-based parsing." >&2
  export OPENROUTER_API_KEY="unset"
fi

exec java -jar /app/app.jar "$@"
