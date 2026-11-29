package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.entities.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/**
 * Отряды врага: кто с кем идёт, когда копиться перед огнём и когда бить, кого прикрывают саппорты,
 * куда сбегаться на прорыв и когда уносить ноги. Состав и решения пересматриваются несколько раз
 * в секунду, а ИИ юнита на каждом шаге только сообщает, что видит, и спрашивает, что ему делать.
 */
public class Squads{
    private static final float updateTicks = 15f;
    /** Убежища считаются в игровом потоке, поэтому за один обход - не больше стольких. */
    private static final int refugesPerUpdate = 2;
    /** С какого расстояния отряд откликается на пролом и на зов (мировые единицы: 40 и 30 клеток). */
    public static final float breachAttract = 320f, callReach = 240f;
    /** Свои не дальше этого от разрушенной постройки - значит, это их пролом. */
    private static final float breachCredit = 200f;
    /** Дальше этого напрямик к пролому не бегут; ближе arriveRadius - уже добежали. */
    public static final float rushRange = 480f, arriveRadius = 40f;

    private final Brain brain;
    public final Hotspots hotspots = new Hotspots();
    private final Seq<Squad> list = new Seq<>();
    private final Supports supports = new Supports();
    private final Refuges refuges = new Refuges();
    public final Pincers pincers;
    public final Raids raids;
    public final Baits baits;
    public final Teases teases;
    public final Hunts hunts;
    public final Rotation rotation;
    public final Guards guards;
    public final Vanguard vanguard;
    public final Midline midline;
    public final Perimeter perimeter;
    private float now, timer;
    /** Сколько убежищ ещё можно посчитать за этот обход. */
    private int refugeBudget;
    /** Черновики подсчёта сил противника. */
    private float foeDps, foeHealth, foeAirDps;

    public Squads(Brain brain){
        this.brain = brain;
        pincers = new Pincers(brain);
        raids = new Raids(brain);
        baits = new Baits(brain);
        teases = new Teases(brain);
        hunts = new Hunts(brain);
        rotation = new Rotation(brain);
        guards = new Guards(brain);
        vanguard = new Vanguard(brain);
        midline = new Midline(brain);
        perimeter = new Perimeter(brain);
    }

    /** Новая карта. */
    public void reset(){
        release();
        hotspots.clear();
        now = timer = 0f;
    }

    private void release(){
        pincers.reset();
        raids.reset();
        baits.reset();
        teases.reset();
        perimeter.reset();
        hunts.reset();
        guards.reset();
        for(int i = 0; i < list.size; i++){
            Seq<Member> members = list.get(i).members;
            for(int j = 0; j < members.size; j++) forget(members.get(j));
        }
        list.clear();
    }

    private static void forget(Member m){
        m.squad = null;
        m.anchor = null;
        m.medic = m.patient = null;
        m.tease = null;
        m.rearguard = false;
    }

    public Seq<Squad> list(){
        return list;
    }

    /** Раз в тик из общего цикла мода. */
    public void update(float delta){
        now += delta;
        if(!brain.uses(Tactic.rally) && !brain.uses(Tactic.support) && !brain.uses(Tactic.callBreach)
            && !brain.uses(Tactic.retreat) && !brain.uses(Tactic.pincers) && !brain.uses(Tactic.spread)
            && !brain.uses(Tactic.sabotage) && !brain.uses(Tactic.bait) && !brain.uses(Tactic.hunt)
            && !brain.uses(Tactic.rotation) && !brain.uses(Tactic.guard) && !brain.uses(Tactic.tease)
            && !brain.uses(Tactic.vanguard) && !brain.uses(Tactic.perimeter) && !brain.uses(Tactic.midline)){
            if(list.size > 0 || hunts.list().size > 0 || guards.list().size > 0) release();
            hotspots.clear();
            timer = 0f;
            return;
        }
        timer -= delta;
        if(timer > 0f) return;
        timer = updateTicks;
        long start = System.nanoTime();

        hotspots.expire(now);
        prune();
        hunts.update(this, now);
        //до набора: ушедших в эскорт в отряды уже не берут
        perimeter.update(this, now);
        enlist();
        merge();
        //до саппортов: уходящему к лекарю опекуны не нужны, они остаются со здоровыми
        rotation.update(this, list, now);
        supports.assign(brain, list, now);
        for(int i = 0; i < list.size; i++){
            Squad squad = list.get(i);
            measure(squad);
        }
        //раньше клещей и налётов: отбиться важнее, чем затеять новое
        guards.update(this, list, now);
        pincers.update(this, list, now);
        raids.update(this, list, now);
        baits.update();
        //после тех, кто перекраивает отряды: дразнить посылают из окончательного состава
        teases.update(list);
        for(int i = 0; i < list.size; i++) formUp(list.get(i));
        refugeBudget = refugesPerUpdate;
        //отставшие при атаке выходят из отрядов; новый отряд им найдётся в следующий обход
        for(int i = 0; i < list.size; i++) decide(list.get(i));
        brain.perf.squads.add(System.nanoTime() - start);
    }

    private static int kindOf(Unit unit){
        return unit.type.flying ? Squad.flyingKind : unit.type.flowfieldPathType;
    }

    private static float vitality(Unit unit){
        //сбитое силовое поле уходит в глубокий минус - это перезарядка, а не потери
        return unit.health + Math.max(0f, unit.shield);
    }

    private void prune(){
        for(int i = list.size - 1; i >= 0; i--){
            Squad squad = list.get(i);
            for(int j = squad.members.size - 1; j >= 0; j--){
                Member m = squad.members.get(j);
                if(m.present() && m.unit.team == squad.team && kindOf(m.unit) == squad.kind
                    && m.unit.within(squad.x, squad.y, SquadRules.leaveRadius)) continue;
                squad.members.remove(j);
                forget(m);
            }
            if(squad.members.isEmpty()){
                list.remove(i);
            }else{
                center(squad);
            }
        }
    }

    static void center(Squad squad){
        float x = 0f, y = 0f;
        for(int i = 0; i < squad.members.size; i++){
            x += squad.members.get(i).unit.x;
            y += squad.members.get(i).unit.y;
        }
        squad.x = x / squad.members.size;
        squad.y = y / squad.members.size;
    }

    /** Новые юниты идут в ближайший подходящий отряд или заводят свой. */
    private void enlist(){
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            UnitController controller = unit.controller();
            if(!(controller instanceof SquadMember owner) || unit.dead || !Brain.isAiTeam(unit.team)) continue;
            Member m = owner.member();
            if(m.squad != null || m.hunt != null || !owner.enlistable()) continue;
            m.unit = unit;

            int kind = kindOf(unit);
            Squad best = null;
            float bestDistance = SquadRules.joinRadius * SquadRules.joinRadius;
            for(int s = 0; s < list.size; s++){
                Squad squad = list.get(s);
                //к уже ударившим не присоединяются: новички сначала соберутся сами. К бегущим тоже -
                //только когда те остановятся перегруппироваться
                if(squad.team != unit.team || squad.kind != kind || !takesRecruits(squad)
                    || squad.role != Squad.Role.none || squad.members.size >= SquadRules.maxSize) continue;
                float distance = unit.dst2(squad.x, squad.y);
                if(distance <= bestDistance){
                    bestDistance = distance;
                    best = squad;
                }
            }
            if(best == null){
                best = new Squad(unit.team, kind);
                best.born = now;
                list.add(best);
            }
            join(best, m);
        }
    }

    /** Юнит уходит из отряда по своим делам; потерей это не считается. */
    public void leave(Member m){
        Squad squad = m.squad;
        if(squad == null) return;
        squad.members.remove(m, true);
        forget(m);
        if(squad.members.isEmpty()) list.remove(squad, true);
    }

    private static boolean takesRecruits(Squad squad){
        return squad.state == Squad.State.march || squad.state == Squad.State.gather || squad.regrouping();
    }

    private void join(Squad squad, Member m){
        int n = squad.members.size;
        squad.x = (squad.x * n + m.unit.x) / (n + 1);
        squad.y = (squad.y * n + m.unit.y) / (n + 1);
        squad.members.add(m);
        m.squad = squad;
        m.vitality = vitality(m.unit);
        m.readyAt = Member.never;
    }

    /** Идущие рядом мелкие группы объединяются, иначе по двое-трое они бы никогда не накопили сил. */
    private void merge(){
        float reach = SquadRules.joinRadius / 2f;
        for(int i = 0; i < list.size; i++){
            Squad a = list.get(i);
            if(a.state != Squad.State.march || a.role != Squad.Role.none) continue;
            for(int k = list.size - 1; k > i; k--){
                Squad b = list.get(k);
                //половины клещей сначала стоят вплотную - слить их обратно было бы концом затеи
                if(b.state != Squad.State.march || b.role != Squad.Role.none || b.team != a.team || b.kind != a.kind
                    || a.members.size + b.members.size > SquadRules.maxSize) continue;
                float dx = a.x - b.x, dy = a.y - b.y;
                if(dx * dx + dy * dy > reach * reach) continue;
                for(int j = 0; j < b.members.size; j++){
                    Member m = b.members.get(j);
                    a.members.add(m);
                    m.squad = a;
                }
                a.lastDanger = Math.max(a.lastDanger, b.lastDanger);
                a.lastFront = Math.max(a.lastFront, b.lastFront);
                a.lastInFire = Math.max(a.lastInFire, b.lastInFire);
                //память о потерях и отступлениях не теряется: иначе слияние давало бы новые попытки
                a.losses.addAll(b.losses);
                a.lastTurretHit = Math.max(a.lastTurretHit, b.lastTurretHit);
                a.retreats = Math.max(a.retreats, b.retreats);
                a.retreatReadyAt = Math.max(a.retreatReadyAt, b.retreatReadyAt);
                //слившиеся - не новый отряд: иначе слияния откладывали бы клещи без конца
                a.born = Math.min(a.born, b.born);
                a.pincerChecked |= b.pincerChecked;
                list.remove(k);
                center(a);
            }
        }
    }

    void measure(Squad squad){
        int light = 0, medium = 0, heavy = 0, count = 0, ready = 0, underFire = 0;
        float health = 0f, hitSize = 0f, alive = 0f, dps = 0f;
        boolean unitThreat = false;
        Intel intel = brain.intel(squad.team);
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            Unit unit = m.unit;
            //дразнящий живёт сам по себе: его огонь и раны не говорят о том, каково отряду
            if(m.tease != null){
                m.vitality = vitality(unit);
                continue;
            }
            int own = ThreatCost.toughness(unit.type.health);
            if(dangerousAt(squad.team, squad.flying(), own, unit.x, unit.y)){
                squad.lastDanger = now;
                underFire++;
            }
            if(intel != null && intel.grid.sample(squad.flying() ? intel.grid.mobileAir : intel.grid.mobileGround,
                unit.x, unit.y) > 0f) unitThreat = true;

            float vitality = vitality(unit);
            if(m.anchor() == null){
                if(vitality < m.vitality){
                    float hurt = m.vitality - vitality;
                    squad.lost += hurt;
                    squad.losses.add(now, hurt);
                    if(underTurrets(intel, squad.flying(), unit)) squad.lastTurretHit = now;
                }
                alive += vitality;
                dps += Math.max(0f, unit.type.estimateDps());
                //ушедшего к лекарю перед ударом не ждут; потери же его считаются как обычно
                if(m.medic == null){
                    count++;
                    health += unit.maxHealth;
                    hitSize += unit.hitSize;
                    if(own == ThreatCost.light) light++;
                    else if(own == ThreatCost.medium) medium++;
                    else heavy++;
                    if(now - m.readyAt <= SquadRules.freshTicks) ready++;
                }
            }
            m.vitality = vitality;
        }
        if(underFire >= CombinedRules.engagedMembers) squad.lastInFire = now;
        squad.alive = alive;
        squad.dps = dps;
        squad.unitThreat = unitThreat;
        squad.eligible = count;
        squad.ready = ready;
        squad.totalHealth = health;
        squad.meanHitSize = count == 0 ? 0f : hitSize / count;
        //одни прикрывающие саппорты - живучесть остаётся прежней
        if(count > 0) squad.toughness = SquadRules.medianToughness(light, medium, heavy);
    }

    /** Раздаёт места в строю. Саппорты при опекаемых не в счёт: они и так идут у него за спиной. */
    private void formUp(Squad squad){
        boolean on = brain.uses(Tactic.spread) && !squad.flying();
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            m.rearguard = false;
            //щитоносцу в задний ряд незачем: с целым щитом он впереди, а со сбитым его уводит свой ход
            if(!on || m.anchor() != null || m.medic != null || m.tease != null
                || vanguard.up(m) || vanguard.broken(m)) continue;
            float range = m.unit.type.maxRange, shield = 0f;
            for(int j = 0; j < squad.members.size; j++){
                Member other = squad.members.get(j);
                if(other != m && other.anchor() == null && other.medic == null && other.tease == null
                    && SpreadRules.shields(other.unit.type.maxRange, range) && !vanguard.broken(other)){
                    shield += other.unit.maxHealth;
                }
            }
            m.rearguard = SpreadRules.rearguard(shield, m.unit.maxHealth);
        }
    }

    /**
     * С какой долей скорости этому юниту идти перед огнём. Задний ряд притормаживает, пока никто из его
     * щитов не оказался хотя бы на два шага ближе к цели; когда щитов рядом нет вовсе, не ждёт никого.
     */
    public float formationPace(SquadMember owner, Unit unit, RouteField field, int tileX, int tileY){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || !m.rearguard || !brain.uses(Tactic.spread)
            || squad.role == Squad.Role.decoy
            || (squad.state != Squad.State.march && squad.state != Squad.State.assault)) return 1f;

        int width = field.width;
        int ahead = tileX + tileY * width;
        for(int i = 0; i < 2; i++){
            int next = field.next(ahead % width, ahead / width);
            if(next < 0) break;
            ahead = next;
        }
        //не по цене дороги: огонь на клетках делает её неровной, и щиты впереди казались бы отставшими
        int threshold = field.stepsLeft(ahead);
        if(threshold == FieldSolver.unreachable) return 1f;

        boolean waiting = false;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(other == m || other.anchor() != null || other.medic != null || other.tease != null || !other.present()
                || !SpreadRules.shields(other.unit.type.maxRange, unit.type.maxRange)
                || !unit.within(other.unit, SpreadRules.formationReach) || vanguard.broken(other)) continue;
            int x = other.unit.tileX(), y = other.unit.tileY();
            if(x < 0 || y < 0 || x >= width || y >= field.height) continue;
            int there = field.stepsLeft(x + y * width);
            if(there == FieldSolver.unreachable) continue;
            if(there <= threshold) return 1f;
            waiting = true;
        }
        return waiting ? SpreadRules.slowPace : 1f;
    }

    /** Не пустить ли сперва под тяжёлую турель дешёвых: см. {@link Baits#hold}. */
    public boolean baitHold(SquadMember owner, Unit unit, RouteField field, Tile tile, Tile next){
        return baits.hold(owner.member(), unit, field, tile, next, now, Time.delta);
    }

    private static boolean underTurrets(@Nullable Intel intel, boolean air, Unit unit){
        return intel != null && intel.grid.sample(air ? intel.grid.routeAir : intel.grid.routeGround, unit.x, unit.y) > 0f;
    }

    private void decide(Squad squad){
        boolean running = squad.state == Squad.State.retreat, doomed = squad.state == Squad.State.charge;
        if((running || doomed) && !brain.uses(Tactic.retreat)){
            squad.state = Squad.State.march;
            squad.refuge = null;
            running = doomed = false;
        }
        if(running || doomed || considerRetreat(squad)){
            squad.rush = null;
            if(running) carryOn(squad);
            return;
        }

        boolean answering = brain.uses(Tactic.callBreach);
        //заходящие в обход, налётчики и защитники к проломам не сворачивают: их увело бы от собственной задачи
        squad.rush = answering && !squad.flying() && squad.role != Squad.Role.flank && squad.role != Squad.Role.raid
            && squad.role != Squad.Role.guard ? breachFor(squad) : null;

        if(squad.state == Squad.State.gather){
            if(!brain.uses(Tactic.rally)){
                squad.state = Squad.State.march;
            }else if(answering && (breachFor(squad) != null || helpWanted(squad.team, earX(squad), earY(squad)))){
                //кто-то уже дерётся или гибнет рядом - ждать отставших некогда, идут все
                attack(squad, false);
            }else if(pincers.strikeNow(squad, now)){
                //приманка в бою - самое время; отставших не бросаем, без отряда они ушли бы прямой дорогой
                attack(squad, false);
            }else{
                Mood mood = brain.director.mood();
                //пока обороне не хватает энергии, всех ждать незачем
                boolean timing = brain.uses(Tactic.powerStrike), low = timing && brain.power.low(squad.team);
                SquadRules.Verdict verdict = SquadRules.rally(squad.eligible, squad.ready,
                    now - squad.lastFront <= SquadRules.frontLostTicks, now - squad.since, squad.lost, squad.totalHealth,
                    low ? Math.min(mood.readyShare, PowerRules.share) : mood.readyShare, mood.patience);
                boolean pairing = brain.uses(Tactic.combined), busy = pairing && turretsBusy(squad, mood);
                if(busy && verdict != SquadRules.Verdict.cancel
                    && squad.ready >= SquadRules.needed(squad.eligible, CombinedRules.share)){
                    //турели заняты другой половиной войска - самое время, отставшие догонят на ходу
                    attack(squad, false);
                }else if(verdict == SquadRules.Verdict.attack){
                    //оба срока идут одновременно: ждать энергию и вторую половину по очереди было бы слишком долго
                    boolean forPower = timing && !low && awaitingDeficit(squad);
                    boolean forPartner = pairing && !low && !busy && awaitingPartner(squad, mood);
                    //удар в такой миг - всем отрядом: отставшие догонят на ходу
                    if(!forPower && !forPartner) attack(squad, !low && squad.role == Squad.Role.none);
                }else if(verdict == SquadRules.Verdict.cancel){
                    squad.state = Squad.State.march;
                }
            }
        }else if(squad.state == Squad.State.assault
            && SquadRules.calmedDown(now - squad.since, now - squad.lastDanger)){
            squad.state = Squad.State.march;
        }
    }

    /** Отряд другого способа передвижения, с которым этот может ударить вместе. */
    private static boolean partners(Squad squad, Squad other){
        if(other.team != squad.team || other.flying() == squad.flying() || other.state == Squad.State.retreat
            || other.eligible < SquadRules.minToRally) return false;
        float dx = earX(other) - squad.rallyX, dy = earY(other) - squad.rallyY;
        return dx * dx + dy * dy <= CombinedRules.reach * CombinedRules.reach;
    }

    private static CombinedRules.Stage stageOf(Squad squad, Mood mood){
        return switch(squad.state){
            case assault -> CombinedRules.Stage.striking;
            case charge -> CombinedRules.Stage.doomed;
            //кто уже чего-то ждёт, тот собрался, даже если подошли не все
            case gather -> squad.pairSince != Member.never || squad.heldSince != Member.never
                || squad.ready >= SquadRules.needed(squad.eligible, mood.readyShare)
                ? CombinedRules.Stage.gathered : CombinedRules.Stage.gathering;
            default -> CombinedRules.Stage.marching;
        };
    }

    /** Заняты ли турели рядом отрядом другой половины. */
    private boolean turretsBusy(Squad squad, Mood mood){
        for(int i = 0; i < list.size; i++){
            Squad other = list.get(i);
            if(partners(squad, other) && CombinedRules.busying(stageOf(other, mood), now - other.lastInFire)) return true;
        }
        return false;
    }

    /** Собравшись, отряд даёт второй половине время подоспеть. */
    private boolean awaitingPartner(Squad squad, Mood mood){
        //пока по отряду попадают, ждать некогда
        if(squad.lost > 0f && squad.lost >= squad.totalHealth * SquadRules.hurtShare) return false;
        boolean worth = false;
        for(int i = 0; i < list.size && !worth; i++){
            Squad other = list.get(i);
            worth = partners(squad, other) && CombinedRules.worthWaiting(squad.flying(), stageOf(other, mood));
        }
        if(!worth) return false;
        if(squad.pairSince == Member.never) squad.pairSince = now;
        return now - squad.pairSince < CombinedRules.patience;
    }

    /** Энергия у обороны недавно уже проседала: собравшись, стоит немного подождать следующего раза. */
    private boolean awaitingDeficit(Squad squad){
        //пока по отряду попадают, ждать нечего
        if(squad.lost > 0f && squad.lost >= squad.totalHealth * SquadRules.hurtShare) return false;
        if(!brain.power.recent(squad.team)) return false;
        if(squad.heldSince == Member.never) squad.heldSince = now;
        return now - squad.heldSince < PowerRules.patience;
    }

    /** Не пора ли уносить ноги. @return true - отряд только что начал отступать или пошёл до конца */
    private boolean considerRetreat(Squad squad){
        if(!brain.uses(Tactic.retreat) || now < squad.retreatReadyAt) return false;
        float lost = squad.losses.sum(now);
        if(!(lost > 0f)) return false;
        //в натиске те же потери кажутся меньше, в осаде своих берегут
        float share = lost / (squad.alive + lost) / brain.director.mood().nerve;
        //с меньшими потерями никуда не бегут - дальше можно не считать
        if(share < RetreatRules.unitShare || runners(squad) == 0) return false;
        Intel intel = brain.intel(squad.team);
        if(intel == null) return false;

        float theirs = 0f;
        foeDps = foeHealth = foeAirDps = 0f;
        if(squad.unitThreat){
            measureFoes(squad);
            theirs = RetreatRules.strength(foeDps, foeHealth);
        }
        boolean turretFire = now - squad.lastTurretHit <= LossWindow.ticks && !pushingThrough(squad);
        RetreatRules.Cause cause = RetreatRules.cause(share, turretFire,
            RetreatRules.strength(squad.dps, squad.alive), theirs, covered(intel, squad));
        if(cause == RetreatRules.Cause.none) return false;

        if(RetreatRules.exhausted(squad.retreats)){
            squad.state = Squad.State.charge;
            squad.since = now;
            return true;
        }
        if(refugeBudget <= 0) return false;
        boolean againstAir = cause == RetreatRules.Cause.units && foeAirDps * 2f > foeDps;
        if(!findRefuge(intel, squad, againstAir) || !RetreatRules.worthRunning(cause, refugeDistance(squad))){
            //бежать некуда или слишком далеко: не пересчитываем это на каждом обходе
            squad.refuge = null;
            squad.retreatReadyAt = now + RetreatRules.refugeTicks;
            return false;
        }
        squad.state = Squad.State.retreat;
        squad.since = now;
        squad.regroupAt = Member.never;
        squad.retreats++;
        squad.losses.clear();
        return true;
    }

    /** Отступающий отряд: обновляет дороги в убежище, замечает, что добежал, и заканчивает отход. */
    private void carryOn(Squad squad){
        //погоня не стоит на месте, и безопасное место переезжает вместе с ней
        if(now - squad.refugeAt >= RetreatRules.refugeTicks && refugeBudget > 0){
            Intel intel = brain.intel(squad.team);
            if(intel == null || !findRefuge(intel, squad, squad.againstAir)){
                endRetreat(squad);
                return;
            }
            refugeDistance(squad);
        }

        int fighters = 0, safe = 0;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(!runner(m)) continue;
            fighters++;
            if(squad.refuge.arrived(m.unit.x, m.unit.y)) safe++;
        }
        if(fighters == 0){
            endRetreat(squad);
        }else if(squad.regroupAt == Member.never){
            if(RetreatRules.arrived(fighters, safe, now - squad.since)) squad.regroupAt = now;
        }else if(now - squad.regroupAt >= RetreatRules.regroupTicks){
            endRetreat(squad);
        }
    }

    private void endRetreat(Squad squad){
        squad.state = Squad.State.march;
        squad.refuge = null;
        squad.regroupAt = Member.never;
        squad.retreatReadyAt = now + RetreatRules.cooldownTicks;
        squad.losses.clear();
    }

    private boolean findRefuge(Intel intel, Squad squad, boolean againstAir){
        refugeBudget--;
        Refuge found = refuges.find(intel, squad, againstAir);
        if(found == null) return false;
        squad.refuge = found;
        squad.refugeAt = now;
        squad.againstAir = againstAir;
        return true;
    }

    /**
     * Сколько по прямой бежать тому, кто ближе всех к середине отряда (сама середина может оказаться
     * в стене). Заодно запоминает, куда он выбежит. Если дороги для него нет - бесконечность.
     */
    private float refugeDistance(Squad squad){
        Unit middle = null;
        float best = Float.MAX_VALUE;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(!runner(m)) continue;
            float distance = m.unit.dst2(squad.x, squad.y);
            if(distance < best){
                best = distance;
                middle = m.unit;
            }
        }
        if(middle == null || !squad.refuge.trace(middle.x, middle.y)) return Float.POSITIVE_INFINITY;
        squad.refugeX = squad.refuge.spotX();
        squad.refugeY = squad.refuge.spotY();
        return middle.dst(squad.refugeX, squad.refugeY);
    }

    /** Побежит ли этот участник, когда отряд отступает: саппорт идёт за опекаемым, смертник и застрявший не бегут. */
    private static boolean runner(Member m){
        return m.anchor() == null && m.owner.canRetreat();
    }

    private static int runners(Squad squad){
        int count = 0;
        for(int i = 0; i < squad.members.size; i++){
            if(runner(squad.members.get(i))) count++;
        }
        return count;
    }

    /** Складывает вооружённых юнитов противника рядом, способных стрелять по этому отряду. */
    private void measureFoes(Squad squad){
        Units.nearbyEnemies(squad.team, squad.x, squad.y, RetreatRules.foeRadius, unit -> {
            if(unit.dead || unit.team == Team.derelict) return;
            float dps = unit.type.estimateDps();
            if(!(dps > 0f) || !(squad.flying() ? unit.type.targetAir : unit.type.targetGround)) return;
            foeDps += dps;
            foeHealth += vitality(unit);
            if(unit.type.flying) foeAirDps += dps;
        });
    }

    private static boolean covered(Intel intel, Squad squad){
        float reach2 = RetreatRules.coverRadius * RetreatRules.coverRadius;
        for(int i = 0; i < intel.ownTurrets.size; i += 2){
            float dx = intel.ownTurrets.get(i) - squad.x, dy = intel.ownTurrets.get(i + 1) - squad.y;
            if(dx * dx + dy * dy <= reach2) return true;
        }
        return false;
    }

    /** У своего пролома и у самого ядра от турелей не бегут: цель уже в руках. */
    private boolean pushingThrough(Squad squad){
        if(hotspots.nearest(Hotspots.Kind.breach, squad.team.id, squad.x, squad.y, RetreatRules.breaking) != null){
            return true;
        }
        Seq<Building> cores = indexer.getEnemy(squad.team, BlockFlag.core);
        for(int i = 0; i < cores.size; i++){
            Building core = cores.get(i);
            float dx = core.x - squad.x, dy = core.y - squad.y;
            if(dx * dx + dy * dy <= RetreatRules.finalPush * RetreatRules.finalPush) return true;
        }
        return false;
    }

    private void attack(Squad squad, boolean leaveStragglers){
        squad.state = Squad.State.assault;
        squad.since = squad.lastDanger = now;
        if(!leaveStragglers) return;
        //кого не дождались, тот не часть этой волны: соберётся с такими же отставшими
        for(int i = squad.members.size - 1; i >= 0; i--){
            Member m = squad.members.get(i);
            if(m.anchor() != null || m.medic != null || m.patient != null || m.tease != null
                || now - m.readyAt <= SquadRules.freshTicks
                || m.unit.within(squad.rallyX, squad.rallyY, SquadRules.joinRadius)) continue;
            squad.members.remove(i);
            forget(m);
        }
    }

    /** Копящийся отряд слышит проломы и зовы с точки сбора: застрявшие вдали оттягивали бы его середину. */
    private static float earX(Squad squad){
        return squad.state == Squad.State.gather ? squad.rallyX : squad.x;
    }

    private static float earY(Squad squad){
        return squad.state == Squad.State.gather ? squad.rallyY : squad.y;
    }

    private @Nullable Hotspots.Spot breachFor(Squad squad){
        int team = squad.team.id;
        Hotspots.Spot breach = hotspots.nearest(Hotspots.Kind.breach, team, earX(squad), earY(squad), breachAttract);
        if(breach != null) return breach;
        //зовут оттуда, где свои уже пробились: идём туда
        Hotspots.Spot call = hotspots.nearest(Hotspots.Kind.call, team, earX(squad), earY(squad), callReach);
        return call == null ? null : hotspots.nearest(Hotspots.Kind.breach, team, call.x(), call.y(), breachAttract);
    }

    private boolean helpWanted(Team team, float x, float y){
        return hotspots.nearest(Hotspots.Kind.call, team.id, x, y, callReach) != null;
    }

    /**
     * Опасно ли в этой точке юнитам такой живучести. По памяти об огне: только что замолчавшая турель
     * ещё считается, поэтому под неё не встают ждать.
     */
    public boolean dangerousAt(Team team, boolean air, int toughness, float x, float y){
        Intel intel = brain.intel(team);
        if(intel == null) return false;
        return SquadRules.dangerous(intel.grid.sample(air ? intel.grid.routeAir : intel.grid.routeGround, x, y), toughness);
    }

    /**
     * Стреляют ли туда прямо сейчас. Так смотрят на фронт: опустевшие турели - окно, и копиться перед ними
     * незачем. Короткие перерывы в подаче патронов прощает frontLostTicks.
     */
    public boolean firingAt(Team team, boolean air, int toughness, float x, float y){
        Intel intel = brain.intel(team);
        if(intel == null) return false;
        return SquadRules.dangerous(intel.grid.sample(air ? intel.grid.air : intel.grid.ground, x, y), toughness);
    }

    /** По какой живучести юнит оценивает огонь: отряд решает сообща. */
    public int toughnessFor(SquadMember owner, Unit unit){
        Squad squad = owner.member().squad;
        return squad != null ? squad.toughness : ThreatCost.toughness(unit.type.health);
    }

    /**
     * Шаг юнита по дороге: сообщает, что он видит, и спрашивает, стоять ли.
     *
     * @param safeHere там, где он сейчас, огонь не достаёт
     * @param front    чуть дальше по его дороге уже стреляют
     * @return true - стоять и ждать своих
     */
    public boolean hold(SquadMember owner, Unit unit, boolean safeHere, boolean front){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit) return false;
        if(front) squad.lastFront = squad.lastDanger = now;
        //под огнём не стоят никогда; приманка не стоит вовсе - её дело шуметь, а защитникам ждать некогда
        if(!safeHere || m.anchor() != null || m.tease != null || !brain.uses(Tactic.rally) || squad.role == Squad.Role.decoy
            || squad.role == Squad.Role.guard) return false;

        if(squad.state == Squad.State.march){
            if(!front || squad.eligible < SquadRules.minToRally) return false;
            if(brain.uses(Tactic.callBreach) && (squad.rush != null || helpWanted(squad.team, unit.x, unit.y))) return false;
            startGather(squad, unit.x, unit.y);
        }else if(squad.state != Squad.State.gather
            || !(front || unit.within(squad.rallyX, squad.rallyY, squad.rallyRadius))){
            return false;
        }
        m.readyAt = now;
        //наземный, дошедший до края круга, уже «на месте», но подтягивается ближе: замри он на краю,
        //при ударе стартовал бы позади всех. Летающие и так кружат у самой точки сбора
        return front || squad.flying() || unit.within(squad.rallyX, squad.rallyY, squad.rallyRadius * 0.5f);
    }

    private void startGather(Squad squad, float x, float y){
        squad.state = Squad.State.gather;
        squad.rallyX = x;
        squad.rallyY = y;
        squad.rallyRadius = SquadRules.rallyRadius(squad.eligible, squad.meanHitSize);
        squad.since = squad.lastFront = now;
        squad.lost = 0f;
        squad.heldSince = squad.pairSince = Member.never;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.present()) m.vitality = vitality(m.unit);
        }
    }

    /** Пролом, к которому этому юниту стоит бежать напрямик, или null. */
    public @Nullable Hotspots.Spot rushTarget(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || squad.rush == null || m.anchor() != null
            || !brain.uses(Tactic.callBreach)) return null;
        Hotspots.Spot spot = squad.rush;
        if(m.rushDone == spot.id) return null;
        if(unit.within(spot.x(), spot.y(), arriveRadius)){
            m.rushDone = spot.id;
            return null;
        }
        return unit.within(spot.x(), spot.y(), rushRange) ? spot : null;
    }

    /** Дороги, по которым этот юнит сейчас должен отступать, или null. */
    public @Nullable Refuge retreatOf(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || squad.state != Squad.State.retreat || !runner(m)
            || !brain.uses(Tactic.retreat)) return null;
        return squad.refuge;
    }

    /** Идёт ли отряд этого юнита до конца: тогда никаких хитростей, только кратчайшая дорога. */
    public boolean charging(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        return squad != null && m.unit == unit && squad.state == Squad.State.charge && brain.uses(Tactic.retreat);
    }

    /** Копится ли отряд этого юнита перед огнём. */
    public boolean gathering(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        return squad != null && m.unit == unit && squad.state == Squad.State.gather;
    }

    /** Из тех ли он отрядов, что перед огнём собираются вместе: поодиночке под него такому незачем. */
    public boolean rallies(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        return squad != null && m.unit == unit && squad.state == Squad.State.march
            && squad.eligible >= SquadRules.minToRally && brain.uses(Tactic.rally);
    }

    /** Погиб кто-то из врагов игрока. */
    public void unitLost(Unit unit){
        if(unit.controller() instanceof SquadMember owner){
            Member m = owner.member();
            Squad squad = m.squad;
            if(squad != null && m.unit == unit){
                if(m.anchor() == null && m.tease == null){
                    if(squad.state == Squad.State.gather) squad.lost += m.vitality;
                    //всё, что у него оставалось на прошлом обходе, - тоже потеря отряда
                    squad.losses.add(now, m.vitality);
                    if(underTurrets(brain.intel(squad.team), squad.flying(), unit)) squad.lastTurretHit = now;
                }
                squad.members.remove(m, true);
                forget(m);
            }
        }
        if(!brain.uses(Tactic.callBreach) || !Brain.isAiTeam(unit.team)) return;
        if(dangerousAt(unit.team, unit.type.flying, ThreatCost.toughness(unit.type.health), unit.x, unit.y)){
            hotspots.add(Hotspots.Kind.call, unit.team.id, unit.x, unit.y,
                1f + (float)Math.sqrt(unit.type.health) / 20f, now);
        }
    }

    /** Пуля попала по постройке: если это база врага, тот может позвать защитников. */
    public void buildingDamaged(Building build, Bullet source){
        if(brain.uses(Tactic.guard)) guards.damaged(build, source, now);
    }

    /** Разрушена какая-то постройка: если рядом враги её владельца, это их пролом. */
    public void buildingLost(Building build){
        raids.buildingLost(build);
        if(!brain.uses(Tactic.callBreach) || build.team == Team.derelict) return;
        for(int i = 0; i < brain.intels.size; i++){
            Team team = brain.intels.get(i).team;
            if(team == build.team) continue;
            boolean[] near = {false};
            Units.nearby(team, build.x, build.y, breachCredit, unit -> near[0] = true);
            if(near[0]) hotspots.add(Hotspots.Kind.breach, team.id, build.x, build.y, 1f, now);
        }
    }
}
