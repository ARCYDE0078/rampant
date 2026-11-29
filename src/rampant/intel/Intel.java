package rampant.intel;

import arc.struct.*;
import arc.util.*;
import mindustry.entities.bullet.*;
import mindustry.entities.pattern.*;
import mindustry.game.*;
import mindustry.game.Teams.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.units.*;
import mindustry.world.meta.*;
import rampant.logic.*;

import java.util.*;

import static mindustry.Vars.*;

/** Что одна команда ИИ знает о противнике. */
public class Intel{
    /** Запас к дальности: юнит с краю клетки уже под огнём, даже если центр клетки - нет. */
    public static final float rangeMargin = 12f;
    /** С какого расстояния сверх дальности турель считается замеченной. */
    public static final float sightMargin = 80f;
    /** За сколько тиков память о потерях ослабевает вдвое. */
    public static final float deathHalfLife = 60f * 60f;
    private static final float deathRadius = 48f;
    /** За сколько тиков для прокладки путей забывается половина угрозы пропавшей или разряженной турели. */
    public static final float routeHalfLife = 15f * 60f;

    public final Team team;
    public final IntelGrid grid;
    /** Что из чужого стоит громить налётом. */
    public final RaidIntel raids;
    /** Память об огне по земле по каждой турели - из неё тепловая карта для прокладки дорог. */
    public final FireMemory fire = new FireMemory();
    /** По чему к турелям идут патроны и жидкость; обходится, только когда кому-то понадобилось. */
    public final Feeders feeders = new Feeders();

    /** Турели противника с последнего обхода. */
    public final Seq<TurretInfo> turrets = new Seq<>(false);
    private final Seq<TurretInfo> pool = new Seq<>(false);
    /** Замеченные турели: позиция -> id блока. Если на том же месте построили другую, она снова неизвестна. */
    private final IntIntMap seen = new IntIntMap();
    private final IntSeq blockIds = new IntSeq();
    /** Свои стреляющие турели, пары x, y. */
    public final FloatSeq ownTurrets = new FloatSeq();

    /** Ценность по id блока; NaN - ещё не считали. */
    private float[] valueCache;
    private float[] unitX = new float[64], unitY = new float[64];

    public Intel(Team team, int tilesWide, int tilesHigh){
        this.team = team;
        grid = new IntelGrid(tilesWide, tilesHigh);
        raids = new RaidIntel(this);
    }

    /** Обходит турели противника, отмечает замеченные и перерисовывает слои угрозы. */
    public void updateThreat(boolean recon){
        updateThreat(recon, 0f);
    }

    /** @param ticks сколько игрового времени прошло с прошлого обхода - на столько забывается старая угроза */
    public void updateThreat(boolean recon, float ticks){
        scanTurrets();
        updateSeen();
        raids.watchTurrets(recon, ticks);
        rasterize(recon);
        updateCover();

        float keep = (float)Math.pow(0.5, ticks / routeHalfLife);
        IntelGrid.follow(grid.routeGround, grid.ground, keep);
        IntelGrid.follow(grid.routeAir, grid.air, keep);
        rememberFire(recon, keep);
    }

    private void rememberFire(boolean recon, float keep){
        fire.fade(keep);
        for(int i = 0; i < turrets.size; i++){
            TurretInfo t = turrets.get(i);
            if(recon && !t.seen) continue;
            fire.report(t.pos, t.x, t.y, t.range, t.minRange, t.dpsGround);
        }
    }

    /** Тепловая карта огня по земле, по которой прокладываются дороги. */
    public FireDiscs groundFire(){
        return fire.discs(rangeMargin);
    }

    private void scanTurrets(){
        pool.addAll(turrets);
        turrets.clear();
        blockIds.clear();

        Seq<Building> found = indexer.getEnemy(team, BlockFlag.turret);
        for(int i = 0; i < found.size; i++){
            Building build = found.get(i);
            if(!(build instanceof BaseTurret.BaseTurretBuild turret) || !build.isValid()) continue;

            //строительные турели и ПВО по снарядам юнитов не бьют
            boolean hitsGround = hits(build.block, false), hitsAir = hits(build.block, true);
            if(!hitsGround && !hitsAir) continue;

            float dps = dpsOf(turret);
            if(!(dps > 0f)) dps = 0f;

            TurretInfo info = pool.size > 0 ? pool.pop() : new TurretInfo();
            info.pos = build.pos();
            info.x = build.x;
            info.y = build.y;
            info.range = turret.range();
            info.minRange = build instanceof Turret.TurretBuild tb ? tb.minRange() : 0f;
            info.dpsGround = hitsGround ? dps : 0f;
            info.dpsAir = hitsAir ? dps : 0f;
            info.antiAir = hitsAir;
            info.splash = dps > 0f ? splashOf(turret) : 0f;
            info.heavy = dps > 0f ? heavyOf(turret) : 0f;
            info.seen = seen.get(info.pos, -1) == build.block.id;
            info.starving = starvingOf(turret);
            turrets.add(info);
            blockIds.add(build.block.id);
        }
    }

    /** Читается из боеприпаса, а не из блока: от патронов зависит, взрывается ли выстрел и насколько широко. */
    private static float splashOf(BaseTurret.BaseTurretBuild turret){
        if(!(turret instanceof Turret.TurretBuild build)) return 0f;
        BulletType bullet = build.peekAmmo();
        if(bullet == null) return 0f;
        float splash = bullet.splashDamage > 0f ? bullet.splashDamageRadius : 0f;
        BulletType frag = bullet.fragBullet;
        if(frag != null && frag.splashDamage > 0f) splash = Math.max(splash, frag.splashDamageRadius);
        return Math.max(0f, splash);
    }

    private static float heavyOf(BaseTurret.BaseTurretBuild turret){
        if(!(turret instanceof Turret.TurretBuild build)) return 0f;
        Turret type = (Turret)build.block;
        float volley = volley(type, build.peekAmmo());
        return BaitRules.heavy(volley, type.reload, build.range()) ? volley : 0f;
    }

    /**
     * Урон одного залпа этим боеприпасом. У турелей с лучом (мелтдаун, непрерывные) паузы между
     * «выстрелами» устроены иначе, их залпом не считаем.
     */
    public static float volley(Turret turret, @Nullable BulletType bullet){
        if(bullet == null || turret instanceof LaserTurret || turret instanceof ContinuousTurret) return 0f;
        float shot = 0f;
        if(bullet.spawnUnit != null){
            //ракета сама почти не бьёт: весь урон в том, что у неё внутри
            for(Weapon weapon : bullet.spawnUnit.weapons){
                shot += Math.max(0f, weapon.bullet.damage) + Math.max(0f, weapon.bullet.splashDamage);
            }
        }else{
            shot = Math.max(0f, bullet.damage) + Math.max(0f, bullet.splashDamage);
        }
        return bullets(turret.shoot) * shot;
    }

    /**
     * Сколько снарядов вылетает за выстрел. Считается по устройству узора: у составного (смайт) своё
     * shots равно единице, а вызывать сам узор нельзя - некоторые тратят общий генератор случайных чисел.
     */
    static int bullets(ShootPattern pattern){
        if(pattern instanceof ShootMulti multi){
            int branches = 0;
            for(ShootPattern branch : multi.dest) branches += bullets(branch);
            return bullets(multi.source) * branches;
        }
        //спираль пускает снаряды парами
        return pattern instanceof ShootHelix ? pattern.shots * 2 : pattern.shots;
    }

    private static boolean hits(Block block, boolean air){
        if(block instanceof Turret type) return air ? type.targetAir : type.targetGround;
        if(block instanceof TractorBeamTurret type) return air ? type.targetAir : type.targetGround;
        return false;
    }

    /** Где отступающих прикроют свои: только турели, которые способны стрелять прямо сейчас. */
    private void updateCover(){
        IntelGrid.clear(grid.coverGround);
        IntelGrid.clear(grid.coverAir);
        ownTurrets.clear();

        Seq<Building> found = indexer.getFlagged(team, BlockFlag.turret);
        for(int i = 0; i < found.size; i++){
            Building build = found.get(i);
            if(!(build instanceof BaseTurret.BaseTurretBuild turret) || !build.isValid()) continue;

            boolean hitsGround = hits(build.block, false), hitsAir = hits(build.block, true);
            if(!hitsGround && !hitsAir) continue;
            float dps = dpsOf(turret);
            if(!(dps > 0f)) continue;

            ownTurrets.add(build.x, build.y);
            //запас здесь внутрь: у самого края прикрытия противника турель ещё не достанет
            float radius = turret.range() - rangeMargin;
            float minRange = build instanceof Turret.TurretBuild tb ? tb.minRange() : 0f;
            float minRadius = minRange > 0f ? minRange + rangeMargin : 0f;
            if(hitsGround) grid.addDisc(grid.coverGround, build.x, build.y, radius, minRadius, dps);
            if(hitsAir) grid.addDisc(grid.coverAir, build.x, build.y, radius, minRadius, dps);
        }
    }

    /**
     * Лазерная турель (мелтдаун) перезаряжается только охлаждением, о чём оценка игры не знает:
     * сухая опасна, лишь пока идёт луч или остался готовый заряд.
     */
    private static boolean dryLaser(BaseTurret.BaseTurretBuild turret){
        return turret instanceof LaserTurret.LaserTurretBuild laser && ((LaserTurret)laser.block).coolant != null
            && laser.bullets.isEmpty() && laser.reloadCounter > 0f && laser.liquids.currentAmount() <= 0.001f;
    }

    /** Нечем или не на чем стрелять. */
    private static boolean starvingOf(BaseTurret.BaseTurretBuild turret){
        if(turret.potentialEfficiency <= 0f || dryLaser(turret)) return true;
        //под читом турели патроны не нужны, а жидкостная при этом всё равно отвечает, что их нет
        return turret instanceof Turret.TurretBuild build && !build.cheating() && !build.hasAmmo();
    }

    /** Урон в секунду, который турель способна выдать прямо сейчас; без патронов или питания - 0. */
    private static float dpsOf(BaseTurret.BaseTurretBuild turret){
        return dryLaser(turret) ? 0f : TurretFire.dps(turret);
    }

    /** Турель замечена, если рядом оказался свой юнит или она по нему целится. */
    private void updateSeen(){
        int count = 0;
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.team != team) continue;
            if(count == unitX.length){
                unitX = Arrays.copyOf(unitX, count * 2);
                unitY = Arrays.copyOf(unitY, count * 2);
            }
            unitX[count] = unit.x;
            unitY[count] = unit.y;
            count++;
        }

        for(int i = 0; i < turrets.size; i++){
            TurretInfo info = turrets.get(i);
            if(info.seen) continue;

            boolean spotted = world.build(info.pos) instanceof Turret.TurretBuild tb
                && tb.target instanceof Unit target && target.team == team;

            float reach = info.range + sightMargin, reach2 = reach * reach;
            for(int u = 0; u < count && !spotted; u++){
                float dx = unitX[u] - info.x, dy = unitY[u] - info.y;
                spotted = dx * dx + dy * dy <= reach2;
            }

            if(spotted){
                info.seen = true;
                seen.put(info.pos, blockIds.get(i));
            }
        }
    }

    private void rasterize(boolean recon){
        IntelGrid.clear(grid.ground);
        IntelGrid.clear(grid.air);
        IntelGrid.clear(grid.splashGround);
        IntelGrid.clear(grid.splashAir);

        for(int i = 0; i < turrets.size; i++){
            TurretInfo t = turrets.get(i);
            if(recon && !t.seen) continue;
            float radius = t.range + rangeMargin;
            float minRadius = Math.max(0f, t.minRange - rangeMargin);
            if(t.dpsGround > 0f) grid.addDisc(grid.ground, t.x, t.y, radius, minRadius, t.dpsGround);
            if(t.dpsAir > 0f) grid.addDisc(grid.air, t.x, t.y, radius, minRadius, t.dpsAir);
            if(!(t.splash >= SpreadRules.minSplash)) continue;
            //расходиться начинают на подходе, пока ещё не стреляют
            float near = radius + SpreadRules.approach;
            float inner = Math.max(0f, minRadius - SpreadRules.approach);
            if(t.dpsGround > 0f) grid.maxDisc(grid.splashGround, t.x, t.y, near, inner, t.splash);
            if(t.dpsAir > 0f) grid.maxDisc(grid.splashAir, t.x, t.y, near, inner, t.splash);
        }
    }

    /** Вооружённые юниты противника: от них отступают и их обходят, но они быстро перемещаются. */
    public void updateMobile(){
        IntelGrid.clear(grid.mobileGround);
        IntelGrid.clear(grid.mobileAir);

        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.team == team || unit.team == Team.derelict) continue;

            UnitType type = unit.type;
            float dps = type.estimateDps();
            if(!(dps > 0f) || !(type.maxRange > 0f)) continue;

            float radius = type.maxRange + rangeMargin;
            if(type.targetGround) grid.addDisc(grid.mobileGround, unit.x, unit.y, radius, 0f, dps);
            if(type.targetAir) grid.addDisc(grid.mobileAir, unit.x, unit.y, radius, 0f, dps);
        }
    }

    public void updateValue(){
        IntelGrid.clear(grid.value);

        Seq<TeamData> present = state.teams.present;
        for(int i = 0; i < present.size; i++){
            TeamData data = present.get(i);
            if(data.team == team || data.team == Team.derelict) continue;

            Seq<Building> buildings = data.buildings;
            for(int j = 0; j < buildings.size; j++){
                Building build = buildings.get(j);
                float v = valueOf(build.block);
                if(v > 0f) grid.value[grid.index(build.x, build.y)] += v;
            }
        }
    }

    public float valueOf(Block block){
        if(valueCache == null || valueCache.length <= block.id){
            valueCache = new float[Math.max(content.blocks().size, block.id + 1)];
            Arrays.fill(valueCache, Float.NaN);
        }
        float cached = valueCache[block.id];
        if(Float.isNaN(cached)) cached = valueCache[block.id] = computeValue(block);
        return cached;
    }

    private static float computeValue(Block block){
        if(block.flags.contains(BlockFlag.core)) return 100f;
        if(block.flags.contains(BlockFlag.reactor)) return 12f;
        if(block instanceof UnitBlock || block instanceof UnitAssembler) return 8f;
        if(block.flags.contains(BlockFlag.generator)) return 6f;
        if(block.flags.contains(BlockFlag.factory) || block.flags.contains(BlockFlag.launchPad)) return 5f;
        if(block.flags.contains(BlockFlag.turret) || block.flags.contains(BlockFlag.storage)) return 4f;
        if(block.flags.contains(BlockFlag.drill) || block.flags.contains(BlockFlag.battery)
            || block.flags.contains(BlockFlag.repair)) return 3f;
        return 0f;
    }

    /** Свой юнит погиб - запоминаем место; крупные потери помнятся сильнее. */
    public void unitLost(Unit unit){
        float weight = 1f + (float)Math.sqrt(Math.max(0f, unit.maxHealth)) / 20f;
        grid.addDisc(grid.deaths, unit.x, unit.y, deathRadius, 0f, weight);
    }

    public void fadeDeaths(float ticks){
        IntelGrid.decay(grid.deaths, (float)Math.pow(0.5, ticks / deathHalfLife));
    }

    public int seenCount(){
        int n = 0;
        for(int i = 0; i < turrets.size; i++){
            if(turrets.get(i).seen) n++;
        }
        return n;
    }
}
