#!/usr/bin/env bash
# Дымовая проверка НАСТОЯЩЕГО jar мода на headless-сервере: загрузка, обычная игра на встроенной карте,
# турели игрока, волны, подмена ИИ и маршруты, отсутствие исключений. Сначала: ./gradlew jar
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
JDK="${JDK:-$HOME/.local/jdk/jdk-17.0.20+8}"
SERVER="${SERVER:-$HOME/.local/mindustry-server-test/server-160.8.jar}"
RIG="${RIG:-$ROOT/build/smoke}"
MAP="${MAP:-Ancient_Caldera}"
WAVES="${WAVES:-6}"

rm -rf "$RIG" && mkdir -p "$RIG/config/mods" "$RIG/fakehome"
cp "$ROOT/build/libs/rampantDesktop.jar" "$RIG/config/mods/rampant.jar"
cd "$RIG"
mkfifo cmd
HOME="$PWD/fakehome" timeout 300 "$JDK/bin/java" -jar "$SERVER" < cmd > raw.out 2>&1 &
PID=$!
exec 3> cmd

send(){ echo "$1" >&3; }
# ждём строку в логе; если сервер умер - выходим
await(){
    for _ in $(seq 1 120); do
        grep -qE "$1" raw.out && return 0
        kill -0 $PID 2>/dev/null || break
        sleep 0.5
    done
    echo "не дождались: $1"; return 1
}

await "Server loaded"
# без игроков сервер сам ставит игру на паузу
send "config autoPause false"
send "host $MAP survival"
await "Opened a server"
sleep 3

# турели игрока рядом с его ядром: заряженная двойная и пустой рассеиватель
# все тактики открыты сразу: так в настоящей игре проверяются и подмена ИИ, и маршруты
send "js Core.settings.put('rampant-debug-xp', new java.lang.Integer(50)); 'debug xp set'"
await "debug xp set"
send "js var C=Vars.state.rules.defaultTeam.core(); var T=C.tile; Vars.world.tile(T.x+6,T.y).setBlock(Blocks.duo, Team.sharded); var D=Vars.world.build(T.x+6,T.y); for(var i=0;i<30;i++){D.handleItem(D, Items.copper)}; Vars.world.tile(T.x-8,T.y).setBlock(Blocks.scatter, Team.sharded); Vars.state.rules.canGameOver=false; 'turrets placed'"
await "turrets placed"
for _ in $(seq 1 "$WAVES"); do
    send "runwave"
    sleep 1
done
# в первых волнах авиации нет - добавляем звено сами
send "js var S=Vars.spawner.getSpawns().get(0); for(var i=0;i<5;i++){UnitTypes.flare.spawn(Vars.state.rules.waveTeam, S.worldx()+i*8, S.worldy())}; 'flares spawned'"
await "flares spawned"
sleep 8

send "js var B=Vars.mods.getMod('rampant').main.brain; var I=B.intels.size>0?B.intels.get(0):null; var M=0; if(I){for(var k=0;k<I.grid.ground.length;k++){M=Math.max(M,I.grid.ground[k])}}; 'SMOKE intels='+B.intels.size+' team='+(I?I.team.name:'-')+' turrets='+(I?I.turrets.size:-1)+' xp='+Vars.state.rules.tags.get('rampant-xp')+' wave='+Vars.state.wave+' units='+Groups.unit.size()+' phases='+B.perf.all[0].count+' threatMax='+M"
await "SMOKE intels=" || true
# кто сейчас под нашим ИИ и кто из них идёт по нашему маршруту (или уже долетел и атакует)
send "js var B=Vars.mods.getMod('rampant').main.brain; var all=0, ours=0, led=0, kinds={}; Groups.unit.each(u => { if(u.team==Vars.state.rules.waveTeam){ all++; var c=u.controller(); var n=''+c.getClass().getSimpleName(); if(n.indexOf('Rampant')==0){ ours++; if(c.routing() || (n=='RampantFlyingAI' && c.engaged())) led++ }; var k=u.type.name+'/'+n; kinds[k]=(kinds[k]||0)+1 } }); 'ROUTES slots='+B.routes.slots().size+' enemies='+all+' ours='+ours+' led='+led+' solves='+B.perf.solve.count+' solveMs='+B.perf.solve.worst+' snapshotMs='+B.perf.snapshot.worst+' kinds='+JSON.stringify(kinds)"
await "ROUTES slots=" || true
send "js var B=Vars.mods.getMod('rampant').main.brain; var states={}, members=0, escorts=0; B.squads.list().each(q => { var k=''+q.state(); states[k]=(states[k]||0)+1; members+=q.size(); escorts+=q.escorting() }); 'SQUADS count='+B.squads.list().size+' members='+members+' escorts='+escorts+' spots='+B.squads.hotspots.all().size()+' passes='+B.perf.squads.count+' avgMs='+B.perf.squads.average+' worstMs='+B.perf.squads.worst+' states='+JSON.stringify(states)"
await "SQUADS count=" || true
send "exit"
exec 3>&-
wait $PID 2>/dev/null || true

sed 's/\x1b\[[0-9;]*m//g' raw.out > server.out
grep -E "SMOKE|ROUTES|SQUADS|RAMPANT|Exception|^\[[0-9: -]*\] \[E\]|\[E\] |\tat " server.out | head -60 || true

fail=0
if grep -qE "Exception|\[E\] " server.out; then echo "ПРОВАЛ: в логе есть ошибки"; fail=1; fi
if ! grep -qE "SMOKE intels=1 team=crux turrets=2 " server.out; then echo "ПРОВАЛ: разведка не увидела турели"; fail=1; fi
if ! grep -qE "ROUTES slots=[1-9][0-9]* enemies=[1-9][0-9]* ours=[1-9][0-9]* led=[1-9]" server.out; then echo "ПРОВАЛ: враг не пошёл по маршрутам"; fail=1; fi
if ! grep -qE "SQUADS count=[1-9][0-9]* members=[1-9]" server.out; then echo "ПРОВАЛ: враг не собрался в отряды"; fail=1; fi
[ $fail = 0 ] && echo "ДЫМОВАЯ ПРОВЕРКА ПРОЙДЕНА (лог: $RIG/server.out)"
exit $fail
