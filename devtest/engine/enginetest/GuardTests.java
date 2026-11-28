package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Защита своей базы: по постройке врага бьют - пара свободных отрядов неподалёку ненадолго идёт отбиваться. */
public class GuardTests{
    private static final float health = 1_000_000f;
    /** Постройка врага стоит в стороне от дороги волны к ядру. */
    private static final int wallX = 150, wallY = 90;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private Building wall;
    /** Кто бьёт по стене: держим его на месте. */
    private Unit attacker;
    private float pinX, pinY;

    public GuardTests(Rig rig){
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
            defends();
            farSquad();
            twoAtMost();
            keptNotForever();
            hitsAttacker(UnitTypes.dagger, "пешие");
            hitsAttacker(UnitTypes.flare, "летающие");
            cannotReach();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private void begin(Tactic upTo){
        attacker = null;
        rig.map(220, 120);
        squads.core();
        squads.unlock(upTo);
        wall = rig.place(Blocks.titaniumWallLarge, wallX, wallY, Team.crux);
        wall.maxHealth = wall.health = health;
    }

    private Seq<Unit> cluster(UnitType type, int tx, int ty){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 6; i++) units.add(squads.spawn(type, tx + i % 3 * 2, ty + i / 3 * 2));
        return units;
    }

    /** Пуля двойки по стене с севера: отряды стоят южнее и не заслоняют. */
    private void hit(){
        BulletType type = ((ItemTurret)Blocks.duo).ammoTypes.get(Items.copper);
        type.create(attacker, Team.sharded, wall.x, wall.y + 24f, 270f);
    }

    private void tick(){
        if(attacker != null) attacker.set(pinX, pinY);
        squads.tick();
        if(attacker != null){
            attacker.set(pinX, pinY);
            attacker.vel.setZero();
        }
    }

    private void ticks(int count){
        for(int i = 0; i < count; i++) tick();
    }

    /** Бьём по стене раз в every тиков. */
    private void shelled(int count, int every){
        for(int i = 0; i < count; i++){
            if(i % every == 0) hit();
            tick();
        }
    }

    private int guardSquads(){
        return brain.squads.list().count(s -> s.role() == Squad.Role.guard);
    }

    private Guards.Alarm alarm(){
        return brain.squads.guards.list().find(a -> a.team == Team.crux);
    }

    private boolean active(){
        return alarm() != null && alarm().active();
    }

    private float distance(Seq<Unit> units){
        float sum = 0f;
        for(Unit unit : units) sum += unit.dst(wall);
        return sum / units.size;
    }

    private void defends(){
        begin(Tactic.callBreach);
        Seq<Unit> idle = cluster(UnitTypes.dagger, 148, 68);
        ticks(90);
        shelled(600, 30);
        float without = distance(idle);
        rig.ok("без тактики отряд идёт своей дорогой, хоть базу и бьют", guardSquads() == 0 && !active()
            && wall.health < health && without > 220f, (int)without, (int)(health - wall.health));

        begin(Tactic.guard);
        Seq<Unit> units = cluster(UnitTypes.dagger, 148, 68);
        ticks(90);
        hit();
        ticks(60);
        rig.ok("один шальной снаряд никого не зовёт", guardSquads() == 0 && !active());
        ticks((int)GuardRules.window);
        shelled(90, 15);
        rig.ok("несколько подряд - свободный отряд идёт защищать", active() && guardSquads() == 1
            && alarm().squads().size == 1, guardSquads());
        shelled(600, 60);
        float near = distance(units);
        rig.ok("и приходит к битой постройке", near < 120f && near < without * 0.6f, (int)near, (int)without);

        int called = guardSquads();
        ticks((int)GuardRules.calm - 120);
        rig.ok("пока тишина не затянулась, защитники на месте", called == 1 && guardSquads() == 1 && active());
        ticks(240);
        rig.ok("стихло - отряд отпущен", guardSquads() == 0 && !active(), guardSquads());
        float left = distance(units);
        ticks(900);
        rig.ok("и идёт дальше своей дорогой", distance(units) > left + 100f, (int)left, (int)distance(units));

        //сразу второй раз команда никого не позовёт, а после передышки - снова может
        cluster(UnitTypes.dagger, 148, 68);
        ticks(90);
        shelled(300, 30);
        rig.ok("сразу после защиты снова не зовут", guardSquads() == 0 && !active(), guardSquads());
        ticks((int)GuardRules.cooldown);
        cluster(UnitTypes.dagger, 148, 72);
        ticks(90);
        shelled(120, 20);
        rig.ok("после передышки зовут опять", active() && guardSquads() >= 1, guardSquads());
    }

    private void farSquad(){
        begin(Tactic.guard);
        Seq<Unit> units = cluster(UnitTypes.dagger, 148, 20);
        ticks(90);
        float from = distance(units);
        shelled(180, 20);
        rig.ok("дальний отряд не зовут", from > GuardRules.radius && guardSquads() == 0 && !active(), (int)from);
    }

    private void twoAtMost(){
        begin(Tactic.guard);
        cluster(UnitTypes.dagger, 126, 76);
        cluster(UnitTypes.dagger, 172, 76);
        cluster(UnitTypes.dagger, 148, 58);
        ticks(90);
        int formed = brain.squads.list().count(s -> s.team == Team.crux);
        shelled(120, 15);
        rig.ok("из трёх отрядов зовут не больше двух", formed >= 3 && guardSquads() == GuardRules.maxSquads,
            formed, guardSquads());
    }

    private void keptNotForever(){
        begin(Tactic.guard);
        cluster(UnitTypes.dagger, 148, 70);
        ticks(90);
        int began = -1, ended = -1;
        for(int t = 0; t < GuardRules.duration + 900; t++){
            if(t % 30 == 0) hit();
            tick();
            if(began < 0 && active()) began = t;
            if(began >= 0 && ended < 0 && !active()) ended = t;
        }
        rig.ok("под непрерывным огнём держат не дольше срока", began >= 0 && ended >= 0
            && Math.abs(ended - began - GuardRules.duration) < 90f, began, ended);
        rig.ok("и приманкой волну не удержать", guardSquads() == 0 && !active());
    }

    private void hitsAttacker(UnitType type, String who){
        float[] lost = new float[2];
        for(int run = 0; run < 2; run++){
            begin(run == 0 ? Tactic.callBreach : Tactic.guard);
            cluster(type, 148, 70);
            ticks(90);
            Unit foe = UnitTypes.mace.spawn(Team.sharded, wall.x, wall.y + 56f);
            foe.maxHealth = foe.health = health;
            pinX = foe.x;
            pinY = foe.y;
            attacker = foe;
            for(int t = 0; t < 900; t++){
                //часто: быстрые летуны иначе успеют улететь дальше, чем зовут
                if(t % 10 == 0) hit();
                tick();
                //сам он не стреляет: меряется только то, что делают с ним
                foe.apply(StatusEffects.disarmed, 10f);
            }
            lost[run] = health - foe.health;
        }
        rig.ok(who + ": защитники бьют обидчика", lost[1] > 300f && lost[1] > lost[0] * 3f + 100f,
            (int)lost[0], (int)lost[1]);
    }

    private void cannotReach(){
        begin(Tactic.guard);
        cluster(UnitTypes.fortress, 148, 70);
        ticks(90);
        Unit foe = UnitTypes.flare.spawn(Team.sharded, wall.x, wall.y + 56f);
        foe.maxHealth = foe.health = health;
        pinX = foe.x;
        pinY = foe.y;
        attacker = foe;
        shelled(180, 20);
        rig.ok("кто не достаёт до летающего обидчика, того не зовут", !UnitTypes.fortress.targetAir
            && guardSquads() == 0, guardSquads());
    }
}
