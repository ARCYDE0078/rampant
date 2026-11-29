package enginetest;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.util.*;

import static mindustry.Vars.*;

/** Стены на дороге: для того, кто их ломает, это задержка, а не объезд, и он их правда ломает. */
public class WallTests{
    private static final int mapW = 150, mapH = 80;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public WallTests(Rig rig){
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
            classes();
            shortcut();
            plug();
            patience();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    /** Кто из наземных юнитов игры сам ломает стены. */
    private void classes(){
        StringBuilder yes = new StringBuilder(), no = new StringBuilder();
        for(UnitType type : content.units()){
            if(type.flying || type.internal) continue;
            (type.weapons.contains(Arms::breaks) ? yes : no).append(' ').append(type.name);
        }
        Log.info("[RAMPANTTEST] ломают:" + yes);
        Log.info("[RAMPANTTEST] не ломают:" + no);
        for(UnitType type : new UnitType[]{UnitTypes.dagger, UnitTypes.mace, UnitTypes.fortress, UnitTypes.scepter,
            UnitTypes.reign, UnitTypes.atrax, UnitTypes.toxopid, UnitTypes.risso, UnitTypes.stell, UnitTypes.locus,
            UnitTypes.vanquish, UnitTypes.conquer, UnitTypes.merui, UnitTypes.cleroi, UnitTypes.anthicus,
            UnitTypes.tecta, UnitTypes.collaris}){
            rig.ok("ломает стены: " + type.name, type.weapons.contains(Arms::breaks));
        }
        rig.ok("ползун взрывается, а не ломает", !UnitTypes.crawler.weapons.contains(Arms::breaks));
    }

    /**
     * Каменная гряда с двумя проходами: ближний заставлен медной стеной в два ряда, дальний свободен,
     * но крюк через него - клеток шестьдесят. По меркам игры эта медь дороже крюка.
     */
    private void shortcut(){
        rig.map(mapW, mapH, tiles -> {
            for(int y = 0; y < mapH; y++){
                if((y >= 22 && y <= 28) || (y >= 63 && y <= 67)) continue;
                tiles.getn(60, y).setBlock(Blocks.stoneWall);
                tiles.getn(61, y).setBlock(Blocks.stoneWall);
            }
        });
        squads.core();
        for(int x = 60; x <= 61; x++){
            for(int y = 22; y <= 28; y++) rig.place(Blocks.copperWall, x, y, Team.sharded);
        }
        squads.unlock(Tactic.mines);
        Unit dagger = squads.spawn(UnitTypes.dagger, 90, 35);
        rig.ok("кинжал считается пробивающим", Arms.breaker(dagger));

        Routes.Slot through = null, around = null;
        for(int t = 0; t < 180; t++){
            through = brain.routes.ground(Team.crux, Pathfinder.costGround, ThreatCost.light, true);
            around = brain.routes.ground(Team.crux, Pathfinder.costGround, ThreatCost.light, false);
            squads.tick();
        }
        int throughRow = crossing(through.field(), 90, 35), aroundRow = crossing(around.field(), 90, 35);
        rig.ok("пробивающему дорога - сквозь медь", throughRow >= 22 && throughRow <= 28, "ряд", throughRow);
        rig.ok("не ломающему стены - в обход, как считает игра", aroundRow >= 63, "ряд", aroundRow);

        int row = -1, passed = -1;
        for(int t = 0; t < 3600 && passed < 0; t++){
            squads.tick();
            if(row < 0 && dagger.x < 61.5f * tilesize) row = dagger.tileY();
            if(dagger.x < 58 * tilesize) passed = t;
        }
        rig.ok("и юнит правда прошёл сквозь стену", passed >= 0 && row >= 22 && row <= 28, "тик", passed, "ряд", row);
    }

    /** В каком ряду дорога пересекает гряду (столбец 60), или -1. */
    private static int crossing(RouteField field, int x, int y){
        if(field == null) return -1;
        int node = x + y * field.width;
        for(int i = 0; i < 2000; i++){
            int next = field.next(node % field.width, node / field.width);
            if(next < 0 || next == node) break;
            node = next;
            if(node % field.width == 60) return node / field.width;
        }
        return -1;
    }

    /**
     * Узкий коридор с пробкой из меди, а сбоку за камнем - турель по эту же сторону пробки: крепость
     * достаёт её навесом, снаряды до пробки не долетают, и без приказа бить по преграде она так и стреляла
     * бы по турели, упёршись в стену.
     */
    private Seq<Building> corridor(){
        rig.map(mapW, mapH, tiles -> {
            for(int x = 50; x <= 72; x++){
                for(int y = 0; y < mapH; y++){
                    if((y >= 34 && y <= 36) || (x == 68 && y == 41)) continue;
                    tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        });
        squads.core();
        Building lure = rig.place(Blocks.duo, 68, 41, Team.sharded);
        lure.maxHealth = lure.health = 1e9f;
        Seq<Building> plug = new Seq<>();
        for(int x = 62; x <= 63; x++){
            for(int y = 34; y <= 36; y++) plug.add(rig.place(Blocks.copperWall, x, y, Team.sharded));
        }
        return plug;
    }

    private static class Run{
        int passed = -1;
        float damage;

        @Override
        public String toString(){
            return "прошёл на тике " + passed + ", урон пробке " + (int)damage;
        }
    }

    private Run march(Tactic upTo){
        Seq<Building> plug = corridor();
        squads.unlock(upTo);
        Unit fortress = squads.spawn(UnitTypes.fortress, 80, 35);
        float whole = plug.sumf(b -> b.health);
        Run run = new Run();
        for(int t = 0; t < 3600 && run.passed < 0; t++){
            squads.tick();
            if(fortress.x < 60 * tilesize) run.passed = t;
        }
        run.damage = whole - plug.sumf(b -> b.isValid() ? b.health : 0f);
        return run;
    }

    private void plug(){
        Run plain = march(Tactic.airAvoid);
        Run smart = march(Tactic.mines);
        rig.ok("без своих дорог крепость так и бьёт по турели, упёршись в пробку", plain.passed < 0, plain);
        rig.ok("со своей дорогой - разносит пробку и проходит", smart.passed >= 0 && smart.passed < 2400, smart);

        corridor();
        squads.unlock(Tactic.mines);
        //меруй на лапах перешагивает стены: расстреливать их на дороге ему незачем
        Unit merui = squads.spawn(UnitTypes.merui, 68, 35);
        boolean wasted = false;
        int over = -1;
        for(int t = 0; t < 1200 && over < 0; t++){
            squads.tick();
            wasted |= merui.controller() instanceof RampantGroundAI g && g.obstacle() != null;
            if(merui.x < 60 * tilesize) over = t;
        }
        rig.ok("шагающий проходит поверх стен и преградой их не считает", over >= 0 && !wasted, "тик", over, wasted);

        Seq<Building> plug = corridor();
        squads.unlock(Tactic.mines);
        Unit dagger = squads.spawn(UnitTypes.dagger, 68, 35);
        for(int t = 0; t < 180; t++) squads.tick();
        RampantGroundAI ai = dagger.controller() instanceof RampantGroundAI g ? g : null;
        rig.ok("у пробки кинжал взялся за неё", ai != null && ai.obstacle() != null && plug.contains(ai.obstacle()));
        Unit guard = UnitTypes.mace.spawn(Team.sharded, dagger.x, dagger.y);
        guard.maxHealth = guard.health = 1e9f;
        int atUnit = 0;
        for(int t = 0; t < 180; t++){
            guard.set(dagger.x + 40f, dagger.y);
            squads.tick();
            for(var mount : dagger.mounts) if(mount.target == guard) atUnit++;
        }
        rig.ok("враг рядом важнее преграды", atUnit > 150, atUnit);
    }

    /** Долгий пролом - не застревание; а стену, которую не взять, так и не считать делом. */
    private void patience(){
        rig.ok("долгий пролом - не застревание", !stuck(false));
        rig.ok("стена, которой ничего не делается, - застревание", stuck(true));
    }

    private boolean stuck(boolean unbreakable){
        Seq<Building> plug = corridor();
        for(Building wall : plug) wall.maxHealth = wall.health = 100000f;
        if(unbreakable) state.rules.blockHealthMultiplier = 1e12f;
        squads.unlock(Tactic.mines);
        Unit dagger = squads.spawn(UnitTypes.dagger, 68, 35);
        for(int t = 0; t < 1800; t++){
            squads.tick();
            if(dagger.controller() instanceof RampantGroundAI g && g.fallingBack()) return true;
        }
        return false;
    }
}
