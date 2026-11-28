package rampant.squad;

import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/**
 * Охота на юнит игрока: несколько быстрых летунов ловят его там, где их не достают турели, и бросают,
 * как только он под них возвращается. На каждого игрока - не больше одной охоты. Первыми ловят тех, кто
 * строит (их и ждут меньше), а среди равных - одиночек. Охотники на это время не состоят в отрядах.
 */
public final class Hunts{
    public static final class Hunt{
        public final Team team;
        final Player player;
        final Unit prey;
        final Seq<Member> hunters = new Seq<>();
        final float since;
        /** С какого момента добыча под турелями. */
        float coveredSince = Member.never;
        /** Куда добыче бежать: ближайшая зенитная турель или ядро. */
        float coverX, coverY;
        boolean hasCover;

        Hunt(Team team, Player player, Unit prey, float now){
            this.team = team;
            this.player = player;
            this.prey = prey;
            since = now;
        }

        public Unit prey(){
            return prey;
        }

        /** Только для чтения. */
        public Seq<Member> hunters(){
            return hunters;
        }
    }

    private final Brain brain;
    private final Seq<Hunt> list = new Seq<>();
    /** Когда игрока снова можно ловить: номер игрока -> время. */
    private final IntFloatMap readyAt = new IntFloatMap();
    /** С какого момента юнит игрока без прикрытия: игрок и команда охотников -> время. */
    private final IntFloatMap openSince = new IntFloatMap();
    /** Когда игрок в последний раз строил: номер игрока -> время. */
    private final IntFloatMap builtAt = new IntFloatMap();
    private final Seq<Player> order = new Seq<>();
    private final FloatSeq loneliness = new FloatSeq();
    private final Seq<Member> pool = new Seq<>();

    Hunts(Brain brain){
        this.brain = brain;
    }

    public Seq<Hunt> list(){
        return list;
    }

    /** Новая карта или тактики выключены. */
    void reset(){
        for(int i = 0; i < list.size; i++) release(list.get(i));
        list.clear();
        readyAt.clear();
        openSince.clear();
        builtAt.clear();
    }

    /** Раз в обход отрядов, до набора новичков: отпущенные тут же найдут себе отряд. */
    void update(Squads squads, float now){
        if(!brain.uses(Tactic.hunt)){
            if(list.size > 0 || openSince.size > 0) reset();
            return;
        }

        for(int i = list.size - 1; i >= 0; i--){
            Hunt hunt = list.get(i);
            if(carryOn(hunt, now)) continue;
            release(hunt);
            list.remove(i);
            readyAt.put(hunt.player.id, now + HuntRules.cooldown);
        }

        if(Groups.player.size() == 0) return;
        noteBuilders(now);
        sortByPriority(now);
        for(int i = 0; i < brain.intels.size; i++){
            Team team = brain.intels.get(i).team;
            for(int j = 0; j < order.size; j++) consider(squads, team, order.get(j), now);
        }
        order.clear();
    }

    /** Добыча этого юнита или null, если он не на охоте. */
    public @Nullable Unit prey(SquadMember owner, Unit unit){
        Member m = owner.member();
        Hunt hunt = m.hunt;
        if(hunt == null || m.unit != unit || !brain.uses(Tactic.hunt)) return null;
        return huntable(hunt.team, hunt.prey) ? hunt.prey : null;
    }

    /**
     * Куда лететь тому, кто ещё не достаёт до добычи: на упреждение, а каждый второй - сперва наперерез,
     * между добычей и её укрытием.
     */
    public Vec2 aim(SquadMember owner, Unit unit, Vec2 out){
        Member m = owner.member();
        Hunt hunt = m.hunt;
        Unit prey = hunt.prey;
        if(hunt.hasCover && hunt.hunters.indexOf(m, true) % 2 == 1){
            float dx = hunt.coverX - prey.x, dy = hunt.coverY - prey.y;
            float length = (float)Math.sqrt(dx * dx + dy * dy);
            //кто уже зашёл со стороны укрытия, сближается как все
            if(length > 1f && (unit.x - prey.x) * dx + (unit.y - prey.y) * dy <= 0f){
                float ahead = Math.min(length * 0.5f, HuntRules.cutoffAhead);
                out.set(prey.x + dx / length * ahead, prey.y + dy / length * ahead);
                if(!covered(hunt.team, out.x, out.y)) return out;
            }
        }
        float time = HuntRules.leadTime(prey.x - unit.x, prey.y - unit.y, prey.vel.x, prey.vel.y, unit.type.speed);
        return out.set(prey.x + prey.vel.x * time, prey.y + prey.vel.y * time);
    }

    /** Достают ли туда турели, опасные для летунов. Судим осторожно - как самые хрупкие из них. */
    public boolean covered(Team team, float x, float y){
        return brain.squads.dangerousAt(team, true, ThreatCost.light, x, y);
    }

    /** Свободна ли прямая дорога: напролом через зенитки за игроком не лезут. */
    private boolean clearLine(Team team, float x, float y, float toX, float toY){
        float dx = toX - x, dy = toY - y;
        int steps = Math.max(1, (int)(Math.sqrt(dx * dx + dy * dy) / IntelGrid.cellSize));
        for(int i = 0; i <= steps; i++){
            if(covered(team, x + dx * i / steps, y + dy * i / steps)) return false;
        }
        return true;
    }

    private static boolean huntable(Team team, @Nullable Unit prey){
        //турель под управлением игрока - тоже «юнит», но ловить её незачем
        return prey != null && prey.isAdded() && !prey.dead && !(prey instanceof BlockUnitc) && prey.team != team
            && prey.team != Team.derelict && prey.targetable(team) && !prey.inFogTo(team);
    }

    /** @return false - охота окончена */
    private boolean carryOn(Hunt hunt, float now){
        Unit prey = hunt.prey;
        if(!hunt.player.isAdded() || hunt.player.unit() != prey || !huntable(hunt.team, prey)
            || now - hunt.since >= HuntRules.duration) return false;
        if(!covered(hunt.team, prey.x, prey.y)){
            hunt.coveredSince = Member.never;
        }else{
            if(hunt.coveredSince == Member.never) hunt.coveredSince = now;
            if(now - hunt.coveredSince >= HuntRules.coverGrace) return false;
        }

        for(int i = hunt.hunters.size - 1; i >= 0; i--){
            Member m = hunt.hunters.get(i);
            boolean stays = m.present() && m.unit.team == hunt.team && m.owner.canHunt()
                && m.unit.within(prey, HuntRules.loseRadius);
            if(stays){
                if(!covered(hunt.team, m.unit.x, m.unit.y)){
                    m.burnSince = Member.never;
                }else{
                    if(m.burnSince == Member.never) m.burnSince = now;
                    stays = now - m.burnSince < HuntRules.burnGrace;
                }
            }
            if(stays) continue;
            m.hunt = null;
            hunt.hunters.remove(i);
        }
        if(hunt.hunters.isEmpty()) return false;
        findCover(hunt);
        return true;
    }

    private static void release(Hunt hunt){
        for(int i = 0; i < hunt.hunters.size; i++) hunt.hunters.get(i).hunt = null;
        hunt.hunters.clear();
    }

    private void noteBuilders(float now){
        for(int i = 0; i < Groups.player.size(); i++){
            Player player = Groups.player.index(i);
            Unit unit = player.unit();
            if(unit != null && unit.isAdded() && unit.activelyBuilding()) builtAt.put(player.id, now);
        }
    }

    /** Строит или только что строил. */
    private boolean building(Player player, float now){
        return builtAt.containsKey(player.id) && now - builtAt.get(player.id, 0f) <= HuntRules.buildMemory;
    }

    /** Игроки с юнитами: сперва строящие, а внутри каждой половины - начиная с тех, у кого свои дальше всего. */
    private void sortByPriority(float now){
        order.clear();
        loneliness.clear();
        for(int i = 0; i < Groups.player.size(); i++){
            Player player = Groups.player.index(i);
            Unit unit = player.unit();
            if(unit == null || !unit.isAdded()) continue;
            float nearest = Float.MAX_VALUE;
            for(int j = 0; j < Groups.player.size(); j++){
                Unit other = Groups.player.index(j).unit();
                if(j == i || other == null || !other.isAdded() || other.team != unit.team) continue;
                nearest = Math.min(nearest, unit.dst2(other));
            }
            boolean builds = building(player, now);
            int at = 0;
            while(at < order.size){
                boolean other = building(order.get(at), now);
                if(other == builds ? loneliness.get(at) < nearest : builds) break;
                at++;
            }
            order.insert(at, player);
            loneliness.insert(at, nearest);
        }
    }

    private void consider(Squads squads, Team team, Player player, float now){
        int key = player.id * 256 + team.id;
        Unit prey = player.unit();
        if(!huntable(team, prey) || covered(team, prey.x, prey.y)){
            openSince.remove(key, 0f);
            return;
        }
        if(!openSince.containsKey(key)) openSince.put(key, now);
        if(now - openSince.get(key, now) < HuntRules.exposure(building(player, now))
            || now < readyAt.get(player.id, 0f)) return;
        for(int i = 0; i < list.size; i++){
            if(list.get(i).player == player) return;
        }

        gather(squads, team, prey);
        if(pool.size >= HuntRules.minHunters){
            pool.sort(m -> m.unit.dst2(prey));
            Hunt hunt = new Hunt(team, player, prey, now);
            for(int i = 0; i < Math.min(pool.size, HuntRules.maxHunters); i++){
                Member m = pool.get(i);
                squads.leave(m);
                m.hunt = hunt;
                m.burnSince = Member.never;
                hunt.hunters.add(m);
            }
            list.add(hunt);
            findCover(hunt);
        }
        pool.clear();
    }

    /** Свободные быстрые летуны поблизости, которые достают до добычи и могут долететь, не заходя под огонь. */
    private void gather(Squads squads, Team team, Unit prey){
        pool.clear();
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.team != team || unit.dead || !(unit.controller() instanceof SquadMember owner)
                || !unit.within(prey, HuntRules.searchRadius)) continue;
            Member m = owner.member();
            if(m.hunt != null) continue;
            //до первого набора в отряды юнит у участника ещё не записан
            m.unit = unit;
            Squad squad = m.squad;
            if(owner.canHunt() && (prey.isFlying() ? unit.type.targetAir : unit.type.targetGround)
                //копящихся, ударивших и занятых особой задачей не отвлекаем
                && (squad == null || squad.state == Squad.State.march && squad.role == Squad.Role.none
                    && !squads.raids.busy(squad) && !squads.pincers.busy(squad))
                && clearLine(team, unit.x, unit.y, prey.x, prey.y)) pool.add(m);
        }
    }

    private void findCover(Hunt hunt){
        Unit prey = hunt.prey;
        float best = Float.MAX_VALUE;
        hunt.hasCover = false;
        Intel intel = brain.intel(hunt.team);
        if(intel != null){
            for(int i = 0; i < intel.turrets.size; i++){
                var turret = intel.turrets.get(i);
                if(!(turret.dpsAir > 0f)) continue;
                float distance = prey.dst2(turret.x, turret.y);
                if(distance < best){
                    best = distance;
                    hunt.coverX = turret.x;
                    hunt.coverY = turret.y;
                    hunt.hasCover = true;
                }
            }
        }
        if(hunt.hasCover) return;
        Seq<Building> cores = indexer.getEnemy(hunt.team, BlockFlag.core);
        for(int i = 0; i < cores.size; i++){
            Building core = cores.get(i);
            if(core.team != prey.team) continue;
            float distance = prey.dst2(core.x, core.y);
            if(distance < best){
                best = distance;
                hunt.coverX = core.x;
                hunt.coverY = core.y;
                hunt.hasCover = true;
            }
        }
    }
}
