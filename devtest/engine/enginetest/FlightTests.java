package enginetest;

import arc.*;
import arc.func.*;
import arc.math.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Этап 4: умеющие взлетать перелетают оборону и воду, а садятся там, где можно стоять. */
public class FlightTests{
    private static final float duoRange = 160f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public FlightTests(Rig rig){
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
            overTurrets(UnitTypes.nova, "нова");
            overTurrets(UnitTypes.pulsar, "пульсар");
            overTurrets(UnitTypes.quasar, "квазар");
            overWater(16, "море");
            overWater(2, "ручей");
            nearCore();
            calmRoad();
            escort();
            escortBehindWall();
            column();
            switchedOffOverWater();
            switchedOffEarly();
            retreatOverWater();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private static boolean wantsAir(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.wantsAir();
    }

    private static String where(Unit unit){
        return "(" + Mathf.round(unit.x / 8f) + "," + Mathf.round(unit.y / 8f) + ")";
    }

    private static boolean onDeep(Unit unit){
        Tile tile = unit.tileOn();
        return tile != null && tile.floor().isDeep();
    }

    /** Что было за время наблюдения. */
    private static class Watch{
        int takeoffs, airTicks, groundedOnDeep;
        /** Ближе всего к турели пешком и в полёте. */
        float walked = Float.MAX_VALUE, flew = Float.MAX_VALUE;
        float maxDrown;
        boolean alive = true;
        private boolean wasGrounded = true;

        void see(Unit unit, Building[] turrets){
            if(!unit.isAdded() || unit.dead){
                alive = false;
                return;
            }
            boolean grounded = unit.isGrounded();
            if(!grounded){
                airTicks++;
                if(wasGrounded) takeoffs++;
            }
            wasGrounded = grounded;
            if(grounded && onDeep(unit)) groundedOnDeep++;
            maxDrown = Math.max(maxDrown, unit.drownTime);
            if(turrets == null) return;
            for(Building b : turrets){
                if(grounded) walked = Math.min(walked, unit.dst(b));
                else flew = Math.min(flew, unit.dst(b));
            }
        }

        float closest(){
            return Math.min(walked, flew);
        }

        @Override
        public String toString(){
            return "взлётов=" + takeoffs + " в воздухе=" + airTicks + " пешком ближе всего=" + num(walked)
                + " в полёте=" + num(flew) + " на глубине пешком=" + groundedOnDeep + " тонул=" + maxDrown
                + " жив=" + alive;
        }

        private static String num(float value){
            return value == Float.MAX_VALUE ? "-" : String.valueOf((int)value);
        }
    }

    private Watch watch(Unit unit, Building[] turrets, int ticks){
        Watch w = new Watch();
        watch(w, unit, turrets, ticks);
        return w;
    }

    private void watch(Watch w, Unit unit, Building[] turrets, int ticks){
        for(int t = 0; t < ticks && w.alive; t++){
            if(turrets != null && t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            w.see(unit, turrets);
        }
    }

    /** Полоса воды поперёк всей карты: слева направо тайлы [40, 40 + width). */
    private static Cons<Tiles> water(int width){
        return tiles -> {
            for(int x = 40; x < 40 + width; x++){
                for(int y = 0; y < 70; y++) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
            }
        };
    }

    // --- сами проверки ---

    /** Стена с проходом под огнём пяти двоек: пешком - только через проход, а по воздуху есть обход. */
    private void overTurrets(UnitType type, String name){
        Building[] turrets = squads.chokeMap(false);
        Building core = squads.core();
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(type, 100, 35);
        Watch plain = watch(unit, turrets, 2400);
        rig.ok(name + ": пока полёт закрыт, идёт пешком через проход под огнём",
            plain.airTicks == 0 && plain.closest() < duoRange * 0.8f, plain, where(unit));

        turrets = squads.chokeMap(false);
        core = squads.core();
        squads.unlock(Tactic.novaFlight);
        unit = squads.spawn(type, 100, 35);
        Watch smart = watch(unit, turrets, 2400);
        rig.ok(name + ": перелетает и держится от турелей заметно дальше",
            smart.alive && smart.airTicks > 120 && smart.closest() > plain.closest() + 40f, smart, where(unit));
        rig.ok(name + ": садится у ядра, где уже может стрелять, и больше не скачет",
            unit.isGrounded() && unit.within(core, unit.range() + core.block.size * tilesize / 2f + 16f)
                && smart.takeoffs <= 2, smart, where(unit), (int)unit.dst(core), (int)unit.range());
    }

    private void overWater(int width, String name){
        rig.map(150, 70, water(width));
        Building core = squads.core();
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.nova, 40 + width + 25, 35);
        Watch plain = watch(unit, null, 1500);
        rig.ok(name + ": без полёта нова остаётся на своём берегу",
            plain.alive && plain.airTicks == 0 && unit.x > (40 + width - 1) * tilesize, plain, where(unit));

        rig.map(150, 70, water(width));
        core = squads.core();
        squads.unlock(Tactic.novaFlight);
        unit = squads.spawn(UnitTypes.nova, 40 + width + 25, 35);
        Watch smart = watch(unit, null, 1800);
        rig.ok(name + ": с полётом перебирается, не окунувшись", smart.alive && smart.airTicks > 0
            && smart.maxDrown == 0f && smart.groundedOnDeep == 0 && unit.x < 40 * tilesize, smart, where(unit));
        rig.ok(name + ": и доходит до ядра пешком", unit.isGrounded()
            && unit.within(core, unit.range() + core.block.size * tilesize / 2f + 16f), smart, where(unit));
    }

    private void nearCore(){
        rig.map(100, 60);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        //двойка прикрывает ядро: рядом с ним взлетать всё равно нельзя - пора стрелять
        Building[] turrets = {rig.turret(Blocks.duo, 14, 14, Items.copper)};
        turrets[0].maxHealth = turrets[0].health = 1e9f;
        Unit unit = squads.spawn(UnitTypes.nova, 24, 12);
        Watch w = watch(unit, turrets, 600);
        rig.ok("у самого ядра не взлетает", w.alive && w.airTicks == 0, w, where(unit));
    }

    private void calmRoad(){
        rig.map(150, 70);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit unit = squads.spawn(UnitTypes.nova, 120, 40);
        Watch w = watch(unit, null, 900);
        rig.ok("без турелей и преград идёт пешком", w.alive && w.airTicks == 0 && unit.x < 110 * tilesize,
            w, where(unit));
    }

    private void escort(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit quasar = squads.spawn(UnitTypes.quasar, 100, 35), nova = squads.spawn(UnitTypes.nova, 104, 35);
        Watch big = new Watch(), small = new Watch();
        float worst = 0f;
        int together = 0;
        for(int t = 0; t < 2400; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            big.see(quasar, turrets);
            small.see(nova, turrets);
            if(!quasar.isGrounded() && !nova.isGrounded()){
                together++;
                worst = Math.max(worst, nova.dst(quasar));
            }
        }
        rig.ok("саппорт взлетает вместе с опекаемым", big.airTicks > 0 && together > big.airTicks / 2,
            "квазар", big, "нова", small, "вместе", together);
        rig.ok("и не отстаёт от него в полёте", worst > 0f && worst < 160f, (int)worst);
        rig.ok("опекаемый сел - саппорт долетает до него, а не бредёт в обход под огнём",
            small.walked > duoRange * 0.8f && small.takeoffs <= 2, small);
        rig.ok("оба сели и живы", big.alive && small.alive && quasar.isGrounded() && nova.isGrounded(),
            where(quasar), where(nova), (int)nova.dst(quasar));
    }

    /** Опекаемый уже по ту сторону стены, а саппорт ещё нет: пешком к нему - только под турелями. */
    private void escortBehindWall(){
        Building[] turrets = squads.chokeMap(false);
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit quasar = squads.spawn(UnitTypes.quasar, 40, 12), nova = squads.spawn(UnitTypes.nova, 76, 22);
        Watch w = new Watch();
        boolean anchored = false;
        for(int t = 0; t < 1500; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            w.see(nova, turrets);
            if(nova.controller() instanceof RampantGroundAI g && g.member().anchor() == quasar) anchored = true;
        }
        rig.ok("отставший за стеной саппорт перелетает к опекаемому, а не идёт через проход", anchored && w.alive
            && w.airTicks > 0 && w.walked > duoRange * 0.8f && nova.isGrounded() && nova.dst(quasar) < 80f,
            anchored, w, where(nova), where(quasar), (int)nova.dst(quasar));
    }

    /** Колонна нов с большими промежутками: копится и перелетает, никто не застревает в ожидании. */
    private void column(){
        Building[] turrets = squads.chokeMap(false);
        Building core = squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit[] novas = new Unit[6];
        Watch[] watches = new Watch[novas.length];
        for(int i = 0; i < novas.length; i++){
            novas[i] = squads.spawn(UnitTypes.nova, 92 + i * 7, 35);
            watches[i] = new Watch();
        }
        int gathered = 0;
        for(int t = 0; t < 3600; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(turrets);
            squads.tick();
            for(int i = 0; i < novas.length; i++){
                watches[i].see(novas[i], turrets);
                if(SquadTests.holding(novas[i])) gathered++;
            }
        }
        int flew = 0, arrived = 0, hops = 0;
        float walked = Float.MAX_VALUE;
        for(int i = 0; i < novas.length; i++){
            if(watches[i].airTicks > 0) flew++;
            if(novas[i].isGrounded() && novas[i].dst(core) < 240f) arrived++;
            hops = Math.max(hops, watches[i].takeoffs);
            walked = Math.min(walked, watches[i].walked);
        }
        StringBuilder spots = new StringBuilder();
        for(Unit nova : novas) spots.append(' ').append(where(nova));
        rig.ok("колонна нов вся перелетает оборону и доходит до ядра", flew == 6 && arrived == 6 && hops <= 2
            && walked > duoRange * 0.8f, "взлетели", flew, "дошли", arrived, "взлётов у одной", hops,
            "пешком ближе всего", (int)walked, "тиков ожидания", gathered, spots);
    }

    /** Отряд нов над морем встречает сильных юнитов игрока и отходит: висеть над водой он не должен. */
    private void retreatOverWater(){
        rig.map(150, 70, water(16));
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit[] novas = new Unit[6];
        for(int i = 0; i < novas.length; i++){
            novas[i] = UnitTypes.nova.spawn(Team.crux, (70 + i % 3 * 2) * tilesize, (33 + i / 3 * 2) * tilesize);
            novas[i].maxHealth = novas[i].health = 1e4f;
        }
        for(int t = 0; t < 900 && !(onDeep(novas[0]) && novas[0].tileX() <= 50); t++) squads.tick();
        for(int i = 0; i < 3; i++){
            Unit foe = UnitTypes.fortress.spawn(Team.sharded, 30 * tilesize, (30 + i * 5) * tilesize);
            foe.maxHealth = foe.health = 1e9f;
        }
        squads.ticks(40);
        for(Unit nova : novas) nova.health -= nova.health * 0.15f;
        boolean fled = false, sank = false;
        int[] still = new int[novas.length];
        int longest = 0;
        for(int t = 0; t < 900; t++){
            squads.tick();
            for(int i = 0; i < novas.length; i++){
                Unit nova = novas[i];
                if(!nova.isAdded() || nova.drownTime > 0f) sank = true;
                if(nova.controller() instanceof RampantGroundAI g && g.fleeing()) fled = true;
                still[i] = onDeep(nova) && !nova.isGrounded() && nova.vel.len() < 0.05f ? still[i] + 1 : 0;
                longest = Math.max(longest, still[i]);
            }
        }
        rig.ok("отступая над морем, не тонут и не повисают над водой", fled && !sank && longest < 120,
            "отступали", fled, "тонули", sank, "висели подряд", longest);
    }

    /** Ждём, пока нова окажется над серединой моря, и выключаем мод. */
    private void switchedOffOverWater(){
        rig.map(150, 70, water(16));
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit unit = squads.spawn(UnitTypes.nova, 80, 35);
        Watch w = new Watch();
        for(int t = 0; t < 1200 && !(onDeep(unit) && unit.tileX() <= 49); t++){
            squads.tick();
            w.see(unit, null);
        }
        boolean over = onDeep(unit) && !unit.isGrounded();
        Core.settings.put(Brain.setEnabled, false);
        watch(w, unit, null, 900);
        rig.ok("выключили мод над морем - долетает до суши и не тонет", over && w.alive && w.maxDrown == 0f
            && w.groundedOnDeep == 0 && unit.isGrounded() && !onDeep(unit), over, w, where(unit));
        Core.settings.put(Brain.setEnabled, true);
    }

    /** То же, но выключаем у самого начала моря: тянуть назад или вперёд - решает сама нова. */
    private void switchedOffEarly(){
        rig.map(150, 70, water(16));
        squads.core();
        squads.unlock(Tactic.novaFlight);
        Unit unit = squads.spawn(UnitTypes.nova, 80, 35);
        Watch w = new Watch();
        for(int t = 0; t < 1200 && !(onDeep(unit) && !unit.isGrounded()); t++){
            squads.tick();
            w.see(unit, null);
        }
        boolean over = onDeep(unit);
        Core.settings.put(Brain.setEnabled, false);
        watch(w, unit, null, 900);
        rig.ok("и от самого берега тоже", over && w.alive && w.maxDrown == 0f && w.groundedOnDeep == 0
            && unit.isGrounded() && !onDeep(unit), over, w, where(unit));
        Core.settings.put(Brain.setEnabled, true);
    }
}
