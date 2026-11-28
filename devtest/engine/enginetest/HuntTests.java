package enginetest;

import arc.*;
import arc.func.*;
import arc.math.geom.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Охота на юнит игрока: быстрые летуны ловят его там, где его не достают турели. */
public class HuntTests{
    /** Здоровье добычи: при большем потери от мелких пуль растворились бы в точности float. */
    private static final float preyHealth = 100000f;
    /** Сюда добыча от обычной дороги волны к ядру не дотягивается: просто так по ней не стреляют. */
    private static final int preyX = 150, preyY = 40, flockX = 150, flockY = 95;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private final Seq<Player> players = new Seq<>();
    private final Seq<Building> turrets = new Seq<>();
    /** Кого держим на месте. Юнит стенда сам никуда не летит, но пули его толкают. */
    private final Seq<Unit> pinned = new Seq<>();
    private final FloatSeq pins = new FloatSeq();
    /** Кто всё время что-то строит рядом с собой. */
    private final Seq<Unit> builders = new Seq<>();
    private int clock;

    public HuntTests(Rig rig){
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
            catches();
            underCover();
            cover();
            dropping();
            cutOff();
            switching();
            unfit();
            ownTurret();
            loneFirst();
            builderSooner();
            builderFirst();
        }finally{
            clear();
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private void clear(){
        for(Player player : players) player.remove();
        players.clear();
        turrets.clear();
        pinned.clear();
        pins.clear();
        builders.clear();
    }

    private void begin(Tactic upTo){
        clear();
        clock = 0;
        rig.map(220, 120);
        squads.core();
        squads.unlock(upTo);
    }

    /** Кучка двоек: под ними опасно и летунам. */
    private void battery(int tx, int ty){
        for(int i = 0; i < 4; i++){
            Building duo = rig.turret(Blocks.duo, tx, ty - 3 + i * 2, Items.copper);
            duo.maxHealth = duo.health = 1e9f;
            turrets.add(duo);
        }
    }

    private Player player(UnitType type, int tx, int ty){
        Player player = Player.create();
        player.name = "добыча " + players.size;
        player.team(Team.sharded);
        player.add();
        Unit unit = type.create(Team.sharded);
        unit.set(tx * tilesize, ty * tilesize);
        unit.maxHealth = unit.health = preyHealth;
        unit.add();
        player.unit(unit);
        players.add(player);
        pin(unit);
        return player;
    }

    private void pin(Unit unit){
        pinned.add(unit);
        pins.add(unit.x, unit.y);
    }

    private void unpin(Unit unit){
        int at = pinned.indexOf(unit, true);
        if(at < 0) return;
        pinned.remove(at);
        pins.removeRange(at * 2, at * 2 + 1);
    }

    private void move(Unit unit, int tx, int ty){
        unpin(unit);
        unit.set(tx * tilesize, ty * tilesize);
        unit.vel.setZero();
        pin(unit);
    }

    private Seq<Unit> flock(UnitType type, int count, int tx, int ty){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++) units.add(squads.spawn(type, tx + i * 3, ty + i % 2 * 2));
        return units;
    }

    private void hold(){
        for(int i = 0; i < pinned.size; i++){
            Unit unit = pinned.get(i);
            unit.set(pins.get(i * 2), pins.get(i * 2 + 1));
            unit.vel.setZero();
        }
    }

    private void tick(){
        if(clock++ % 60 == 0) for(Building turret : turrets) Rig.fill(turret, Items.copper);
        for(Unit unit : builders){
            //в ядре пусто, так что план висит недостроенным; пропал - ставим снова
            if(!unit.isBuilding()){
                unit.addBuild(new BuildPlan(unit.tileX() + 3, unit.tileY(), 0, Blocks.titaniumWall));
            }
        }
        hold();
        squads.tick();
        hold();
    }

    private void ticks(int count){
        for(int i = 0; i < count; i++) tick();
    }

    /** @return через сколько тиков выполнилось условие, или -1 */
    private int until(int limit, Boolp done){
        for(int i = 0; i < limit; i++){
            if(done.get()) return i;
            tick();
        }
        return -1;
    }

    private Seq<Hunts.Hunt> hunts(){
        return brain.squads.hunts.list();
    }

    private int hunters(){
        int count = 0;
        for(Hunts.Hunt hunt : hunts()) count += hunt.hunters().size;
        return count;
    }

    private Unit hunter(int index){
        return hunts().first().hunters().get(index).unit();
    }

    private static float lost(Unit unit){
        return preyHealth - unit.health;
    }

    /** Игрок один в чистом поле: за ним идут и по нему попадают. Без тактики мимо него пролетают. */
    private void catches(){
        begin(Tactic.bait);
        Unit ignored = player(UnitTypes.alpha, preyX, preyY).unit();
        flock(UnitTypes.flare, 6, flockX, flockY);
        ticks(900);
        float without = lost(ignored);
        rig.ok("без тактики волна летит мимо юнита игрока", hunts().isEmpty() && without < 1f, without);

        begin(Tactic.hunt);
        Unit prey = player(UnitTypes.alpha, preyX, preyY).unit();
        Seq<Unit> flyers = flock(UnitTypes.flare, 6, flockX, flockY);
        int early = until((int)HuntRules.exposure - 15, () -> !hunts().isEmpty());
        rig.ok("сразу не бросаются: пролетающего мимо дыры не ловят", early < 0, early);
        int began = until(300, () -> !hunts().isEmpty());
        rig.ok("потом начинают охоту", began >= 0 && hunts().first().prey() == prey, began);
        if(began < 0) return;
        rig.ok("охотников не больше положенного, остальные заняты своим", hunters() == HuntRules.maxHunters, hunters());
        Unit first = hunter(0);
        rig.ok("охотник не состоит в отряде", SquadTests.squadOf(first) == null);
        ticks(600);
        float near = 0f;
        for(Hunts.Hunt hunt : hunts()){
            for(Member member : hunt.hunters()) near = Math.max(near, member.unit().dst(prey));
        }
        rig.ok("долетают и бьют", lost(prey) > 100f && near < 200f, (int)lost(prey), (int)near);

        int over = until((int)HuntRules.duration, () -> hunts().isEmpty());
        rig.ok("вечно не гоняются", over >= 0 && over + 600 > HuntRules.duration - 60f, over);
        ticks(30);
        int home = 0;
        for(Unit unit : flyers) if(SquadTests.squadOf(unit) != null) home++;
        rig.ok("после охоты все снова в отрядах", home == flyers.size, home);
    }

    /** Игрок вернулся под свои турели - охота окончена, и передышку ему дают. */
    private void underCover(){
        begin(Tactic.hunt);
        battery(190, 40);
        Unit prey = player(UnitTypes.alpha, preyX, preyY).unit();
        Seq<Unit> flyers = flock(UnitTypes.flare, 4, flockX, flockY);
        if(until(500, () -> !hunts().isEmpty()) < 0){
            rig.ok("охота перед возвращением под турели началась", false);
            return;
        }
        move(prey, 187, 40);
        int over = until(300, () -> hunts().isEmpty());
        rig.ok("под турелями охоту бросают", over >= 0 && over <= HuntRules.coverGrace + 45f, over);

        move(prey, preyX, preyY);
        for(int i = 0; i < flyers.size; i++) flyers.get(i).set((preyX + i * 3) * tilesize, (preyY + 30) * tilesize);
        int again = until((int)HuntRules.cooldown - 300, () -> !hunts().isEmpty());
        rig.ok("и сразу того же игрока снова не ловят", again < 0, again);

        //после передышки ставим летунов рядом: за это время они разлетелись
        ticks(300);
        for(int i = 0; i < flyers.size; i++) flyers.get(i).set((preyX + i * 3) * tilesize, (preyY + 30) * tilesize);
        int later = until(200, () -> !hunts().isEmpty());
        rig.ok("а после передышки - снова", later >= 0, later);
    }

    /** Кто не отходит от турелей, тому охота не грозит. */
    private void cover(){
        begin(Tactic.hunt);
        battery(preyX + 4, preyY);
        player(UnitTypes.alpha, preyX, preyY);
        flock(UnitTypes.flare, 4, flockX, flockY);
        int began = until(900, () -> !hunts().isEmpty());
        rig.ok("под прикрытием турелей игрока не ловят", began < 0, began);
    }

    /** Охотник под огнём или безнадёжно отставший из погони выходит, остальные продолжают. */
    private void dropping(){
        begin(Tactic.hunt);
        battery(200, 100);
        player(UnitTypes.alpha, preyX, preyY);
        flock(UnitTypes.flare, 4, flockX, flockY);
        if(until(500, () -> hunters() == 4) < 0){
            rig.ok("охота четверых началась", false, hunters());
            return;
        }
        ticks(30);
        Unit burnt = hunter(0);
        burnt.set(196 * tilesize, 100 * tilesize);
        pin(burnt);
        int out = until(300, () -> hunters() == 3);
        rig.ok("попавший под турели из охоты выходит, но не мгновенно",
            out >= HuntRules.burnGrace - 15f && out <= HuntRules.burnGrace + 45f, out);
        unpin(burnt);

        Unit far = hunter(0);
        far.set(10 * tilesize, 115 * tilesize);
        pin(far);
        int gone = until(120, () -> hunters() == 2);
        rig.ok("отставший далеко - тоже", gone >= 0 && gone <= 20, gone);
        unpin(far);

        hunter(0).kill();
        hunter(1).kill();
        int ended = until(60, () -> hunts().isEmpty());
        rig.ok("без охотников охоты нет", ended >= 0, ended);
    }

    /** Каждый второй заходит между добычей и её турелями, остальные идут прямо на неё. */
    private void cutOff(){
        begin(Tactic.hunt);
        battery(190, preyY);
        Unit prey = player(UnitTypes.alpha, preyX, preyY).unit();
        flock(UnitTypes.flare, 4, flockX, flockY);
        if(until(500, () -> hunters() == 4) < 0){
            rig.ok("охота для перехвата началась", false, hunters());
            return;
        }
        //оба - с дальней от турелей стороны
        Unit direct = hunter(0), blocker = hunter(1);
        direct.set(prey.x - 200f, prey.y);
        blocker.set(prey.x - 200f, prey.y);
        Vec2 chasing = aimOf(direct), cutting = aimOf(blocker);
        rig.ok("первый идёт прямо на добычу", chasing.dst(prey) < 1f, (int)chasing.dst(prey));
        rig.ok("второй метит между ней и турелями",
            cutting.x - prey.x > HuntRules.cutoffAhead - 10f && Math.abs(cutting.y - prey.y) < 16f,
            (int)(cutting.x - prey.x), (int)(cutting.y - prey.y));
        //уже со стороны турелей - пора сближаться
        blocker.set(prey.x + 60f, prey.y);
        Vec2 closing = aimOf(blocker);
        rig.ok("зайдя с той стороны, второй сближается", closing.dst(prey) < 1f, (int)closing.dst(prey));
    }

    private Vec2 aimOf(Unit hunter){
        return brain.squads.hunts.aim((SquadMember)hunter.controller(), hunter, new Vec2());
    }

    /** Игрок бросил юнит или тактику выключили - охотников отпускают. */
    private void switching(){
        begin(Tactic.hunt);
        Player player = player(UnitTypes.alpha, preyX, preyY);
        Seq<Unit> flyers = flock(UnitTypes.flare, 4, flockX, flockY);
        if(until(500, () -> !hunts().isEmpty()) < 0){
            rig.ok("охота перед сменой юнита началась", false);
            return;
        }
        unpin(player.unit());
        player.clearUnit();
        int dropped = until(60, () -> hunts().isEmpty());
        rig.ok("игрок бросил юнит - охота окончена", dropped >= 0 && dropped <= 20, dropped);

        begin(Tactic.hunt);
        player(UnitTypes.alpha, preyX, preyY);
        flyers = flock(UnitTypes.flare, 4, flockX, flockY);
        if(until(500, () -> !hunts().isEmpty()) < 0){
            rig.ok("охота перед выключением началась", false);
            return;
        }
        squads.unlock(Tactic.bait);
        int off = until(60, () -> hunts().isEmpty());
        ticks(30);
        int home = 0;
        for(Unit unit : flyers) if(SquadTests.squadOf(unit) != null) home++;
        rig.ok("выключенная тактика отпускает всех", off >= 0 && home == flyers.size, off, home);
    }

    /** Кого в охотники не берут. */
    private void unfit(){
        rig.ok("одиночка не охотится", !hunted(UnitTypes.alpha, UnitTypes.flare, 1));
        rig.ok("тихоходы не охотятся", !hunted(UnitTypes.alpha, UnitTypes.antumbra, 3));
        //по скорости и оружию mega годился бы: отсеивает его только трюм
        rig.ok("носильщики заняты перевозками", !hunted(UnitTypes.alpha, UnitTypes.mega, 3)
            && UnitTypes.mega.speed >= HuntRules.minSpeed && UnitTypes.mega.targetAir,
            UnitTypes.mega.speed, UnitTypes.mega.targetAir);
        rig.ok("кто не достаёт до летящих, за летящим не гонится", !hunted(UnitTypes.alpha, UnitTypes.horizon, 3));
        rig.ok("а за идущим по земле - гонится", hunted(UnitTypes.dagger, UnitTypes.horizon, 3));
    }

    private boolean hunted(UnitType prey, UnitType hunter, int count){
        begin(Tactic.hunt);
        player(prey, preyX, preyY);
        flock(hunter, count, preyX, preyY + 35);
        return until(400, () -> !hunts().isEmpty()) >= 0;
    }

    /** Игрок, управляющий турелью, - не добыча: ею самой занимаются обычным порядком. */
    private void ownTurret(){
        begin(Tactic.hunt);
        Building empty = rig.place(Blocks.duo, preyX, preyY, Team.sharded);
        Player player = Player.create();
        player.name = "в турели";
        player.team(Team.sharded);
        player.add();
        player.unit(((Turret.TurretBuild)empty).unit());
        players.add(player);
        flock(UnitTypes.flare, 4, preyX, preyY + 35);
        int began = until(400, () -> !hunts().isEmpty());
        rig.ok("за турелью с игроком не охотятся", began < 0 && player.unit() instanceof BlockUnitc, began);
    }

    /** Пока игрок строит, охоту на него начинают почти сразу. */
    private void builderSooner(){
        begin(Tactic.hunt);
        player(UnitTypes.alpha, preyX, preyY);
        flock(UnitTypes.flare, 6, flockX, flockY);
        int idle = until(500, () -> !hunts().isEmpty());

        begin(Tactic.hunt);
        Unit builder = player(UnitTypes.alpha, preyX, preyY).unit();
        builders.add(builder);
        flock(UnitTypes.flare, 6, flockX, flockY);
        int busy = until(500, () -> !hunts().isEmpty());
        rig.ok("за строящим бросаются раньше, чем за праздным", idle >= 0 && busy >= 0
            && busy < HuntRules.exposure - 15f && busy + 45 <= idle && builder.activelyBuilding(), idle, busy);
    }

    /** Из нескольких игроков первым ловят того, кто строит, даже если другой - одиночка. */
    private void builderFirst(){
        Unit plain = chosen(false);
        rig.ok("из тех же троих без стройки ловят одиночку", plain != null && plain == players.get(2).unit());
        Unit pick = chosen(true);
        rig.ok("первым ловят строящего, а не одиночку", pick != null && pick == players.get(0).unit());
    }

    /**
     * Двое рядом и одиночка. Летуны появляются, когда все трое давно без прикрытия: выбирать приходится из
     * всех сразу, и одним коротким ожиданием строящего это не объяснить.
     *
     * @param building строит ли первый из пары
     * @return кого стали ловить, или null
     */
    private Unit chosen(boolean building){
        begin(Tactic.hunt);
        Unit first = player(UnitTypes.alpha, preyX - 4, preyY + 20).unit();
        player(UnitTypes.alpha, preyX + 2, preyY + 20);
        player(UnitTypes.alpha, preyX, preyY);
        if(building) builders.add(first);
        ticks((int)HuntRules.exposure + 90);
        flock(UnitTypes.flare, 4, flockX, flockY);
        int began = until(500, () -> !hunts().isEmpty());
        return began < 0 ? null : hunts().first().prey();
    }

    /** Из нескольких игроков ловят одиночку, даже если пара ближе. */
    private void loneFirst(){
        begin(Tactic.hunt);
        player(UnitTypes.alpha, preyX - 4, preyY + 20);
        player(UnitTypes.alpha, preyX + 2, preyY + 20);
        Unit lone = player(UnitTypes.alpha, preyX, preyY).unit();
        flock(UnitTypes.flare, 4, flockX, flockY);
        int began = until(500, () -> !hunts().isEmpty());
        rig.ok("в первую очередь ловят одиночку", began >= 0 && hunts().size == 1 && hunts().first().prey() == lone,
            began, hunts().size);
    }
}
