package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.io.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Этап 6д: «мозг» - настроения, очки директора, выученные цены, потолок ума и память о потерях в дорогах.
 * Директор включён только здесь: остальные наборы проверяют тактики сами по себе. Карты и приёмы берутся
 * из соседних наборов, чтобы проверялась именно разница, которую вносит «мозг».
 */
public class BrainTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    private final PincerTests pincers;
    private final RaidTests raids;
    private final TransportTests transport;
    private final RetreatTests retreat;

    public BrainTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
        help = new SquadTests(rig);
        pincers = new PincerTests(rig);
        raids = new RaidTests(rig);
        transport = new TransportTests(rig);
        retreat = new RetreatTests(rig);
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        defaults();
        brain.routes.setExecutor(Runnable::run);
        try{
            running();
            income();
            moodCalendar(false);
            moodCalendar(true);
            mindCap();
            memoryRoads();
            pincerPrice();
            pincerAbandoned();
            pincerOutcome();
            raidPrice();
            raidAbandoned();
            raidCooldown();
            airlift();
            oneTicket();
            patience();
            nerve();
        }finally{
            brain.routes.setExecutor(null);
            defaults();
            Core.settings.put(Director.setMoods, false);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private static void defaults(){
        Core.settings.put(Experience.setDebugXp, -1);
        Core.settings.put(Experience.setAllTactics, false);
        Core.settings.put(Experience.setMindCap, MindRules.unlimited);
        Core.settings.put(Director.setMoods, true);
    }

    private DirectorBook book(){
        return brain.director.book();
    }

    /** Ставит настроение надолго и очки волн. Звать после загрузки карты: она начинает чистую книгу. */
    private void mood(Mood mood, float points){
        book().mood = mood;
        book().wavesLeft = 100;
        book().setPoints(Team.crux.id, points);
    }

    private float points(){
        return book().points(Team.crux.id);
    }

    /** Доход по времени за проверку успевает добавить долю очка - не больше. */
    private boolean about(float expected){
        return points() >= expected - 0.01f && points() <= expected + 0.4f;
    }

    private static boolean near(float a, float b){
        return Math.abs(a - b) < 0.01f;
    }

    private int withRole(Squad.Role role){
        return brain.squads.list().count(s -> s.role() == role);
    }

    // --- сам директор ---

    private void running(){
        rig.map(100, 70);
        help.unlock(Tactic.groundAvoid);
        rig.step(2);
        Director director = brain.director;
        rig.ok("пока враг не научился копиться, директор молчит", !director.running() && director.free()
            && director.mood() == Mood.attack && director.allows(Maneuver.pincers, Team.crux));
        help.unlock(Tactic.rally);
        rig.step(2);
        rig.ok("с умением копиться директор работает", director.running() && !director.free());
        state.rules.waves = false;
        rig.step(2);
        rig.ok("на карте без волн директора нет", !director.running());
        state.rules.waves = true;
        Core.settings.put(Director.setMoods, false);
        mood(Mood.calm, 0f);
        rig.step(2);
        rig.ok("выключенный настройкой он ничего не запрещает", !director.running() && director.mood() == Mood.attack
            && director.allows(Maneuver.raid, Team.crux));
        Core.settings.put(Director.setMoods, true);
        rig.step(2);
        rig.ok("включили обратно - затишье снова действует", director.running() && director.mood() == Mood.calm
            && !director.allows(Maneuver.raid, Team.crux));
        Core.settings.put(Brain.setEnabled, false);
        rig.step(2);
        rig.ok("с выключенным ИИ директора тоже нет", !director.running());
        Core.settings.put(Brain.setEnabled, true);
    }

    private void income(){
        rig.map(100, 70);
        help.unlock(Tactic.rally);
        rig.step(30);
        rig.ok("партия начинается обычной атакой с запасом очков",
            brain.director.mood() == Mood.attack && near(points(), DirectorRules.startPoints), brain.director.mood(), points());
        book().setLearned(Maneuver.pincers, 1.5f);
        //настоящее событие игры: заодно проверяется, что мод на него подписан
        logic.runWave();
        rig.ok("за волну +2 очка", near(points(), 6f) && book().wavesLeft == 1, points(), book().wavesLeft);
        rig.ok("и выученное понемногу забывается", near(book().learned(Maneuver.pincers), 1.45f),
            book().learned(Maneuver.pincers));
        rig.step(3600);
        rig.ok("за минуту игры ещё +1", near(points(), 7f), points());

        Rules copy = JsonIO.read(Rules.class, JsonIO.write(state.rules));
        String saved = copy.tags.get(Director.tagBook, "");
        brain.director.reset();
        rig.step(1);
        rig.ok("память директора переживает сохранение", !saved.isEmpty() && near(points(), 7f) && book().wavesLeft == 1
            && near(book().learned(Maneuver.pincers), 1.45f), saved);

        logic.runWave();
        Mood next = book().mood;
        rig.ok("срок вышел - настроение сменилось", next != Mood.attack && book().wavesLeft >= 1, next, book().wavesLeft);
        rig.ok("без налётов и до десятой волны - только затишье или осада",
            next == Mood.calm || next == Mood.siege, next);
        rig.ok("доход идёт уже по новому настроению", near(points(), 7f + DirectorRules.waveIncome * next.income), points());
    }

    private void moodCalendar(boolean merciless){
        rig.map(100, 70);
        help.unlock(Tactic.bait);
        Core.settings.put(Experience.setAllTactics, merciless);
        rig.step(30);
        if(merciless){
            mood(Mood.calm, 5f);
            rig.step(1);
            rig.ok("в беспощадном режиме затишье не действует, а манёвры бесплатны", brain.director.mood() == Mood.attack
                && brain.director.free());
            float before = points();
            brain.director.pay(Maneuver.raid, Team.crux);
            rig.ok("и очки за них не списываются", near(points(), before), points());
            book().wavesLeft = 1;
        }
        ObjectSet<Mood> seen = new ObjectSet<>();
        boolean early = false, noRest = false;
        Mood previous = book().mood;
        for(int i = 0; i < 80; i++){
            logic.runWave();
            Mood now = book().mood;
            if(now == previous) continue;
            seen.add(now);
            early |= now == Mood.onslaught && state.wave < DirectorRules.onslaughtWave;
            noRest |= previous == Mood.onslaught && now != Mood.calm;
            previous = now;
        }
        if(merciless){
            rig.ok("за 80 волн беспощадного режима затишья не было ни разу", !seen.contains(Mood.calm) && seen.size >= 3, seen);
        }else{
            rig.ok("за 80 волн побывали все настроения", seen.size == Mood.values().length, seen);
            rig.ok("натиск не приходит раньше срока, а после него всегда затишье", !early && !noRest, early, noRest);
        }
        Core.settings.put(Experience.setAllTactics, false);
    }

    private void mindCap(){
        rig.map(100, 70);
        state.rules.tags.put(Experience.tagXp, "2000");
        Core.settings.put(Experience.setMindCap, 0);
        rig.step(2);
        rig.ok("новобранцы умеют только копиться и обходить турели",
            brain.uses(Tactic.rally) && !brain.uses(Tactic.support) && !brain.uses(Tactic.pincers),
            brain.experience.current());
        rig.ok("а накопленный опыт цел", near(brain.experience.stored(), 2000f), brain.experience.stored());
        Core.settings.put(Experience.setMindCap, 2);
        rig.step(2);
        rig.ok("ветераны уже возят десант, но клещей не знают",
            brain.uses(Tactic.transport) && !brain.uses(Tactic.pincers));
        Core.settings.put(Experience.setMindCap, 0);
        Core.settings.put(Experience.setAllTactics, true);
        rig.step(2);
        rig.ok("беспощадный режим потолок не слушает", brain.uses(Tactic.bait));
        Core.settings.put(Experience.setAllTactics, false);
        Core.settings.put(Experience.setDebugXp, 20);
        rig.step(2);
        rig.ok("отладочный ползунок тоже", brain.uses(Tactic.bait));
        Core.settings.put(Experience.setDebugXp, -1);
        rig.step(2);
        rig.ok("без них потолок снова действует", !brain.uses(Tactic.support));
        Core.settings.put(Experience.setMindCap, MindRules.unlimited);
        rig.step(2);
        rig.ok("сняли потолок - враг сразу умеет всё, до чего дорос", brain.uses(Tactic.bait));
    }

    // --- память о потерях ---

    private void memoryRoads(){
        int without = roadHeight(Tactic.callBreach);
        int with = roadHeight(Tactic.memory);
        rig.ok("пока память закрыта, дорога идёт коротким низом", without >= 0 && without < 40, without);
        rig.ok("с памятью - обходит верхом место, где полегли свои", with >= 60, with);
    }

    /** Та же карта, что у клещей, без турелей. @return самая высокая клетка дороги вдоль блока */
    private int roadHeight(Tactic tactic){
        pincers.map(tactic, true, false);
        Unit scout = help.spawn(UnitTypes.dagger, 130, 26);
        rig.step(40);
        Intel intel = brain.intel(Team.crux);
        if(intel == null) return -1;
        //память кладём прямо в слой: полосой поперёк всего нижнего прохода
        for(int y = 0; y < 24; y += IntelGrid.cellTiles){
            for(int x = 56; x < 76; x += IntelGrid.cellTiles){
                intel.grid.deaths[intel.grid.index(x * tilesize, y * tilesize)] = 500f;
            }
        }
        rig.step(300);
        if(!(scout.controller() instanceof Routes.Routed routed) || routed.routeSlot() == null) return -1;
        RouteField field = routed.routeSlot().field();
        if(field == null) return -1;
        int[] path = new int[2000];
        int count = field.trace(scout.tileX() + scout.tileY() * field.width, path);
        int highest = 0;
        for(int i = 0; i < count; i++){
            int x = path[i] % field.width, y = path[i] / field.width;
            if(x >= 40 && x < 90) highest = Math.max(highest, y);
        }
        return count == 0 ? -1 : highest;
    }

    // --- клещи ---

    private void pincerPrice(){
        pincers.map(Tactic.pincers, true, true);
        pincers.mixed();
        Pincers.Plan plan = pincers.await(900);
        rig.ok("клещи берутся со стартовых очков и стоят все четыре", plan != null && about(0f), plan != null, points());

        pincers.map(Tactic.pincers, true, true);
        mood(Mood.attack, 0f);
        pincers.mixed();
        rig.ok("без очков клещи даже не затеваются", !pincersTried(900), points());

        pincers.map(Tactic.pincers, true, true);
        mood(Mood.calm, 12f);
        pincers.mixed();
        rig.ok("в затишье их не затевают и с полным запасом", !pincersTried(900));

        Core.settings.put(Director.setMoods, false);
        pincers.map(Tactic.pincers, true, true);
        mood(Mood.calm, 0f);
        pincers.mixed();
        rig.ok("с выключенными настроениями очки не нужны", pincers.await(900) != null);
        Core.settings.put(Director.setMoods, true);

        pincers.map(Tactic.pincers, true, true);
        Core.settings.put(Experience.setAllTactics, true);
        //очков нет совсем: льгота обязана пропускать и без них
        mood(Mood.calm, 0f);
        pincers.mixed();
        plan = pincers.await(900);
        rig.ok("в беспощадном режиме клещи бесплатны даже среди затишья и с пустым счётом", plan != null && about(0f),
            plan != null, points());
        Core.settings.put(Experience.setAllTactics, false);
    }

    /** @return заводили ли клещи хоть на один тик. Начатый и брошенный план тоже вреден: отряд на это время занят */
    private boolean pincersTried(int ticks){
        boolean tried = false;
        for(int i = 0; i < ticks; i++){
            pincers.run(1);
            tried |= brain.squads.pincers.plans().size > 0;
        }
        return tried;
    }

    private void pincerAbandoned(){
        pincers.map(Tactic.pincers, true, true);
        Seq<Unit> units = pincers.mixed();
        boolean asked = false;
        for(int i = 0; i < 900 && !asked; i++){
            pincers.run(1);
            asked = brain.squads.pincers.plans().size > 0;
        }
        boolean forming = asked && pincers.active() == null;
        mood(Mood.calm, 12f);
        pincers.run(40);
        Squad squad = SquadTests.squadOf(units.first());
        rig.ok("настроение сменилось, пока считали обход, - клещи отменены, отряд цел", forming
            && brain.squads.pincers.plans().isEmpty() && withRole(Squad.Role.flank) == 0 && withRole(Squad.Role.decoy) == 0
            && units.count(u -> SquadTests.squadOf(u) == squad) == units.size && near(points(), 12f), forming, points());
        mood(Mood.attack, 12f);
        rig.ok("а когда снова можно - тот же отряд берут в клещи", pincers.await(900) != null);
    }

    private void pincerOutcome(){
        pincers.map(Tactic.pincers, true, true);
        pincers.mixed();
        if(pincers.await(900) == null){
            rig.ok("клещи для проверки удачи начались", false);
            return;
        }
        int ended = -1;
        for(int i = 0; i < 7000 && ended < 0; i++){
            pincers.run(1);
            if(pincers.active() == null) ended = i;
        }
        rig.ok("обход дошёл - клещи впредь дешевле",
            ended >= 0 && near(book().learned(Maneuver.pincers), DirectorRules.successFactor),
            ended, book().learned(Maneuver.pincers));

        pincers.map(Tactic.pincers, true, true);
        pincers.mixed();
        Pincers.Plan plan = pincers.await(900);
        if(plan == null){
            rig.ok("клещи для проверки провала начались", false);
            return;
        }
        for(Unit unit : PincerTests.unitsOf(plan.flank())) unit.remove();
        pincers.run(40);
        rig.ok("обход перебили по дороге - впредь дороже", brain.squads.pincers.plans().isEmpty()
            && near(book().learned(Maneuver.pincers), DirectorRules.failureFactor), book().learned(Maneuver.pincers));
    }

    // --- налёты ---

    private void raidPrice(){
        raids.map(Tactic.sabotage);
        mood(Mood.attack, 0f);
        raids.dry(30, 74);
        raids.horde(UnitTypes.dagger, 6);
        boolean tried = false;
        for(int i = 0; i < 900; i++){
            raids.tick(i);
            tried |= brain.squads.raids.plans().size > 0;
        }
        rig.ok("без очков налёт даже не затевается", !tried, points());

        raids.map(Tactic.sabotage);
        Building[] empty = raids.dry(30, 74);
        raids.horde(UnitTypes.dagger, 6);
        Raids.Plan plan = raids.await(900);
        rig.ok("налёт берётся со стартовых очков и стоит три", plan != null && about(1f), plan != null, points());
        int ended = -1;
        for(int i = 0; i < 6000 && ended < 0; i++){
            raids.tick(i);
            if(raids.active() == null) ended = i;
        }
        rig.ok("турели разгромлены - налёты впредь дешевле", ended >= 0 && RaidTests.destroyed(empty) > 0
            && near(book().learned(Maneuver.raid), DirectorRules.successFactor),
            ended, RaidTests.destroyed(empty), book().learned(Maneuver.raid));

        raids.map(Tactic.sabotage);
        raids.dry(30, 74);
        raids.horde(UnitTypes.dagger, 6);
        plan = raids.await(900);
        if(plan == null){
            rig.ok("налёт для проверки провала начался", false);
            return;
        }
        for(Unit unit : RaidTests.unitsOf(plan.squad())) unit.remove();
        raids.run(40);
        rig.ok("налётчиков перебили ни с чем - впредь дороже", brain.squads.raids.plans().isEmpty()
            && near(book().learned(Maneuver.raid), DirectorRules.failureFactor), book().learned(Maneuver.raid));
    }

    private void raidAbandoned(){
        raids.map(Tactic.sabotage);
        raids.dry(30, 74);
        Seq<Unit> units = raids.horde(UnitTypes.dagger, 6);
        boolean asked = false;
        for(int i = 0; i < 900 && !asked; i++){
            raids.tick(i);
            asked = brain.squads.raids.plans().size > 0;
        }
        boolean forming = asked && raids.active() == null;
        mood(Mood.calm, 12f);
        raids.run(40);
        Squad squad = SquadTests.squadOf(units.first());
        rig.ok("настроение сменилось, пока считали дорогу, - налёт отменён, отряд цел", forming
            && brain.squads.raids.plans().isEmpty() && withRole(Squad.Role.raid) == 0
            && units.count(u -> SquadTests.squadOf(u) == squad) == units.size && near(points(), 12f), forming, points());
        mood(Mood.attack, 12f);
        rig.ok("а когда снова можно - налёт всё-таки случается", raids.await(900) != null);
    }

    private void raidCooldown(){
        int usual = pauseAfterRaid(Mood.attack), hunting = pauseAfterRaid(Mood.raids);
        float full = RaidRules.cooldownTicks, half = full * Mood.raids.raidCooldown;
        rig.ok("в обычной атаке пауза между налётами полная", usual >= full - 20f && usual < full + 400f, usual);
        rig.ok("в настроении налётов - вдвое короче", hunting >= half - 20f && hunting < half + 400f, hunting);
    }

    /** Перебивает первый налёт и меряет, через сколько тиков свежая орава соберётся в следующий. */
    private int pauseAfterRaid(Mood mood){
        raids.map(Tactic.sabotage);
        mood(mood, 12f);
        raids.dry(30, 74);
        raids.horde(UnitTypes.dagger, 6);
        Raids.Plan plan = raids.await(900);
        if(plan == null) return -1;
        for(Unit unit : RaidTests.unitsOf(plan.squad())) unit.remove();
        //отряды обходятся раз в 15 тиков - за это время план и закроется
        raids.run(16);
        mood(mood, 12f);
        raids.horde(UnitTypes.dagger, 6);
        for(int i = 0; i < 4000; i++){
            raids.tick(i);
            if(raids.active() != null) return i;
        }
        return -1;
    }

    // --- десант ---

    private void airlift(){
        transport.open(200, 60);
        mood(Mood.attack, 0f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        help.spawn(UnitTypes.atrax, 170, 34);
        boolean chased = false, lifted = false;
        for(int i = 0; i < 900; i++){
            help.tick();
            chased |= pickOf(mega) != null;
            lifted |= TransportTests.aboard(mega) > 0;
        }
        rig.ok("без очков носитель даже не летит за пассажиром", !chased && !lifted, chased, lifted, points());

        transport.open(200, 60);
        mega = help.spawn(UnitTypes.mega, 180, 30);
        help.spawn(UnitTypes.dagger, 181, 30);
        help.spawn(UnitTypes.atrax, 170, 34);
        int took = transport.until(mega, 2, 1500);
        rig.ok("рейс стоит одно очко, сколько бы пассажиров ни взяли", took >= 0
            && about(DirectorRules.startPoints - 1f), took, points());
        int out = transport.until(mega, 0, 3000);
        rig.ok("груз довезён - десант впредь дешевле",
            out >= 0 && near(book().learned(Maneuver.drop), DirectorRules.successFactor),
            out, book().learned(Maneuver.drop));

        Unit shot = loadedMega(false);
        if(shot != null){
            shot.kill();
            for(int i = 0; i < 600 && shot.isAdded(); i++) help.tick();
            help.ticks(5);
            rig.ok("носителя сбили с грузом - впредь дороже",
                near(book().learned(Maneuver.drop), DirectorRules.failureFactor), book().learned(Maneuver.drop));
        }

        //пассажиров двое: высадка идёт по одному, и подбитый носитель несколько тиков летит с грузом
        Unit hurt = loadedMega(true);
        if(hurt != null){
            hurt.maxHealth = hurt.type.health;
            hurt.health = hurt.maxHealth * 0.3f;
            int dropped = transport.until(hurt, 0, 1800);
            rig.ok("подбитый высаживает груз раньше - это тоже провал, и засчитывается он один раз",
                dropped >= 0 && near(book().learned(Maneuver.drop), DirectorRules.failureFactor),
                dropped, book().learned(Maneuver.drop));
        }
    }

    /** @return мега с пауком (а если two - ещё и с кинжалом) на борту или null, если не набрала */
    private Unit loadedMega(boolean two){
        transport.open(200, 60);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        if(two) help.spawn(UnitTypes.dagger, 181, 30);
        help.spawn(UnitTypes.atrax, 170, 34);
        boolean loaded = transport.until(mega, two ? 2 : 1, 1500) >= 0;
        rig.ok("мега с грузом для проверки провала", loaded);
        return loaded ? mega : null;
    }

    /** Очков на один рейс, а носителей двое: оба погонятся за пассажирами, поднимет только один. */
    private void oneTicket(){
        transport.open(220, 90);
        mood(Mood.attack, 1f);
        Unit first = help.spawn(UnitTypes.mega, 200, 20), second = help.spawn(UnitTypes.mega, 200, 70);
        help.spawn(UnitTypes.atrax, 180, 20);
        help.spawn(UnitTypes.atrax, 180, 70);
        boolean one = false, two = false, both = false;
        for(int i = 0; i < 900; i++){
            help.tick();
            boolean a = TransportTests.aboard(first) > 0, b = TransportTests.aboard(second) > 0;
            one |= a;
            two |= b;
            both |= pickOf(first) != null && pickOf(second) != null;
        }
        rig.ok("на последнее очко поднимается только один из двух носителей", one != two, one, two, "гнались оба", both);
    }

    private static Unit pickOf(Unit carrier){
        return carrier.controller() instanceof RampantFlyingAI f ? f.transport().pick() : null;
    }

    // --- настроение и отряды ---

    private void patience(){
        int siege = rallyWait(Mood.siege), onslaught = rallyWait(Mood.onslaught);
        float long_ = SquadRules.rallyTimeout * Mood.siege.patience;
        float short_ = SquadRules.rallyTimeout * Mood.onslaught.patience;
        rig.ok("в осаде отставших ждут в полтора раза дольше", siege > long_ - 90f && siege <= long_ + 30f, siege);
        rig.ok("в натиске - вдвое меньше обычного", onslaught > short_ - 90f && onslaught <= short_ + 30f, onslaught);
    }

    /** Отряд, половина которого застряла. @return сколько тиков копился до удара; -1 - не ударил */
    private int rallyWait(Mood mood){
        Building[] turrets = help.chokeMap(true);
        help.core();
        help.unlock(Tactic.rally);
        mood(mood, 0f);
        Unit leader = help.stuckSquad().first();
        if(help.awaitGather(leader, turrets) < 0) return -1;
        Squad squad = SquadTests.squadOf(leader);
        int waited = 0;
        while(squad.state() == Squad.State.gather && waited < 2500){
            if(waited % 60 == 0) SquadTests.keepLoaded(turrets);
            help.tick();
            waited++;
        }
        return squad.state() == Squad.State.assault ? waited : -1;
    }

    private void nerve(){
        rig.ok("в обычной атаке потерю четверти отряд ещё терпит", !flees(Mood.attack, 0.25f));
        rig.ok("в осаде своих берегут и уже отходят", flees(Mood.siege, 0.25f));
        rig.ok("в обычной атаке после 35% потерь отходят", flees(Mood.attack, 0.35f));
        rig.ok("в натиске при тех же потерях лезут дальше", !flees(Mood.onslaught, 0.35f));
    }

    private boolean flees(Mood mood, float share){
        Building[] turrets = help.chokeMap(false);
        help.core();
        help.unlock(Tactic.retreat);
        mood(mood, 0f);
        Seq<Unit> units = retreat.group(UnitTypes.dagger, 6, 64, 33, 1e5f);
        retreat.run(60, turrets);
        Squad.State before = RetreatTests.stateOf(units.first());
        if(before == null || before == Squad.State.retreat){
            rig.ok("отряд для проверки отхода идёт под огнём (" + mood + ")", false, before);
        }
        RetreatTests.wound(units, share);
        return retreat.await(units.first(), Squad.State.retreat, 90, turrets) >= 0;
    }
}
