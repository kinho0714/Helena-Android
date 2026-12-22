#!/usr/bin/env bash
# Run locally in Termux (or trusted host); no secrets on command line or in env.
set +x
set -Eeuo pipefail
umask 077
die() { printf 'ERRO: %s\n' "$*" >&2; exit 1; }
[[ $# == 5 ]] || die "Uso: bash sign-preview-private.sh APK_SEM_ASSINATURA SHA256_APK KEYSTORE_PRIVADO VERSAO CODIGO"
input=$1 expected=$2 store=$3 version=$4 code=$5
[[ $expected =~ ^[0-9a-f]{64}$ && $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && $code =~ ^[1-9][0-9]*$ ]] || die "Identificadores inválidos"
[[ -t 0 ]] || die "Use terminal interativo privado"
for t in apksigner aapt zipalign sha256sum realpath stat unzip; do command -v "$t" >/dev/null || die "Ferramenta ausente: $t"; done
for v in LACREME_SIGNING_STORE LACREME_SIGNING_ALIAS LACREME_SIGNING_STORE_PASSWORD LACREME_SIGNING_KEY_PASSWORD; do
    [[ ! -v $v ]] || die "Não use variáveis de assinatura neste procedimento interativo"
done
[[ -f $input && -f $store ]] || die "APK ou keystore ausente"
input=$(realpath "$input")
store=$(realpath "$store")
home=$(realpath "$HOME")
[[ $store == "$home/"* ]] || die "Keystore deve estar no HOME privado, nunca em /sdcard"
[[ $(stat -c %u "$store") == "$(id -u)" ]] || die "Keystore não pertence ao usuário"
mode=$(stat -c %a "$store")
[[ $mode == 600 || $mode == 400 ]] || die "Proteja a keystore com chmod 600"
[[ $(sha256sum "$input" | cut -d ' ' -f 1) == "$expected" ]] || die "SHA-256 do APK unsigned diverge"
unzip -tq "$input" >/dev/null
verify_identity() {
    local badging
    badging=$(aapt dump badging "$1")
    grep -Fq "package: name='br.com.helena.mobile.preview' versionCode='$code' versionName='$version'" <<<"$badging" || die "Identidade incorreta"
    grep -Fxq "application-label:'laCreme'" <<<"$badging" || die "Nome incorreto"
    if grep -q 'application-debuggable' <<<"$badging"; then die "APK depurável"; fi
    grep -q "arm64-v8a" <<<"$badging" || die "ABI ARM64 ausente"
}
verify_identity "$input"
zipalign -c 4 "$input" >/dev/null || die "APK de entrada desalinhado: não assinar"
if apksigner verify "$input" >/dev/null 2>&1; then die "Entrada já assinada"; fi
destination="$home/lacreme-apk-private"
mkdir -p "$destination"
chmod 700 "$destination"
final="$destination/laCreme_${version}_${code}_ASSINADO.apk"
[[ ! -e $final ]] || die "Saída já existe; não sobrescrever"
tmp=$(mktemp -d "$destination/.sign-XXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
signed="$tmp/signed.apk"
# Omitting the password flags makes apksigner prompt locally. No password echo in command history.
apksigner sign --ks "$store" --ks-type PKCS12 --ks-key-alias lacreme-release \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
    --v4-signing-enabled false --out "$signed" "$input"
verify=$(apksigner verify --verbose --print-certs "$signed")
printf '%s\n' "$verify"
grep -Fxq 'Verified using v2 scheme (APK Signature Scheme v2): true' <<<"$verify" || die "Assinatura v2 ausente"
fingerprint=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<<"$verify")
[[ "${fingerprint,,}" == e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb ]] || die "Certificado diferente da instalação 0.8.6"
[[ $(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<<"$verify") == 1 ]] || die "Número de signatários inesperado"
verify_identity "$signed"
unzip -tq "$signed" >/dev/null
# Compare critical entries against the hash-verified unsigned input.
for entry in assets/helena-bridge.zip assets/Helena_Genesis_v1.0.zip lib/arm64-v8a/libhelena_local.so; do
    before=$(unzip -p "$input" "$entry" | sha256sum | cut -d ' ' -f 1)
    after=$(unzip -p "$signed" "$entry" | sha256sum | cut -d ' ' -f 1)
    [[ $before == "$after" ]] || die "Conteúdo modificado durante assinatura: $entry"
    printf 'Asset/JNI preservado: %s %s\n' "$entry" "$after"
done
zipalign -c 4 "$signed" >/dev/null || die "APK assinado desalinhado"
# No changes to the APK after signing (only move); verify again after move.
mv -n "$signed" "$final"
[[ -f $final && ! -f $signed ]] || die "Não foi possível publicar o arquivo privado"
if ! apksigner verify --verbose --print-certs "$final" >/dev/null; then
    rm -- "$final"
    die "Falha na verificação final"
fi
sha256sum "$final"
printf 'APK ASSINADO e verificado: %s\n' "$final"
printf 'Faça backup e apenas atualize por cima. Não desinstale se o Android recusar.\n'
