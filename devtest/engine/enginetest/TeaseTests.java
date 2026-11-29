package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Дразнилки: одно из уклонений ездит под тяжёлой турелью, а она бьёт мимо. Остальной отряд стенд
 * держит на месте за пределами досягаемости: смотрим только на дразнящего.
 */
public class TeaseTests{
    private static final float health = 100000f;
    private static final int turretX = 40, turretY = 45;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public TeaseTests(Rig rig){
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
            quick();
            artillery();
            missile();
            useless();
            wounded();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    /** Отряд из трёх уклонений: двоих держим на месте, третий - тот, кого назначит мод. */
    private class Party{
        final Seq<Unit> units = new Seq<>();
        final float[] homeX = new float[3], homeY = new float[3];
        Unit teaser;

        Party(Building turret, int tilesAway){
            for(int i = 0; i < 3; i++){
                Unit unit = squads.spawn(UnitTypes.elude, turretX + tilesAway + i % 2, turretY - 2 + i * 2);
                unit.maxHealth = unit.health = unit.type.health;
                units.add(unit);
                homeX[i] = unit.x;
                homeY[i] = unit.y;
            }
        }

        /** Тик, в котором все, кроме дразнящего, стоят, где стояли. */
        void tick(){
            for(int i = 0; i < units.size; i++){
                Unit unit = units.get(i);
                if(unit == teaser || teasing(unit)) continue;
                unit.set(homeX[i], homeY[i]);
                unit.vel.setZero();
            }
            squads.tick();
        }

        @arc.util.Nullable Unit find(){
            for(Unit unit : units){
                if(teasing(unit)) return unit;
            }
            return null;
        }
    }

    private static boolean teasing(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.teasing();
    }

    private static int turns(Unit unit){
        return unit.controller() instanceof RampantGroundAI g ? g.teaseTurns() : 0;
    }

    private Building field(Block block, @arc.util.Nullable mindustry.type.Item ammo, int width, int height){
        rig.map(width, height);
        Building core = squads.core();
        core.maxHealth = core.health = 1e9f;
        Building turret = rig.place(block, turretX, turretY, mindustry.game.Team.sharded);
        if(ammo != null) Rig.fill(turret, ammo);
        turret.maxHealth = turret.health = 1e9f;
        return turret;
    }

    private static void feed(Building turret, @arc.util.Nullable Item item, @arc.util.Nullable Liquid liquid){
        if(item != null) Rig.fill(turret, item);
        if(liquid != null){
            float room = turret.block.liquidCapacity - turret.liquids.get(liquid);
            if(room > 0f) turret.liquids.add(liquid, room);
        }
        turret.health = turret.maxHealth;
    }

    private static class Watch{
        float damage, nearest = Float.MAX_VALUE, farthest, widest;
        int shots, atTeaser, teasingTicks, afterArrival, turns, count, arrived = -1;
        float radius;

        @Override
        public String toString(){
            return "урон=" + (int)damage + " залпов=" + shots + " по нему=" + atTeaser + " разворотов=" + turns
                + " на месте с " + arrived + " дразнит " + teasingTicks + "/" + afterArrival + " расстояние "
                + (int)nearest + ".." + (int)farthest + " при дуге " + (int)radius + " угол до " + (int)widest;
        }
    }

    private Watch duel(Block block, Item ammo, Liquid liquid, int width, int height, int tilesAway, int ticks){
        Building turret = field(block, ammo, width, height);
        squads.unlock(Tactic.tease);
        Mathf.rand.setSeed(5);
        Party party = new Party(turret, tilesAway);
        Watch watch = new Watch();
        for(int t = 0; t < 200 && party.teaser == null; t++){
            //без патронов и жидкости турель для разведки не угроза, и под неё никого не пошлют
            feed(turret, ammo, liquid);
            party.tick();
            party.teaser = party.find();
        }
        if(party.teaser == null) return watch;
        Unit unit = party.teaser;
        unit.maxHealth = unit.health = health;
        watch.count = brain.squads.teases.count();

        IntSet seen = new IntSet();
        int startTurns = turns(unit), lastShots = ((Turret.TurretBuild)turret).totalShots;
        Teases.Post post = null;
        for(int t = 0; t < ticks; t++){
            feed(turret, ammo, liquid);
            party.tick();
            for(Bullet bullet : Groups.bullet){
                if(bullet.owner == turret && seen.add(bullet.id)) watch.shots++;
            }
            Turret.TurretBuild gun = (Turret.TurretBuild)turret;
            if(gun.totalShots != lastShots){
                lastShots = gun.totalShots;
                if(gun.target == unit) watch.atTeaser++;
            }
            if(unit.controller() instanceof RampantGroundAI g) post = brain.squads.teases.post(g, unit);
            if(post == null) continue;
            watch.radius = post.radius;
            float distance = unit.dst(post.x, post.y);
            if(watch.arrived < 0 && distance <= post.radius + 20f) watch.arrived = t;
            if(watch.arrived < 0) continue;
            watch.afterArrival++;
            if(teasing(unit)) watch.teasingTicks++;
            watch.nearest = Math.min(watch.nearest, distance);
            watch.farthest = Math.max(watch.farthest, distance);
            watch.widest = Math.max(watch.widest, Math.abs(TeaseRules.offset(post.arc,
                Mathf.angle(unit.x - post.x, unit.y - post.y))));
        }
        watch.damage = health - unit.health;
        watch.turns = turns(unit) - startTurns;
        return watch;
    }

    /**
     * Контроль: сколько та же турель наносит уклонению, которое просто идёт мимо на полном ходу.
     * Без него «урона нет» ничего бы не доказывало.
     */
    private float straight(Block block, Item ammo, Liquid liquid, int ticks){
        Building turret = field(block, ammo, 140, 90);
        float radius = ((Turret)block).range * TeaseRules.ringShare, top = radius * 0.45f;
        float x = turret.x + radius * 0.89f;
        Unit unit = squads.spawn(UnitTypes.elude, turretX + 30, turretY);
        //пустой разум: наш ИИ подменяет только игровые
        unit.controller(new AIController(){
            @Override
            public void updateUnit(){}
        });
        unit.set(x, turret.y - top);
        unit.maxHealth = unit.health = health;
        float speed = TeaseRules.cruise(unit.type.speed, unit.type.accel, unit.type.drag);
        for(int t = 0; t < ticks; t++){
            feed(turret, ammo, liquid);
            if(unit.y > turret.y + top) unit.set(x, turret.y - top);
            unit.vel.set(0f, speed);
            rig.step(1);
        }
        return health - unit.health;
    }

    /** Разрыв бьёт часто и быстрым снарядом: тут спасает только разворот под каждый выстрел. */
    private void quick(){
        Watch watch = duel(Blocks.breach, Items.beryllium, null, 140, 90, 36, 2400);
        float usual = straight(Blocks.breach, Items.beryllium, null, 2400);
        rig.ok("разрыв: по идущему прямо он попадает", usual > 1500f, usual);
        rig.ok("разрыв: дразнит одно, и турель стреляет по нему", watch.count == 1 && watch.atTeaser >= 40, watch);
        rig.ok("разрыв: и почти всё мимо", watch.damage < usual * 0.1f, watch, usual);
        rig.ok("разрыв: разворачивается под каждый выстрел", watch.turns >= watch.atTeaser * 0.9f, watch);
    }

    /** Титан берёт упреждение: его обманывает разворот сразу после выстрела. */
    private void artillery(){
        Watch watch = duel(Blocks.titan, Items.thorium, Liquids.hydrogen, 140, 90, 60, 2400);
        float usual = straight(Blocks.titan, Items.thorium, Liquids.hydrogen, 2400);
        rig.ok("титан: по идущему прямо он попадает", usual > 700f, usual);
        rig.ok("титан: из трёх уклонений дразнит ровно одно", watch.count == 1, watch.count);
        rig.ok("титан: доезжает до дуги и дальше всё время дразнит", watch.arrived >= 0
            && watch.afterArrival > 1500 && watch.teasingTicks >= watch.afterArrival * 0.95f, watch);
        rig.ok("титан: турель раз за разом стреляет по дразнящему", watch.atTeaser >= 8, watch);
        rig.ok("титан: и почти всё мимо", watch.damage < watch.atTeaser * 350f * 0.15f, watch);
        rig.ok("титан: разворачивается под выстрелы", watch.turns >= watch.atTeaser / 2, watch);
        rig.ok("титан: с дуги не уезжает", watch.nearest > watch.radius - 70f && watch.farthest < watch.radius + 70f
            && watch.widest <= TeaseRules.hardArc + 12f, watch);
    }

    /** Ракету Погибели разворотом после пуска не обмануть: от неё рывок в последний момент. */
    private void missile(){
        Watch watch = duel(Blocks.scathe, Items.carbide, Liquids.arkycite, 200, 90, 125, 3600);
        rig.ok("погибель: дразнит одно", watch.count == 1, watch.count);
        rig.ok("погибель: ракеты летят в дразнящего", watch.atTeaser >= 3, watch);
        rig.ok("погибель: и взрываются мимо", watch.damage < watch.atTeaser * 1000f * 0.15f, watch);
        rig.ok("погибель: рывок на каждую ракету", watch.turns >= watch.atTeaser - 1, watch);
    }

    /** Под турель, от которой не увернуться или нечем стрелять, никого не посылают. */
    private void useless(){
        nobody("двойная стреляет слишком часто", Blocks.duo, Items.copper, true);
        nobody("у титана нет снарядов", Blocks.titan, null, false);
        nobody("рядом только копейщик: от луча не увернуться", Blocks.lancer, null, true);
    }

    private void nobody(String name, Block block, Item ammo, boolean threat){
        Building turret = field(block, ammo, 140, 90);
        if(block == Blocks.lancer) rig.place(Blocks.powerSource, turretX - 1, turretY, mindustry.game.Team.sharded);
        squads.unlock(Tactic.tease);
        Party party = new Party(turret, (int)(((Turret)block).range / tilesize) + 12);
        int most = 0;
        for(int t = 0; t < 300; t++){
            if(ammo != null) Rig.fill(turret, ammo);
            party.tick();
            most = Math.max(most, brain.squads.teases.count());
        }
        //без этой проверки случай прошёл бы и тогда, когда турель разведке просто не видна
        rig.ok("никто не дразнит: " + name, most == 0 && party.find() == null && dangerous(turret) == threat,
            most, dangerous(turret));
    }

    private boolean dangerous(Building turret){
        Intel intel = brain.intel(mindustry.game.Team.crux);
        if(intel == null) return false;
        for(TurretInfo info : intel.turrets){
            if(info.pos == turret.pos()) return info.dpsGround > 0f && !info.starving;
        }
        return false;
    }

    /** Раненый дразнить перестаёт, и на его место идёт целый. */
    private void wounded(){
        Building turret = field(Blocks.titan, Items.thorium, 140, 90);
        squads.unlock(Tactic.tease);
        Party party = new Party(turret, 60);
        for(int t = 0; t < 200 && party.find() == null; t++){
            feed(turret, Items.thorium, Liquids.hydrogen);
            party.tick();
        }
        Unit first = party.find();
        if(first != null){
            first.health = first.maxHealth * 0.3f;
            for(int t = 0; t < 90; t++){
                feed(turret, Items.thorium, Liquids.hydrogen);
                party.tick();
            }
        }
        Unit second = party.find();
        rig.ok("раненый уступает место целому", first != null && second != null && second != first
            && !teasing(first) && brain.squads.teases.count() == 1, first, second, brain.squads.teases.count());
    }
}
