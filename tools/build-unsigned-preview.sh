#!/usr/bin/env bash
# Reproducible official-identity APK, intentionally unsigned. No signing material.
set -Eeuo pipefail
umask 077
die() { printf 'ERRO: %s\n' "$*" >&2; exit 1; }
[[ $# == 3 ]] || die "Uso: bash tools/build-unsigned-preview.sh SHA_REVISADO VERSAO CODIGO"
reviewed=$1 version=$2 code=$3
[[ $reviewed =~ ^[0-9a-f]{40}$ && $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && $code =~ ^[1-9][0-9]*$ ]] || die "Identificadores inválidos"
cd "$(git rev-parse --show-toplevel)"
head=$(git rev-parse HEAD)
git cat-file -e "$reviewed^{commit}"
git merge-base --is-ancestor "$reviewed" "$head" || die "SHA revisado não é ancestral de HEAD"
[[ -z $(git status --porcelain) ]] || die "Checkout não está limpo"
while IFS= read -r path; do
    case "$path" in
        ''|app/build.gradle.kts|tools/build-unsigned-preview.sh|tools/sign-preview-private.sh|tools/test-sign-preview-private.py|.github/workflows/apk-unsigned.yml|docs/compilacao/BUILD_APK.md|CONTINUIDADE.md) ;;
        *) die "Alteração fora da infraestrutura de build: $path" ;;
    esac
done < <(git diff --name-only "$reviewed" "$head")
for v in LACREME_SIGNING_STORE LACREME_SIGNING_ALIAS LACREME_SIGNING_STORE_PASSWORD LACREME_SIGNING_KEY_PASSWORD; do
    [[ ! -v $v ]] || die "Ambiente de build sem assinatura não pode receber variáveis de assinatura"
done
for t in java javac node python3 git sha256sum; do command -v "$t" >/dev/null || die "Ferramenta ausente: $t"; done
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[[ -n $sdk && -f $sdk/platforms/android-35/android.jar ]] || die "SDK plataforma 35 ausente"
bt="$sdk/build-tools/35.0.0"
for t in aapt apksigner zipalign; do [[ -x "$bt/$t" ]] || die "Build Tools 35.0.0: falta $t"; done
javac -version 2>&1 | grep -Eq '^javac 21(\.|$)' || die "JDK 21 exigido"
grep -Fq 'gradle-8.10.2-bin.zip' gradle/wrapper/gradle-wrapper.properties || die "Wrapper distinto: revisar versões"
python3 tools/verify-public-tree.py --tracked
out="$PWD/out/lacreme-unsigned"
[[ ! -e "$out" ]] || die "Saída já existe; use checkout novo ou mova a saída anterior"
mkdir -p "$out/evidence"
python3 tools/test-sign-preview-private.py | tee "$out/evidence/sign-gates-mock.txt"
{
    printf 'reviewed_sha=%s\nbuild_sha=%s\nversion=%s\nversionCode=%s\n' "$reviewed" "$head" "$version" "$code"
    printf 'variant=debug, helenaPreview=true, helenaUnsignedPreview=true, non-debuggable, unsigned\n'
    java -version 2>&1; javac -version; node --version
    printf 'sdk=35\nbuild-tools=35.0.0\n'
    cat "$sdk/platforms/android-35/source.properties" "$bt/source.properties"
    "$bt/aapt" version; "$bt/apksigner" version
    uname -m
    bash gradlew --version
} | tee "$out/evidence/environment.txt"
args=(-PhelenaPreview=true -PhelenaUnsignedPreview=true -Pkotlin.compiler.execution.strategy=in-process --no-configuration-cache --no-daemon --no-build-cache --console=plain)
bash gradlew "${args[@]}" :app:testDebugUnitTest :app:lintDebug 2>&1 | tee "$out/evidence/jvm-off.log"
cp -R app/build/test-results/testDebugUnitTest "$out/evidence/jvm-off"
cp app/build/reports/lint-results-debug.* "$out/evidence/"
engine=app/src/main/java/br/com/helena/WorkflowEngine.kt
restore_engine() { git restore --source=HEAD -- "$engine"; }
trap restore_engine EXIT
python3 - "$engine" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1])
old="private val durable: () -> Boolean = { false }"
s=p.read_text()
assert s.count(old)==1, "O padrão experimental precisa permanecer desligado no APK"
p.write_text(s.replace(old, "private val durable: () -> Boolean = { true }"))
PY
bash gradlew "${args[@]}" :app:testDebugUnitTest 2>&1 | tee "$out/evidence/jvm-on.log"
cp -R app/build/test-results/testDebugUnitTest "$out/evidence/jvm-on"
restore_engine
trap - EXIT
git diff --exit-code HEAD --
python3 - "$out/evidence" <<'PY' | tee "$out/evidence/test-summary.txt"
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
base=Path(sys.argv[1])
for mode in ("jvm-off","jvm-on"):
    sums=dict.fromkeys(("tests","failures","errors","skipped"),0)
    files=list((base/mode).glob("TEST-*.xml"))
    assert files, "XMLs ausentes"
    for f in files:
        r=ET.parse(f).getroot()
        for k in sums: sums[k]+=int(r.attrib.get(k,0))
        for case in r.findall("testcase"):
            if case.find("skipped") is not None: print(mode,"SKIPPED",case.get("classname"),case.get("name"))
    assert sums["tests"]>0 and sums["failures"]==0 and sums["errors"]==0
    print(mode, len(files), "suites", sums, "passed", sums["tests"]-sums["skipped"])
PY
export NODE_USE_ENV_PROXY=0
node --test tools/helena-bridge/*.test.js tools/helena-bridge/codex/*.test.js docs/083_C/control.test.js | tee "$out/evidence/node.log"
for n in 1 2 3; do
    node --test tools/helena-bridge/regressao086r2.test.js tools/helena-bridge/regressao086r3.test.js | tee "$out/evidence/stress-$n.log"
done
{
    node tools/test-mcp-demo.js
    node tools/test-media-turns.js
    node tools/test-tab-downloads.js
    node docs/083_C/merged-fixture.js
} | tee "$out/evidence/fixtures.log"
# Only produce the distributable unsigned APK after both test modes and source restoration.
rm -f app/build/outputs/apk/debug/*.apk
bash gradlew "${args[@]}" :app:assembleDebug 2>&1 | tee "$out/evidence/assemble.log"
git diff --exit-code HEAD --
shopt -s nullglob
apks=(app/build/outputs/apk/debug/*.apk)
[[ ${#apks[@]} == 1 ]] || die "Esperado exatamente um APK"
[[ ${apks[0]} == *-unsigned.apk ]] || die "Gradle não identificou a saída como unsigned"
apk="$out/laCreme_${version}_${code}_SEM_ASSINATURA_NAO_INSTALAVEL.apk"
"$bt/zipalign" -P 16 -f 4 "${apks[0]}" "$apk"
"$bt/zipalign" -P 16 -c -v 4 "$apk" > "$out/evidence/zipalign.txt"
"$bt/aapt" dump badging "$apk" > "$out/evidence/badging.txt"
"$bt/aapt" dump xmltree "$apk" AndroidManifest.xml > "$out/evidence/manifest.txt"
grep -F "package: name='br.com.helena.mobile.preview' versionCode='$code' versionName='$version'" "$out/evidence/badging.txt"
grep -Fx "application-label:'laCreme'" "$out/evidence/badging.txt"
if grep -q 'application-debuggable' "$out/evidence/badging.txt"; then die "APK depurável"; fi
if "$bt/apksigner" verify --verbose "$apk" > "$out/evidence/unsigned-verify.txt" 2>&1; then die "APK já assinado"; fi
grep -F 'DOES NOT VERIFY' "$out/evidence/unsigned-verify.txt"
grep -R -F 'LOCAL_MODELS = true;' app/build/generated/source/buildConfig/debug/ >/dev/null || die "LOCAL_MODELS não é true"
python3 - "$apk" <<'PY' | tee "$out/evidence/apk-contents.txt"
import hashlib,sys,zipfile
from pathlib import Path
sha=lambda x:hashlib.sha256(x).hexdigest()
with zipfile.ZipFile(sys.argv[1]) as z:
    assert z.testzip() is None, "CRC inválido"
    names=z.namelist()
    assert len(names)==len(set(names)), "Entradas duplicadas"
    assert not any(n.upper().startswith("META-INF/") and n.upper().endswith((".RSA",".DSA",".EC",".SF")) for n in names)
    for rel in ("Helena_Genesis_v1.0.zip","helena-bridge.zip"):
        data=z.read("assets/"+rel)
        assert data==Path("app/src/main/assets",rel).read_bytes(), rel
        print("asset",rel,sha(data))
    lib=z.read("lib/arm64-v8a/libhelena_local.so")
    assert lib[:4]==b"\x7fELF" and lib[4]==2 and int.from_bytes(lib[18:20],"little")==183, "JNI não ARM64"
    print("jni",len(lib),sha(lib))
    assert any(n.startswith("classes") and n.endswith(".dex") for n in names)
    print("CRC, assets e JNI ARM64 OK; APK sem assinatura")
PY
(cd "$out"; sha256sum "$(basename "$apk")" > SHA256SUMS.txt)
cp "$out/SHA256SUMS.txt" "$out/evidence/"
cp tools/sign-preview-private.sh docs/compilacao/BUILD_APK.md "$out/"
printf 'NÃO INSTALÁVEL: %s\n' "$apk"
cat "$out/SHA256SUMS.txt"
