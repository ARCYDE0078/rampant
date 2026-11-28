package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Подскок ветки новы от огня, не достающего летящих: копейщик, град, рябь. */
public class HopTests{
    private static final float health = 100000f;
    /** Запас ядра: при большем урон мелких пуль растворился бы в точности float. */
    private static final float coreHealth = 1_000_000f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public HopTests(Rig rig){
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
            lancer(UnitTypes.nova, 20, 11);
            lancer(UnitTypes.pulsar, 20, 11);
            lancer(UnitTypes.vela, 21, 11);
            artillery(Blocks.hail, "град", 24, 24);
            artillery(Blocks.ripple, "рябь", 30, 30);
            walking();
            tireless();
            others();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private static boolean hopping(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.hopping();
    }

    private static boolean dodging(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.dodging();
    }

    private Unit hurtable(UnitType type, int tx, int ty){
        Unit unit = squads.spawn(type, tx, ty);
        unit.maxHealth = unit.health = health;
        return unit;
    }

    private static class Watch{
        float damage, coreDamage, progress;
        /** Тиков в воздухе, из них самый долгий раз подряд, и сколько раз отрывался. */
        int air, longest, takeoffs, hopTicks, dodgeTicks, ticks;
        /** Сколько раз по юниту выстрелили. */
        int shots;
        boolean groundedAtEnd;
        private int streak;

        void see(Unit unit){
            ticks++;
            if(!unit.isGrounded()){
                air++;
                if(streak++ == 0) takeoffs++;
                longest = Math.max(longest, streak);
            }else{
                streak = 0;
            }
            if(hopping(unit)) hopTicks++;
            if(dodging(unit)) dodgeTicks++;
        }

        float airShare(){
            return air / (float)Math.max(1, ticks);
        }

        @Override
        public String toString(){
            return "урон=" + (int)damage + " ядру=" + (int)coreDamage + " выстрелов=" + shots + " взлётов=" + takeoffs
                + " в воздухе=" + air + " дольше всего=" + longest + " подскок=" + hopTicks + " уклонение=" + dodgeTicks;
        }
    }

    /** Юнит у самого ядра (там обычный перелёт уже не нужен и не мешает проверке) под огнём одной турели. */
    private Watch besieged(Tactic upTo, UnitType type, int ux, int uy, Block block, int tx, int ty){
        rig.map(80, 60);
        Building core = squads.core();
        core.maxHealth = core.health = coreHealth;
        Building turret = rig.place(block, tx, ty, Team.sharded);
        if(block == Blocks.lancer) rig.place(Blocks.powerSource, tx - 1, ty, Team.sharded);
        turret.maxHealth = turret.health = 1e9f;
        squads.unlock(upTo);
        Mathf.rand.setSeed(7);
        Unit unit = hurtable(type, ux, uy);
        Watch watch = new Watch();
        IntSet shots = new IntSet();
        for(int t = 0; t < 1500; t++){
            if(block != Blocks.lancer && t % 60 == 0) Rig.fill(turret, Items.graphite);
            squads.tick();
            watch.see(unit);
            for(Bullet bullet : Groups.bullet){
                if(bullet.owner == turret && shots.add(bullet.id)) watch.shots++;
            }
        }
        watch.damage = health - unit.health;
        watch.coreDamage = coreHealth - core.health;
        watch.groundedAtEnd = unit.isGrounded();
        return watch;
    }

    private void lancer(UnitType type, int ux, int uy){
        Watch plain = besieged(Tactic.shields, type, ux, uy, Blocks.lancer, 22, 22);
        Watch hop = besieged(Tactic.novaFlight, type, ux, uy, Blocks.lancer, 22, 22);
        rig.ok(type.name + " под копейщиком: без тактики лучи попадают", plain.damage > 400f && plain.takeoffs == 0,
            plain);
        rig.ok(type.name + ": с тактикой лучи уходят впустую", hop.damage < plain.damage * 0.15f
            && hop.takeoffs >= 4 && hop.hopTicks > 0, hop);
        rig.ok(type.name + ": копейщик при этом стреляет, а не молчит", hop.shots >= plain.shots / 2
            && hop.shots >= 4, plain.shots, hop.shots);
        //самый тяжёлый поднимается и садится дольше всех
        float limit = type == UnitTypes.vela ? 150f : 60f;
        rig.ok(type.name + ": прыжки короткие, большую часть времени на земле", hop.longest <= limit
            && hop.airShare() < 0.5f, hop.longest, hop.airShare());
        rig.ok(type.name + ": и сам продолжает бить ядро", hop.coreDamage > plain.coreDamage * 0.45f
            && hop.coreDamage > 0f, (int)plain.coreDamage, (int)hop.coreDamage);
    }

    private void artillery(Block block, String name, int tx, int ty){
        Watch plain = besieged(Tactic.memory, UnitTypes.nova, 20, 11, block, tx, ty);
        Watch hop = besieged(Tactic.novaFlight, UnitTypes.nova, 20, 11, block, tx, ty);
        rig.ok(name + ": без тактик снаряды попадают", plain.damage > 150f && plain.takeoffs == 0, plain);
        rig.ok(name + ": с тактикой нова подскакивает, и взрывы её не берут", hop.damage < plain.damage * 0.15f
            && hop.takeoffs >= 4, hop);
        rig.ok(name + ": из-под таких снарядов не отходит - ей незачем", hop.dodgeTicks == 0, hop.dodgeTicks);
        //град бьёт раз в секунду, а прыжок - около полусекунды: на огонь по ядру остаётся другая половина
        rig.ok(name + ": прыжки короткие, и по ядру бьёт почти как без прыжков", hop.longest <= 60
            && hop.airShare() < 0.6f && hop.coreDamage > plain.coreDamage * 0.65f,
            hop.longest, hop.airShare(), (int)plain.coreDamage, (int)hop.coreDamage);
    }

    /** Снаряд ряби из точки в 200 единицах туда, где юнит окажется к его прилёту. */
    private static void fire(Team team, float angle, Unit at){
        BulletType type = ((ItemTurret)Blocks.ripple).ammoTypes.get(Items.graphite);
        float fromX = at.x + Angles.trnsx(angle, 200f), fromY = at.y + Angles.trnsy(angle, 200f);
        float x = at.x, y = at.y;
        for(int i = 0; i < 4; i++){
            float time = Mathf.dst(fromX, fromY, x, y) / type.speed;
            x = at.x + at.vel.x * time;
            y = at.y + at.vel.y * time;
        }
        type.create(null, team, fromX, fromY, Angles.angle(fromX, fromY, x, y), 1f,
            Mathf.dst(fromX, fromY, x, y) / type.range);
    }

    /** Нова идёт к ядру через всю карту, а по ней раз в period тиков кладут снаряд с разных сторон. */
    private Watch bombard(Tactic upTo, UnitType type, Team gunners, int period, int ticks, int quiet){
        rig.map(150, 70);
        Building core = squads.core();
        squads.unlock(upTo);
        Mathf.rand.setSeed(11);
        Unit unit = hurtable(type, 130, 40);
        for(int t = 0; t < 60; t++) squads.tick();
        Watch watch = new Watch();
        float from = unit.dst(core);
        for(int t = 0; t < ticks; t++){
            if(t % period == 0 && t < ticks - quiet) fire(gunners, 150f + (t / period) * 73f, unit);
            squads.tick();
            watch.see(unit);
        }
        watch.damage = health - unit.health;
        watch.progress = from - unit.dst(core);
        watch.groundedAtEnd = unit.isGrounded();
        return watch;
    }

    private void walking(){
        Watch plain = bombard(Tactic.memory, UnitTypes.nova, Team.sharded, 90, 720, 120);
        Watch hop = bombard(Tactic.novaFlight, UnitTypes.nova, Team.sharded, 90, 720, 120);
        rig.ok("на ходу: снаряды в упреждение без тактики попадают", plain.damage > 200f, plain);
        rig.ok("на ходу: с тактикой нова перепрыгивает взрывы", hop.damage < plain.damage * 0.15f
            && hop.takeoffs >= 4 && hop.longest <= 60, hop);
        rig.ok("на ходу: идёт не медленнее и в конце стоит на земле", hop.progress >= plain.progress * 0.95f
            && hop.groundedAtEnd, (int)plain.progress, (int)hop.progress, hop.groundedAtEnd);

        Watch own = bombard(Tactic.novaFlight, UnitTypes.nova, Team.crux, 90, 720, 120);
        rig.ok("от своих снарядов не прыгает", own.takeoffs == 0 && own.hopTicks == 0, own);
    }

    /** Без передышки: вечно в воздухе нова не висит - напрыгавшись, остаётся на земле и может стрелять. */
    private void tireless(){
        Watch watch = bombard(Tactic.novaFlight, UnitTypes.nova, Team.sharded, 12, 1500, 200);
        rig.ok("под непрерывным огнём в воздухе не живёт", watch.airShare() < 0.65f && watch.air > 100
            && watch.longest <= HopRules.patience + 60f, watch, watch.airShare());
        rig.ok("после обстрела садится", watch.groundedAtEnd, watch);
    }

    private void others(){
        Watch dagger = bombard(Tactic.novaFlight, UnitTypes.dagger, Team.sharded, 90, 720, 120);
        rig.ok("кто не умеет взлетать, по-прежнему уклоняется", dagger.dodgeTicks > 0 && dagger.air == 0, dagger);

        Watch idle = besieged(Tactic.novaFlight, UnitTypes.nova, 20, 11, Blocks.hail, 70, 50);
        rig.ok("когда никто не целится, не прыгает", idle.takeoffs == 0 && idle.hopTicks == 0, idle);
    }
}
