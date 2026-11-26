#!/usr/bin/env bash
# Creates the RSA key pair identity-service signs access tokens with, in deploy/secrets/ (git-ignored).
# Refuses to replace existing keys, because every issued token would stop working; pass --force to rotate anyway.
set -euo pipefail

cd "$(dirname "$0")/.."
dir=deploy/secrets
private="$dir/jwt-private.pem"
public="$dir/jwt-public.pem"

if [[ -f "$private" && "${1:-}" != "--force" ]]; then
  echo "$private already exists; keeping it (use --force to rotate the key)"
  exit 0
fi

command -v openssl >/dev/null || { echo "openssl is required" >&2; exit 1; }

# The directory is private to you; the file itself must be readable by the container's non-root user,
# which a bind mount maps to a different uid.
mkdir -p "$dir"
chmod 700 "$dir"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$private" 2>/dev/null
openssl pkey -in "$private" -pubout -out "$public"
chmod 644 "$private" "$public"
echo "wrote $private and $public"
