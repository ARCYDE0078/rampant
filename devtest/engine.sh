#!/usr/bin/env bash
# Стенд на настоящем движке. Использование: devtest/engine.sh [intel xp perf ...] (без аргументов - всё)
# SERVER - headless-сервер 160.x (собирается из исходников клиента: ./gradlew server:dist -Pbuildversion=160.8)
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
JDK="${JDK:-$HOME/.local/jdk/jdk-17.0.20+8}"
SERVER="${SERVER:-$HOME/.local/mindustry-server-test/server-160.8.jar}"
RIG="${RIG:-$ROOT/build/engine}"

rm -rf "$RIG" && mkdir -p "$RIG/classes" "$RIG/run/config/mods" "$RIG/run/fakehome"
"$JDK/bin/javac" -nowarn -encoding utf-8 -cp "$SERVER" -d "$RIG/classes" $(find src devtest/engine -name '*.java')
cp devtest/engine/mod.hjson "$RIG/classes/"
cp -r assets/. "$RIG/classes/"
(cd "$RIG/classes" && "$JDK/bin/jar" cf "$RIG/run/config/mods/rampant-engine-test.jar" .)

cd "$RIG/run"
# сервер читает команды из stdin: держим его открытым, тест сам вызывает выход
(sleep "${LIMIT:-1500}" & echo $! > sleep.pid; wait) | HOME="$PWD/fakehome" timeout "${LIMIT:-1500}" \
    "$JDK/bin/java" -Drampant.suite="$*" -jar "$SERVER" 2>&1 | { sed -u 's/\x1b\[[0-9;]*m//g' > server.out; } &
PIPE=$!
until grep -q "RAMPANTTEST\] ИТОГ" server.out 2>/dev/null; do
    kill -0 $PIPE 2>/dev/null || break
    sleep 1
done
sleep 2
kill "$(cat sleep.pid)" 2>/dev/null || true
wait $PIPE 2>/dev/null || true

grep -E "RAMPANTTEST|Exception|^\[E\]|^[[:space:]]+at " server.out | sed 's/^\[[0-9: -]*\] //' || true
grep -q "RAMPANTTEST\] ИТОГ: [0-9]* прошло, 0 упало" server.out
