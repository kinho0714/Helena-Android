#!/usr/bin/env bash
# Compila os arquivos de lógica pura do app (sem android/androidx) e os testes JVM selecionados,
# com o compilador Kotlin 2.0.21 do Gradle local, e roda o JUnit 4.
# Uso: EXCLUDE="DelegationRuntime OfficeRuntime" run_jvm_tests.sh <pasta HelenaAndroid> <saida> $(cat tests_runnable.txt)
set -uo pipefail
PROJ="$(cd "$1" && pwd)"; mkdir -p "$2"; OUT="$(cd "$2" && pwd)"; shift 2
H="$(cd "$(dirname "$0")" && pwd)"
# Bibliotecas: ajuste por variáveis de ambiente se estiverem em outro lugar.
L="${HARNESS_GRADLE_LIB:-/opt/gradle-8.14.3/lib}"   # kotlin-compiler-embeddable 2.0.21, junit 4.13.2, hamcrest, coroutines
GSON="${HARNESS_GSON:-/opt/apache-maven-3.9.11/lib/gson-2.13.1.jar}"
# org.json de teste (compatível com JSON-java 20240303), compilado na primeira execução.
if [ ! -f "$H/orgjson-test.jar" ]; then
  rm -rf "$H/orgjson/out" && mkdir -p "$H/orgjson/out" && javac -Xlint:none -d "$H/orgjson/out" "$H"/orgjson/src/org/json/*.java && jar cf "$H/orgjson-test.jar" -C "$H/orgjson/out" .
fi
KC="$L/kotlin-compiler-embeddable-2.0.21.jar:$L/kotlin-stdlib-2.0.21.jar:$L/kotlin-reflect-2.0.21.jar:$L/trove4j-1.0.20200330.jar:$L/annotations-24.0.1.jar:$L/kotlinx-coroutines-core-jvm-1.6.4.jar:$L/kotlin-script-runtime-2.0.21.jar:$L/kotlin-daemon-embeddable-2.0.21.jar"
LIBS="$L/kotlin-stdlib-2.0.21.jar:$L/kotlinx-coroutines-core-jvm-1.6.4.jar:$L/junit-4.13.2.jar:$L/hamcrest-core-1.3.jar:$GSON:$H/orgjson-test.jar"
MAIN="$PROJ/app/src/main/java/br/com/helena"
TEST="$PROJ/app/src/test/java/br/com/helena"
rm -rf "$OUT"; mkdir -p "$OUT/classes"
SRCS=()
EXCL=" ${EXCLUDE:-} "
for f in "$MAIN"/*.kt; do
  b=$(basename "$f" .kt)
  case "$EXCL" in *" $b "*) continue;; esac
  grep -q "^import android\|^import androidx" "$f" || SRCS+=("$f")
done
# Stubs Android mínimos (somente para compilar lógica que toca tipos simples do Android).
for f in "$H"/stubs/*.kt; do [ -e "$f" ] && SRCS+=("$f"); done
# Arquivos extras com Android, compilados contra os stubs (lista em extra_main.txt).
if [ -f "$H/extra_main.txt" ]; then while read -r n; do [ -n "$n" ] && SRCS+=("$MAIN/$n"); done < "$H/extra_main.txt"; fi
TESTS=()
if [ "$#" -gt 0 ]; then for t in "$@"; do TESTS+=("$TEST/$t.kt"); done; else for f in "$TEST"/*.kt; do TESTS+=("$f"); done; fi
java -Xmx2g -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 \
  -Xsuppress-version-warnings -nowarn -cp "$LIBS" -d "$OUT/classes" "${SRCS[@]}" "${TESTS[@]}" 2>&1 \
  | grep -v "^Picked up" > "$OUT/compile.log"
STATUS=${PIPESTATUS[0]}
if [ "$STATUS" -ne 0 ]; then echo "COMPILE FAILED ($STATUS)"; grep -E "error:" "$OUT/compile.log" | head -60; exit 1; fi
echo "COMPILE OK (${#SRCS[@]} main, ${#TESTS[@]} test files)"
CLASSES=()
for t in "${TESTS[@]}"; do CLASSES+=("br.com.helena.$(basename "$t" .kt)"); done
(cd "$PROJ/app" && java -cp "$OUT/classes:$PROJ/app/src/test/resources:$LIBS" org.junit.runner.JUnitCore "${CLASSES[@]}") 2>&1 | grep -v "^Picked up" > "$OUT/junit.log"
tail -n 3 "$OUT/junit.log"
grep -E "^[0-9]+\) " "$OUT/junit.log" | head -40
python3 - "$OUT/junit.log" <<'PYC'
import re,sys
log=open(sys.argv[1],encoding="utf-8").read()
cats={"CommonMark":0,"Android":0,"REAL":0}
for p in re.split(r"\n(?=\d+\) )",log):
    m=re.match(r"(\d+)\) (\S+)",p)
    if not m: continue
    c="CommonMark" if "CommonMark" in p else ("Android" if "Stub! (harness" in p else "REAL")
    cats[c]+=1
    if c=="REAL": print("REAL:",m.group(2),"|",(p.splitlines()+[""])[1][:200])
print("Falhas por causa:",cats)
PYC
