#!/usr/bin/env bash
# Creates .env from .env.example, replacing every "change-me" with a fresh random secret.
# Refuses to overwrite an existing .env (its passwords are already baked into the Postgres volume);
# pass --force to replace it anyway, then run `make reset` so the databases are recreated with the new passwords.
set -euo pipefail

cd "$(dirname "$0")/.."

if [[ -f .env && "${1:-}" != "--force" ]]; then
  echo ".env already exists; keeping it (use --force to replace it)"
  exit 0
fi

command -v openssl >/dev/null || { echo "openssl is required" >&2; exit 1; }

tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT
while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" == *=change-me ]]; then
    echo "${line%=change-me}=$(openssl rand -hex 16)"
  else
    echo "$line"
  fi
done < .env.example > "$tmp"

install -m 600 "$tmp" .env
echo "wrote .env with new random secrets"
