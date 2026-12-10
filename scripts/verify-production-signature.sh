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
debug_cert() {
    keytool -exportcert -keystore "$repo/app/debug.keystore" -storepass android -alias androiddebugkey
}
debug="$(debug_cert | sha256sum)"
debug="${debug%% *}"
debug_key="$(debug_cert | openssl x509 -inform DER -pubkey -noout | openssl pkey -pubin -outform DER | sha256sum)"
debug_key="${debug_key%% *}"

certs="$("$apksigner" verify --verbose --print-certs "$apk")"
# Build-Tools 37 qualifie le signataire par schéma (p. ex. « V2 Signer: »).
signer_prefix='(V[0-9.]+ )?Signer( #[0-9]+)?:?'
mapfile -t signers < <(sed -nE "s/^${signer_prefix} certificate SHA-256 digest: ([[:xdigit:]]+)$/\\3/p" <<< "$certs" | sort -u)
mapfile -t keys < <(sed -nE "s/^${signer_prefix} public key SHA-256 digest: ([[:xdigit:]]+)$/\\3/p" <<< "$certs" | sort -u)
if ! grep -Fxq 'Number of signers: 1' <<< "$certs" || [ "${#signers[@]}" -ne 1 ] || [ "${#keys[@]}" -ne 1 ]; then
    echo "::error::Un seul signataire de production est attendu."
    exit 1
fi
actual="${signers[0],,}"
if [ "$actual" = "$debug" ] || [ "${keys[0],,}" = "$debug_key" ] || [[ "$certs" == *"CN=Android Debug"* ]]; then
    echo "::error::Le certificat public de développement ne peut pas signer une release de production."
    exit 1
fi
if [ "$actual" != "$expected" ]; then
    echo "::error::Certificat de production inattendu ($actual). Publication bloquée."
    exit 1
fi
printf 'Certificat de production vérifié (%s)\n' "$actual"
