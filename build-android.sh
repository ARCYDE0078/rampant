#!/usr/bin/env bash
# Один jar на компьютер и телефон, без Android SDK.
# Компьютер читает .class, Android - classes.dex: его делает D8 из припрятанного r8.jar.
# Инструменты лежат в ~/.local/androiddex: r8.jar (D8 8.5.35) и полный android21.jar.
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/.local/jdk/jdk-17.0.20+8}"
export PATH="$JAVA_HOME/bin:$PATH"
tools="$HOME/.local/androiddex"
out="${1:-build/libs/rampant.jar}"

# версия движка та же, с которой собирается мод
version="$(sed -n 's/.*mindustryVersion = "\(v[^"]*\)".*/\1/p' build.gradle)"
deps="$(find "$HOME/.gradle/caches" -name "Mindustry-$version.jar" -print -quit)"
for file in "$tools/r8.jar" "$tools/android21.jar" "$deps"; do
    [ -f "$file" ] || { echo "нет файла: ${file:-Mindustry-$version.jar в кэше gradle}" >&2; exit 1; }
done

./gradlew jar -q --offline
desktop="build/libs/rampantDesktop.jar"
work="build/dex"
rm -rf "$work" && mkdir -p "$work"
java -cp "$tools/r8.jar" com.android.tools.r8.D8 --min-api 21 --lib "$tools/android21.jar" \
    --classpath "$deps" --output "$work" "$desktop" 2>&1 | tee "$work/d8.log"
# D8 лишь предупреждает, что класса на старом Android нет, а там это падение в игре
if grep -q "was not found" "$work/d8.log"; then
    echo "в коде есть классы, которых нет на Android 5.0 (см. выше)" >&2
    exit 1
fi

cp "$desktop" "$work/rampant.jar"
(cd "$work" && jar uf rampant.jar classes.dex)
mkdir -p "$(dirname "$out")"
cp "$work/rampant.jar" "$out"
ls -l "$out"
