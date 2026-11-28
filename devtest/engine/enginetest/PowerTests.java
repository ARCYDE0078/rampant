package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.squad.*;

/** Минус по энергии: пока обороне её не хватает, собравшиеся не ждут остальных. */
public class PowerTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private Building[] turrets;
    private Building source;

    public PowerTests(Rig rig){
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
            watching();
            half();
            blink();
            awaiting();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    /**
     * Стенка с турелями на проходе, а в стороне - силовой проектор игрока с узлом.
     * Источник энергии рядом с узлом ставят и убирают: так включается и выключается минус.
     */
    private void begin(boolean pen, Tactic upTo){
        turrets = squads.chokeMap(pen);
        squads.core();
        rig.place(Blocks.forceProjector, 140, 8, Team.sharded);
        rig.place(Blocks.powerNode, 137, 8, Team.sharded).configureAny(arc.math.geom.Point2.pack(140, 8));
        power(true);
        squads.unlock(upTo);
    }

    private void power(boolean on){
        if(on){
            source = rig.place(Blocks.powerSource, 136, 8, Team.sharded);
        }else{
            source.tile.setNet(Blocks.air);
        }
    }

    private void tick(int t){
        if(t % 60 == 0) SquadTests.keepLoaded(turrets);
        squads.tick();
    }

    /** Крутит тики, пока отряд копится. @return сколько прошло */
    private int whileGathering(Squad squad, int limit){
        int waited = 0;
        while(squad.state() == Squad.State.gather && waited < limit) tick(waited++);
        return waited;
    }

    private void run(int ticks){
        for(int t = 0; t < ticks; t++) tick(t);
    }

    private void watching(){
        begin(false, Tactic.powerStrike);
        //чтобы команда врага появилась, нужен хоть кто-то
        Unit scout = squads.spawn(mindustry.content.UnitTypes.dagger, 140, 60);
        run(600);
        rig.ok("пока энергии хватает, минуса нет", !brain.power.low(Team.crux) && !brain.power.recent(Team.crux));
        power(false);
        run(180);
        boolean early = brain.power.low(Team.crux);
        run(300);
        rig.ok("минус замечают через несколько секунд, а не сразу", !early && brain.power.low(Team.crux), early,
            brain.power.low(Team.crux));
        power(true);
        run(150);
        rig.ok("энергия вернулась - минуса нет, но о нём помнят", !brain.power.low(Team.crux)
            && brain.power.recent(Team.crux));

        //брошенная без проводов турель и свои же постройки врага минусом не считаются
        begin(false, Tactic.powerStrike);
        scout = squads.spawn(mindustry.content.UnitTypes.dagger, 140, 60);
        rig.place(Blocks.lancer, 130, 20, Team.sharded);
        rig.place(Blocks.forceProjector, 130, 55, Team.crux);
        rig.place(Blocks.powerNode, 133, 55, Team.crux).configureAny(arc.math.geom.Point2.pack(130, 55));
        run(700);
        rig.ok("брошенная турель без проводов и чужие для обороны сети - не минус", !brain.power.low(Team.crux)
            && !brain.power.recent(Team.crux));
    }

    /** Половина отряда застряла: обычно её ждут весь срок. */
    private void half(){
        begin(true, Tactic.powerStrike);
        Seq<Unit> units = squads.stuckSquad();
        squads.awaitGather(units.get(0), turrets);
        Squad squad = SquadTests.squadOf(units.get(0));
        int full = whileGathering(squad, 2000);
        rig.ok("с полной энергией отставших ждут как обычно", squad.state() == Squad.State.assault
            && full > SquadRules.rallyTimeout - 90f, full);

        begin(true, Tactic.powerStrike);
        units = squads.stuckSquad();
        squads.awaitGather(units.get(0), turrets);
        squad = SquadTests.squadOf(units.get(0));
        run(120);
        power(false);
        int waited = whileGathering(squad, 2000);
        rig.ok("минус по энергии: через несколько секунд бьют, как только подошла половина",
            squad.state() == Squad.State.assault && waited > PowerRules.sustain - 30f
            && waited < PowerRules.sustain + 150f, waited, squad.state());
        rig.ok("и отставшие остаются в отряде", squad.size() == 6, squad.size());

        begin(true, Tactic.shields);
        units = squads.stuckSquad();
        squads.awaitGather(units.get(0), turrets);
        squad = SquadTests.squadOf(units.get(0));
        power(false);
        int closed = whileGathering(squad, 2000);
        rig.ok("без тактики минус ничего не меняет", closed > SquadRules.rallyTimeout - 90f, closed);
    }

    private void blink(){
        begin(true, Tactic.powerStrike);
        Seq<Unit> units = squads.stuckSquad();
        squads.awaitGather(units.get(0), turrets);
        Squad squad = SquadTests.squadOf(units.get(0));
        run(60);
        power(false);
        run(150);
        power(true);
        int rest = whileGathering(squad, 2000);
        rig.ok("короткая просадка удара не вызывает", rest + 210 > SquadRules.rallyTimeout - 90f, rest + 210);
    }

    /** Минус уже был недавно: собранный отряд немного ждёт следующего. */
    private void awaiting(){
        int usual = column(false, -1);
        int held = column(true, -1);
        rig.ok("после недавнего минуса собранный отряд ждёт ещё, но не дольше положенного",
            usual > 0 && held > usual + PowerRules.patience - 200f && held < usual + PowerRules.patience + 200f,
            usual, held);
        int caught = column(true, usual + 300);
        rig.ok("а дождавшись минуса, бьёт через несколько секунд", caught > usual + 300 + PowerRules.sustain - 60f
            && caught < usual + 300 + PowerRules.sustain + 150f, usual, caught);
    }

    /**
     * Колонна, которая собирается вся.
     *
     * @param seen  был ли до этого минус по энергии
     * @param again на каком тике сбора энергия пропадает снова; меньше 0 - не пропадает
     * @return сколько тиков отряд копился
     */
    private int column(boolean seen, int again){
        begin(false, Tactic.powerStrike);
        squads.spawn(mindustry.content.UnitTypes.dagger, 140, 60);
        run(90);
        if(seen){
            power(false);
            run(480);
        }
        power(true);
        run(180);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 8; i++) units.add(squads.spawn(mindustry.content.UnitTypes.dagger, 92 + i * 5, 35));
        if(squads.awaitGather(units.get(0), turrets) < 0) return -1;
        Squad squad = SquadTests.squadOf(units.get(0));
        int waited = 0;
        while(squad.state() == Squad.State.gather && waited < 5000){
            if(waited == again) power(false);
            tick(waited++);
        }
        return squad.state() == Squad.State.assault ? waited : -1;
    }
}
