package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Щитоносцы: Текта идёт впереди отряда, а со сбитым щитом уходит ему за спину. */
public class VanguardTests{
    private static final int followers = 4;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public VanguardTests(Rig rig){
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
            order();
            lone();
            sniping();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    /** Меруи впереди, Текта позади них - так отряд и выходит, если ничего не делать: она медленнее. */
    private static class Party{
        Unit shield;
        final Seq<Unit> others = new Seq<>();
        Building core;

        /** На сколько щитоносец ближе к ядру, чем самый передний из остальных; минус - позади него. */
        float lead(){
            float nearest = Float.MAX_VALUE;
            for(Unit unit : others) nearest = Math.min(nearest, unit.dst(core));
            return nearest - shield.dst(core);
        }

        /** На сколько щитоносец дальше от ядра, чем самый задний из остальных; минус - впереди него. */
        float behind(){
            float farthest = 0f;
            for(Unit unit : others) farthest = Math.max(farthest, unit.dst(core));
            return shield.dst(core) - farthest;
        }

        /** Сколько остальных осталось позади щитоносца. */
        int covered(){
            int count = 0;
            for(Unit unit : others) count += unit.dst(core) > shield.dst(core) ? 1 : 0;
            return count;
        }

        boolean together(){
            Squad squad = SquadTests.squadOf(shield);
            if(squad == null) return false;
            for(Unit unit : others){
                if(SquadTests.squadOf(unit) != squad) return false;
            }
            return true;
        }

        @Override
        public String toString(){
            return "впереди на " + (int)lead() + " позади на " + (int)behind() + " прикрыто " + covered() + "/"
                + others.size + " до ядра " + (int)shield.dst(core);
        }
    }

    private Party party(Tactic unlock){
        //дорога нужна длинная: дойдя до ядра, отряд перестаёт кем-то обгоняться
        rig.map(460, 60);
        Party party = new Party();
        party.core = squads.core();
        squads.unlock(unlock);
        Mathf.rand.setSeed(7);
        for(int i = 0; i < followers; i++){
            party.others.add(squads.spawn(UnitTypes.merui, 418 + (i / 2) * 3, 9 + (i % 2) * 6));
        }
        party.shield = squads.spawn(UnitTypes.tecta, 430, 12);
        return party;
    }

    private void walk(int ticks){
        for(int i = 0; i < ticks; i++) squads.tick();
    }

    private static ShieldArcAbility arc(Unit unit){
        return Vanguard.shield(unit);
    }

    /** Сбивает щит так же, как это делает последнее попадание. */
    private static void strip(Unit unit){
        ShieldArcAbility arc = arc(unit);
        arc.data = -arc.cooldown * arc.regen;
    }

    private static boolean sheltering(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.sheltering();
    }

    private void order(){
        //контроль: без тактики Текта так и плетётся позади
        Party plain = party(Tactic.novaFlight);
        walk(1500);
        rig.ok("без тактики щитоносец остаётся позади отряда", plain.together() && plain.lead() < 0f
            && plain.covered() == 0, plain);

        Party party = party(Tactic.vanguard);
        rig.ok("щит Текты распознан по характеристикам, а у Меруя щита нет", arc(party.shield) != null
            && arc(party.others.first()) == null);
        walk(1500);
        rig.ok("щитоносец вышел вперёд всех своих", party.together() && party.lead() > 0f
            && party.covered() == followers, party);
        float least = Float.MAX_VALUE, most = -Float.MAX_VALUE;
        int ahead = 0;
        for(int t = 0; t < 900; t++){
            squads.tick();
            least = Math.min(least, party.lead());
            most = Math.max(most, party.lead());
            if(party.lead() > 0f) ahead++;
        }
        rig.ok("и дальше держится впереди, не убегая от них", ahead >= 810 && most < 160f,
            ahead + "/900", (int)least + ".." + (int)most, party);

        //дальше щит заряжается сам, как в игре: от сбоя до нужных 40% около 30 секунд
        float before = party.shield.dst(party.core);
        strip(party.shield);
        int sheltered = 0, backAt = -1, behindTicks = 0, frontAt = -1;
        float widest = 0f, chargeAtFront = 0f;
        int recharge = (int)((arc(party.shield).max * VanguardRules.restoreShare - arc(party.shield).data)
            / arc(party.shield).regen);
        for(int t = 0; t < recharge; t++){
            squads.tick();
            if(sheltering(party.shield)) sheltered++;
            if(backAt < 0 && party.behind() > 0f) backAt = t;
            if(backAt >= 0 && party.behind() > 0f) behindTicks++;
            widest = Math.max(widest, party.behind());
        }
        rig.ok("щит сбит: щитоносец быстро уходит за спину самого заднего", backAt >= 0 && backAt < 240,
            "с " + backAt);
        //заняв место в хвосте, он идёт за отрядом обычной дорогой: «прячется» только пока пятится или стоит
        rig.ok("и остаётся там, пока щит не набрал заряд", behindTicks >= (recharge - backAt) * 0.95f
            && sheltered > 20, behindTicks + "/" + (recharge - backAt), "прятался " + sheltered, party);
        rig.ok("отряд его не бросает: идут вместе и не растягиваются", party.together() && widest < 130f
            && before - party.shield.dst(party.core) > recharge * 0.4f, "дальше всего " + (int)widest,
            "прошли " + (int)(before - party.shield.dst(party.core)));

        for(int t = 0; t < 700; t++){
            squads.tick();
            if(frontAt < 0 && party.covered() == followers){
                frontAt = t;
                chargeAtFront = arc(party.shield).data / arc(party.shield).max;
            }
        }
        rig.ok("щит восстановился: снова впереди всех", frontAt >= 0 && party.covered() == followers
            && party.lead() > 0f && !sheltering(party.shield) && chargeAtFront >= VanguardRules.restoreShare,
            "через " + frontAt, "заряд " + chargeAtFront, party);
    }

    /** Прятаться не за кого - идёт как шёл. */
    private void lone(){
        rig.map(260, 60);
        Building core = squads.core();
        squads.unlock(Tactic.vanguard);
        Unit unit = squads.spawn(UnitTypes.tecta, 230, 12);
        walk(90);
        strip(unit);
        float before = unit.dst(core);
        boolean sheltered = false;
        for(int t = 0; t < 600; t++){
            squads.tick();
            sheltered |= sheltering(unit);
        }
        rig.ok("одинокий щитоносец со сбитым щитом не замирает", !sheltered && before - unit.dst(core) > 250f,
            (int)(before - unit.dst(core)));
    }

    private int sniped(Tactic unlock, int company){
        rig.map(150, 70);
        Building core = squads.core();
        squads.unlock(unlock);
        Building turret = rig.turret(Blocks.duo, 60, 20, Items.copper);
        turret.maxHealth = turret.health = 1e9f;
        Mathf.rand.setSeed(7);
        Seq<Unit> others = new Seq<>();
        for(int i = 0; i < company; i++){
            others.add(squads.spawn(UnitTypes.merui, 108 + (i / 2) * 3, 29 + (i % 2) * 5));
        }
        Unit unit = squads.spawn(UnitTypes.tecta, 108, 35);
        int kiting = 0;
        for(int t = 0; t < 1800; t++){
            Rig.fill(turret, Items.copper);
            squads.tick();
            if(unit.controller() instanceof RampantGroundAI g && g.kiting()) kiting++;
        }
        return kiting;
    }

    /** Текта бьёт дальше двойной, но, ведя за собой Меруев, расстреливать её издалека не встаёт. */
    private void sniping(){
        int alone = sniped(Tactic.vanguard, 0), plain = sniped(Tactic.novaFlight, followers),
            leading = sniped(Tactic.vanguard, followers);
        rig.ok("без своих Текта расстреливает турель издалека", alone > 300, alone);
        rig.ok("без тактики она делает так и в отряде", plain > 300, plain);
        rig.ok("а ведя отряд - идёт вперёд", leading < 60, leading);
    }
}
