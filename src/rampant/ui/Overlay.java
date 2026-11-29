package rampant.ui;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import mindustry.ai.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Тепловая карта того, что видит ИИ. Только для отладки и любопытства. */
public class Overlay{
    public static final String setHeatmap = "rampant-heatmap";
    public static final int off = 0, ground = 1, air = 2, mobile = 3, value = 4, deaths = 5, routes = 6, modes = 7;

    private static final Color unseenColor = Color.valueOf("8a8a8a");
    /** Маршруты по земле для лёгких, средних и тяжёлых юнитов. */
    private static final Color[] groundRouteColors = {Color.valueOf("ffd37f"), Color.valueOf("ff7a3d"), Color.valueOf("d94dff")};
    private static final Color airRouteColor = Color.valueOf("6ecdec");
    private static final Color huntColor = Color.valueOf("9b7bff");
    private static final Color gatherColor = Color.valueOf("fff48a"), assaultColor = Color.valueOf("ff4a4a"),
        escortColor = Color.valueOf("84f491"), callColor = Color.valueOf("ff9f43"),
        retreatColor = Color.valueOf("f2f2f2"), kiteColor = Color.valueOf("ff8ad8"),
        carryColor = Color.valueOf("a98bff"), flankColor = Color.valueOf("4a7bff"),
        decoyColor = Color.valueOf("b0ff3d"), raidColor = Color.valueOf("12d6a0"),
        baitColor = Color.valueOf("ffc8a0"), mendColor = Color.valueOf("c99366"),
        guardColor = Color.valueOf("ff5fb0");

    private final Brain brain;
    /** Тепловая карта видимого куска; растёт по мере надобности. */
    private float[] heat = new float[0];
    private static final int shades = 12;

    public Overlay(Brain brain){
        this.brain = brain;
    }

    public static int mode(){
        return Core.settings.getInt(setHeatmap, off);
    }

    public static void cycle(){
        int next = (mode() + 1) % modes;
        Core.settings.put(setHeatmap, next);
        if(ui != null) ui.showInfoToast(Core.bundle.get("rampant.heatmap." + next), 2f);
    }

    public void draw(){
        int mode = mode();
        if(mode <= off || mode >= modes || !brain.active()) return;
        Intel intel = brain.intel(state.rules.waveTeam);
        if(intel == null) intel = brain.intels.size > 0 ? brain.intels.first() : null;
        if(intel == null) return;

        if(mode == routes){
            drawRoutes();
            return;
        }

        if(mode == ground){
            drawFire(intel);
            return;
        }

        IntelGrid grid = intel.grid;
        float half = IntelGrid.cellSize / 2f;
        float camX = Core.camera.position.x, camY = Core.camera.position.y;
        float halfW = Core.camera.width / 2f + IntelGrid.cellSize, halfH = Core.camera.height / 2f + IntelGrid.cellSize;
        int x0 = grid.cellX(camX - halfW), x1 = grid.cellX(camX + halfW);
        int y0 = grid.cellY(camY - halfH), y1 = grid.cellY(camY + halfH);

        //значение, при котором клетка закрашивается в полную силу: шкала постоянная, чтобы цвета можно было сравнивать
        float full = mode == value ? 100f : mode == deaths ? 12f : 600f;
        float logFull = (float)Math.log1p(full);
        Color color = mode == air ? Color.sky
            : mode == mobile ? Color.orange : mode == value ? Color.gold : Color.violet;

        //нас вызывают в начале кадра, до пола и построек. Глубину обязательно вернуть: Draw.reset() этого
        //не делает, и всё, что игра дальше рисует без своей глубины, легло бы поверх мира - экран чернел
        float previousZ = Draw.z();
        Draw.z(Layer.overlayUI - 1f);
        for(int cy = y0; cy <= y1; cy++){
            for(int cx = x0; cx <= x1; cx++){
                int i = cx + cy * grid.width;
                float v;
                switch(mode){
                    case air: v = grid.air[i]; break;
                    case mobile: v = Math.max(grid.mobileGround[i], grid.mobileAir[i]); break;
                    case value: v = grid.value[i]; break;
                    default: v = grid.deaths[i];
                }
                if(v <= 0f) continue;
                float strength = Mathf.clamp((float)Math.log1p(v) / logFull);
                Draw.color(color, 0.08f + 0.5f * strength);
                Fill.rect(IntelGrid.center(cx), IntelGrid.center(cy), half * 2f - 1f, half * 2f - 1f);
            }
        }

        if(mode == air) drawTurretMarks(intel, camX, camY, halfW, halfH);
        Draw.reset();
        Draw.z(previousZ);
    }

    /** Огонь по земле - по тайлам: ровно та карта, по которой прокладываются наземные дороги. */
    private void drawFire(Intel intel){
        float camX = Core.camera.position.x, camY = Core.camera.position.y;
        float halfW = Core.camera.width / 2f + tilesize, halfH = Core.camera.height / 2f + tilesize;
        int x0 = Math.max(0, (int)((camX - halfW) / tilesize)), x1 = Math.min(world.width() - 1, (int)((camX + halfW) / tilesize));
        int y0 = Math.max(0, (int)((camY - halfH) / tilesize)), y1 = Math.min(world.height() - 1, (int)((camY + halfH) / tilesize));
        int width = x1 - x0 + 1, height = y1 - y0 + 1;
        if(width <= 0 || height <= 0) return;
        if(heat.length < width * height) heat = new float[width * height];
        intel.groundFire().raster(heat, x0, y0, width, height);

        float logFull = (float)Math.log1p(600f);
        float previousZ = Draw.z();
        Draw.z(Layer.overlayUI - 1f);
        for(int y = 0; y < height; y++){
            //соседние тайлы одного оттенка рисуются одной полосой: иначе на дальнем зуме их десятки тысяч
            int from = 0, shade = 0;
            for(int x = 0; x <= width; x++){
                int next = 0;
                if(x < width){
                    float v = heat[x + y * width];
                    if(v > 0f) next = 1 + (int)(Mathf.clamp((float)Math.log1p(v) / logFull) * (shades - 1));
                }
                if(next == shade) continue;
                if(shade > 0){
                    Draw.color(Color.scarlet, 0.08f + 0.5f * shade / shades);
                    Fill.rect((x0 + (from + x - 1) / 2f) * tilesize, (y0 + y) * tilesize, (x - from) * tilesize, tilesize);
                }
                from = x;
                shade = next;
            }
        }

        drawTurretMarks(intel, camX, camY, halfW, halfH);
        Draw.reset();
        Draw.z(previousZ);
    }

    /** Дороги, по которым сейчас пойдут враги: тёплые цвета - по земле, голубые - по воздуху. */
    private void drawRoutes(){
        //чтобы дороги от точек появления было видно и до первой волны
        if(brain.uses(Tactic.groundAvoid) && state.rules.waves){
            brain.routes.ground(state.rules.waveTeam, Pathfinder.costGround, ThreatCost.light, true);
        }

        float camX = Core.camera.position.x, camY = Core.camera.position.y;
        float halfW = Core.camera.width / 2f + IntelGrid.cellSize, halfH = Core.camera.height / 2f + IntelGrid.cellSize;

        float previousZ = Draw.z();
        Draw.z(Layer.overlayUI - 1f);
        var slots = brain.routes.slots();
        for(int s = 0; s < slots.size; s++){
            Routes.Slot slot = slots.get(s);
            RouteField field = slot.field();
            if(field == null) continue;

            Draw.color(slot.raid() ? raidColor : slot.air ? airRouteColor : slot.flank() ? flankColor
                : groundRouteColors[slot.toughness], 0.75f);
            //лёгкие линии шире, тяжёлые уже - там, где дороги совпадают, видно все цвета
            Lines.stroke(slot.air ? 2f : 4f - slot.toughness);
            for(int[] path : field.paths){
                for(int i = 1; i < path.length; i++){
                    float ax = routeX(slot, field, path[i - 1]), ay = routeY(slot, field, path[i - 1]);
                    float bx = routeX(slot, field, path[i]), by = routeY(slot, field, path[i]);
                    if(Math.abs(ax - camX) > halfW || Math.abs(ay - camY) > halfH) continue;
                    Lines.line(ax, ay, bx, by);
                }
            }
        }
        drawSquads();
        drawRaids();
        drawHunts();
        drawCarriers();
        Draw.reset();
        Draw.z(previousZ);
    }

    private static float routeX(Routes.Slot slot, RouteField field, int node){
        int x = node % field.width;
        return slot.air ? IntelGrid.center(x) : x * tilesize;
    }

    private static float routeY(Routes.Slot slot, RouteField field, int node){
        int y = node / field.width;
        return slot.air ? IntelGrid.center(y) : y * tilesize;
    }

    /**
     * Жёлтый круг - место сбора отряда, красное колечко - середина ударившего. Зелёные линии идут от
     * саппортов к тем, кого они прикрывают. Красный крест - пролом, оранжевое кольцо - зов о помощи.
     * Белая линия с квадратом - куда отряд отходит, красный треугольник - идёт до конца. Розовый пунктир -
     * какую турель расстреливают издалека, голубое кольцо вокруг юнита - он перелетает. Ромб у отряда -
     * особая задача: синий и салатовый - клещи (обход и приманка), бирюзовый - налёт, малиновый - защита
     * своей базы (малиновое кольцо - где по ней бьют). Знак паузы над юнитом - пережидает тяжёлый залп, пока
     * вперёд идут дешёвые. Коричневая линия с крестиком над юнитом - раненый отходит к лекарю.
     */
    private void drawSquads(){
        for(Squad squad : brain.squads.list()){
            if(squad.state() == Squad.State.gather){
                Draw.color(gatherColor, 0.9f);
                Lines.stroke(2f);
                Lines.circle(squad.rallyX(), squad.rallyY(), squad.rallyRadius());
            }else if(squad.state() == Squad.State.assault){
                Draw.color(assaultColor, 0.9f);
                Lines.stroke(2f);
                Lines.circle(squad.x(), squad.y(), 12f);
            }else if(squad.state() == Squad.State.retreat){
                Draw.color(retreatColor, 0.9f);
                Lines.stroke(2f);
                Lines.line(squad.x(), squad.y(), squad.refugeX(), squad.refugeY());
                Lines.square(squad.refugeX(), squad.refugeY(), 9f);
            }else if(squad.state() == Squad.State.charge){
                Draw.color(assaultColor);
                Lines.stroke(3f);
                Lines.poly(squad.x(), squad.y(), 3, 18f, 90f);
            }
            if(squad.role() != Squad.Role.none){
                Draw.color(squad.role() == Squad.Role.flank ? flankColor
                    : squad.role() == Squad.Role.raid ? raidColor
                    : squad.role() == Squad.Role.guard ? guardColor : decoyColor, 0.95f);
                Lines.stroke(2.5f);
                Lines.square(squad.x(), squad.y(), 22f, 45f);
            }
            Draw.color(escortColor, 0.8f);
            Lines.stroke(1.5f);
            for(Member member : squad.members()){
                Unit unit = member.unit(), anchor = member.anchor();
                if(anchor != null) Lines.line(unit.x, unit.y, anchor.x, anchor.y);
            }
            Draw.color(mendColor, 0.95f);
            Lines.stroke(2f);
            for(Member member : squad.members()){
                Unit unit = member.unit(), medic = member.medic();
                if(medic == null) continue;
                Lines.line(unit.x, unit.y, medic.x, medic.y);
                float top = unit.y + unit.hitSize / 2f + 7f;
                Lines.line(unit.x - 4f, top, unit.x + 4f, top);
                Lines.line(unit.x, top - 4f, unit.x, top + 4f);
            }
            drawRoles(squad);
        }

        for(Hotspots.Spot spot : brain.squads.hotspots.all()){
            if(!spot.active()) continue;
            Lines.stroke(3f);
            if(spot.kind == Hotspots.Kind.breach){
                Draw.color(assaultColor);
                Lines.line(spot.x() - 10f, spot.y() - 10f, spot.x() + 10f, spot.y() + 10f);
                Lines.line(spot.x() - 10f, spot.y() + 10f, spot.x() + 10f, spot.y() - 10f);
            }else{
                Draw.color(callColor);
                Lines.circle(spot.x(), spot.y(), 18f);
            }
        }

        Draw.color(guardColor);
        Lines.stroke(3f);
        for(Guards.Alarm alarm : brain.squads.guards.list()){
            if(alarm.active()) Lines.circle(alarm.x(), alarm.y(), 24f);
        }
    }

    /** Бирюзовые кресты - постройки, которые идут громить налётчики. */
    private void drawRaids(){
        Draw.color(raidColor, 0.95f);
        Lines.stroke(2f);
        for(Raids.Plan plan : brain.squads.raids.plans()){
            if(!plan.active()) continue;
            for(int i = 0; i < plan.targets().size; i++){
                Building build = world.build(plan.targets().get(i));
                if(build == null) continue;
                float half = build.block.size * tilesize / 2f;
                Lines.line(build.x - half, build.y - half, build.x + half, build.y + half);
                Lines.line(build.x - half, build.y + half, build.x + half, build.y - half);
            }
        }
    }

    /** Фиолетовые линии идут от охотников к юниту игрока, которого они ловят. */
    private void drawHunts(){
        Draw.color(huntColor, 0.9f);
        Lines.stroke(1.5f);
        for(Hunts.Hunt hunt : brain.squads.hunts.list()){
            Unit prey = hunt.prey();
            Lines.circle(prey.x, prey.y, prey.hitSize / 2f + 6f);
            for(Member member : hunt.hunters()){
                Unit unit = member.unit();
                Lines.line(unit.x, unit.y, prey.x, prey.y);
            }
        }
    }

    /**
     * Перевозки: пунктир с кружком - за кем летит носитель, ромб на нём - есть груз, тонкая линия -
     * куда везёт. Перевозчики на время рейса не в отрядах, поэтому идём по всем юнитам.
     */
    private static void drawCarriers(){
        for(Unit unit : Groups.unit){
            if(!(unit.controller() instanceof Carrier carrier) || !Brain.isAiTeam(unit.team)) continue;
            TransportSteering transport = carrier.transport();
            Draw.color(carryColor, 0.9f);
            Lines.stroke(1.5f);
            Unit pick = transport.pick();
            if(pick != null){
                Lines.dashLine(unit.x, unit.y, pick.x, pick.y, Math.max(1, (int)(unit.dst(pick) / 8f)));
                Lines.circle(pick.x, pick.y, pick.hitSize / 2f + 3f);
            }
            if(TransportSteering.passengers(unit) == 0) continue;
            Lines.square(unit.x, unit.y, unit.hitSize / 2f + 4f, 45f);
            Building goal = transport.goal();
            if(goal != null){
                Draw.color(carryColor, 0.45f);
                Lines.stroke(1f);
                Lines.line(unit.x, unit.y, goal.x, goal.y);
            }
        }
    }

    /** Что делают сами юниты отряда: кого расстреливают издалека и кто летит. */
    private static void drawRoles(Squad squad){
        for(Member member : squad.members()){
            Unit unit = member.unit();
            if(!(unit.controller() instanceof RampantGroundAI ai)) continue;
            Building target = ai.kiteTarget();
            if(target != null){
                Draw.color(kiteColor, 0.8f);
                Lines.stroke(1.5f);
                Lines.dashLine(unit.x, unit.y, target.x, target.y, Math.max(1, (int)(unit.dst(target) / 8f)));
            }
            if(ai.wantsAir() || ai.flying()){
                Draw.color(airRouteColor, 0.9f);
                Lines.stroke(1.5f);
                Lines.circle(unit.x, unit.y, unit.hitSize / 2f + 4f);
            }
            if(ai.baiting()){
                Draw.color(baitColor);
                Lines.stroke(2f);
                float bottom = unit.y + unit.hitSize / 2f + 3f;
                Lines.line(unit.x - 2.5f, bottom, unit.x - 2.5f, bottom + 8f);
                Lines.line(unit.x + 2.5f, bottom, unit.x + 2.5f, bottom + 8f);
            }
        }
    }

    /** Белое кольцо - ИИ про эту турель знает, серое перечёркнутое - не знает: идёт разведка, а её ещё не видели. */
    private void drawTurretMarks(Intel intel, float camX, float camY, float halfW, float halfH){
        //без разведки ИИ знает все турели, и перечёркнутый значок врал бы
        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        Lines.stroke(1.5f);
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(Math.abs(t.x - camX) > halfW || Math.abs(t.y - camY) > halfH) continue;
            boolean known = t.seen || !recon;
            Draw.color(known ? Color.white : unseenColor);
            Lines.circle(t.x, t.y, 5f);
            if(!known) Lines.line(t.x - 4f, t.y - 4f, t.x + 4f, t.y + 4f);
        }
    }
}
