package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.core.*;
import mindustry.entities.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.payloads.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;
import rampant.util.*;

import static mindustry.Vars.*;

/**
 * Работа носителя: подлететь к пассажиру и подобрать, добрать ещё, отвезти по самой тихой воздушной
 * дороге и высадить. Подбор и высадка идут теми же вызовами, что и у игрока, поэтому по сети они
 * доезжают до клиентов сами.
 * <p>
 * Правила, когда и что делать, - в {@link TransportRules}.
 */
public final class TransportSteering{
    /** Насколько можно не долететь краями, чтобы всё равно подхватить. */
    private static final float grabSlack = 8f;
    /** В скольких тайлах вокруг искать, куда поставить пассажира; в крайнем случае - заметно дальше. */
    private static final int spotRadius = 10, forcedRadius = 40;
    /** Так близко к середине клетки надо быть, чтобы опустить на неё пассажира. */
    private static final float standRadius = 12f;
    private static final float safeSample = IntelGrid.cellSize;
    private static final int lookAhead = 3;
    /** Пассажира, которому до цели рукой подать, везти незачем: запас сверх места высадки. */
    private static final float nearCore = 80f;
    private static final Vec2 move = new Vec2();
    private static final Seq<Unit> found = new Seq<>();

    private final Brain brain;
    private final TransportRules.Forecast forecast = new TransportRules.Forecast();
    private final FlightRules.Outlook outlook = new FlightRules.Outlook();
    private @Nullable Unit pick;
    private @Nullable Building goal;
    private @Nullable Tile spot;
    private float searchTimer = Mathf.random(TransportRules.searchTicks), cooldown, chase, loading, dropTimer;
    /** Сколько уже высаживаем без единого успеха. */
    private float waiting;
    /** Везём к цели; высаживаем; на борту есть набранные нами. */
    private boolean delivering, unloading, mine;
    /** Рейс оплачен, а чем он кончился, директор ещё не знает. */
    private boolean haul;
    /** Прицельный десант этого рейса или null: тогда везём к ядру, как обычно. */
    private @Nullable Airdrop airdrop;
    /** Цель за обороной в этом рейсе уже искали; дорога к ней проверена, и летим по ней. */
    private boolean sought, cleared;
    /** Сколько уже нет дороги к цели десанта. */
    private float stalled;
    /** Воздушное поле, по которому летели на последнем ходу, или null. */
    @Nullable Routes.Slot slot;
    private @Nullable Routes.Slot ready;

    TransportSteering(Brain brain){
        this.brain = brain;
    }

    /** За кем сейчас летим, или null. */
    public @Nullable Unit pick(){
        return pick;
    }

    /** Занят ли перевозкой: такому не до отряда. */
    public boolean busy(){
        return pick != null || delivering || unloading;
    }

    public boolean delivering(){
        return delivering;
    }

    public boolean unloading(){
        return unloading;
    }

    /** Куда везём, или null. */
    public @Nullable Building goal(){
        return delivering || unloading ? goal : null;
    }

    /** Прицельный десант этого рейса или null. */
    public @Nullable Airdrop airdrop(){
        return airdrop;
    }

    /** Сколько юнитов на борту. */
    public static int passengers(Unit unit){
        if(!(unit instanceof Payloadc pay)) return 0;
        int count = 0;
        Seq<Payload> payloads = pay.payloads();
        for(int i = 0; i < payloads.size; i++){
            if(payloads.get(i) instanceof UnitPayload) count++;
        }
        return count;
    }

    /**
     * Носитель, не считающийся за врага, не вправе держать груз, когда победа считается по числу врагов:
     * пассажиров игра не видит и засчитала бы волны пройденными.
     */
    static boolean mustEmpty(Unit unit){
        return !unit.type.isEnemy && state.rules.waves && unit.team == state.rules.waveTeam
            && state.rules.winWave > 0 && state.wave >= state.rules.winWave;
    }

    /**
     * Ход носителя.
     *
     * @param free ничем более важным не занят и может взяться за новую перевозку
     * @return true - этот ход за перевозкой; false - пусть ведёт обычный ИИ
     */
    boolean step(AIController ai, Unit unit, boolean free){
        slot = null;
        if(!(unit instanceof Payloadc pay) || !(unit.type.payloadCapacity > 0f)) return false;
        cooldown -= Time.delta;
        searchTimer -= Time.delta;
        dropTimer -= Time.delta;

        if(mustEmpty(unit) && cargo(pay) != null) dropAllNow(unit);
        boolean cargo = cargo(pay) != null;

        if(!brain.uses(Tactic.transport)){
            pick = null;
            delivering = false;
            haul = false;
            airdrop = null;
            sought = false;
            //набранное нами возвращаем, а груз, с которым юнит появился, - забота обычного ИИ
            if(mine && cargo) unloading = true;
            if(!unloading || !cargo){
                unloading = mine = false;
                return false;
            }
            unload(ai, unit, pay);
            return true;
        }

        if(TransportRules.wounded(unit.health, unit.maxHealth)){
            pick = null;
            if(cargo){
                //подбили по дороге - за оборону уже не долететь. Начатую высадку задание переживает
                if(!unloading) airdrop = null;
                unloading = true;
                //носителя подбили по дороге - рейс не удался
                settle(unit, false);
            }
        }
        if(unloading){
            pick = null;
            if(!cargo){
                finish();
                return false;
            }
            unload(ai, unit, pay);
            return true;
        }

        if(pick != null && !boardable(unit, pay, pick)) pick = null;
        if(pick != null && searchTimer <= 0f){
            searchTimer = TransportRules.searchTicks;
            //пока летели, пассажир мог уйти под огонь
            if(!safeFlight(unit, pick)) pick = null;
        }
        if(cargo && !delivering){
            loading += Time.delta;
            if(loading >= TransportRules.loadTicks){
                delivering = true;
                pick = null;
            }else if(pick == null){
                if(!mustEmpty(unit)) pick = search(unit, pay, TransportRules.nextRadius);
                //брать больше некого или некуда - в путь
                if(pick == null) delivering = true;
            }
        }
        if(delivering){
            if(!cargo){
                finish();
                return false;
            }
            deliver(ai, unit, pay);
            return true;
        }

        if(pick == null){
            if(!free || cooldown > 0f || searchTimer > 0f) return false;
            searchTimer = TransportRules.searchTicks;
            if(mustEmpty(unit) || !TransportRules.fitToStart(unit.health, unit.maxHealth)) return false;
            if(!brain.director.allows(Maneuver.drop, unit.team)) return false;
            pick = search(unit, pay, TransportRules.searchRadius);
            if(pick == null) return false;
            chase = 0f;
        }
        chase += Time.delta;
        if(!cargo && chase >= TransportRules.chaseTicks){
            //так и не догнали (спрятался в тесноте или бежит быстрее нас) - на время оставляем в покое
            if(pick.controller() instanceof Rider rider) rider.ride().rest(TransportRules.chaseTicks);
            pick = null;
            cooldown = TransportRules.searchTicks * 4f;
            return false;
        }
        fetch(ai, unit, pay);
        return true;
    }

    /** Сообщает директору исход оплаченного рейса - только первый: дальше это уже его последствия. */
    private void settle(Unit unit, boolean success){
        if(!haul) return;
        haul = false;
        brain.director.report(Maneuver.drop, success);
    }

    /** Носитель погиб. */
    public void destroyed(Unit unit){
        if(unit instanceof Payloadc pay && cargo(pay) != null) settle(unit, false);
    }

    private void finish(){
        delivering = unloading = mine = haul = false;
        goal = null;
        spot = null;
        airdrop = null;
        sought = false;
        loading = waiting = 0f;
        cooldown = TransportRules.cooldownTicks;
    }

    /** Верхний пассажир: высаживать игра умеет только сверху. Постройки на борту не трогаем. */
    private static @Nullable Unit cargo(Payloadc pay){
        Seq<Payload> payloads = pay.payloads();
        return payloads.size > 0 && payloads.peek() instanceof UnitPayload top ? top.unit : null;
    }

    /** Самая большая дальность среди пассажиров: с неё им уже есть чем заняться. */
    private static float cargoRange(Payloadc pay){
        float range = 0f;
        Seq<Payload> payloads = pay.payloads();
        for(int i = 0; i < payloads.size; i++){
            if(payloads.get(i) instanceof UnitPayload load) range = Math.max(range, load.unit.range());
        }
        return range;
    }

    /** Годится ли этот юнит в пассажиры прямо сейчас (дешёвые проверки - они идут каждый ход). */
    private static boolean boardable(Unit carrier, Payloadc pay, Unit unit){
        if(unit == carrier || !unit.isAdded() || unit.dead || unit.team != carrier.team) return false;
        if(!(unit.controller() instanceof Rider rider)) return false;
        if(!unit.isGrounded() || unit.type.flying || unit.type.naval || unit.isBoss()) return false;
        return pay.canPickup(unit) && !rider.ride().resting() && !rider.ride().claimed(unit, carrier) && rider.boardable();
    }

    private static boolean spider(Unit unit){
        return unit instanceof Legsc || unit.controller() instanceof RampantSuicideAI;
    }

    private @Nullable Unit search(Unit carrier, Payloadc pay, float radius){
        found.clear();
        Units.nearby(carrier.team, carrier.x, carrier.y, radius, unit -> {
            if(boardable(carrier, pay, unit)) found.add(unit);
        });
        //дорогие проверки - только пока не найдётся подходящий, начиная с самых желанных
        while(found.size > 0){
            int best = 0;
            float bestScore = -Float.MAX_VALUE;
            for(int i = 0; i < found.size; i++){
                Unit unit = found.get(i);
                float score = TransportRules.score(spider(unit), unit.hitSize, carrier.dst(unit));
                if(score > bestScore){
                    bestScore = score;
                    best = i;
                }
            }
            Unit unit = found.remove(best);
            if(!worthCarrying(unit) || !safeFlight(carrier, unit)) continue;
            ((Rider)unit.controller()).ride().carrier = carrier;
            found.clear();
            return unit;
        }
        return null;
    }

    /** Долго ли пассажиру ещё идти самому. */
    private boolean worthCarrying(Unit unit){
        Building core = unit.closestEnemyCore();
        if(core == null) return false;
        if(unit.within(core, TransportRules.dropDistance(unit.range()) + core.block.size * tilesize / 2f + nearCore)) return false;
        RouteField land = landField(unit);
        Intel intel = brain.intel(unit.team);
        Tile tile = unit.tileOn();
        //дорога ещё не посчитана - судим по расстоянию напрямик, оно уже проверено
        if(land == null || intel == null || tile == null || intel.grid.tilesWide != land.width) return true;
        FlightRules.traceGround(land, intel.grid, ThreatCost.toughness(unit.type.health), tile.x, tile.y, outlook);
        return outlook.groundLength >= TransportRules.minHaulTiles;
    }

    private @Nullable RouteField landField(Unit unit){
        int costType = unit.type.flowfieldPathType;
        if(costType == Pathfinder.costNone) return null;
        return fitting(brain.routes.ground(unit.team, costType, ThreatCost.toughness(unit.type.health),
            Arms.breaker(unit)).field());
    }

    /** Поле, если оно посчитано для нынешней карты. */
    private static @Nullable RouteField fitting(@Nullable RouteField field){
        return field != null && field.width == world.width() && field.height == world.height() ? field : null;
    }

    /** За пассажиром летим напрямик - значит, на прямой не должно быть огня. */
    private boolean safeFlight(Unit carrier, Unit to){
        int toughness = ThreatCost.toughness(carrier.type.health);
        float length = carrier.dst(to);
        int steps = Math.max(1, Mathf.ceil(length / safeSample));
        for(int i = 1; i <= steps; i++){
            float share = (float)i / steps;
            if(brain.squads.dangerousAt(carrier.team, true, toughness,
                Mathf.lerp(carrier.x, to.x, share), Mathf.lerp(carrier.y, to.y, share))) return false;
        }
        return true;
    }

    private void fetch(AIController ai, Unit unit, Payloadc pay){
        Unit rider = pick;
        if(!unit.within(rider, (unit.hitSize + rider.hitSize) / 2f + grabSlack)){
            fly(ai, unit, rider.x, rider.y);
            return;
        }
        unit.lookAt(rider);
        //пока летели, очки мог потратить другой: двое на одни и те же очки не поднимутся
        if(!mine && !brain.director.allows(Maneuver.drop, unit.team)){
            pick = null;
            return;
        }
        int before = pay.payloads().size;
        UnitController controller = rider.controller();
        Call.pickedUnitPayload(unit, rider);
        if(pay.payloads().size > before){
            if(!mine){
                loading = 0f;
                haul = true;
                brain.director.pay(Maneuver.drop, unit.team);
            }
            mine = true;
            if(controller instanceof Rider taken) taken.ride().carrier = null;
            pick = null;
        }
    }

    private @Nullable RouteField airField(Unit unit){
        slot = brain.routes.air(unit.team, BlockFlag.core, ThreatCost.toughness(unit.type.health));
        RouteField field = slot.field();
        if(field != null){
            ready = slot;
        }else if(ready != null && ready.team == unit.team){
            field = ready.field();
        }
        return field;
    }

    private void deliver(AIController ai, Unit unit, Payloadc pay){
        if(airlift(ai, unit, pay)) return;
        Intel intel = brain.intel(unit.team);
        RouteField air = airField(unit);
        if(intel != null && air != null && (intel.grid.width != air.width || intel.grid.height != air.height)) air = null;

        int node = -1;
        Building target = null;
        if(intel != null && air != null && air.owner != null){
            node = intel.grid.index(unit.x, unit.y);
            int source = air.owner[node];
            if(source >= 0) target = world.build(air.goals[source]);
        }
        if(target == null || !target.isValid() || target.team == unit.team){
            target = unit.closestEnemyCore();
            node = -1;
        }
        goal = target;
        if(target == null){
            //высаживаем уже по обычным правилам: задания за оборону у этих пассажиров не будет
            airdrop = null;
            unloading = true;
            unload(ai, unit, pay);
            return;
        }

        float drop = TransportRules.dropDistance(cargoRange(pay)) + target.block.size * tilesize / 2f;
        boolean now = unit.within(target, drop);
        if(now) settle(unit, true);
        if(!now && node >= 0){
            TransportRules.forecast(air, intel.grid.air, node, unit.speed(), target.x, target.y, drop, forecast);
            now = TransportRules.doomed(forecast, unit.health + Math.max(0f, unit.shield));
            //ранняя высадка перед гибельным участком - не успех и не провал: груз цел, но не доехал
            if(now) haul = false;
        }
        if(now){
            airdrop = null;
            unloading = true;
            unload(ai, unit, pay);
            return;
        }

        if(node >= 0) follow(ai, unit, air, node);
        else fly(ai, unit, target.x, target.y);
    }

    /** Летит по воздушному полю, глядя на несколько клеток вперёд. */
    private static void follow(AIController ai, Unit unit, RouteField air, int node){
        int width = air.width;
        for(int i = 0; i < lookAhead; i++){
            int next = air.next(node % width, node / width);
            if(next < 0 || next == node) break;
            node = next;
        }
        fly(ai, unit, IntelGrid.center(node % width), IntelGrid.center(node / width));
    }

    /**
     * Ход рейса за оборону: см. {@link AirdropRules}. Цель ищется один раз за рейс.
     *
     * @return false - десанта нет или дорога к нему ещё считается: этот ход летим обычным курсом
     */
    private boolean airlift(AIController ai, Unit unit, Payloadc pay){
        //в первые тики карты разведки ещё нет - это не повод считать, что цели нет
        if(!sought && brain.intel(unit.team) != null){
            sought = true;
            cleared = false;
            stalled = 0f;
            airdrop = !mustEmpty(unit) && carriesSpider(pay) ? brain.airdrops.plan(unit) : null;
        }
        if(airdrop == null) return false;
        if(!brain.airdrops.usable() || !airdrop.alive(brain)){
            airdrop = null;
            return false;
        }
        orderRoads(pay);

        Routes.Slot route = brain.airdrops.airSlot(airdrop, ThreatCost.toughness(unit.type.health));
        RouteField air = route.field();
        Intel intel = brain.intel(unit.team);
        Building target = null;
        int node = -1;
        if(intel != null && air != null && air.owner != null
            && air.width == intel.grid.width && air.height == intel.grid.height){
            node = intel.grid.index(unit.x, unit.y);
            if(air.owner[node] >= 0) target = world.build(air.goals[air.owner[node]]);
        }
        if(target == null || target.team == unit.team){
            //дорога ещё не посчитана, или цель, к которой она вела, только что разрушена
            stalled += Time.delta;
            if(stalled >= RaidRules.planTicks){
                brain.airdrops.reject(airdrop);
                airdrop = null;
                return false;
            }
            if(!cleared) return false;
            fly(ai, unit, airdrop.x, airdrop.y);
            return true;
        }
        stalled = 0f;

        float close = AirdropRules.dropDistance + target.block.size * tilesize / 2f;
        boolean arrived = unit.within(target, close);
        if(!arrived){
            float health = unit.health + Math.max(0f, unit.shield);
            TransportRules.forecast(air, intel.grid.air, node, unit.speed(), target.x, target.y, close, forecast);
            //сначала смотрим на дорогу целиком, а в пути - только на огонь, до которого уже близко
            if(cleared ? TransportRules.doomed(forecast, health) : !AirdropRules.survivable(forecast.damage, health)){
                brain.airdrops.reject(airdrop);
                airdrop = null;
                return false;
            }
        }
        cleared = true;
        slot = route;
        goal = target;
        if(arrived){
            settle(unit, true);
            unloading = true;
            unload(ai, unit, pay);
        }else{
            follow(ai, unit, air, node);
        }
        return true;
    }

    /** Дороги пассажиров заказываем ещё в полёте: к высадке они должны быть готовы. */
    private void orderRoads(Payloadc pay){
        Seq<Payload> payloads = pay.payloads();
        for(int i = 0; i < payloads.size; i++){
            if(payloads.get(i) instanceof UnitPayload load) road(load.unit);
        }
    }

    /** Ставит пассажиров по одному на ближайшие годные клетки. */
    private void unload(AIController ai, Unit unit, Payloadc pay){
        Unit rider = cargo(pay);
        if(rider == null) return;
        //раненому не до выбора: лишь бы пассажир не погиб на месте
        boolean urgent = TransportRules.wounded(unit.health, unit.maxHealth);
        waiting += Time.delta;
        boolean anywhere = urgent || waiting >= TransportRules.patienceTicks;
        if(spot == null || !standable(rider, spot, !anywhere)){
            //десант сперва ищет клетку, где пассажира не встретит плотный огонь
            spot = airdrop != null ? findSpot(unit, rider, spotRadius, true, true) : null;
            if(spot == null) spot = findSpot(unit, rider, spotRadius, true, false);
            if(spot == null && anywhere) spot = findSpot(unit, rider, spotRadius, false, false);
        }
        if(spot == null){
            //под нами высаживать некуда - летим дальше к цели и смотрим там
            Building core = goal != null && goal.isValid() ? goal : unit.closestEnemyCore();
            if(core != null) fly(ai, unit, core.x, core.y);
            return;
        }
        if(!unit.within(spot.worldx(), spot.worldy(), standRadius)){
            fly(ai, unit, spot.worldx(), spot.worldy());
            return;
        }
        if(dropTimer <= 0f){
            dropTimer = TransportRules.dropEveryTicks;
            if(drop(unit, pay, rider, spot)) waiting = 0f;
            spot = null;
        }
    }

    /** Высаживает всех разом, где найдётся место: вызывается, когда держать груз больше нельзя. */
    void dropAllNow(Unit unit){
        if(!(unit instanceof Payloadc pay)) return;
        pick = null;
        airdrop = null;
        for(Unit rider = cargo(pay); rider != null; rider = cargo(pay)){
            Tile tile = findSpot(unit, rider, forcedRadius, true, false);
            if(tile == null) tile = findSpot(unit, rider, forcedRadius, false, false);
            //над сплошной стеной или океаном рядом сесть некуда, а оставить груз на борту нельзя: на паузе
            //игра проверяет победу заново и пассажиров не видит
            if(tile == null) tile = findAnywhere(unit, rider, true);
            if(tile == null) tile = findAnywhere(unit, rider, false);
            if(tile == null || !drop(unit, pay, rider, tile)) return;
        }
    }

    /** Ближайшая годная клетка на всей карте. Обходит все тайлы, но нужна лишь тогда, когда рядом ни одной. */
    private @Nullable Tile findAnywhere(Unit unit, Unit rider, boolean withRoad){
        Tile best = null;
        float bestDistance = Float.MAX_VALUE;
        for(Tile tile : world.tiles){
            float distance = unit.dst2(tile);
            if(distance >= bestDistance || !standable(rider, tile, withRoad)) continue;
            bestDistance = distance;
            best = tile;
        }
        return best;
    }

    private boolean drop(Unit unit, Payloadc pay, Unit rider, Tile tile){
        int before = pay.payloads().size;
        Call.payloadDropped(unit, tile.worldx(), tile.worldy());
        if(pay.payloads().size >= before) return false;
        if(rider.controller() instanceof Rider landed){
            landed.ride().rest(TransportRules.rideCooldownTicks);
            if(airdrop != null && armed(rider)){
                landed.ride().assign(airdrop, state.tick + AirdropRules.missionTicks);
                //у высаженных своё дело: в отряд они вернутся, когда справятся
                if(landed instanceof SquadMember member) brain.squads.leave(member.member());
            }
        }
        return true;
    }

    /** Есть ли чем ломать постройки: безоружным задание ни к чему. */
    private static boolean armed(Unit unit){
        return unit.controller() instanceof RampantSuicideAI || KiteSteering.reach(unit) > 0f;
    }

    /** Есть ли на борту паук, ещё не ходивший в десант: только ради такого и летят за оборону. */
    private static boolean carriesSpider(Payloadc pay){
        Seq<Payload> payloads = pay.payloads();
        for(int i = 0; i < payloads.size; i++){
            if(payloads.get(i) instanceof UnitPayload load && spider(load.unit)
                && !(load.unit.controller() instanceof Rider rider && rider.ride().deployed())) return true;
        }
        return false;
    }

    /** Поле, по которому пассажир пойдёт после высадки: у десанта - к его целям, иначе к ядрам. */
    private @Nullable RouteField road(Unit rider){
        if(airdrop == null || !armed(rider)) return landField(rider);
        int costType = rider.type.flowfieldPathType;
        if(costType == Pathfinder.costNone) return null;
        return fitting(brain.airdrops.groundSlot(airdrop, costType, ThreatCost.toughness(rider.type.health),
            Arms.breaker(rider)).field());
    }

    /** @param withRoad требовать, чтобы с клетки пассажир мог дойти до цели */
    private boolean standable(Unit rider, Tile tile, boolean withRoad){
        if(!FlightSteering.landable(rider, tile) || !rider.canPass(tile.x, tile.y)) return false;
        //та же проверка, что у игры при высадке: двух крупных на одно место она не пустит
        if(Units.count(tile.worldx(), tile.worldy(), rider.physicSize(), o -> o.isGrounded() && o.hitSize > 14f) > 1) return false;
        if(!withRoad) return true;
        RouteField land = road(rider);
        return land == null || TransportRules.roadFrom(land, tile.x, tile.y);
    }

    /**
     * Клетка под носителем или ближайшая к нему годная.
     *
     * @param calm не брать клетки под плотным огнём
     */
    private @Nullable Tile findSpot(Unit unit, Unit rider, int radius, boolean withRoad, boolean calm){
        int toughness = ThreatCost.toughness(rider.type.health);
        int cx = World.toTile(unit.x), cy = World.toTile(unit.y);
        for(int r = 0; r <= radius; r++){
            Tile best = null;
            float bestDistance = Float.MAX_VALUE;
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    Tile tile = world.tile(cx + dx, cy + dy);
                    if(tile == null) continue;
                    float distance = unit.dst2(tile);
                    if(distance >= bestDistance || !standable(rider, tile, withRoad)) continue;
                    if(calm && brain.squads.dangerousAt(rider.team, false, toughness, tile.worldx(), tile.worldy())) continue;
                    bestDistance = distance;
                    best = tile;
                }
            }
            if(best != null) return best;
        }
        return null;
    }

    private static void fly(AIController ai, Unit unit, float x, float y){
        move.set(x - unit.x, y - unit.y);
        if(move.isZero(0.5f)) return;
        move.setLength(ai.prefSpeed() * Math.min(1f, move.len() / (standRadius * 2f)));
        unit.movePref(move);
        unit.lookAt(move.angle());
    }
}
