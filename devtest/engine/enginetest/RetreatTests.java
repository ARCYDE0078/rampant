package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Этап 4: отступление. Урон имитируется: у юнитов большой запас здоровья, и тест сам отнимает его
 * долю - так не нужно подбирать турели, которые убьют ровно столько, сколько надо.
 */
public class RetreatTests{
    private static final float health = 1e5f, duoRange = 160f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public RetreatTests(Rig rig){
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
            locked();
            fromTurrets();
            lastStand();
            calm();
            crawlers();
            flyers();
            fromUnits();
            switchedOff();
            antiStuck();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private Seq<Unit> group(UnitType type, int count, int tx, int ty, float hp){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++){
            Unit unit = squads.spawn(type, tx + i % 3 * 2, ty + i / 3 * 2);
            unit.maxHealth = unit.health = hp;
            units.add(unit);
        }
        return units;
    }

    private static void wound(Seq<Unit> units, float share){
        for(Unit unit : units) unit.health -= unit.health * share;
    }

    private static boolean fleeing(Unit unit){
        if(unit.controller() instanceof RampantGroundAI g) return g.fleeing();
        if(unit.controller() instanceof RampantFlyingAI f) return f.fleeing();
        return false;
    }

    private static float nearest(Unit unit, Building[] turrets){
        float closest = Float.MAX_VALUE;
        for(Building b : turrets) closest = Math.min(closest, unit.dst(b));
        return closest;
    }

    private static float nearest(Seq<Unit> units, Building[] turrets){
        float closest = Float.MAX_VALUE;
        for(Unit unit : units) closest = Math.min(closest, nearest(unit, turrets));
        return closest;
    }

    private static String where(Seq<Unit> units){
        StringBuilder out = new StringBuilder();
        for(Unit unit : units) out.append(' ').append((int)(unit.x / tilesize)).append(':').append((int)(unit.y / tilesize));
        return out.toString();
    }

    private static Squad.State stateOf(Unit unit){
        Squad squad = SquadTests.squadOf(unit);
        return squad == null ? null : squad.state();
    }

    /** Крутит тики, пока отряд первого юнита не окажется в этом состоянии. @return сколько прошло, -1 - не дождались */
    private int await(Unit unit, Squad.State state, int limit, Building[] reload){
        for(int t = 0; t <= limit; t++){
            if(stateOf(unit) == state) return t;
            if(reload != null && t % 60 == 0) SquadTests.keepLoaded(reload);
            squads.tick();
        }
        return -1;
    }

    private void run(int count, Building[] reload){
        for(int t = 0; t < count; t++){
            if(reload != null && t % 60 == 0) SquadTests.keepLoaded(reload);
            squads.tick();
        }
    }

    // --- наборы ---

    private void locked(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.callBreach);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 64, 33, health);
        run(60, turrets);
        wound(units, 0.4f);
        boolean ran = false;
        for(int t = 0; t < 120; t++){
            squads.tick();
            if(stateOf(units.get(0)) == Squad.State.retreat) ran = true;
        }
        rig.ok("пока отступление закрыто, никто не отступает", !ran && !units.contains(RetreatTests::fleeing),
            stateOf(units.get(0)));
    }

    private void fromTurrets(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 64, 33, health);
        run(60, turrets);
        float before = nearest(units, turrets);
        rig.ok("отряд идёт под огнём и пока не отступает", before < duoRange
            && stateOf(units.get(0)) != null && stateOf(units.get(0)) != Squad.State.retreat,
            before, stateOf(units.get(0)));

        wound(units, 0.2f);
        run(60, turrets);
        rig.ok("мелкие потери от турелей отряд не пугают", stateOf(units.get(0)) != Squad.State.retreat,
            stateOf(units.get(0)));

        wound(units, 0.25f);
        int began = await(units.get(0), Squad.State.retreat, 60, turrets);
        Squad squad = SquadTests.squadOf(units.get(0));
        rig.ok("потеряв треть под турелями, отряд отступает", began >= 0 && squad.retreats() == 1, began);
        if(began < 0) return;

        boolean fled = false;
        int arrived = -1;
        for(int t = 0; t < 700 && arrived < 0; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            if(units.contains(RetreatTests::fleeing)) fled = true;
            if(squad.regrouping()) arrived = t;
        }
        rig.ok("и выходит из-под огня", fled && arrived >= 0, arrived, where(units));
        rig.ok("убежище - рядом и вне досягаемости турелей", nearestPoint(squad.refugeX(), squad.refugeY(), turrets) > duoRange,
            squad.refugeX() / tilesize, squad.refugeY() / tilesize);

        //отставшие по пути добегают, пока отряд стоит
        run(180, turrets);
        rig.ok("на месте весь отряд вне досягаемости и стоит", nearest(units, turrets) > duoRange && squad.regrouping(),
            nearest(units, turrets), where(units));

        //марш может смениться новым сбором в тот же тик, поэтому смотрим на сам выход из отступления
        int back = leaveRetreat(units.get(0), 600, turrets);
        rig.ok("перегруппировавшись, перестаёт отступать", back >= 0, back, stateOf(units.get(0)));

        //сразу после отступления отряд не бежит снова
        wound(units, 0.5f);
        boolean again = false;
        for(int t = 0; t < 90; t++){
            squads.tick();
            if(stateOf(units.get(0)) == Squad.State.retreat) again = true;
        }
        rig.ok("сразу после отхода второй раз не бежит", !again);

        run(300, turrets);
        rig.ok("и снова идёт на турели", nearest(units, turrets) < duoRange, nearest(units, turrets), where(units));
    }

    private int leaveRetreat(Unit unit, int limit, Building[] reload){
        for(int t = 0; t <= limit; t++){
            Squad.State state = stateOf(unit);
            if(state != null && state != Squad.State.retreat) return t;
            if(reload != null && t % 60 == 0) SquadTests.keepLoaded(reload);
            squads.tick();
        }
        return -1;
    }

    private static boolean stuck(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.fallingBack();
    }

    private static float nearestPoint(float x, float y, Building[] turrets){
        float closest = Float.MAX_VALUE;
        for(Building b : turrets) closest = Math.min(closest, b.dst(x, y));
        return closest;
    }

    private void lastStand(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 64, 33, 1e7f);
        run(60, turrets);

        int retreats = 0;
        boolean charged = false;
        StringBuilder log = new StringBuilder();
        for(int cycle = 0; cycle < 6 && !charged; cycle++){
            if(cycle > 0){
                //отбежал, перегруппировался; пережидаем запрет на новое отступление и пускаем обратно под огонь
                if(leaveRetreat(units.get(0), 1500, turrets) < 0) break;
                //переводим вперёд только часы отрядов: удержи мы юнитов на месте, сработало бы антизастревание
                brain.squads.update(RetreatRules.cooldownTicks + 1f);
            }
            for(int t = 0; t < 1500 && nearest(units, turrets) > duoRange - 16f; t++){
                if(t % 60 == 0) SquadTests.keepLoaded(turrets);
                squads.tick();
            }
            wound(units, 0.4f);
            for(int t = 0; t < 60; t++){
                squads.tick();
                Squad.State state = stateOf(units.get(0));
                if(state == Squad.State.retreat || state == Squad.State.charge) break;
            }
            Squad squad = SquadTests.squadOf(units.get(0));
            if(squad == null) break;
            log.append(' ').append(squad.state()).append('/').append(squad.retreats());
            retreats = squad.retreats();
            charged = squad.state() == Squad.State.charge;
        }
        rig.ok("после трёх отступлений идёт до конца", charged && retreats == RetreatRules.maxRetreats, log);
        if(!charged) return;

        boolean held = false, fled = false;
        float from = nearest(units, turrets), deepest = from;
        for(int t = 0; t < 300; t++){
            if(t % 60 == 0){
                SquadTests.keepLoaded(turrets);
                wound(units, 0.1f);
            }
            squads.tick();
            for(Unit unit : units){
                if(SquadTests.holding(unit)) held = true;
                if(fleeing(unit)) fled = true;
            }
            deepest = Math.min(deepest, nearest(units, turrets));
        }
        rig.ok("идущий до конца не ждёт и не бежит назад, а рвётся вперёд", !held && !fled && deepest < from - 20f
            && stateOf(units.get(0)) == Squad.State.charge, held, fled, from, deepest, stateOf(units.get(0)));
    }

    private void calm(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 110, 33, health);
        run(60, turrets);
        wound(units, 0.6f);
        boolean ran = false;
        for(int t = 0; t < 90; t++){
            squads.tick();
            if(stateOf(units.get(0)) == Squad.State.retreat) ran = true;
        }
        rig.ok("потери вдали от турелей и без врага - не повод бежать", !ran && nearest(units, turrets) > duoRange,
            nearest(units, turrets));
    }

    private void crawlers(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.crawler, 6, 64, 33, health);
        run(60, turrets);
        wound(units, 0.5f);
        boolean ran = false;
        for(int t = 0; t < 90; t++){
            squads.tick();
            for(Unit unit : units) if(stateOf(unit) == Squad.State.retreat) ran = true;
        }
        rig.ok("смертники не отступают", !ran);
    }

    private void flyers(){
        rig.map(150, 70);
        squads.core();
        //сплошная полоса огня во всю высоту карты: облететь нельзя
        Building[] turrets = new Building[8];
        for(int i = 0; i < turrets.length; i++){
            turrets[i] = rig.turret(Blocks.scatter, 40, 5 + i * 8, Items.scrap);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        float range = 220f;
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.flare, 6, 100, 32, health);
        //разведка появляется только на 20-м тике, а до турелей лететь дольше
        for(int t = 0; t < 900; t++){
            if(t % 60 == 0) for(Building b : turrets) Rig.fill(b, Items.scrap);
            squads.tick();
            if(t > 40 && nearest(units, turrets) < range - 24f) break;
        }
        wound(units, 0.4f);
        int began = await(units.get(0), Squad.State.retreat, 60, null);
        rig.ok("летающие тоже отступают из-под зениток", began >= 0, began, stateOf(units.get(0)), nearest(units, turrets));
        if(began < 0) return;
        Squad squad = SquadTests.squadOf(units.get(0));
        int arrived = -1;
        for(int t = 0; t < 700 && arrived < 0; t++){
            if(t % 60 == 0) for(Building b : turrets) Rig.fill(b, Items.scrap);
            squads.tick();
            if(squad.regrouping()) arrived = t;
        }
        run(150, null);
        rig.ok("и зависают там, где их не достать", arrived >= 0 && nearest(units, turrets) > range,
            arrived, nearest(units, turrets), where(units));
    }

    private void fromUnits(){
        rig.map(150, 70);
        squads.core();
        //своя турель позади отряда
        Building own = rig.place(Blocks.duo, 125, 35, Team.crux);
        Rig.fill(own, Items.copper);
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 100, 33, 1e4f);
        run(70, null);
        Seq<Unit> foes = new Seq<>();
        for(int i = 0; i < 3; i++){
            Unit foe = UnitTypes.fortress.spawn(Team.sharded, 78 * tilesize, (30 + i * 5) * tilesize);
            foe.maxHealth = foe.health = health;
            foes.add(foe);
        }
        run(40, null);
        wound(units, 0.15f);
        int began = await(units.get(0), Squad.State.retreat, 60, null);
        rig.ok("от сильных юнитов игрока отряд уходит уже при малых потерях", began >= 0, began, stateOf(units.get(0)));
        if(began < 0) return;
        Squad squad = SquadTests.squadOf(units.get(0));
        float cover = own.dst(squad.refugeX(), squad.refugeY());
        rig.ok("и уходит под свою турель", cover <= duoRange, cover, squad.refugeX() / tilesize, squad.refugeY() / tilesize);
        int arrived = -1;
        for(int t = 0; t < 700 && arrived < 0; t++){
            squads.tick();
            if(squad.regrouping()) arrived = t;
        }
        run(120, null);
        int covered = units.count(u -> u.isAdded() && own.dst(u) <= duoRange + 16f);
        rig.ok("добежав, держится под прикрытием", arrived >= 0 && covered >= units.size - 1, arrived, covered, where(units));
    }

    private void switchedOff(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 64, 33, health);
        run(60, turrets);
        wound(units, 0.4f);
        int began = await(units.get(0), Squad.State.retreat, 60, turrets);
        Squad squad = SquadTests.squadOf(units.get(0));
        squads.unlock(Tactic.callBreach);
        run(30, turrets);
        rig.ok("тактику закрыли на бегу - отряд снова идёт вперёд", began >= 0 && squad.state() != Squad.State.retreat
            && !units.contains(RetreatTests::fleeing), began, squad.state());
    }

    private void antiStuck(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.retreat);
        Seq<Unit> units = group(UnitTypes.dagger, 6, 64, 33, health);
        run(60, turrets);

        //держим всех там, где стоят: идти они пытаются, а с места не сходят
        float[] spots = new float[units.size * 2];
        for(int i = 0; i < units.size; i++){
            spots[i * 2] = units.get(i).x;
            spots[i * 2 + 1] = units.get(i).y;
        }
        int since = -1;
        for(int t = 0; t < 900 && since < 0; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            for(int i = 0; i < units.size; i++){
                units.get(i).set(spots[i * 2], spots[i * 2 + 1]);
                units.get(i).vel.setZero();
            }
            if(units.count(RetreatTests::stuck) == units.size) since = t;
        }
        rig.ok("топчущиеся на месте переходят на обычный ИИ", since >= 0, since, units.count(RetreatTests::stuck));
        if(since < 0) return;

        wound(units, 0.4f);
        boolean ran = false;
        for(int t = 0; t < 90; t++){
            squads.tick();
            for(Unit unit : units) if(stateOf(unit) == Squad.State.retreat) ran = true;
        }
        rig.ok("отряд из одних застрявших в отход не уходит", !ran);

        run(120, turrets);
        boolean ours = units.contains(u -> u.controller() instanceof RampantGroundAI g && (g.routing() || g.fleeing()));
        float moved = 0f;
        for(int i = 0; i < units.size; i++) moved = Math.max(moved, units.get(i).dst(spots[i * 2], spots[i * 2 + 1]));
        rig.ok("и отпущенные идут уже без наших хитростей", !ours && moved > 40f, ours, moved);
    }
}
