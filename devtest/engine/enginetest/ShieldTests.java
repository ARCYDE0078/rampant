package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.ForceProjector.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Щиты: дальнобойные снимают их издалека - купол вместе, а пробивающие бьют сразу по проектору. */
public class ShieldTests{
    private static final float duoRange = 160f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public ShieldTests(Rig rig){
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
            tooFew();
            together();
            laser();
            finishes();
            otherTarget();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private Building duo;
    private ForceBuild shield;

    /** Щит с питанием посередине, а за ним (дальше от стрелков) двойка. */
    private void open(Tactic upTo){
        rig.map(150, 70);
        squads.core();
        shield = (ForceBuild)durable(rig.place(Blocks.forceProjector, 60, 35, Team.sharded), 3000f);
        durable(rig.place(Blocks.powerSource, 58, 35, Team.sharded), 1e9f);
        duo = durable(rig.turret(Blocks.duo, 56, 35, Items.copper), 1e9f);
        //купол разворачивается не сразу
        squads.unlock(upTo);
        for(int t = 0; t < 400; t++) squads.tick();
    }

    private static Building durable(Building build, float health){
        build.maxHealth = build.health = health;
        return build;
    }

    private Seq<Unit> gang(UnitType type, int count, int tx){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++){
            units.add(squads.spawn(type, tx + (i % 2) * 4, 35 - (count / 2) * 2 + i * 2));
        }
        return units;
    }

    private static boolean breaching(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.breaching();
    }

    private static Building target(Unit unit){
        return unit.controller() instanceof RampantGroundAI g ? g.kiteTarget() : null;
    }

    private static class Watch{
        /** Сколько юнитов хоть раз било по куполу; самое близкое к двойке расстояние бьющего по щиту. */
        int breachers, shotAtShield, brokeAt = -1, goneAt = -1;
        float closest = Float.MAX_VALUE, lowest = Float.MAX_VALUE;
        boolean wasBroken;

        @Override
        public String toString(){
            return "breachers=" + breachers + " shotAtShield=" + shotAtShield + " brokeAt=" + brokeAt
                + " goneAt=" + goneAt + " closest=" + (int)closest + " lowest=" + (int)lowest;
        }
    }

    private Watch watch(Seq<Unit> units, int ticks){
        Watch w = new Watch();
        Seq<Unit> breached = new Seq<>(), aimed = new Seq<>();
        for(int t = 0; t < ticks; t++){
            if(t % 60 == 0) Rig.fill(duo, Items.copper);
            squads.tick();
            for(Unit unit : units){
                if(breaching(unit) && !breached.contains(unit)) breached.add(unit);
                if(shield.isValid() && target(unit) == shield){
                    if(!aimed.contains(unit)) aimed.add(unit);
                    w.closest = Math.min(w.closest, unit.dst(duo) - unit.type.hitSize / 2f);
                }
            }
            if(shield.isValid()){
                w.lowest = Math.min(w.lowest, 750f - shield.buildup);
                if(shield.broken && w.brokeAt < 0 && w.wasBroken == false) w.brokeAt = t;
            }else if(w.goneAt < 0){
                w.goneAt = t;
            }
        }
        w.breachers = breached.size;
        w.shotAtShield = aimed.size;
        return w;
    }

    // --- сами проверки ---

    private void locked(){
        open(Tactic.volley);
        rig.ok("щит с питанием развёрнут", !shield.broken && shield.realRadius() > 95f, shield.realRadius());
        Seq<Unit> units = gang(UnitTypes.fortress, 8, 100);
        Watch w = watch(units, 600);
        rig.ok("пока тактика закрыта, щит никто не выбирает целью", w.shotAtShield == 0, w);
    }

    private void tooFew(){
        open(Tactic.shields);
        Watch w = watch(gang(UnitTypes.fortress, 2, 100), 700);
        rig.ok("двум крепостям щит не по силам - и они за него не берутся", w.breachers == 0 && w.brokeAt < 0, w);
    }

    private void together(){
        open(Tactic.shields);
        Seq<Unit> units = gang(UnitTypes.fortress, 8, 100);
        Watch w = watch(units, 2400);
        rig.ok("восемь крепостей берутся за купол вместе", w.breachers >= 6, w);
        //750 прочности против 160 огня и 90 восстановления - около одиннадцати секунд после первых попаданий
        rig.ok("и ломают его за расчётное время, а не еле-еле", w.brokeAt >= 0 && w.brokeAt < 1100, w);
        rig.ok("не заходя под турель за щитом", w.closest > duoRange, w);
        rig.ok("а пока он лежит, добивают проектор", w.goneAt >= 0 && w.goneAt > w.brokeAt, w);
    }

    private void laser(){
        open(Tactic.shields);
        shield.maxHealth = shield.health = 900f;
        Seq<Unit> units = gang(UnitTypes.corvus, 1, 125);
        Watch w = watch(units, 1500);
        //молнии ворона щит заодно и тратят - но ждать, пока купол упадёт, ворону незачем
        rig.ok("ворон один бьёт по проектору сквозь купол и уничтожает его", w.goneAt >= 0
            && w.breachers == 0 && w.shotAtShield == 1, w);
        rig.ok("и под турель ради этого не заходит", w.closest > duoRange, w);
    }

    private void finishes(){
        open(Tactic.shields);
        shield.buildup = 750f;
        shield.broken = true;
        Watch w = watch(gang(UnitTypes.fortress, 1, 100), 1200);
        rig.ok("лежащий щит добивает и одиночка", w.goneAt >= 0 && w.shotAtShield == 1, w);
    }

    private void otherTarget(){
        open(Tactic.shields);
        //вторую турель щит не прикрывает
        Building open = durable(rig.turret(Blocks.duo, 66, 49, Items.copper), 1e9f);
        Seq<Unit> units = gang(UnitTypes.fortress, 2, 100);
        boolean hidden = false;
        int onOpen = 0;
        for(int t = 0; t < 900; t++){
            if(t % 60 == 0){
                Rig.fill(duo, Items.copper);
                Rig.fill(open, Items.copper);
            }
            squads.tick();
            for(Unit unit : units){
                Building aim = target(unit);
                hidden |= aim == duo;
                if(aim == open) onOpen++;
            }
        }
        rig.ok("турель под куполом не обстреливают, берут открытую", !hidden && onOpen > 100,
            "onOpen=" + onOpen + " hidden=" + hidden);
    }
}
