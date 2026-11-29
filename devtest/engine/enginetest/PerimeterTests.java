package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.Block;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Осада с воздуха: Разрушения и Подавления расходятся кольцом за радиусом зениток, а треть т2-т3 при них. */
public class PerimeterTests{
    /** При таком здоровье и мелкая царапина видна: у огромного она растворилась бы в точности float. */
    private static final float unitHealth = 100000f, turretHealth = 1000000f;
    private static final int turretX = 90, turretY = 60;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private final Seq<Building> turrets = new Seq<>();

    public PerimeterTests(Rig rig){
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
            ring();
            locked();
            escorts();
            outranged();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private void begin(Tactic upTo, Block block, Item ammo){
        rig.map(220, 120);
        squads.core();
        squads.unlock(upTo);
        Mathf.rand.setSeed(11);
        turrets.clear();
        for(int i = 0; i < 4; i++){
            Building turret = rig.turret(block, turretX + (i % 2) * 5, turretY - 3 + (i / 2) * 5, ammo);
            turret.maxHealth = turret.health = turretHealth;
            turrets.add(turret);
        }
    }

    private Unit flyer(UnitType type, int tx, int ty){
        Unit unit = squads.spawn(type, tx, ty);
        unit.maxHealth = unit.health = unitHealth;
        return unit;
    }

    /** Крутит бой, не давая турелям остаться без патронов. */
    private void fight(int ticks, Item ammo){
        for(int i = 0; i < ticks; i++){
            if(i % 30 == 0){
                for(Building turret : turrets){
                    if(turret.isValid()) Rig.fill(turret, ammo);
                }
            }
            squads.tick();
        }
    }

    private Seq<Unit> besiegers(){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 3; i++) units.add(flyer(UnitTypes.disrupt, 165 + i * 3, 56 + i * 4));
        units.add(flyer(UnitTypes.quell, 172, 62));
        return units;
    }

    private static Perimeter.Post post(Unit unit){
        return unit.controller() instanceof Perimeter.Besieger b ? b.siege().post() : null;
    }

    private static float lost(Seq<Unit> units){
        float sum = 0f;
        for(Unit unit : units) sum += unitHealth - unit.health;
        return sum;
    }

    private float dealt(){
        float sum = 0f;
        for(Building turret : turrets) sum += turretHealth - (turret.isValid() ? turret.health : 0f);
        return sum;
    }

    /** Насколько точка дальше всего от досягаемости зениток; отрицательное - под огнём. */
    private float outside(float x, float y, float hitSize){
        float least = Float.MAX_VALUE;
        for(Building turret : turrets){
            float range = ((mindustry.world.blocks.defense.turrets.Turret.TurretBuild)turret).range();
            least = Math.min(least, turret.dst(x, y) - range - hitSize / 2f);
        }
        return least;
    }

    private static float closest(Seq<Unit> units){
        float least = Float.MAX_VALUE;
        for(int i = 0; i < units.size; i++){
            for(int j = 0; j < i; j++) least = Math.min(least, units.get(i).dst(units.get(j)));
        }
        return least;
    }

    private static String places(Seq<Unit> units){
        StringBuilder out = new StringBuilder();
        for(Unit unit : units){
            Perimeter.Post post = post(unit);
            out.append(unit.type.name).append('(').append((int)unit.tileX()).append(',').append((int)unit.tileY())
                .append(post == null ? " без точки" : " точка " + (int)(post.x / tilesize) + "," + (int)(post.y / tilesize))
                .append(") ");
        }
        return out.toString();
    }

    private void ring(){
        begin(Tactic.perimeter, Blocks.salvo, Items.copper);
        Seq<Unit> units = besiegers();
        fight(90, Items.copper);
        rig.ok("осада: Разрушениям и Подавлению достался наш ИИ",
            units.allMatch(u -> u.controller() instanceof RampantFollowAI), units.get(0).controller(),
            units.get(3).controller());
        rig.ok("осада: у каждого своя огневая точка", units.allMatch(u -> post(u) != null)
            && brain.squads.perimeter.besieging() == units.size, brain.squads.perimeter.besieging(), places(units));
        if(!units.allMatch(u -> post(u) != null)) return;

        boolean apart = true, clear = true;
        for(int i = 0; i < units.size; i++){
            Perimeter.Post a = post(units.get(i));
            if(outside(a.x, a.y, units.get(i).hitSize) <= 0f) clear = false;
            for(int j = 0; j < i; j++){
                Perimeter.Post b = post(units.get(j));
                if(Mathf.dst(a.x, a.y, b.x, b.y)
                    < PerimeterRules.spacing(units.get(i).hitSize, units.get(j).hitSize) - 1f) apart = false;
            }
        }
        rig.ok("осада: точки вне досягаемости всех зениток", clear, places(units));
        rig.ok("осада: точки разнесены, а не в кучу", apart, places(units));

        int[] kept = new int[units.size];
        for(int i = 0; i < units.size; i++){
            Perimeter.Post p = post(units.get(i));
            kept[i] = (int)p.x * 10000 + (int)p.y;
        }
        fight(900, Items.copper);
        boolean arrived = true, stayed = true;
        for(int i = 0; i < units.size; i++){
            Unit unit = units.get(i);
            Perimeter.Post p = post(unit);
            if(p == null || !unit.within(p.x, p.y, 40f)) arrived = false;
            if(p == null || (int)p.x * 10000 + (int)p.y != kept[i]) stayed = false;
        }
        rig.ok("осада: долетели и висят на своих точках", arrived, places(units));
        rig.ok("осада: точки не скачут", stayed, places(units));
        rig.ok("осада: на местах не слипаются", closest(units) > 70f, (int)closest(units));
        rig.ok("осада: турели получают урон", dealt() > 500f, (int)dealt());
        rig.ok("осада: сами под зенитки не попадают", lost(units) < 1f, (int)lost(units));

        //тактику закрыли - все свободны
        squads.unlock(Tactic.vanguard);
        fight(90, Items.copper);
        rig.ok("осада: с закрытой тактикой точек нет", brain.squads.perimeter.besieging() == 0
            && units.allMatch(u -> post(u) == null), places(units));
    }

    /** Контроль: без тактики те же летуны лезут под зенитки - значит, проверки выше что-то меряют. */
    private void locked(){
        begin(Tactic.vanguard, Blocks.salvo, Items.copper);
        Seq<Unit> units = besiegers();
        fight(990, Items.copper);
        rig.ok("осада: без тактики ИИ остаётся игровым",
            units.allMatch(u -> u.controller().getClass() == FlyingFollowAI.class), units.get(0).controller());
        rig.ok("осада: без тактики они попадают под зенитки", lost(units) > 100f, (int)lost(units));
    }

    private static boolean escorting(Unit unit){
        return unit.controller() instanceof SquadMember m && m.member().escorting();
    }

    private static Unit ward(Unit unit){
        return unit.controller() instanceof RampantFlyingAI f ? f.ward() : null;
    }

    private void escorts(){
        begin(Tactic.perimeter, Blocks.salvo, Items.copper);
        rig.ok("эскорт: уровни берутся из рецептов игры",
            brain.squads.perimeter.tier(UnitTypes.flare) == 1 && brain.squads.perimeter.tier(UnitTypes.horizon) == 2
            && brain.squads.perimeter.tier(UnitTypes.zenith) == 3 && brain.squads.perimeter.tier(UnitTypes.antumbra) == 4
            && brain.squads.perimeter.tier(UnitTypes.avert) == 2 && brain.squads.perimeter.tier(UnitTypes.obviate) == 3,
            brain.squads.perimeter.tier(UnitTypes.avert), brain.squads.perimeter.tier(UnitTypes.obviate));

        Seq<Unit> wards = new Seq<>(), eligible = new Seq<>(), others = new Seq<>();
        for(int i = 0; i < 2; i++) wards.add(flyer(UnitTypes.disrupt, 165, 50 + i * 18));
        for(int i = 0; i < 8; i++) eligible.add(flyer(UnitTypes.horizon, 175 + (i % 4) * 3, 52 + (i / 4) * 12));
        for(int i = 0; i < 2; i++) eligible.add(flyer(UnitTypes.zenith, 178, 58 + i * 6));
        for(int i = 0; i < 3; i++) others.add(flyer(UnitTypes.flare, 185, 55 + i * 4));
        others.add(flyer(UnitTypes.antumbra, 190, 62));
        fight(150, Items.copper);

        Seq<Unit> guards = eligible.select(PerimeterTests::escorting);
        rig.ok("эскорт: при осаждающих около трети т2-т3", guards.size == 3
            && brain.squads.perimeter.escorting() == 3, guards.size, brain.squads.perimeter.escorting());
        rig.ok("эскорт: сперва те, кто бьёт по воздуху",
            guards.count(u -> u.type == UnitTypes.zenith) == 2, guards);
        rig.ok("эскорт: первый и четвёртый уровни не берутся", !others.contains(PerimeterTests::escorting));
        rig.ok("эскорт: ушедшие в него не числятся в отрядах",
            guards.allMatch(u -> SquadTests.squadOf(u) == null), guards);
        int first = guards.count(u -> ward(u) == wards.get(0)), second = guards.count(u -> ward(u) == wards.get(1));
        rig.ok("эскорт: поделён между осаждающими", first + second == 3 && Math.abs(first - second) == 1,
            first, second);

        fight(750, Items.copper);
        guards = eligible.select(PerimeterTests::escorting);
        float farthest = 0f, safest = Float.MAX_VALUE;
        for(Unit guard : guards){
            if(ward(guard) == null) continue;
            farthest = Math.max(farthest, guard.dst(ward(guard)));
            safest = Math.min(safest, outside(guard.x, guard.y, guard.hitSize));
        }
        rig.ok("эскорт: состав не тасуется", guards.size == 3 && guards.count(u -> u.type == UnitTypes.zenith) == 2,
            guards);
        rig.ok("эскорт: держится возле своих", guards.size == 3 && guards.allMatch(u -> ward(u) != null)
            && farthest < 160f, (int)farthest);
        rig.ok("эскорт: под зенитки не залезает", safest > 0f, (int)safest);

        //чужой летун за спиной осаждающего: эскорт им занимается. Посторонних убираем и заодно всё летящее,
        //чтобы урон мог нанести только эскорт
        for(Unit unit : others) unit.remove();
        for(Unit unit : eligible){
            if(!escorting(unit)) unit.set(20f * tilesize, 110f * tilesize);
        }
        Groups.bullet.clear();
        Unit zenith = guards.find(u -> u.type == UnitTypes.zenith), host = ward(zenith);
        Unit intruder = UnitTypes.flare.spawn(Team.sharded, host.x + 130f, host.y);
        intruder.maxHealth = intruder.health = unitHealth;
        intruder.controller(new AIController(){
            @Override
            public void updateUnit(){}
        });
        for(int i = 0; i < 240; i++){
            intruder.set(host.x + 130f, host.y);
            intruder.vel.setZero();
            fight(1, Items.copper);
        }
        rig.ok("эскорт: подлетевшего противника бьёт", intruder.health < unitHealth - 20f,
            (int)(unitHealth - intruder.health));

        //далёкий чужак эскорт не сманивает
        float health = intruder.health;
        for(int i = 0; i < 300; i++){
            intruder.set(host.x + 700f, host.y + 200f);
            intruder.vel.setZero();
            fight(1, Items.copper);
        }
        boolean home = true;
        for(Unit guard : eligible.select(PerimeterTests::escorting)){
            if(ward(guard) == null || !guard.within(ward(guard), 160f)) home = false;
        }
        rig.ok("эскорт: за далёким не гонится", home && intruder.health > health - 1f,
            (int)(health - intruder.health));
        intruder.remove();

        //опекаемый погиб - его эскорт переходит к другому
        wards.get(0).kill();
        fight(300, Items.copper);
        guards = eligible.select(PerimeterTests::escorting);
        rig.ok("эскорт: без опекаемого переходит к другому",
            guards.size == 3 && guards.allMatch(u -> ward(u) == wards.get(1)), guards);

        //последний осаждающий погиб - все свободны и снова собираются в отряды
        wards.get(1).kill();
        fight(120, Items.copper);
        rig.ok("эскорт: без осаждающих распускается", !eligible.contains(PerimeterTests::escorting)
            && brain.squads.perimeter.escorting() == 0, brain.squads.perimeter.escorting());
        rig.ok("эскорт: распущенные возвращаются в отряды",
            eligible.count(u -> SquadTests.squadOf(u) != null) == eligible.size,
            eligible.count(u -> SquadTests.squadOf(u) != null));
    }

    /** Предвестник достаёт дальше Разрушения: под него не подставляются, а ведут себя по-игровому. */
    private void outranged(){
        rig.map(220, 120);
        squads.core();
        squads.unlock(Tactic.perimeter);
        turrets.clear();
        Building turret = rig.turret(Blocks.foreshadow, turretX, turretY, Items.surgeAlloy);
        turrets.add(turret);
        Unit unit = flyer(UnitTypes.disrupt, 175, 60);
        fight(90, Items.surgeAlloy);
        rig.ok("осада: турель, достающую дальше, не осаждают", post(unit) == null
            && brain.squads.perimeter.besieging() == 0, places(Seq.with(unit)));
    }
}
