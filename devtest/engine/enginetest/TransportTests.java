package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.payloads.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Этап 5: летающие носители берут наземных, довозят их и высаживают там, где можно идти дальше. */
public class TransportTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public TransportTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
        squads = new SquadTests(rig);
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        brain.routes.setExecutor(Runnable::run);
        try{
            gating();
            delivery();
            crawlerWaits();
            otherCarriers();
            foreignOrders();
            wounded();
            deadlyAir();
            island();
            noRoadAtAll();
            finalWave();
            finalWaveOverWalls();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    static int aboard(Unit unit){
        return TransportSteering.passengers(unit);
    }

    private static boolean carries(Unit carrier, Unit rider){
        for(Payload p : ((Payloadc)carrier).payloads()){
            if(p instanceof UnitPayload load && load.unit == rider) return true;
        }
        return false;
    }

    private static boolean onMap(Unit unit){
        return unit.isAdded() && !unit.dead;
    }

    private static String where(Unit unit){
        return "(" + Mathf.round(unit.x / 8f) + "," + Mathf.round(unit.y / 8f) + ")";
    }

    /** Настоящее здоровье вместо неубиваемого: от него зависят решения носителя. */
    private static void real(Unit unit){
        unit.maxHealth = unit.health = unit.type.health;
    }

    private static float toCore(Unit unit){
        return unit.dst(world.build(10, 10));
    }

    /** Крутит тики, пока на борту не окажется нужное число пассажиров. @return сколько тиков прошло, -1 - не дождались */
    int until(Unit carrier, int count, int limit){
        for(int i = 0; i < limit; i++){
            squads.tick();
            if(aboard(carrier) == count) return i;
        }
        return -1;
    }

    void open(int w, int h){
        rig.map(w, h);
        squads.core();
        squads.unlock(Tactic.transport);
    }

    // --- проверки ---

    private void gating(){
        rig.map(200, 60);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit mega = squads.spawn(UnitTypes.mega, 180, 30);
        Unit spider = squads.spawn(UnitTypes.atrax, 178, 32);
        int most = 0;
        for(int i = 0; i < 400; i++){
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("пока перевозка не открыта, никого не берут", most == 0 && onMap(spider), most);

        //мега быстрая и уже у ядра: возвращаем к пауку, проверяется только то, что уже летящий носитель включается сам
        mega.set(spider.x + 24f, spider.y);
        squads.unlock(Tactic.transport);
        int took = -1;
        for(int i = 0; i < 600 && took < 0; i++){
            squads.tick();
            if(carries(mega, spider)) took = i;
        }
        rig.ok("с открытой перевозкой мега подбирает паука", took >= 0, took, mega.controller().getClass().getSimpleName());
    }

    private void delivery(){
        open(200, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 180, 30);
        //пешие ближе паука: если паук всё равно первый, значит выбирают именно его
        Unit dagger = squads.spawn(UnitTypes.dagger, 181, 30);
        Unit spider = squads.spawn(UnitTypes.atrax, 170, 34);
        Unit far = squads.spawn(UnitTypes.fortress, 176, 26);

        Unit first = null;
        boolean waited = false, left = true;
        int enemiesLow = Integer.MAX_VALUE, loaded = -1, dropped = -1, most = 0;
        for(int i = 0; i < 3000; i++){
            squads.tick();
            if(spider.controller() instanceof RampantGroundAI g) waited |= g.awaiting();
            if(first == null){
                if(carries(mega, spider)) first = spider;
                else if(carries(mega, dagger)) first = dagger;
                else if(carries(mega, far)) first = far;
            }
            int now = aboard(mega);
            most = Math.max(most, now);
            if(now > 0 && SquadTests.squadOf(mega) != null) left = false;
            if(first != null && loaded < 0 && mega.controller() instanceof RampantFlyingAI f && f.transport().delivering()) loaded = i;
            //первые тики счётчик ещё пуст
            if(i > 1) enemiesLow = Math.min(enemiesLow, state.enemies);
            if(first != null && now == 0){
                dropped = i;
                break;
            }
        }
        rig.ok("первым берут паука, хотя пеший ближе", first == spider, first == null ? "никого" : first.type.name);
        rig.ok("паук ждал носителя на месте", waited);
        rig.ok("взяли не одного: мега добрала пешего в оставшееся место", most == 2, most);
        rig.ok("занятый перевозкой носитель не числится в отряде", left);
        rig.ok("взятые на борт остаются врагами в счётчике волны", enemiesLow == 3, enemiesLow);
        rig.ok("груз довезён и высажен", dropped > 0, "тиков", dropped);
        rig.ok("паук снова на карте и жив", onMap(spider), where(spider));
        rig.ok("высажен у ядра, а не где подобран", toCore(spider) < 360f && toCore(spider) > 100f, toCore(spider));
        Unit second = onMap(dagger) && toCore(dagger) < 360f ? dagger : far;
        rig.ok("второй пассажир тоже у ядра", onMap(second) && toCore(second) < 360f, second.type.name, where(second));
        rig.ok("у высаженного остался наш ИИ", spider.controller() instanceof RampantGroundAI,
            spider.controller().getClass().getSimpleName());

        boolean again = false;
        for(int i = 0; i < 900; i++){
            squads.tick();
            again |= carries(mega, spider);
        }
        rig.ok("только что высаженного не подбирают снова", !again);
    }

    /** Игра ведёт ползуна не так, как остальных, - ждать носителя он должен наравне с ними. */
    private void crawlerWaits(){
        open(200, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 180, 30);
        Unit crawler = squads.spawn(UnitTypes.crawler, 170, 34);
        boolean waited = false, taken = false;
        float x = 0f, y = 0f, drift = 0f;
        for(int i = 0; i < 900 && !taken; i++){
            squads.tick();
            taken = carries(mega, crawler);
            if(!taken && crawler.controller() instanceof RampantSuicideAI s && s.awaiting()){
                if(!waited){
                    x = crawler.x;
                    y = crawler.y;
                    waited = true;
                }
                drift = Math.max(drift, Mathf.dst(x, y, crawler.x, crawler.y));
            }
        }
        rig.ok("ползун встаёт и ждёт носителя", waited && drift < 12f, "ждал=" + waited, "сполз на", drift);
        rig.ok("и носитель его забирает", taken);
    }

    private void otherCarriers(){
        rig.map(200, 60);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit oct = squads.spawn(UnitTypes.oct, 180, 20);
        Unit quell = squads.spawn(UnitTypes.quell, 180, 44);
        squads.ticks(90);
        rig.ok("до открытия окт и поддержка Эрекира летают под обычным ИИ",
            oct.controller().getClass() == DefenderAI.class && quell.controller().getClass() == FlyingFollowAI.class,
            oct.controller().getClass().getSimpleName(), quell.controller().getClass().getSimpleName());

        open(200, 60);
        oct = squads.spawn(UnitTypes.oct, 180, 30);
        Unit a = squads.spawn(UnitTypes.fortress, 176, 30);
        Unit b = squads.spawn(UnitTypes.atrax, 178, 34);
        int took = until(oct, 2, 900);
        rig.ok("окт получает свой ИИ с перевозкой и берёт обоих", took >= 0 && oct.controller() instanceof RampantDefenderAI,
            took, aboard(oct), oct.controller().getClass().getSimpleName());
        int out = until(oct, 0, 3600);
        rig.ok("и довозит их до ядра", out >= 0 && onMap(a) && onMap(b) && toCore(a) < 420f && toCore(b) < 420f,
            out, toCore(a), toCore(b));

        open(200, 60);
        quell = squads.spawn(UnitTypes.quell, 180, 30);
        Unit walker = squads.spawn(UnitTypes.merui, 177, 32);
        took = until(quell, 1, 900);
        rig.ok("летающая поддержка Эрекира тоже возит", took >= 0 && quell.controller() instanceof RampantFollowAI,
            took, quell.controller().getClass().getSimpleName());
        out = until(quell, 0, 3600);
        rig.ok("и высаживает у ядра", out >= 0 && onMap(walker) && toCore(walker) < 420f, out, toCore(walker));

        open(200, 60);
        Unit quad = squads.spawn(UnitTypes.quad, 180, 30);
        Unit near = squads.spawn(UnitTypes.dagger, 177, 32);
        took = until(quad, 1, 900);
        rig.ok("квад берёт наземного", took >= 0, took);
        out = until(quad, 0, 3600);
        rig.ok("и довозит", out >= 0 && onMap(near) && toCore(near) < 420f, out, toCore(near));
    }

    private void foreignOrders(){
        open(200, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 180, 30);
        Unit ordered = squads.spawn(UnitTypes.atrax, 178, 32);
        ordered.controller(new CommandAI());
        Unit foreign = squads.spawn(UnitTypes.dagger, 176, 28);
        UnitController other = new GroundAI(){};
        foreign.controller(other);
        int most = 0;
        for(int i = 0; i < 600; i++){
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("юнитов под приказом и под чужим ИИ не забирают", most == 0 && onMap(ordered) && onMap(foreign), most);

        open(80, 40);
        mega = squads.spawn(UnitTypes.mega, 40, 12);
        Unit close = squads.spawn(UnitTypes.dagger, 38, 12);
        most = 0;
        for(int i = 0; i < 500; i++){
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("тех, кому до ядра рукой подать, не возят", most == 0, most, where(close));
    }

    private void wounded(){
        open(300, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 280, 30);
        real(mega);
        Unit spider = squads.spawn(UnitTypes.atrax, 277, 32);
        rig.ok("мега взяла паука", until(mega, 1, 900) >= 0);
        squads.ticks(600);
        rig.ok("целая мега в дороге груз не бросает", aboard(mega) == 1, aboard(mega), where(mega));

        mega.health = mega.maxHealth * 0.3f;
        float from = toCore(mega);
        int out = until(mega, 0, 240);
        rig.ok("раненая мега высаживает сразу, не долетев",
            out >= 0 && onMap(spider) && toCore(spider) > 600f, out, from, toCore(spider));

        Unit another = squads.spawn(UnitTypes.dagger, (int)(mega.x / 8f) + 2, (int)(mega.y / 8f));
        int most = 0;
        for(int i = 0; i < 900; i++){
            mega.health = mega.maxHealth * 0.5f;
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("побитая за новый груз не берётся", most == 0, most, where(another));
    }

    private void deadlyAir(){
        rig.map(170, 40);
        squads.core();
        squads.unlock(Tactic.transport);
        //зенитки от края до края: облететь нельзя, а по земле они не бьют
        Seq<Building> flak = new Seq<>();
        for(int y = 1; y < 39; y += 3) flak.add(rig.turret(Blocks.scatter, 60, y, Items.lead));
        for(Building b : flak) b.maxHealth = b.health = 1e9f;
        Unit mega = squads.spawn(UnitTypes.mega, 150, 20);
        real(mega);
        Unit spider = squads.spawn(UnitTypes.atrax, 146, 22);

        boolean taken = false;
        int out = -1;
        float dropDistance = 0f, health = 0f;
        for(int i = 0; i < 1800 && out < 0; i++){
            if(i % 60 == 0){
                for(Building b : flak) Rig.fill(b, Items.lead);
            }
            squads.tick();
            taken |= aboard(mega) > 0;
            if(taken && aboard(mega) == 0){
                out = i;
                dropDistance = spider.x - 60 * 8f;
                health = mega.health;
            }
        }
        float scatter = ((mindustry.world.blocks.defense.turrets.Turret)Blocks.scatter).range;
        rig.ok("перед сплошной ПВО мега высаживает груз", out >= 0 && onMap(spider), taken, out, where(mega));
        rig.ok("высаживает вне досягаемости зениток", out >= 0 && dropDistance > scatter - 8f, dropDistance, scatter);
        rig.ok("и сама при этом не побита", out >= 0 && health > mega.maxHealth * 0.9f, health);
    }

    private void island(){
        //ядро на острове: пешком туда не дойти вовсе
        rig.map(200, 60, tiles -> {
            for(int x = 0; x < 200; x++){
                for(int y = 0; y < 60; y++){
                    float d = Mathf.dst(x, y, 10, 10);
                    if(d > 16f && d < 40f) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
        });
        squads.core();
        squads.unlock(Tactic.transport);
        Unit mega = squads.spawn(UnitTypes.mega, 150, 20);
        Unit dagger = squads.spawn(UnitTypes.dagger, 147, 20);
        rig.ok("к острову тоже везут", until(mega, 1, 900) >= 0);
        int out = until(mega, 0, 3600);
        rig.ok("высаживают на самом острове, откуда есть дорога к ядру",
            out >= 0 && onMap(dagger) && toCore(dagger) < 16f * 8f + 8f, out, where(dagger));
    }

    private void noRoadAtAll(){
        //ядро замуровано вплотную: клетки с пешей дорогой не существует
        rig.map(200, 60, tiles -> {
            for(int x = 7; x <= 13; x++){
                for(int y = 7; y <= 13; y++){
                    if(x == 7 || x == 13 || y == 7 || y == 13 || x == 8 || x == 12 || y == 8 || y == 12){
                        tiles.getn(x, y).setBlock(Blocks.stoneWall);
                    }
                }
            }
        });
        squads.core();
        squads.unlock(Tactic.transport);
        Unit mega = squads.spawn(UnitTypes.mega, 150, 20);
        Unit dagger = squads.spawn(UnitTypes.dagger, 147, 20);
        rig.ok("дороги нет - всё равно берут", until(mega, 1, 900) >= 0);
        int out = until(mega, 0, 3600);
        rig.ok("и не носят вечно: высаживают на любое безопасное место", out >= 0 && onMap(dagger), out, where(mega));
    }

    private void finalWave(){
        open(300, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 280, 30);
        Unit spider = squads.spawn(UnitTypes.atrax, 277, 32);
        rig.ok("до финальной волны мега возит", until(mega, 1, 900) >= 0);
        squads.ticks(120);

        //в стенде победа выключена - здесь включаем настоящую проверку игры
        state.rules.canGameOver = true;
        state.rules.winWave = 5;
        state.wave = 5;
        squads.tick();
        rig.ok("с финальной волной мега сразу ставит всех на землю", aboard(mega) == 0 && onMap(spider),
            aboard(mega), where(spider));
        squads.ticks(5);
        rig.ok("и сектор не захвачен, пока паук жив", !state.gameOver && state.enemies == 1, state.gameOver, state.enemies);

        open(300, 60);
        state.rules.winWave = 5;
        state.wave = 5;
        mega = squads.spawn(UnitTypes.mega, 280, 30);
        squads.spawn(UnitTypes.atrax, 277, 32);
        int most = 0;
        for(int i = 0; i < 600; i++){
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("на финальной волне мега никого не берёт", most == 0, most);

        open(300, 60);
        state.rules.winWave = 5;
        state.wave = 5;
        Unit quad = squads.spawn(UnitTypes.quad, 280, 30);
        squads.spawn(UnitTypes.atrax, 277, 32);
        rig.ok("квад сам считается врагом и возит и на финальной", until(quad, 1, 900) >= 0, aboard(quad));
        squads.ticks(5);
        rig.ok("в счётчике и он, и пассажир", state.enemies == 2, state.enemies);
    }

    /** Рядом сесть некуда, а на паузе игра проверяет победу, не видя пассажиров: груза на борту остаться не должно. */
    private void finalWaveOverWalls(){
        open(300, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 280, 30);
        Unit spider = squads.spawn(UnitTypes.atrax, 277, 32);
        rig.ok("мега взяла паука перед стеной", until(mega, 1, 900) >= 0);
        for(int x = 90; x <= 210; x++){
            for(int y = 0; y < 60; y++) world.tile(x, y).setBlock(Blocks.stoneWall);
        }
        mega.set(150 * 8f, 30 * 8f);
        mega.vel.setZero();
        state.rules.canGameOver = true;
        state.rules.winWave = 5;
        state.wave = 5;
        squads.tick();
        rig.ok("над сплошной стеной груз всё равно сброшен - на ближайшую проходимую клетку",
            aboard(mega) == 0 && onMap(spider) && !spider.tileOn().solid(), aboard(mega), where(spider));
        state.set(GameState.State.paused);
        rig.step(3);
        boolean won = state.gameOver;
        state.set(GameState.State.playing);
        rig.ok("пауза не отдаёт победу, пока паук жив", !won, state.enemies);
    }

    private void switchedOff(){
        open(300, 60);
        Unit mega = squads.spawn(UnitTypes.mega, 280, 30);
        Unit spider = squads.spawn(UnitTypes.atrax, 277, 32);
        rig.ok("мега взяла паука перед выключением", until(mega, 1, 900) >= 0);
        squads.ticks(200);
        Core.settings.put(Brain.setEnabled, false);
        int out = until(mega, 0, 400);
        squads.ticks(5);
        rig.ok("выключенный мод возвращает набранный груз на землю", out >= 0 && onMap(spider), out, where(spider));
        rig.ok("и счётчик врагов сходится", state.enemies == 1, state.enemies);
        int most = 0;
        for(int i = 0; i < 600; i++){
            squads.tick();
            most = Math.max(most, aboard(mega));
        }
        rig.ok("выключенный больше никого не берёт", most == 0, most);
        Core.settings.put(Brain.setEnabled, true);
    }
}
