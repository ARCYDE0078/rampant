package enginetest;

import arc.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.intel.*;

/** Этап 1: слои разведки. */
public class IntelTests{
    private final Rig rig;

    public IntelTests(Rig rig){
        this.rig = rig;
    }

    public void run(){
        layers();
        power();
        recon();
    }

    /** Турели, которым нужно питание или охлаждение, без них не угроза. */
    private void power(){
        rig.map(200, 200);
        Building parallax = rig.place(Blocks.parallax, 40, 60, Team.sharded);
        Building lancer = rig.place(Blocks.lancer, 110, 60, Team.sharded);
        Building meltdown = rig.place(Blocks.meltdown, 170, 60, Team.sharded);
        //мелтдаун 4×4 занимает тайлы 169..172, источник ставим вплотную снаружи
        rig.place(Blocks.powerSource, 168, 60, Team.sharded);
        //как будто мелтдаун уже отстрелялся: без охлаждения заряд не восстановится
        LaserTurret.LaserTurretBuild laser = (LaserTurret.LaserTurretBuild)meltdown;
        laser.reloadCounter = ((LaserTurret)Blocks.meltdown).reload;
        rig.step(130);
        IntelGrid g = rig.brain.intel(Team.crux).grid;
        rig.ok("параллакс без питания - не угроза", g.sample(g.air, parallax.x, parallax.y + 150f) == 0f);
        rig.ok("лансер без питания - не угроза", g.sample(g.ground, lancer.x, lancer.y + 100f) == 0f);
        rig.ok("мелтдаун без охлаждения - не угроза", g.sample(g.ground, meltdown.x, meltdown.y + 100f) == 0f,
            g.sample(g.ground, meltdown.x, meltdown.y + 100f));

        rig.place(Blocks.powerSource, 39, 60, Team.sharded);
        rig.place(Blocks.powerSource, 109, 60, Team.sharded);
        rig.step(130);
        rig.ok("параллакс получил питание", g.sample(g.air, parallax.x, parallax.y + 150f) > 0f, g.sample(g.air, parallax.x, parallax.y + 150f));
        rig.ok("лансер получил питание", g.sample(g.ground, lancer.x, lancer.y + 100f) > 0f, g.sample(g.ground, lancer.x, lancer.y + 100f));

        for(int i = 0; i < 100 && meltdown.liquids.get(Liquids.water) < meltdown.block.liquidCapacity - 1f; i++){
            meltdown.handleLiquid(meltdown, Liquids.water, 5f);
        }
        rig.step(70);
        rig.ok("мелтдаун с водой - угроза", g.sample(g.ground, meltdown.x, meltdown.y + 100f) > 0f, g.sample(g.ground, meltdown.x, meltdown.y + 100f));

        meltdown.liquids.clear();
        laser.reloadCounter = 0f;
        rig.step(70);
        rig.ok("сухой мелтдаун с готовым зарядом - ещё угроза", g.sample(g.ground, meltdown.x, meltdown.y + 100f) > 0f);

        lancer.enabled = false;
        rig.step(70);
        rig.ok("выключенная турель - не угроза", g.sample(g.ground, lancer.x, lancer.y + 100f) == 0f);
    }

    private void layers(){
        rig.map(200, 200);
        Building duo = rig.turret(Blocks.duo, 30, 30, Items.copper);
        Building scatter = rig.turret(Blocks.scatter, 110, 30, Items.lead);
        Building ripple = rig.turret(Blocks.ripple, 175, 40, Items.graphite);
        Building empty = rig.place(Blocks.duo, 30, 150, Team.sharded);
        rig.place(Blocks.powerSource, 109, 150, Team.sharded);
        Building parallax = rig.place(Blocks.parallax, 110, 150, Team.sharded);
        rig.step(130);

        Intel intel = rig.brain.intel(Team.crux);
        rig.ok("разведка для команды волн создана", intel != null);
        if(intel == null) return;
        IntelGrid g = intel.grid;
        rig.ok("для команды игрока разведки нет", rig.brain.intel(Team.sharded) == null, "команд:", rig.brain.intels.size);
        rig.ok("в списке все пять турелей", intel.turrets.size == 5, intel.turrets.size);
        for(TurretInfo t : intel.turrets){
            Building b = mindustry.Vars.world.build(t.pos);
            arc.util.Log.info("[RAMPANTTEST]      @: дальность @ (мин. @), урон/с по земле @, по воздуху @", b.block.name, t.range, t.minRange, t.dpsGround, t.dpsAir);
        }

        float near = g.sample(g.ground, duo.x + 100f, duo.y);
        rig.ok("двойная турель: угроза рядом есть", near > 0f, near);
        rig.ok("двойная турель: бьёт и по воздуху", g.sample(g.air, duo.x + 100f, duo.y) > 0f);
        rig.ok("двойная турель: дальше дальности угрозы нет", g.sample(g.ground, duo.x + 230f, duo.y) == 0f);

        rig.ok("рассеиватель: угроза по воздуху", g.sample(g.air, scatter.x + 150f, scatter.y) > 0f);
        rig.ok("рассеиватель: по земле не бьёт", g.sample(g.ground, scatter.x + 150f, scatter.y) == 0f);

        rig.ok("рипл: в рабочей зоне угроза по земле", g.sample(g.ground, ripple.x - 200f, ripple.y) > 0f);
        rig.ok("рипл: по воздуху не бьёт", g.sample(g.air, ripple.x - 200f, ripple.y) == 0f);
        rig.ok("рипл: вплотную мёртвая зона", g.sample(g.ground, ripple.x, ripple.y) == 0f, g.sample(g.ground, ripple.x, ripple.y));
        rig.ok("рипл: дальше дальности пусто", g.sample(g.ground, ripple.x - 340f, ripple.y) == 0f);

        rig.ok("пустая турель не считается угрозой",
            g.sample(g.ground, empty.x + 60f, empty.y) == 0f && g.sample(g.air, empty.x + 60f, empty.y) == 0f);

        float parallaxAir = g.sample(g.air, parallax.x + 150f, parallax.y);
        rig.ok("параллакс под питанием: угроза по воздуху без цели", parallaxAir > 0f, parallaxAir);
        rig.ok("параллакс: по земле не бьёт", g.sample(g.ground, parallax.x + 150f, parallax.y) == 0f);

        //пустую турель зарядили - угроза появилась без перезагрузки карты
        Rig.fill(empty, Items.copper);
        rig.step(70);
        rig.ok("зарядили турель - появилась угроза", g.sample(g.ground, empty.x + 60f, empty.y) > 0f);
        empty.tile.remove();
        rig.step(70);
        rig.ok("снесли турель - угроза пропала", g.sample(g.ground, empty.x + 60f, empty.y) == 0f && intel.turrets.size == 4);

        rig.step(130);
        Building core = Team.sharded.core();
        rig.ok("ценность: ядро", g.sample(g.value, core.x, core.y) >= 100f, g.sample(g.value, core.x, core.y));
        rig.ok("ценность: пустое место", g.sample(g.value, 1300f, 1300f) == 0f);
        rig.ok("ценность блоков по типам",
            intel.valueOf(Blocks.copperWall) == 0f && intel.valueOf(Blocks.conveyor) == 0f
            && intel.valueOf(Blocks.thoriumReactor) == 12f && intel.valueOf(Blocks.groundFactory) == 8f
            && intel.valueOf(Blocks.combustionGenerator) == 6f && intel.valueOf(Blocks.siliconSmelter) == 5f
            && intel.valueOf(Blocks.vault) == 4f && intel.valueOf(Blocks.mechanicalDrill) == 3f);

        //юниты противника
        Unit mine = UnitTypes.dagger.spawn(Team.sharded, 1300f, 900f);
        rig.step(70);
        rig.ok("юнит игрока виден как подвижная угроза", g.sample(g.mobileGround, mine.x, mine.y) > 0f, g.sample(g.mobileGround, mine.x, mine.y));
        rig.ok("подвижная угроза не смешивается с турелями", g.sample(g.ground, mine.x, mine.y) == 0f);
        float mx = mine.x, my = mine.y;
        mine.kill();
        rig.step(70);
        rig.ok("юнит погиб - подвижная угроза пропала", g.sample(g.mobileGround, mx, my) == 0f);
        rig.ok("потери игрока в память ИИ не идут", g.sample(g.deaths, mx, my) == 0f);

        //свои потери
        Unit enemy = UnitTypes.dagger.spawn(Team.crux, 1300f, 1300f);
        rig.step(1);
        float ex = enemy.x, ey = enemy.y;
        enemy.kill();
        rig.step(5);
        float fresh = g.sample(g.deaths, ex, ey);
        rig.ok("гибель своего юнита запоминается", fresh > 0f, fresh);
        rig.step(3600);
        float later = g.sample(g.deaths, ex, ey);
        rig.ok("через минуту память вдвое слабее", later > fresh * 0.4f && later < fresh * 0.6f, fresh, "->", later);

        //выключенный мод ничего не считает
        Core.settings.put(Brain.setEnabled, false);
        rig.turret(Blocks.duo, 30, 150, Items.copper);
        rig.step(130);
        rig.ok("выключенный мод разведку не ведёт", rig.brain.intel(Team.crux) == null && intel.turrets.size == 4,
            intel.turrets.size);
        Core.settings.put(Brain.setEnabled, true);
        rig.step(70);
        Intel back = rig.brain.intel(Team.crux);
        rig.ok("включили обратно - разведка собрана заново", back != null && back.turrets.size == 5,
            back == null ? -1 : back.turrets.size);
        intel = back;

        //другая карта - другая разведка
        rig.map(120, 90);
        rig.step(70);
        Intel next = rig.brain.intel(Team.crux);
        rig.ok("после смены карты сетка нового размера", next != null && next != intel && next.grid.width == 30 && next.grid.height == 23);
    }

    private void recon(){
        Core.settings.put(Brain.setRecon, true);
        rig.map(200, 200);
        Building duo = rig.turret(Blocks.duo, 100, 100, Items.copper);
        rig.step(130);
        Intel intel = rig.brain.intel(Team.crux);
        IntelGrid g = intel.grid;
        rig.ok("разведка: неувиденная турель известна списку, но не карте",
            intel.turrets.size == 1 && intel.seenCount() == 0 && g.sample(g.ground, duo.x + 100f, duo.y) == 0f);

        //ближе дальности обзора, но дальше дальности стрельбы
        Unit scout = UnitTypes.dagger.spawn(Team.crux, duo.x + 228f, duo.y);
        rig.step(70);
        rig.ok("разведка: свой юнит рядом - турель замечена", intel.seenCount() == 1 && g.sample(g.ground, duo.x + 100f, duo.y) > 0f);

        scout.remove();
        rig.step(130);
        rig.ok("разведка: увиденное не забывается", intel.seenCount() == 1 && g.sample(g.ground, duo.x + 100f, duo.y) > 0f);

        duo.tile.remove();
        Building scatter = rig.turret(Blocks.scatter, 100, 100, Items.lead);
        rig.step(70);
        rig.ok("разведка: новая турель на старом месте снова неизвестна",
            intel.turrets.size == 1 && intel.seenCount() == 0 && g.sample(g.air, scatter.x + 150f, scatter.y) == 0f);

        Core.settings.put(Brain.setRecon, false);
        rig.step(70);
        rig.ok("разведка выключена - ИИ знает все турели", g.sample(g.air, scatter.x + 150f, scatter.y) > 0f);
    }
}
