#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p .private
if [[ -e .private/bruma.jks || -e .private/firma.properties ]]; then
  echo 'La firma ya existe. Se conserva sin cambios.'
  exit 0
fi
export BRUMA_LOCAL_PASS="$(openssl rand -hex 32)"
keytool -genkeypair -storetype PKCS12 -keystore .private/bruma.jks -alias bruma \
    -storepass:env BRUMA_LOCAL_PASS -keypass:env BRUMA_LOCAL_PASS \
    -keyalg RSA -keysize 3072 -validity 10950 -dname "CN=Bruma Android"
printf 'password=%s\n' "$BRUMA_LOCAL_PASS" > .private/firma.properties
unset BRUMA_LOCAL_PASS
