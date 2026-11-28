package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Уклонение от артиллерии: кто успевает - выходит из взрыва и идёт дальше, не заходя в воду. */
public class DodgeTests{
    private static final float health = 100000f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public DodgeTests(Rig rig){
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
            for(UnitType type : new UnitType[]{UnitTypes.dagger, UnitTypes.crawler}){
                Result plain = shelled(Tactic.memory, type, Team.sharded);
                Result dodged = shelled(Tactic.dodge, type, Team.sharded);
                rig.ok(type.name + ": без тактики снаряды в упреждение попадают", plain.damage > 200f
                    && plain.dodging == 0, plain);
                rig.ok(type.name + ": с тактикой почти все мимо", dodged.damage < plain.damage * 0.25f
                    && dodged.dodging > 0, dodged);
                rig.ok(type.name + ": и к цели всё равно идёт, а не пятится", dodged.progress > plain.progress * 0.5f,
                    plain.progress, dodged.progress);
            }
            Result own = shelled(Tactic.dodge, UnitTypes.dagger, Team.crux);
            rig.ok("от своих снарядов не шарахается", own.dodging == 0, own);

            causeway();

            //по настоящей ряби меряется урон на один выпущенный по отряду снаряд: его-то уклонение и убавляет.
            //Сумма за проход выходит скромнее (с уклонением идут дольше и ловят больше залпов) и гуляет:
            //в разных запусках сервера даже без уклонения она расходится до 16% (причина не выяснена).
            //На 9 блоках по 16 сиджей урон на снаряд был 65-77% от обычного, а сумма - 79-93%; в одном
            //полном прогоне - 84% и 101%, так что запас у первой проверки бывает совсем мал
            Siege plain = new Siege(), dodged = new Siege();
            for(int seed = 1; seed <= 16; seed++){
                plain.add(siege(Tactic.memory, seed));
                dodged.add(siege(Tactic.dodge, seed));
            }
            rig.ok("настоящая рябь: от каждого снаряда урона заметно меньше", plain.damage > 1500f
                && dodged.perShell() < plain.perShell() * 0.85f && dodged.dodging > 0, plain, "|", dodged);
            rig.ok("и за весь проход его не больше", dodged.damage < plain.damage * 1.05f, plain, "|", dodged);

            crowd();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private static boolean dodging(Unit unit){
        return (unit.controller() instanceof RampantGroundAI g && g.dodging())
            || (unit.controller() instanceof RampantSuicideAI s && s.dodging());
    }

    private Unit hurtable(UnitType type, int tx, int ty){
        Unit unit = squads.spawn(type, tx, ty);
        unit.maxHealth = unit.health = health;
        return unit;
    }

    /** Снаряд ряби из точки from туда, где юнит окажется к его прилёту. */
    private static void fire(Team team, float fromX, float fromY, Unit at){
        BulletType type = ((ItemTurret)Blocks.ripple).ammoTypes.get(Items.graphite);
        float x = at.x, y = at.y;
        for(int i = 0; i < 4; i++){
            float time = Mathf.dst(fromX, fromY, x, y) / type.speed;
            x = at.x + at.vel.x * time;
            y = at.y + at.vel.y * time;
        }
        type.create(null, team, fromX, fromY, Angles.angle(fromX, fromY, x, y), 1f,
            Mathf.dst(fromX, fromY, x, y) / type.range);
    }

    private static class Result{
        float damage, progress;
        int dodging;
        /** Тиков на жидкости. */
        int wet;

        @Override
        public String toString(){
            return "damage=" + (int)damage + " progress=" + (int)progress + " dodging=" + dodging + " wet=" + wet;
        }
    }

    /** Один юнит идёт к ядру, а по нему раз в полторы секунды кладут снаряд - с разных сторон. */
    private Result shelled(Tactic upTo, UnitType type, Team gunners){
        rig.map(150, 70);
        squads.core();
        squads.unlock(upTo);
        Unit unit = hurtable(type, 130, 40);
        return bombard(unit, gunners, 90, 720);
    }

    private Result bombard(Unit unit, Team gunners, int period, int ticks){
        for(int t = 0; t < 60; t++) squads.tick();
        Result result = new Result();
        Building core = world.build(10, 10);
        float from = unit.dst(core);
        for(int t = 0; t < ticks; t++){
            if(t % period == 0 && t < ticks - 90){
                float angle = 150f + (t / period) * 73f;
                fire(gunners, unit.x + Angles.trnsx(angle, 200f), unit.y + Angles.trnsy(angle, 200f), unit);
            }
            squads.tick();
            if(dodging(unit)) result.dodging++;
            if(unit.tileOn() == null || unit.tileOn().floor().isLiquid) result.wet++;
        }
        result.damage = health - unit.health;
        result.progress = from - unit.dst(core);
        return result;
    }

    /** Насыпь среди глубины: с узкой оступиться - значит утонуть. */
    private void causeway(){
        rig.map(150, 40, tiles -> {
            for(int x = 24; x < 150; x++){
                for(int y = 0; y < 40; y++){
                    if(y < 9 || y > 11) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
        });
        squads.core();
        squads.unlock(Tactic.dodge);
        Unit unit = hurtable(UnitTypes.dagger, 130, 10);
        Result result = bombard(unit, Team.sharded, 90, 720);
        rig.ok("у самой глубины не уклоняется и в воду не лезет", result.wet == 0 && result.dodging == 0
            && unit.isValid() && unit.drownTime < 0.01f, result);

        //на широкой дамбе места для уклонения хватает, и всё так же сухо
        rig.map(150, 40, tiles -> {
            for(int x = 24; x < 150; x++){
                for(int y = 0; y < 40; y++){
                    if(y < 6 || y > 18) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
        });
        squads.core();
        squads.unlock(Tactic.dodge);
        unit = hurtable(UnitTypes.dagger, 130, 12);
        result = bombard(unit, Team.sharded, 90, 720);
        rig.ok("на широкой дамбе уклоняется и не мокнет", result.wet == 0 && result.dodging > 0
            && unit.isValid() && unit.drownTime < 0.01f, result);
    }

    private static class Siege{
        float damage;
        int dodging, shells;

        float perShell(){
            return damage / Math.max(1, shells);
        }

        void add(Siege other){
            damage += other.damage;
            shells += other.shells;
            dodging += other.dodging;
        }

        @Override
        public String toString(){
            return "damage=" + (int)damage + " shells=" + shells + " perShell=" + (int)perShell() + " dodging=" + dodging;
        }
    }

    /** Коридор мимо настоящей ряби: обойти её нельзя. */
    private Siege siege(Tactic upTo, int seed){
        rig.map(150, 70, tiles -> {
            for(int x = 40; x <= 90; x++){
                for(int y = 0; y < 70; y++){
                    if(y < 26 || y > 44) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        });
        squads.core();
        Building ripple = rig.turret(Blocks.ripple, 45, 41, Items.graphite);
        ripple.maxHealth = ripple.health = 1e9f;
        squads.unlock(upTo);
        Mathf.rand.setSeed(seed);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 6; i++) units.add(hurtable(UnitTypes.dagger, 96 + (i % 2) * 5, 29 + i * 2));

        Siege siege = new Siege();
        arc.struct.IntSet fired = new arc.struct.IntSet();
        for(int t = 0; t < 2400; t++){
            if(t % 60 == 0) Rig.fill(ripple, Items.graphite);
            squads.tick();
            for(Unit unit : units) if(dodging(unit)) siege.dodging++;
            for(var bullet : Groups.bullet){
                if(bullet.owner == ripple && fired.add(bullet.id)) siege.shells++;
            }
        }
        for(Unit unit : units) siege.damage += health - unit.health;
        return siege;
    }

    private static class March{
        float damage;
        int through, dodging, finish = -1;

        @Override
        public String toString(){
            return "damage=" + (int)damage + " through=" + through + " finish=" + finish + " dodging=" + dodging;
        }
    }

    /** Толпа идёт по узкому каменному проходу под тремя градами: тут проще всего застрять, пережидая снаряды. */
    private March gauntlet(Tactic upTo){
        rig.map(150, 40, tiles -> {
            for(int x = 40; x <= 90; x++){
                for(int y = 0; y < 40; y++){
                    if(y < 9 || y > 11) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        });
        squads.core();
        Seq<Building> hails = new Seq<>();
        for(int i = 0; i < 3; i++){
            Building hail = rig.turret(Blocks.hail, 50 + i * 5, 28, Items.graphite);
            hail.maxHealth = hail.health = 1e9f;
            hails.add(hail);
        }
        squads.unlock(upTo);
        Mathf.rand.setSeed(12345);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 12; i++) units.add(hurtable(UnitTypes.dagger, 96 + i % 4, 9 + i / 4));

        March march = new March();
        IntSet done = new IntSet();
        for(int t = 0; t < 4800 && done.size < units.size; t++){
            if(t % 60 == 0){
                for(Building hail : hails) Rig.fill(hail, Items.graphite);
            }
            squads.tick();
            for(Unit unit : units){
                if(unit.x < 25 * tilesize) done.add(unit.id);
                if(dodging(unit)) march.dodging++;
            }
            if(done.size == units.size) march.finish = t;
        }
        march.through = done.size;
        for(Unit unit : units) march.damage += health - unit.health;
        return march;
    }

    private void crowd(){
        March plain = gauntlet(Tactic.memory), dodged = gauntlet(Tactic.dodge);
        rig.ok("под непрерывным обстрелом в проходе никто не застрял", plain.through == 12 && dodged.through == 12
            && dodged.dodging > 0 && dodged.finish >= 0 && dodged.finish < plain.finish * 2.7f, plain, "|", dodged);
    }
}
