package rampant.logic;

import rampant.intel.*;
import rampant.path.*;

/**
 * Когда умеющему взлетать юниту лететь, а когда идти. В полёте он не стреляет, зато летит быстрее,
 * не замечает стен, и достают его только турели против авиации. Чистая Java.
 * <p>
 * Опасность дороги - сумма по её тайлам: 1 за тайл под плотным огнём, 0 за спокойный.
 */
public final class FlightRules{
    /** Опасность должна начинаться не дальше стольких тайлов, иначе лучше пока идти и стрелять. */
    private static final int soonTiles = 16, stillSoonTiles = 30;
    /** Сколько «опасных тайлов» должен экономить перелёт, чтобы взлететь - и чтобы не садиться. */
    private static final float gainToRise = 6f, gainToStay = 2f;
    /** Перелёт должен быть вдвое безопаснее дороги. */
    private static final float safetyShare = 0.5f;
    /** Срезать по воздуху стоит, когда дорога по земле во столько раз и ещё на столько тайлов длиннее. */
    private static final float shortcutRatio = 1.6f, shortcutExtra = 40f, stayRatio = 1.25f, stayExtra = 15f;
    /** При срезании пути воздух может быть не намного опаснее земли. */
    private static final float shortcutSlack = 2f;
    /** С такой плотности огня тайл считается опасным: с него отсчитывается dangerIn. */
    private static final float dangerShare = 0.05f;
    private static final float diagonal = 1.4142f;
    /** Дальше этого дорогу не прослеживаем: на самых больших картах путь к ядру короче. */
    private static final int maxSteps = 1500;
    /** Длина дороги, которой нет: по земле отсюда не дойти. */
    public static final float noRoad = 1e6f;
    /**
     * Такой скачок цены за один шаг даёт только глубокая вода (6000 в игре; тут с запасом на скидку
     * прежней дороге). Поле через неё ведёт, а юнит в неё не шагает и встаёт на берегу.
     */
    private static final int deepStep = 6000 * ThreatCost.scale * 3 / 4;

    private FlightRules(){}

    /** Прогноз двух дорог к цели с места юнита. */
    public static final class Outlook{
        /** Опасность и длина (в тайлах) по земле и по воздуху. */
        public float groundDanger, airDanger, groundLength, airLength;
        /** Через сколько тайлов по земле начинается огонь; -1 - не начинается. */
        public int dangerIn = -1;
        /** Через сколько тайлов дорога по земле упирается в глубину; -1 - не упирается. */
        public int waterIn = -1;
    }

    /** Проходит по наземному полю от тайла до цели и записывает длину и опасность дороги. */
    public static void traceGround(RouteField field, IntelGrid grid, int toughness, int tileX, int tileY, Outlook o){
        o.groundDanger = o.groundLength = 0f;
        o.dangerIn = o.waterIn = -1;
        int width = field.width;
        int x = tileX, y = tileY;
        for(int i = 0; i < maxSteps; i++){
            int next = field.next(x, y);
            if(next < 0){
                if(i == 0) o.groundLength = noRoad;
                return;
            }
            if(next == x + y * width) return;
            if(o.waterIn < 0 && field.dist[x + y * width] - field.dist[next] >= deepStep) o.waterIn = (int)o.groundLength;
            int nx = next % width, ny = next / width;
            float step = nx != x && ny != y ? diagonal : 1f;
            x = nx;
            y = ny;
            int cell = x / IntelGrid.cellTiles + y / IntelGrid.cellTiles * grid.width;
            float share = ThreatCost.share(grid.routeGround[cell], toughness);
            o.groundDanger += share * step;
            o.groundLength += step;
            if(o.dangerIn < 0 && share >= dangerShare) o.dangerIn = (int)o.groundLength;
        }
    }

    /**
     * То же по воздушному полю: оно считается по крупным клеткам разведки, а длина и опасность
     * переводятся в тайлы, чтобы сравниваться с земными.
     *
     * @return false - лететь отсюда некуда
     */
    public static boolean traceAir(RouteField field, IntelGrid grid, int toughness, int cell, Outlook o){
        o.airDanger = o.airLength = 0f;
        if(field.owner == null || field.owner[cell] < 0) return false;
        int width = field.width;
        for(int i = 0; i < maxSteps; i++){
            int x = cell % width, y = cell / width;
            int next = field.next(x, y);
            if(next < 0 || next == cell) break;
            float step = IntelGrid.cellTiles * (next % width != x && next / width != y ? diagonal : 1f);
            cell = next;
            o.airDanger += ThreatCost.share(grid.routeAir[cell], toughness) * step;
            o.airLength += step;
        }
        return true;
    }

    /** Пешком дальше не пройти: дороги нет вовсе или впереди, не дальше within тайлов, глубина. */
    private static boolean blocked(Outlook o, int within){
        return o.groundLength >= noRoad || (o.waterIn >= 0 && o.waterIn <= within);
    }

    public static boolean takeOff(Outlook o, float boost){
        //в полёте юнит быстрее, а значит под огнём каждого тайла проводит меньше времени
        float exposure = o.airDanger / Math.max(1f, boost);
        boolean dodge = o.dangerIn >= 0 && o.dangerIn <= soonTiles
            && o.groundDanger - exposure >= gainToRise && exposure <= o.groundDanger * safetyShare;
        boolean shortcut = (blocked(o, soonTiles) || o.groundLength >= o.airLength * shortcutRatio + shortcutExtra)
            && exposure <= o.groundDanger + shortcutSlack;
        return dodge || shortcut;
    }

    /** Лететь ли дальше. Пороги мягче взлётных, чтобы юнит не прыгал вверх-вниз. */
    public static boolean stayUp(Outlook o, float boost){
        float exposure = o.airDanger / Math.max(1f, boost);
        boolean dodge = o.dangerIn >= 0 && o.dangerIn <= stillSoonTiles && o.groundDanger - exposure >= gainToStay;
        boolean shortcut = (blocked(o, stillSoonTiles) || o.groundLength >= o.airLength * stayRatio + stayExtra)
            && exposure <= o.groundDanger + shortcutSlack;
        return dodge || shortcut;
    }
}
