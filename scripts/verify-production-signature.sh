#!/usr/bin/env bash
# Vérifie le certificat de l’APK avant la publication GitHub.
set -euo pipefail

apk="${1:?Indiquer le chemin de l’APK de production}"
expected="${2:?Configurer l’empreinte SHA-256 du certificat de production}"
expected="${expected//:/}"
expected="${expected,,}"
if ! [[ "$expected" =~ ^[0-9a-f]{64}$ ]]; then
    echo "::error::Empreinte SHA-256 de production invalide."
    exit 1
fi

if command -v apksigner >/dev/null; then
    apksigner="$(command -v apksigner)"
else
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    apksigner="$(find "${sdk:?SDK Android introuvable}/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
fi
test -x "$apksigner"

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
debug="$(keytool -exportcert -keystore "$repo/app/debug.keystore" -storepass android -alias androiddebugkey | sha256sum)"
debug="${debug%% *}"

certs="$("$apksigner" verify --print-certs "$apk")"
mapfile -t signers < <(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: ([[:xdigit:]]+)$/\1/p' <<< "$certs")
if [ "${#signers[@]}" -ne 1 ]; then
    echo "::error::Un seul signataire de production est attendu."
    exit 1
fi
actual="${signers[0],,}"
if [ "$actual" = "$debug" ] || [[ "$certs" == *"CN=Android Debug"* ]]; then
    echo "::error::Le certificat public de développement ne peut pas signer une release de production."
    exit 1
fi
if [ "$actual" != "$expected" ]; then
    echo "::error::Certificat de production inattendu ($actual). Publication bloquée."
    exit 1
fi
printf 'Certificat de production vérifié (%s)\n' "$actual"
