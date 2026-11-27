import rampant.intel.*;
import rampant.path.*;
import rampant.squad.*;

import java.util.*;

/** Проверки правил отрядов, горячих точек и выбора опекаемого. */
public class SquadUnitTests{
    static void run(){
        danger();
        rally();
        hotspots();
        relief();
        anchoring();
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }

    private static void danger(){
        ok("без огня не опасно", !SquadRules.dangerous(0f, ThreatCost.light) && !SquadRules.dangerous(-1f, ThreatCost.light));
        ok("20 урона в секунду мелочи уже опасны, а гигантам - нет",
            SquadRules.dangerous(20f, ThreatCost.light) && !SquadRules.dangerous(20f, ThreatCost.heavy));
        boolean monotonic = true;
        for(int t = 0; t < ThreatCost.classes; t++){
            boolean was = false;
            for(float dps = 0.5f; dps < 100000f; dps *= 1.3f){
                boolean now = SquadRules.dangerous(dps, t);
                if(was && !now) monotonic = false;
                was = now;
            }
            if(!was) monotonic = false;
        }
        ok("с ростом урона опасность только появляется, у всех классов", monotonic);

        ok("средняя живучесть: пятеро мелких и гигант - мелкие",
            SquadRules.medianToughness(5, 0, 1) == ThreatCost.light);
        ok("средняя живучесть: поровну - берётся осторожный",
            SquadRules.medianToughness(2, 0, 2) == ThreatCost.light && SquadRules.medianToughness(0, 1, 1) == ThreatCost.medium);
        ok("средняя живучесть: в основном крупные", SquadRules.medianToughness(1, 1, 3) == ThreatCost.heavy
            && SquadRules.medianToughness(1, 3, 1) == ThreatCost.medium);
        ok("один юнит - его класс", SquadRules.medianToughness(0, 0, 1) == ThreatCost.heavy);
    }

    private static void rally(){
        ok("80% считается без погрешности", SquadRules.needed(5) == 4 && SquadRules.needed(10) == 8
            && SquadRules.needed(1) == 1 && SquadRules.needed(0) == 1 && SquadRules.needed(3) == 3 && SquadRules.needed(32) == 26);
        float timeout = SquadRules.rallyTimeout;
        ok("мало пришло - ждём", SquadRules.rally(10, 7, true, 60f, 0f, 1000f) == SquadRules.Verdict.wait);
        ok("подошли 80% - бьём", SquadRules.rally(10, 8, true, 60f, 0f, 1000f) == SquadRules.Verdict.attack);
        ok("время вышло - бьём теми, кто есть",
            SquadRules.rally(10, 1, true, timeout - 1f, 0f, 1000f) == SquadRules.Verdict.wait
            && SquadRules.rally(10, 1, true, timeout, 0f, 1000f) == SquadRules.Verdict.attack);
        ok("царапина не торопит", SquadRules.rally(10, 2, true, 60f, 29f, 1000f) == SquadRules.Verdict.wait);
        ok("потери во время сбора торопят", SquadRules.rally(10, 2, true, 60f, 31f, 1000f) == SquadRules.Verdict.attack);
        ok("огня впереди больше нет - сбор отменяется",
            SquadRules.rally(10, 2, false, SquadRules.frontLostTicks, 0f, 1000f) == SquadRules.Verdict.wait
            && SquadRules.rally(10, 2, false, SquadRules.frontLostTicks + 1f, 0f, 1000f) == SquadRules.Verdict.cancel);
        ok("отдых после атаки нужен и по времени, и по тишине",
            !SquadRules.calmedDown(SquadRules.cooldownTicks - 1f, 100000f)
            && !SquadRules.calmedDown(100000f, SquadRules.calmTicks - 1f)
            && SquadRules.calmedDown(SquadRules.cooldownTicks, SquadRules.calmTicks));
        ok("большой и крупный отряд копится шире",
            SquadRules.rallyRadius(20, 8f) > SquadRules.rallyRadius(5, 8f)
            && SquadRules.rallyRadius(5, 24f) > SquadRules.rallyRadius(5, 8f));
    }

    private static void hotspots(){
        Hotspots spots = new Hotspots();
        Hotspots.Spot first = spots.add(Hotspots.Kind.breach, 2, 100f, 100f, 1f, 0f);
        ok("одна разрушенная постройка - ещё не пролом",
            !first.active() && spots.nearest(Hotspots.Kind.breach, 2, 100f, 100f, 500f) == null);
        Hotspots.Spot second = spots.add(Hotspots.Kind.breach, 2, 140f, 100f, 1f, 10f);
        ok("две рядом - пролом, и цель уходит за последней", second == first && first.active() && first.x() == 140f
            && spots.nearest(Hotspots.Kind.breach, 2, 100f, 100f, 500f) == first);
        ok("чужая команда, другой вид и дальность не подходят",
            spots.nearest(Hotspots.Kind.breach, 3, 140f, 100f, 500f) == null
            && spots.nearest(Hotspots.Kind.call, 2, 140f, 100f, 500f) == null
            && spots.nearest(Hotspots.Kind.breach, 2, 800f, 100f, 500f) == null);
        Hotspots.Spot far = spots.add(Hotspots.Kind.breach, 2, 400f, 100f, 2f, 20f);
        ok("далёкое событие - отдельная точка, и берётся ближайшая", far != first && far.id != first.id
            && spots.nearest(Hotspots.Kind.breach, 2, 390f, 100f, 500f) == far
            && spots.nearest(Hotspots.Kind.breach, 2, 150f, 100f, 500f) == first);

        spots.expire(10f + Hotspots.Kind.breach.life);
        ok("точка живёт срок после последнего события", spots.all().size() == 2);
        spots.expire(11f + Hotspots.Kind.breach.life);
        ok("а потом пропадает", spots.all().size() == 1 && spots.all().get(0) == far);

        Hotspots calls = new Hotspots();
        Hotspots.Spot call = calls.add(Hotspots.Kind.call, 2, 0f, 0f, 1.6f, 0f);
        ok("гибель мелочи по одной не зовёт", !call.active());
        calls.add(Hotspots.Kind.call, 2, 0f, 0f, 1.6f, 1f);
        calls.add(Hotspots.Kind.call, 2, 0f, 0f, 1.6f, 2f);
        ok("а трёх подряд - уже зовёт", call.active());

        Hotspots stale = new Hotspots();
        Hotspots.Spot old = stale.add(Hotspots.Kind.call, 2, 0f, 0f, 3f, 0f);
        Hotspots.Spot fresh = stale.add(Hotspots.Kind.call, 2, 0f, 0f, 3f, Hotspots.Kind.call.life + 1f);
        ok("к протухшей точке не приклеиваются", fresh != old && !fresh.active());

        Hotspots many = new Hotspots();
        for(int i = 0; i < 200; i++) many.add(Hotspots.Kind.breach, 2, i * 200f, 0f, 1f, 0f);
        ok("число точек ограничено", many.all().size() <= 64);
        many.clear();
        ok("очистка убирает всё", many.all().isEmpty());
    }

    private static void relief(){
        int w = 20, h = 20;
        int[] penalty = new int[w * h];
        Arrays.fill(penalty, 100);
        Hotspots spots = new Hotspots();
        float x = IntelGrid.center(10), y = IntelGrid.center(10);
        spots.add(Hotspots.Kind.breach, 2, x, y, 1f, 0f);
        spots.relieve(2, penalty, w, h);
        ok("слабый пролом штрафы не трогает", penalty[10 + 10 * w] == 100);
        //в ту же точку - пролом начинает действовать; второй рядом, но не сливается: их круги перекрываются
        spots.add(Hotspots.Kind.breach, 2, x, y, 1f, 0f);
        spots.add(Hotspots.Kind.breach, 2, x + 80f, y, 2f, 0f);
        spots.relieve(2, penalty, w, h);
        int relieved = 100 * Hotspots.reliefNumerator / Hotspots.reliefDenominator;
        ok("у пролома штраф меньше", penalty[10 + 10 * w] == relieved);
        boolean once = true;
        for(int p : penalty) if(p != 100 && p != relieved) once = false;
        ok("перекрытие проломов не уменьшает штраф дважды", once && spots.all().size() == 2);
        ok("далеко от пролома всё по-старому", penalty[0] == 100 && penalty[w * h - 1] == 100);

        int[] other = new int[w * h];
        Arrays.fill(other, 100);
        spots.relieve(3, other, w, h);
        spots.add(Hotspots.Kind.call, 4, x, y, 10f, 0f);
        spots.relieve(4, other, w, h);
        boolean untouched = true;
        for(int p : other) if(p != 100) untouched = false;
        ok("чужие проломы и зовы штрафы не меняют", untouched);

        int[] edge = new int[w * h];
        Arrays.fill(edge, 100);
        Hotspots corner = new Hotspots();
        corner.add(Hotspots.Kind.breach, 2, 0f, 0f, 2f, 0f);
        corner.relieve(2, edge, w, h);
        ok("пролом у края карты не вылезает за поле", edge[0] == relieved);
    }

    private static void anchoring(){
        ok("опекаемый должен быть заметно крепче",
            Anchoring.strongEnough(900f, 320f) && !Anchoring.strongEnough(320f, 320f) && !Anchoring.strongEnough(370f, 320f)
            && Anchoring.strongEnough(385f, 320f));
        ok("крепкий важнее", Anchoring.score(9000f, 0, 100f) > Anchoring.score(900f, 0, 100f));
        ok("занятый уступает свободному такому же", Anchoring.score(900f, 1, 100f) < Anchoring.score(900f, 0, 100f));
        ok("дальний уступает близкому", Anchoring.score(900f, 0, 400f) < Anchoring.score(900f, 0, 100f));
        ok("гигант с одним саппортом всё равно важнее мелкого свободного",
            Anchoring.score(9000f, 1, 100f) > Anchoring.score(900f, 0, 100f));
    }
}
