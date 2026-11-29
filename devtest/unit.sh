#!/usr/bin/env bash
# Юнит-тесты частей на чистой Java (без движка).
set -euo pipefail
cd "$(dirname "$0")/.."
JDK="${JDK:-$HOME/.local/jdk/jdk-17.0.20+8}"
OUT=build/unit
rm -rf "$OUT" && mkdir -p "$OUT"
# только то, что не зависит от движка: если сюда попадёт импорт arc/mindustry, компиляция упадёт
"$JDK/bin/javac" -encoding utf-8 -d "$OUT" src/rampant/logic/Learning.java src/rampant/logic/AttemptMode.java \
    src/rampant/logic/Tactic.java src/rampant/intel/IntelGrid.java \
    src/rampant/intel/FireDiscs.java src/rampant/intel/FireMemory.java \
    src/rampant/path/FieldSolver.java src/rampant/path/ThreatCost.java \
    src/rampant/path/RouteField.java src/rampant/path/RouteBuilder.java \
    src/rampant/squad/SquadRules.java src/rampant/squad/Hotspots.java src/rampant/squad/Anchoring.java \
    src/rampant/squad/RetreatRules.java src/rampant/squad/LossWindow.java src/rampant/squad/Refuge.java \
    src/rampant/logic/StuckWatch.java src/rampant/logic/KiteRules.java src/rampant/logic/FlightRules.java \
    src/rampant/logic/TransportRules.java src/rampant/logic/PincerRules.java src/rampant/logic/SpreadRules.java \
    src/rampant/logic/RaidRules.java src/rampant/logic/BaitRules.java \
    src/rampant/logic/MemoryRules.java src/rampant/logic/Maneuver.java src/rampant/logic/Mood.java \
    src/rampant/logic/DirectorRules.java src/rampant/logic/DirectorBook.java src/rampant/logic/MindRules.java \
    src/rampant/logic/VolleyRules.java src/rampant/logic/ShieldRules.java src/rampant/logic/ShieldPool.java \
    src/rampant/logic/DodgeRules.java src/rampant/logic/PowerRules.java \
    src/rampant/logic/CombinedRules.java src/rampant/logic/HuntRules.java src/rampant/logic/RotationRules.java \
    src/rampant/logic/AirdropRules.java src/rampant/logic/GuardRules.java src/rampant/logic/HopRules.java \
    src/rampant/logic/FireRules.java src/rampant/logic/TeaseRules.java src/rampant/logic/VanguardRules.java \
    src/rampant/logic/PerimeterRules.java src/rampant/logic/CutRules.java src/rampant/logic/MidlineRules.java \
    devtest/unit/*.java
"$JDK/bin/java" -cp "$OUT" UnitTests
