import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import java.util.*;

/** Проверки правил отступления, окна потерь, поля убежищ и антизастревания. */
public class RetreatUnitTests{
    static void run(){
        causes();
        losses();
        refuge();
        stuck();
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }

    private static void causes(){
        RetreatRules.Cause none = RetreatRules.Cause.none, fire = RetreatRules.Cause.fire, units = RetreatRules.Cause.units;
        ok("под турелями бегут только после больших потерь",
            RetreatRules.cause(RetreatRules.fireShare - 0.01f, true, 100f, 0f, false) == none
            && RetreatRules.cause(RetreatRules.fireShare, true, 100f, 0f, false) == fire);
        ok("без огня турелей и без врага потери не пугают", RetreatRules.cause(0.9f, false, 100f, 0f, false) == none);
        ok("от сильных юнитов уходят уже при малых потерях",
            RetreatRules.cause(RetreatRules.unitShare, false, 100f, 125f, false) == units
            && RetreatRules.cause(RetreatRules.unitShare, false, 100f, 124f, false) == none
            && RetreatRules.cause(RetreatRules.unitShare - 0.01f, false, 100f, 500f, false) == none);
        ok("со своими турелями рядом отходят и при равенстве",
            RetreatRules.cause(0.2f, false, 100f, 90f, true) == units
            && RetreatRules.cause(0.2f, false, 100f, 90f, false) == none);
        ok("сила растёт и от урона, и от здоровья, а без любого из них - ноль",
            RetreatRules.strength(200f, 100f) > RetreatRules.strength(100f, 100f)
            && RetreatRules.strength(100f, 200f) > RetreatRules.strength(100f, 100f)
            && RetreatRules.strength(0f, 100f) == 0f && RetreatRules.strength(100f, -5f) == 0f);
        ok("далеко из-под турелей не бегут, а от юнитов - на любое расстояние",
            RetreatRules.worthRunning(fire, RetreatRules.fireReach)
            && !RetreatRules.worthRunning(fire, RetreatRules.fireReach + 1f)
            && !RetreatRules.worthRunning(fire, Float.POSITIVE_INFINITY)
            && RetreatRules.worthRunning(units, RetreatRules.fireReach * 3f));
        ok("четвёртого отступления нет", !RetreatRules.exhausted(RetreatRules.maxRetreats - 1)
            && RetreatRules.exhausted(RetreatRules.maxRetreats));
        ok("добежали 70% - перегруппировка",
            !RetreatRules.arrived(10, 6, 60f) && RetreatRules.arrived(10, 7, 60f)
            && !RetreatRules.arrived(1, 0, 60f) && RetreatRules.arrived(1, 1, 60f));
        ok("отставших дольше срока не ждут", !RetreatRules.arrived(10, 0, RetreatRules.runTimeout - 1f)
            && RetreatRules.arrived(10, 0, RetreatRules.runTimeout));
    }

    private static void losses(){
        LossWindow window = new LossWindow();
        ok("новое окно пустое", window.sum(0f) == 0f);
        window.add(10f, 5f);
        window.add(20f, 7f);
        window.add(20f, -3f);
        ok("потери складываются, а лечение их не вычитает", window.sum(20f) == 12f);
        ok("помнятся не дольше окна", window.sum(LossWindow.ticks - 1f) == 12f && window.sum(LossWindow.ticks + 30f) == 0f);
        window.add(LossWindow.ticks + 15f, 4f);
        ok("новый отрезок занимает место старого, не смешиваясь с ним", window.sum(LossWindow.ticks + 15f) == 4f);

        LossWindow a = new LossWindow(), b = new LossWindow();
        a.add(100f, 1f);
        b.add(100f, 2f);
        b.add(200f, 4f);
        a.addAll(b);
        ok("при объединении отрядов потери складываются", a.sum(200f) == 7f);
        a.clear();
        ok("очистка забывает всё", a.sum(200f) == 0f);
    }

    /** Окно 12x5 по земле: безопасен левый край, посередине стена с проходом внизу. */
    private static void refuge(){
        int w = 12, h = 5;
        int[] base = new int[w * h], penalty = new int[w * h], goal = new int[w * h];
        Arrays.fill(base, 1);
        Arrays.fill(goal, -1);
        for(int y = 1; y < h; y++) base[6 + y * w] = -1;
        for(int y = 0; y < h; y++) goal[1 + y * w] = 0;

        Refuge refuge = Refuge.build(new RouteBuilder(), 10, 20, false, w, h, base, 0, penalty, goal);
        ok("убежище строится, когда есть безопасные клетки", refuge != null);
        if(refuge == null) return;
        //мировые координаты клетки окна: (угол + клетка) * 8
        float startX = (10 + 10) * 8f, startY = (20 + 3) * 8f;
        ok("из окна до безопасного места есть дорога", refuge.reachable(startX, startY) && !refuge.arrived(startX, startY));
        ok("вне окна дороги нет", !refuge.reachable(0f, 0f) && !refuge.next(0f, 0f, new float[2]) && !refuge.trace(0f, 0f));

        float x = startX, y = startY;
        float[] next = new float[2];
        boolean walls = true, gap = false;
        for(int i = 0; i < 40 && !refuge.arrived(x, y); i++){
            if(!refuge.next(x, y, next)) break;
            x = next[0];
            y = next[1];
            int cx = (int)(x / 8f) - 10, cy = (int)(y / 8f) - 20;
            if(base[cx + cy * w] < 0) walls = false;
            if(cx == 6 && cy == 0) gap = true;
        }
        ok("дорога обходит стену через проход и приводит в безопасное место", walls && gap && refuge.arrived(x, y));
        ok("запоминается, куда выведет дорога", refuge.trace(startX, startY)
            && refuge.spotX() == (10 + 1) * 8f && refuge.arrived(refuge.spotX(), refuge.spotY()));

        int[] nowhere = new int[w * h];
        Arrays.fill(nowhere, -1);
        ok("без безопасных клеток убежища нет",
            Refuge.build(new RouteBuilder(), 0, 0, false, w, h, base, 0, penalty, nowhere) == null);

        int[] ranked = new int[w * h];
        Arrays.fill(ranked, -1);
        ranked[0] = 100000;
        ranked[w - 1] = 0;
        Refuge open = Refuge.build(new RouteBuilder(), 0, 0, true, w, h, null, 0, penalty, ranked);
        //крупные клетки по 32 единицы; ближняя цель дороже дальней
        ok("из двух мест выбирается то, что дешевле, даже если оно дальше",
            open != null && open.trace(48f, 16f) && open.spotX() > (w - 1) * 32f);
    }

    private static void stuck(){
        StuckWatch watch = new StuckWatch();
        for(int i = 0; i < StuckWatch.needed - 1; i++) watch.update(StuckWatch.sampleTicks, 100f, 100f, true);
        ok("шесть замеров на месте - ещё не застревание", !watch.fallingBack());
        watch.update(StuckWatch.sampleTicks, 100f, 100f, true);
        ok("семь - уже застрял", watch.fallingBack());
        watch.update(StuckWatch.fallbackTicks - 1f, 100f, 100f, true);
        ok("обычный ИИ действует весь срок", watch.fallingBack());
        watch.update(2f, 100f, 100f, true);
        ok("а потом наш возвращается", !watch.fallingBack());

        StuckWatch waiting = new StuckWatch();
        for(int i = 0; i < 40; i++) waiting.update(StuckWatch.sampleTicks, 100f, 100f, i % 5 != 4);
        ok("кто стоит нарочно, не застрял", !waiting.fallingBack());

        StuckWatch walking = new StuckWatch();
        for(int i = 0; i < 40; i++) walking.update(StuckWatch.sampleTicks, 100f + i * 20f, 100f, true);
        ok("идущий не застрял", !walking.fallingBack());

        StuckWatch jitter = new StuckWatch();
        for(int i = 0; i < StuckWatch.samples + 2; i++) jitter.update(StuckWatch.sampleTicks, 100f + i % 2 * 8f, 100f, true);
        ok("дёрганье на пятачке - тоже застревание", jitter.fallingBack());
    }
}
