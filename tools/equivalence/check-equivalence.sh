#!/usr/bin/env bash
# Equivalencia core C++ x Generator.java: mesma seed/parametros tem que
# gerar exatamente as mesmas notas (start dur pitch vel channel bend).
# Uso: tools/equivalence/check-equivalence.sh
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

JAVAC=javac; JAVA=java
if [ -x "$ROOT/../.tools/jdk/bin/javac" ]; then
    JAVAC="$ROOT/../.tools/jdk/bin/javac"; JAVA="$ROOT/../.tools/jdk/bin/java"
elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    JAVAC="$JAVA_HOME/bin/javac"; JAVA="$JAVA_HOME/bin/java"
fi

g++ -std=c++17 -O2 -I"$ROOT/core/include" \
    "$ROOT/tools/equivalence/dump_notes.cpp" "$ROOT/core/src/Generator.cpp" \
    -o "$TMP/dump_notes" || exit 1
mkdir -p "$TMP/classes"
"$JAVAC" -encoding UTF-8 -d "$TMP/classes" \
    "$ROOT/app-android/src/com/backgroundjd/app/Generator.java" \
    "$ROOT/tools/equivalence/DumpNotes.java" || exit 1

# seed root scale bpm beats beatUnit bars cxMilli humMilli mode
# drum bass chord melody bassOct chordOct melodyOct boostMilli
cases=()
for seed in 0 1 42 123456789 9223372036854775807 18446744073709551615; do
  for drum in 0 1 2 3 4 5 6; do
    for mode in 0 1; do
      cases+=("$seed 4 1 152 4 4 4 350 80 $mode $drum 0 0 0 -1 -1 -1 1000")
    done
  done
done
# variacoes: escalas/raizes, humanize alto, complexidade alta (rolls/fills),
# estilos de baixo/acorde/melodia, oitavas, boost, compassos quebrados
cases+=(
  "7 9 1 145 4 4 8 800 500 1 5 0 1 1 -2 0 0 500"
  "7 0 0 120 4 4 4 900 1000 1 4 2 2 1 0 1 1 0"
  "99 2 3 100 4 4 2 100 250 0 3 1 1 0 -1 -2 -2 750"
  "99 7 6 90 3 4 6 600 0 0 6 0 0 2 1 1 1 1000"
  "2024 5 4 160 7 8 4 700 300 1 3 2 2 1 -1 -1 -1 1000"
  "2024 11 2 160 7 8 4 700 300 0 5 1 0 0 -1 -1 -1 1000"
  "555 4 5 152 4 4 1 350 80 0 4 0 0 0 -1 -1 -1 1000"
  "555 4 1 152 4 4 16 1000 1000 1 6 2 1 1 -2 -2 -2 1000"
  "31337 6 1 145 4 4 4 650 150 0 0 0 0 0 -1 -1 -1 1000"
  "31337 6 1 145 4 4 4 650 150 1 2 1 2 1 0 0 0 250"
)

fail=0
for c in "${cases[@]}"; do
    # shellcheck disable=SC2086
    "$TMP/dump_notes" $c > "$TMP/cpp.txt"
    # shellcheck disable=SC2086
    "$JAVA" -cp "$TMP/classes" DumpNotes $c > "$TMP/java.txt"
    if ! cmp -s "$TMP/cpp.txt" "$TMP/java.txt"; then
        echo "DIFERENTE: $c"
        diff "$TMP/cpp.txt" "$TMP/java.txt" | head -20
        fail=1
    fi
done

echo "casos: ${#cases[@]}"
if [ "$fail" -eq 0 ]; then
    echo "IDÊNTICO: C++ e Java geram as mesmas notas em todos os casos"
else
    echo "FALHOU: divergencias acima"
fi
exit "$fail"
