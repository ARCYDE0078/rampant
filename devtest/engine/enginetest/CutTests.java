package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.sandbox.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Резка подвоза: что считается подвозом к турелям и как меруи его ломают. */
public class CutTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public CutTests(Rig rig){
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
            chains();
            cuts(Blocks.spectre, 83, 131, Items.graphite);
            liquid();
            deadTail();
            locked();
            unitsFirst();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- разведка цепочек ---

    private Building put(Block block, int x, int y, int rotation){
        world.tile(x, y).setBlock(block, Team.sharded, rotation);
        return world.build(x, y);
    }

    private Building itemSource(int x, int y, Item item){
        Building build = put(Blocks.itemSource, x, y, 0);
        build.configureAny(item);
        return build;
    }

    private Building liquidSource(int x, int y, Liquid liquid){
        Building build = put(Blocks.liquidSource, x, y, 0);
        build.configureAny(liquid);
        return build;
    }

    /** Ряд одинаковых блоков с from по to включительно, все повёрнуты в rotation. */
    private void line(Block block, int from, int to, int y, int rotation){
        for(int x = from; x <= to; x++) put(block, x, y, rotation);
    }

    private static boolean loaded(Building turret){
        if(turret instanceof ItemTurret.ItemTurretBuild items) return items.totalAmmo > 0;
        return turret.liquids != null && turret.liquids.currentAmount() > 0.1f;
    }

    private Seq<Feeders.Feeder> feeders(){
        Intel intel = brain.intel(Team.crux);
        intel.updateThreat(false);
        intel.feeders.clear();
        return intel.feeders.list(intel, false);
    }

    private static Feeders.Feeder at(Seq<Feeders.Feeder> list, int x, int y){
        return list.find(f -> f.build == world.build(x, y));
    }

    /** Все ли названные клетки ряда y в списке. */
    private static boolean listed(Seq<Feeders.Feeder> list, int y, int... xs){
        for(int x : xs){
            if(at(list, x, y) == null) return false;
        }
        return true;
    }

    /** Нет ли в списке ни одной из названных клеток, заданных парами x, y. */
    private static boolean absent(Seq<Feeders.Feeder> list, int... pairs){
        for(int i = 0; i < pairs.length; i += 2){
            if(at(list, pairs[i], pairs[i + 1]) != null) return false;
        }
        return true;
    }

    private static String near(Seq<Feeders.Feeder> list, int y){
        StringBuilder out = new StringBuilder("в списке:");
        for(Feeders.Feeder f : list){
            if(Math.abs(f.build.tileY() - y) <= 3) out.append(' ').append(f.build.tileX()).append(':')
                .append(f.build.tileY()).append('/').append(f.depth);
        }
        return out.toString();
    }

    private void chains(){
        rig.map(80, 140);
        squads.core();

        //прямая лента; рядом - чужая мимо турели и уходящая от неё
        itemSource(20, 30, Items.copper);
        line(Blocks.conveyor, 21, 25, 30, 0);
        Building straight = put(Blocks.duo, 26, 30, 0);
        line(Blocks.conveyor, 26, 28, 31, 0);
        put(Blocks.conveyor, 27, 30, 0);

        //обрубок без источника
        line(Blocks.conveyor, 21, 24, 36, 0);
        Building stub = put(Blocks.duo, 25, 36, 0);

        //перекрёсток с поперечной линией
        itemSource(20, 44, Items.copper);
        line(Blocks.conveyor, 21, 22, 44, 0);
        put(Blocks.junction, 23, 44, 0);
        line(Blocks.conveyor, 24, 25, 44, 0);
        Building crossed = put(Blocks.duo, 26, 44, 0);
        itemSource(23, 41, Items.copper);
        put(Blocks.conveyor, 23, 42, 1);
        put(Blocks.conveyor, 23, 43, 1);
        put(Blocks.conveyor, 23, 45, 1);
        put(Blocks.conveyor, 23, 46, 1);

        //разветвитель: ветка наружу и обрубок внутрь
        itemSource(20, 54, Items.copper);
        line(Blocks.conveyor, 21, 22, 54, 0);
        put(Blocks.router, 23, 54, 0);
        line(Blocks.conveyor, 24, 25, 54, 0);
        Building routed = put(Blocks.duo, 26, 54, 0);
        put(Blocks.conveyor, 23, 55, 1);
        put(Blocks.conveyor, 23, 56, 1);
        put(Blocks.conveyor, 23, 52, 1);
        put(Blocks.conveyor, 23, 53, 1);

        //мост
        itemSource(20, 64, Items.copper);
        put(Blocks.conveyor, 21, 64, 0);
        Building from = put(Blocks.itemBridge, 22, 64, 0);
        Building to = put(Blocks.itemBridge, 25, 64, 0);
        from.configureAny(to.pos());
        put(Blocks.conveyor, 26, 64, 0);
        Building bridged = put(Blocks.duo, 27, 64, 0);

        //утки и направленные мосты
        itemSource(20, 74, Items.beryllium);
        put(Blocks.duct, 21, 74, 0);
        put(Blocks.ductBridge, 22, 74, 0);
        put(Blocks.ductBridge, 25, 74, 0);
        put(Blocks.duct, 26, 74, 0);
        Building ducted = put(Blocks.breach, 28, 74, 0);

        //трубы к жидкостной турели
        liquidSource(20, 84, Liquids.water);
        line(Blocks.conduit, 21, 25, 84, 0);
        Building watered = put(Blocks.wave, 26, 84, 0);

        //одно охлаждение: без него турель стреляет, так что это не подвоз
        liquidSource(20, 92, Liquids.water);
        line(Blocks.conduit, 21, 23, 92, 0);
        Building cooled = put(Blocks.duo, 24, 92, 0);

        //пластаниевый конвейер с раздачей на обычный
        itemSource(20, 100, Items.copper);
        line(Blocks.plastaniumConveyor, 21, 25, 100, 0);
        put(Blocks.conveyor, 26, 100, 0);
        Building stacked = put(Blocks.duo, 27, 100, 0);

        //разгрузчик из хранилища - это источник
        Building vault = put(Blocks.vault, 20, 112, 0);
        vault.items.add(Items.copper, 500);
        put(Blocks.unloader, 22, 112, 0).configureAny(Items.copper);
        line(Blocks.conveyor, 23, 24, 112, 0);
        Building unloaded = put(Blocks.duo, 25, 112, 0);

        //длинная лента без источника: дальше предела не видно, значит, считается живой
        line(Blocks.conveyor, 10, 70, 124, 0);
        put(Blocks.duo, 71, 124, 0);

        rig.step(900);

        //сперва - что сами схемы такие, как задумано: груз доходит ровно туда, куда надо
        rig.ok("резка/схемы: прямая, перекрёсток, разветвитель и мост доносят патроны",
            loaded(straight) && loaded(crossed) && loaded(routed) && loaded(bridged),
            loaded(straight), loaded(crossed), loaded(routed), loaded(bridged));
        rig.ok("резка/схемы: утки, трубы, пластаний и разгрузчик тоже",
            loaded(ducted) && loaded(watered) && loaded(stacked) && loaded(unloaded),
            loaded(ducted), loaded(watered), loaded(stacked), loaded(unloaded));
        rig.ok("резка/схемы: обрубок и охлаждение турель не кормят", !loaded(stub)
            && ((ItemTurret.ItemTurretBuild)cooled).totalAmmo == 0);

        Seq<Feeders.Feeder> list = feeders();
        Feeders.Feeder first = at(list, 25, 30), last = at(list, 21, 30);
        rig.ok("резка/лента: все звенья, по порядку от турели", listed(list, 30, 21, 22, 23, 24, 25)
            && first != null && first.depth == 1 && last != null && last.depth == 5 && first.turret == straight,
            near(list, 30));
        rig.ok("резка/лента: идущая мимо и уходящая от турели - не подвоз",
            absent(list, 26, 31, 27, 31, 28, 31, 27, 30), near(list, 30));
        rig.ok("резка/обрубок без источника никого не кормит",
            absent(list, 21, 36, 22, 36, 23, 36, 24, 36), near(list, 36));
        rig.ok("резка/перекрёсток: своя линия вместе с ним", listed(list, 44, 21, 22, 23, 24, 25), near(list, 44));
        rig.ok("резка/перекрёсток: поперечная не в счёт",
            absent(list, 23, 42, 23, 43, 23, 45, 23, 46), near(list, 44));
        rig.ok("резка/разветвитель: подвоз через него", listed(list, 54, 21, 22, 23, 24, 25), near(list, 54));
        rig.ok("резка/разветвитель: ветка наружу и пустой обрубок не в счёт",
            absent(list, 23, 55, 23, 56, 23, 52, 23, 53), near(list, 54));
        rig.ok("резка/мост: оба конца и то, что до него", listed(list, 64, 21, 22, 25, 26), near(list, 64));
        rig.ok("резка/утки: и направленные мосты", listed(list, 74, 21, 22, 25, 26), near(list, 74));
        rig.ok("резка/трубы к жидкостной турели", listed(list, 84, 21, 22, 23, 24, 25), near(list, 84));
        rig.ok("резка/охлаждение не подвоз", absent(list, 21, 92, 22, 92, 23, 92), near(list, 92));
        rig.ok("резка/пластаний", listed(list, 100, 21, 22, 23, 24, 25, 26), near(list, 100));
        rig.ok("резка/разгрузчик - источник, а сам не участок", listed(list, 112, 23, 24)
            && absent(list, 22, 112), near(list, 112));
        int farthest = 0;
        for(Feeders.Feeder f : list){
            if(f.build.tileY() == 124) farthest = Math.max(farthest, f.depth);
        }
        rig.ok("резка/длинная линия смотрится не дальше предела", farthest == Feeders.maxDepth, farthest);

        //разрыв: всё, что за ним, перестаёт годиться сразу, а при следующем обходе пропадает и хвост
        Feeders.Feeder beyond = at(list, 21, 30);
        world.tile(23, 30).remove();
        rig.ok("резка/разрыв: участок за ним сразу не годится", beyond != null && !beyond.intact());
        rig.step(2);
        Seq<Feeders.Feeder> after = feeders();
        rig.ok("резка/разрыв: ни он, ни хвост у турели больше не подвоз",
            absent(after, 21, 30, 22, 30, 24, 30, 25, 30), near(after, 30));
    }

    // --- поведение ---

    private static class Siege{
        Building turret, core;
        final Seq<Unit> units = new Seq<>();
        final Seq<Building> line = new Seq<>();
        /** Самое близкое расстояние до турели у тех, кто резал, и сколько всего потеряно здоровья. */
        float closest = Float.MAX_VALUE;
        int cutters, firstCut = -1, broken = -1;

        float damage(){
            float sum = 0f;
            for(Unit unit : units) sum += unit.maxHealth - unit.health;
            return sum;
        }

        int destroyed(){
            return line.count(b -> !b.isValid());
        }

        int cutting(){
            return units.count(u -> u.controller() instanceof RampantGroundAI g && g.cutting());
        }

        @Override
        public String toString(){
            return "режут с " + firstCut + ", разрыв на " + broken + ", порвано " + destroyed() + ", урон "
                + (int)damage() + ", ближе всего к турели " + (int)closest;
        }
    }

    /**
     * Турель, от неё в сторону пришельцев лента или труба от столбца from до столбца source (там
     * источник; source < 0 - без него, лента длиной в 31 блок), и три меруя правее.
     */
    private Siege siege(Tactic unlock, Turret turret, int from, int source, Object cargo){
        rig.map(220, 90);
        Siege siege = new Siege();
        siege.core = squads.core();
        squads.unlock(unlock);
        Mathf.rand.setSeed(11);
        //правый край турели - в столбце перед лентой
        int x = from - 1 - turret.size / 2;
        siege.turret = put(turret, x, 40, 0);
        int end = source > 0 ? source - 1 : from + 30;
        for(int tx = from; tx <= end; tx++){
            siege.line.add(put(cargo instanceof Liquid ? Blocks.conduit : Blocks.conveyor, tx, 40, 2));
        }
        if(source > 0){
            if(cargo instanceof Liquid liquid) liquidSource(source, 40, liquid);
            else itemSource(source, 40, (Item)cargo);
        }
        if(cargo instanceof Item item) Rig.fill(siege.turret, item);
        siege.turret.maxHealth = siege.turret.health = 1e9f;
        rig.step(30);
        for(int i = 0; i < 3; i++){
            Unit unit = squads.spawn(UnitTypes.merui, 178, 36 + i * 4);
            unit.maxHealth = unit.health = 100000f;
            siege.units.add(unit);
        }
        return siege;
    }

    private void walk(Siege siege, int ticks){
        for(int t = 0; t < ticks; t++){
            squads.tick();
            int cutting = siege.cutting();
            siege.cutters = Math.max(siege.cutters, cutting);
            if(cutting > 0 && siege.firstCut < 0) siege.firstCut = t;
            for(Unit unit : siege.units){
                if(unit.controller() instanceof RampantGroundAI g && g.cutting()){
                    siege.closest = Math.min(siege.closest, unit.dst(siege.turret));
                }
            }
            if(siege.broken < 0 && siege.destroyed() > 0) siege.broken = t;
        }
    }

    /** Где сейчас пришельцы и что делают - для разбора неудач. */
    private static String positions(Siege siege){
        StringBuilder out = new StringBuilder("юниты:");
        for(Unit unit : siege.units){
            out.append(' ').append((int)(unit.x / tilesize)).append(':').append((int)(unit.y / tilesize))
                .append('/').append((int)(unit.vel().len() * 100f));
            if(unit.controller() instanceof RampantGroundAI g && g.cutTarget() != null){
                out.append("->").append(g.cutTarget().tileX()).append(" hp ").append((int)g.cutTarget().health);
            }
        }
        return out.toString();
    }

    private void cuts(Block turret, int from, int source, Item ammo){
        Siege siege = siege(Tactic.cutSupply, (Turret)turret, from, source, ammo);
        rig.ok("резка/подвоз " + turret.name + ": лента стоит как задумано",
            siege.line.first().tileX() == from && world.build(from - 1, 40) == siege.turret
                && loaded(siege.turret));
        walk(siege, 900);
        float range = ((Turret)turret).range;
        rig.ok("резка/подвоз: меруи идут к ленте и рвут её", siege.firstCut >= 0 && siege.broken >= 0, siege);
        rig.ok("резка/подвоз: режут все трое", siege.cutters == 3, siege.cutters);
        rig.ok("резка/подвоз: в огонь турели не заходят", siege.closest > range && siege.damage() < 1f,
            siege, "дальность турели", (int)range);
        Seq<Feeders.Feeder> list = feeders();
        rig.ok("резка/подвоз: после разрыва подвоза к турели нет", siege.destroyed() > 0 && list.isEmpty(),
            siege, "осталось участков", list.size);
        int torn = siege.destroyed();
        walk(siege, 240);
        //одним взрывом задевает и соседние клетки, но дальше разрыва ленту уже незачем трогать
        rig.ok("резка/подвоз: мёртвый хвост не доламывают", torn <= 8 && siege.destroyed() <= torn + 2
            && siege.cutting() == 0, "было", torn, "стало", siege.destroyed(), "режут", siege.cutting());
        float dist = siege.units.first().dst(siege.core);
        walk(siege, 300);
        rig.ok("резка/подвоз: перерезав, идут дальше",
            siege.units.contains(u -> u.dst(siege.core) < dist - 24f) || siege.units.first().dst(siege.core) < dist - 24f,
            (int)dist, (int)siege.units.first().dst(siege.core));
    }

    private void liquid(){
        Siege siege = siege(Tactic.cutSupply, (Turret)Blocks.tsunami, 83, 128, Liquids.water);
        rig.step(120);
        rig.ok("резка/труба: турель получает воду", loaded(siege.turret));
        walk(siege, 900);
        rig.ok("резка/труба: рвут и трубу", siege.firstCut >= 0 && siege.broken >= 0, siege);
        rig.ok("резка/труба: не подставляясь", siege.closest > ((Turret)Blocks.tsunami).range
            && siege.damage() < 1f, siege);
    }

    private void deadTail(){
        Siege siege = siege(Tactic.cutSupply, (Turret)Blocks.salvo, 83, -1, Items.copper);
        walk(siege, 700);
        rig.ok("резка/обрубок: за мёртвой лентой не ходят", siege.firstCut < 0 && siege.destroyed() == 0, siege);
        //та же лента с источником - уже подвоз
        Siege fed = siege(Tactic.cutSupply, (Turret)Blocks.salvo, 83, 114, Items.copper);
        walk(fed, 1300);
        rig.ok("резка/обрубок: а такую же с источником рвут", fed.broken >= 0 && fed.damage() < 1f, fed,
            positions(fed));
    }

    private void locked(){
        Siege siege = siege(Tactic.airdrop, (Turret)Blocks.spectre, 83, 131, Items.graphite);
        walk(siege, 900);
        rig.ok("резка/до открытия тактики ленту не трогают", siege.firstCut < 0 && siege.destroyed() == 0, siege);
    }

    private void unitsFirst(){
        Siege siege = siege(Tactic.cutSupply, (Turret)Blocks.spectre, 83, 131, Items.graphite);
        //крепкая, но не настолько, чтобы float перестал замечать урон
        for(Building b : siege.line) b.maxHealth = b.health = 100000f;
        Unit cutter = null;
        for(int i = 0; i < 40 && cutter == null; i++){
            walk(siege, 30);
            cutter = siege.units.find(u -> u.controller() instanceof RampantGroundAI g && g.cutting()
                && u.vel().len() < 0.05f);
        }
        rig.ok("резка/юниты: кто-то стоит и режет", cutter != null, siege, positions(siege));
        if(cutter == null) return;
        Unit foe = UnitTypes.dagger.spawn(Team.sharded, cutter.x, cutter.y + 8 * tilesize);
        foe.maxHealth = foe.health = 100000f;
        foe.controller(new AIController(){
            @Override
            public void updateUnit(){
            }
        });
        walk(siege, 360);
        rig.ok("резка/юниты: враг рядом важнее ленты", foe.health < foe.maxHealth, foe.health,
            (int)cutter.dst(foe), positions(siege));
        //враг пропал - возвращаются к ленте
        foe.remove();
        Building cutAt = null;
        for(int i = 0; i < 20 && cutAt == null; i++){
            walk(siege, 30);
            if(cutter.controller() instanceof RampantGroundAI g && g.cutting()
                && cutter.mounts[0].target == g.cutTarget()) cutAt = g.cutTarget();
        }
        rig.ok("резка/юниты: разделавшись, снова бьют ленту", cutAt != null, positions(siege));
    }
}
