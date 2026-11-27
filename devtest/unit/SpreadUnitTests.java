import rampant.intel.*;
import rampant.logic.SpreadRules;

import java.util.*;

/** Проверки рассредоточения и строя: интервал, отворот от соседей, задний ряд и слой взрывов. */
public class SpreadUnitTests{
    static void run(){
        spacing();
        steering();
        formation();
        layer();
        crowd();
    }

    private static void spacing(){
        ok("мелкий взрыв соседей не задевает", SpreadRules.spacing(0f, 8f) == 0f
            && SpreadRules.spacing(SpreadRules.minSplash - 0.1f, 8f) == 0f && SpreadRules.spacing(Float.NaN, 8f) == 0f);
        ok("интервал - радиус взрыва и полтолщины соседа", near(SpreadRules.spacing(20f, 10f), 25f));
        ok("шире потолка строй не растягивают", SpreadRules.spacing(110f, 20f) == SpreadRules.maxSpacing);
        ok("вплотную отворот полный", near(SpreadRules.weight(0f, 25f), 1f));
        ok("на полпути - половина", near(SpreadRules.weight(12.5f, 25f), 0.5f));
        ok("на нужном расстоянии и дальше - ноль", SpreadRules.weight(25f, 25f) == 0f && SpreadRules.weight(90f, 25f) == 0f);
        ok("без интервала отворота нет", SpreadRules.weight(0f, 0f) == 0f);
    }

    private static void steering(){
        float[] out = new float[2];
        SpreadRules.steer(2f, 0f, 0f, 0f, out);
        ok("без соседей скорость не меняется", out[0] == 2f && out[1] == 0f);
        SpreadRules.steer(0f, 0f, 1f, 1f, out);
        ok("стоящего не сдвигает", out[0] == 0f && out[1] == 0f);

        SpreadRules.steer(2f, 0f, 0f, 1f, out);
        ok("сосед сбоку - отходит в сторону, продолжая идти", out[1] > 0.8f && out[0] > 1f);

        //как бы ни толкали - не быстрее прежнего и не медленнее минимума вперёд
        Random random = new Random(11);
        boolean fast = true, slow = true;
        for(int i = 0; i < 4000; i++){
            float angle = random.nextFloat() * 6.2832f, speed = 0.2f + random.nextFloat() * 3f;
            float mx = (float)Math.cos(angle) * speed, my = (float)Math.sin(angle) * speed;
            SpreadRules.steer(mx, my, random.nextFloat() * 20f - 10f, random.nextFloat() * 20f - 10f, out);
            float length = (float)Math.sqrt(out[0] * out[0] + out[1] * out[1]);
            float forward = (out[0] * mx + out[1] * my) / speed;
            if(length > speed * 1.0001f) fast = false;
            //после урезания длины доля вперёд может чуть убавиться, но не вдвое
            if(forward < speed * SpreadRules.minForward * 0.7f) slow = false;
        }
        ok("отворот не разгоняет", fast);
        ok("и не разворачивает назад", slow);

        SpreadRules.steer(2f, 0f, -5f, 0f, out);
        ok("толкают прямо назад - всё равно идёт вперёд", out[0] >= 2f * SpreadRules.minForward - 0.001f && near(out[1], 0f));
    }

    private static void formation(){
        ok("ближний бой - щит для артиллерии", SpreadRules.shields(54.6f, 240f) && SpreadRules.shields(150f, 240f));
        ok("равные друг другу не щиты", !SpreadRules.shields(150f, 150f) && !SpreadRules.shields(150f, 150f + SpreadRules.rangeGap - 1f));
        ok("дальнобойный не щит для ближнего", !SpreadRules.shields(240f, 54f));
        ok("без щитов впереди прятаться не за кого", !SpreadRules.rearguard(0f, 900f) && !SpreadRules.rearguard(0f, 0f));
        ok("двух мелких на крепость мало", !SpreadRules.rearguard(2 * 150f, 900f));
        ok("пятерых хватает", SpreadRules.rearguard(5 * 150f, 900f));
        ok("медленный шаг - не остановка", SpreadRules.slowPace > 0f && SpreadRules.slowPace < 1f);
    }

    private static void layer(){
        IntelGrid g = new IntelGrid(100, 100);
        g.maxDisc(g.splashGround, 400f, 400f, 150f, 0f, 20f);
        g.maxDisc(g.splashGround, 400f, 400f, 150f, 0f, 35f);
        g.maxDisc(g.splashGround, 400f, 400f, 150f, 0f, 15f);
        ok("в слое взрывов остаётся наибольший радиус, а не сумма", g.sample(g.splashGround, 400f, 400f) == 35f);
        ok("вне круга пусто", g.sample(g.splashGround, 700f, 400f) == 0f);
        ok("соседний слой не тронут", g.sample(g.splashAir, 400f, 400f) == 0f && g.sample(g.ground, 400f, 400f) == 0f);
        g.addDisc(g.ground, 400f, 400f, 50f, 0f, 3f);
        g.addDisc(g.ground, 400f, 400f, 50f, 0f, 3f);
        ok("а урон по-прежнему складывается", g.sample(g.ground, 400f, 400f) == 6f);
    }

    /** Толпа, идущая в одну сторону по одним правилам: расходится вширь и при этом движется вперёд. */
    private static void crowd(){
        int n = 12;
        float[] x = new float[n], y = new float[n], vx = new float[n], vy = new float[n];
        for(int i = 0; i < n; i++){
            x[i] = (i % 3) * 6f;
            y[i] = (i / 3) * 6f;
        }
        float before = nearest(x, y);
        float splash = 24f, size = 8f, speed = 0.5f;
        float[] out = new float[2];
        for(int tick = 0; tick < 400; tick++){
            for(int i = 0; i < n; i++){
                float px = 0f, py = 0f;
                for(int j = 0; j < n; j++){
                    if(j == i) continue;
                    float dx = x[i] - x[j], dy = y[i] - y[j];
                    float d = (float)Math.sqrt(dx * dx + dy * dy);
                    float w = SpreadRules.weight(d, SpreadRules.spacing(splash, size));
                    if(w > 0f && d > 0.01f){
                        px += dx / d * w;
                        py += dy / d * w;
                    }
                }
                SpreadRules.steer(speed, 0f, px, py, out);
                vx[i] = out[0];
                vy[i] = out[1];
            }
            for(int i = 0; i < n; i++){
                x[i] += vx[i];
                y[i] += vy[i];
            }
        }
        float after = nearest(x, y);
        float mean = 0f;
        for(float v : x) mean += v / n;
        ok("толпа расходится: ближайший сосед стал заметно дальше (" + before + " -> " + after + ")",
            after > before * 2.5f);
        ok("и дальше взрыва соседи почти не тянутся", after < SpreadRules.spacing(splash, size) * 1.5f);
        ok("при этом ушла вперёд не меньше чем на треть пути без отворота (" + mean + ")", mean > 400 * speed * 0.35f);
    }

    /** Среднее расстояние до ближайшего соседа. */
    private static float nearest(float[] x, float[] y){
        float sum = 0f;
        for(int i = 0; i < x.length; i++){
            float best = Float.MAX_VALUE;
            for(int j = 0; j < x.length; j++){
                if(i != j) best = Math.min(best, (float)Math.hypot(x[i] - x[j], y[i] - y[j]));
            }
            sum += best / x.length;
        }
        return sum;
    }

    private static boolean near(float a, float b){
        return Math.abs(a - b) < 0.001f;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
