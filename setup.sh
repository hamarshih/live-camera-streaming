#!/bin/sh
# Creates .env with random secrets. Existing settings are never overwritten.
set -eu
cd "$(dirname "$0")"

if [ -e .env ]; then
  echo ".env already exists. Delete it first if you want new secrets."
  echo "New secrets make stored cameras unreadable and need a new database volume."
  exit 1
fi

random() {
  LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | dd bs=1 count="$1" 2>/dev/null
}

admin_password=$(random 20)
umask 077
sed \
  -e "s|^APP_SECRET=.*|APP_SECRET=$(random 48)|" \
  -e "s|^DATABASE_PASSWORD=.*|DATABASE_PASSWORD=$(random 32)|" \
  -e "s|^ADMIN_PASSWORD=.*|ADMIN_PASSWORD=${admin_password}|" \
  .env.example >.env

echo "Created .env"
echo "Sign in as: admin"
echo "Password:   ${admin_password}"
