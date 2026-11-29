import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import java.util.*;

/** Проверки арифметики урона турелей в секунду. */
public class FireUnitTests{
    static void run(){
        near("без охлаждения ускорения нет", FireRules.coolantBoost(0f, 0.4f, 5f), 1f);
        near("жидкость без теплоёмкости не ускоряет и не замедляет", FireRules.coolantBoost(0.2f, 0f, 5f), 1f);
        near("вода у обычной турели: +40%", FireRules.coolantBoost(0.2f, 0.4f, 5f), 1.4f);
        near("криоген сильнее воды", FireRules.coolantBoost(0.2f, 0.9f, 5f), 1.9f);

        near("полный бак - вся доза", FireRules.tankShare(10f, 0.2f), 1f);
        near("в баке половина тика", FireRules.tankShare(0.1f, 0.2f), 0.5f);
        near("пустой бак", FireRules.tankShare(0f, 0.2f), 0f);
        near("ничего не просят - всё есть", FireRules.tankShare(0f, 0f), 1f);

        near("перезарядка в 20 тиков - три залпа в секунду", FireRules.volleys(20f, 1f), 3f);
        near("вдвое быстрее - вдвое чаще", FireRules.volleys(20f, 2f), 6f);
        near("чаще раза в тик не бывает", FireRules.volleys(0.5f, 1f), 60f);
        near("не перезаряжается - не стреляет", FireRules.volleys(20f, 0f), 0f);

        near("луч и остывание поровну", FireRules.duty(100f, 100f), 0.5f);
        near("без остывания луч горит всегда", FireRules.duty(100f, 0f), 1f);
        near("не остынет никогда - угрозы нет", FireRules.duty(100f, Float.POSITIVE_INFINITY), 0f);
        near("луча нет - урона нет", FireRules.duty(0f, 50f), 0f);

        raster();
        snapshots();
        memory();
        gap();
        walls();
    }

    private static void walls(){
        //медная стена: «прочность» клетки 8, игра берёт за неё 40 тайлов сверх обычного
        ok("медная стена мелочи - пять тайлов", ThreatCost.wallDelay(8, ThreatCost.light) == 5);
        ok("средним - три", ThreatCost.wallDelay(8, ThreatCost.medium) == 3);
        ok("гигантам - два", ThreatCost.wallDelay(8, ThreatCost.heavy) == 2);
        ok("игровая оценка стены заменяется нашей, остальное в цене клетки остаётся",
            ThreatCost.wallCost(1 + 8 * 5 + 2, 8, ThreatCost.light) == 1 + 2 + 5);

        int w = 12;
        int[] base = new int[w];
        Arrays.fill(base, 1);
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = w;
        in.height = 1;
        in.base = base;
        in.penalty = new int[3];
        in.penaltyWidth = 3;
        in.penaltyCell = 4;
        in.fire = new FireDiscs(new float[]{44f, 0f, 200f, 0f, 100f}, 1);
        in.toughness = ThreatCost.light;
        in.fireMax = ThreatCost.groundMax;
        in.sources = new int[]{w - 1};
        in.sourceCount = 1;
        in.starts = new int[0];
        RouteBuilder builder = new RouteBuilder();
        int open = builder.build(in, null).dist[0];
        in.walls = new int[w];
        in.walls[5] = 4;
        RouteField hot = builder.build(in, null);
        int walled = hot.dist[0];
        ok("шаги до цели не растут ни от огня, ни от стен", hot.stepsLeft(0) == w - 1 && hot.stepsLeft(w - 1) == 0);
        int under = ThreatCost.penalty(100f, ThreatCost.light, ThreatCost.groundMax);
        ok("пока стену ломают, огонь на этой клетке считается столько раз, сколько длится пролом (разница "
            + (walled - open) + " при штрафе " + under + ")", walled - open == 4 * under);
        in.fire = null;
        int quiet = builder.build(in, null).dist[0];
        in.walls = null;
        ok("без огня задержка на стене ничего не добавляет сверх цены клетки", quiet == builder.build(in, null).dist[0]);
    }

    /** Растр по тайлам должен совпадать с прямым подсчётом в каждой точке. */
    private static void raster(){
        Random random = new Random(7);
        int width = 70, height = 50, wrong = 0, lit = 0, wrongWindow = 0;
        for(int round = 0; round < 40; round++){
            int count = 1 + random.nextInt(8);
            float[] data = new float[count * FireDiscs.stride];
            for(int i = 0; i < data.length; i += FireDiscs.stride){
                //и за краями карты, и с мёртвой зоной, и с мёртвой зоной шире самого круга
                data[i] = random.nextFloat() * 700f - 60f;
                data[i + 1] = random.nextFloat() * 500f - 50f;
                data[i + 2] = 3f + random.nextFloat() * 250f;
                data[i + 3] = random.nextBoolean() ? 0f : random.nextFloat() * data[i + 2] * 1.1f;
                data[i + 4] = 1 + random.nextInt(500);
            }
            FireDiscs discs = new FireDiscs(data, count);
            float[] full = new float[width * height];
            Arrays.fill(full, -1f);
            discs.raster(full, 0, 0, width, height);
            for(int y = 0; y < height; y++){
                for(int x = 0; x < width; x++){
                    float direct = discs.at(x * 8f, y * 8f);
                    if(Math.abs(full[x + y * width] - direct) > 0.01f) wrong++;
                    if(direct > 0f) lit++;
                }
            }
            int fx = random.nextInt(40), fy = random.nextInt(30), w = 1 + random.nextInt(30), h = 1 + random.nextInt(20);
            float[] window = new float[w * h];
            discs.raster(window, fx, fy, w, h);
            for(int y = 0; y < h; y++){
                for(int x = 0; x < w; x++){
                    if(window[x + y * w] != full[fx + x + (fy + y) * width]) wrongWindow++;
                }
            }
        }
        UnitTests.ok("тепловая карта: растр совпадает с подсчётом по точкам (расхождений " + wrong + " при "
            + lit + " горячих тайлах)", wrong == 0 && lit > 10000);
        UnitTests.ok("тепловая карта: кусок равен тому же куску целой (расхождений " + wrongWindow + ")",
            wrongWindow == 0);
    }

    private static FireDiscs disc(float x, float range, float dps){
        return new FireDiscs(new float[]{x, 100f, range, 0f, dps}, 1);
    }

    private static void snapshots(){
        FireDiscs base = disc(100f, 150f, 200f);
        ok("дрожание урона на полпроцента карту не меняет", base.same(disc(100f, 150f, 201f)));
        ok("урон заметно другой - карта другая", !base.same(disc(100f, 150f, 230f)));
        ok("другое место - другая", !base.same(disc(108f, 150f, 200f)));
        ok("другая дальность - другая", !base.same(disc(100f, 180f, 200f)));
        ok("пустая - не то же самое", !base.same(new FireDiscs(new float[0], 0)) && !base.same(null));
    }

    private static void memory(){
        FireMemory memory = new FireMemory();
        memory.report(5, 400f, 400f, 100f, 40f, 100f);
        FireDiscs first = memory.discs(12f);
        ok("пока память не менялась, снимок тот же самый", memory.discs(12f) == first);
        near("огонь на месте", first.at(480f, 400f), 100f);
        near("запас расширяет круг", first.at(511f, 400f), 100f);
        near("но не бесконечно", first.at(513f, 400f), 0f);
        near("и сужает мёртвую зону", first.at(429f, 400f), 100f);
        near("в мёртвой зоне тихо", first.at(427f, 400f), 0f);

        memory.fade(0.5f);
        near("пропавшая турель тает", memory.discs(12f).at(480f, 400f), 50f);
        memory.report(5, 400f, 400f, 100f, 40f, 30f);
        near("ослабевшая помнится по-старому", memory.discs(12f).at(480f, 400f), 50f);
        memory.report(5, 400f, 400f, 100f, 40f, 80f);
        near("усилившаяся - сразу по-новому", memory.discs(12f).at(480f, 400f), 80f);
        near("старый снимок не изменился", first.at(480f, 400f), 100f);

        memory.settle(5, 20f);
        near("забытое прошлое: остаётся нынешнее", memory.discs(12f).at(480f, 400f), 20f);
        memory.settle(5, 0f);
        ok("а если сейчас ничего - турели в памяти нет", memory.discs(12f).count() == 0);
        memory.report(6, 100f, 100f, 100f, 0f, 0f);
        ok("молчащая турель в память не попадает", memory.discs(12f).count() == 0);
        memory.report(6, 100f, 100f, 100f, 0f, 100f);
        for(int i = 0; i < 7; i++) memory.fade(0.5f);
        ok("хвост меньше единицы забывается совсем", memory.discs(12f).count() == 0);
    }

    /**
     * Два больших круга огня оставляют между собой щель в три тайла посреди крупной клетки: по крупной
     * сетке она вся под огнём, по тайлам - свободный проход.
     */
    private static void gap(){
        int w = 80, h = 80;
        float middle = 40 * 8f;
        //центры за левее и правее середины карты не годятся: круги сверху и снизу от дороги
        FireDiscs discs = new FireDiscs(new float[]{
            middle, middle - 212f, 200f, 0f, 300f,
            middle, middle + 212f, 200f, 0f, 300f
        }, 2);
        float[] heat = new float[w * h];
        discs.raster(heat, 0, 0, w, h);

        int[] base = new int[w * h];
        Arrays.fill(base, 1);
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = w;
        in.height = h;
        in.base = base;
        in.penalty = new int[20 * 20];
        in.penaltyWidth = 20;
        in.penaltyCell = 4;
        in.fire = discs;
        in.toughness = ThreatCost.light;
        in.fireMax = ThreatCost.groundMax;
        in.sources = new int[]{w - 1 + 40 * w};
        in.sourceCount = 1;
        in.starts = new int[]{40 * w};
        in.startCount = 1;
        RouteBuilder builder = new RouteBuilder();
        int[] path = builder.build(in, null).paths[0];
        float burned = 0f;
        int farthest = 0;
        for(int node : path){
            burned += heat[node];
            farthest = Math.max(farthest, Math.abs(node / w - 40));
        }
        ok("дорога идёт в щель между кругами, нигде не заходя в огонь",
            burned == 0f && farthest <= 2 && path[path.length - 1] == w - 1 + 40 * w);

        //круги сомкнулись: щели нет, и дорога обходит оба сверху или снизу
        in.fire = new FireDiscs(new float[]{
            middle, middle - 90f, 100f, 0f, 300f,
            middle, middle + 90f, 100f, 0f, 300f
        }, 2);
        int[] around = builder.build(in, null).paths[0];
        in.fire.raster(heat, 0, 0, w, h);
        int hot = 0, aside = 0;
        for(int node : around){
            if(heat[node] > 0f) hot++;
            aside = Math.max(aside, Math.abs(node / w - 40));
        }
        ok("щели нет - дорога обходит оба круга (горячих тайлов " + hot + ", отклонение " + aside + ")",
            hot == 0 && aside > 20);

        //поправка по крупным клеткам: где огонь не пугает, там идут напрямик
        in.relief = new int[20 * 20];
        int[] brave = builder.build(in, null).paths[0];
        ok("с полной поблажкой огонь не меняет дорогу", brave.length == w);
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("тепловая карта: " + name, value);
    }

    private static void near(String name, float actual, float expected){
        UnitTests.ok("урон турелей: " + name + " (получено " + actual + ", ждали " + expected + ")",
            Math.abs(actual - expected) < 0.001f);
    }
}
