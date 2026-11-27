package rampant.squad;

import rampant.intel.*;

import java.util.*;

/**
 * Горячие точки, на которые откликаются отряды. Пролом - свои ломают постройки игрока. Зов - свои
 * гибнут под огнём. Чистая Java; команды различаются по номеру.
 */
public final class Hotspots{
    public enum Kind{
        /** Вес - число разрушенных построек: одна случайная ещё не пролом. */
        breach(2f, 60f * 30f),
        /** Вес растёт с живучестью погибших: гибель гиганта слышнее, чем пары мелких. */
        call(4f, 60f * 15f);

        /** С какого веса точка действует и сколько тиков живёт после последнего события. */
        public final float threshold, life;

        Kind(float threshold, float life){
            this.threshold = threshold;
            this.life = life;
        }
    }

    /** События ближе этого друг к другу складываются в одну точку. */
    public static final float mergeRadius = 64f;
    /** Вокруг пролома огонь пугает меньше: там уже дерутся свои, и туда стоит идти всем. */
    public static final float reliefRadius = 96f;
    public static final int reliefNumerator = 2, reliefDenominator = 5;
    /** Предел на случай, когда рушится всё и везде. */
    private static final int maxSpots = 64;

    public static final class Spot{
        public final Kind kind;
        public final int team, id;
        /** Место последнего события: пролом уходит вглубь, и цель идёт за ним. */
        private float x, y, weight, updated;

        private Spot(Kind kind, int team, int id){
            this.kind = kind;
            this.team = team;
            this.id = id;
        }

        public float x(){
            return x;
        }

        public float y(){
            return y;
        }

        public float weight(){
            return weight;
        }

        public boolean active(){
            return weight >= kind.threshold;
        }

        public float until(){
            return updated + kind.life;
        }
    }

    private final ArrayList<Spot> list = new ArrayList<>();
    private int lastId;

    public Spot add(Kind kind, int team, float x, float y, float weight, float now){
        Spot spot = null;
        float best = mergeRadius * mergeRadius;
        for(Spot other : list){
            if(other.kind != kind || other.team != team || now > other.until()) continue;
            float d = dst2(other, x, y);
            if(d <= best){
                best = d;
                spot = other;
            }
        }
        if(spot == null){
            if(list.size() >= maxSpots) list.remove(0);
            spot = new Spot(kind, team, ++lastId);
            list.add(spot);
        }
        spot.x = x;
        spot.y = y;
        spot.weight += weight;
        spot.updated = now;
        return spot;
    }

    public void expire(float now){
        //без removeIf: ему нужен java.util.function, которого нет на Android младше 7.0
        for(int i = list.size() - 1; i >= 0; i--){
            if(now > list.get(i).until()) list.remove(i);
        }
    }

    public void clear(){
        list.clear();
    }

    public List<Spot> all(){
        return list;
    }

    /** Ближайшая действующая точка команды не дальше radius, или null. */
    public Spot nearest(Kind kind, int team, float x, float y, float radius){
        Spot result = null;
        float best = radius * radius;
        for(int i = 0; i < list.size(); i++){
            Spot spot = list.get(i);
            if(spot.kind != kind || spot.team != team || !spot.active()) continue;
            float d = dst2(spot, x, y);
            if(d <= best){
                best = d;
                result = spot;
            }
        }
        return result;
    }

    /** Уменьшает штраф за огонь в крупных клетках вокруг проломов этой команды. */
    public void relieve(int team, int[] penalty, int width, int height){
        //клетки считаются по одному разу, даже если проломы рядом: иначе штраф таял бы в разы
        boolean[] done = null;
        for(Spot spot : list){
            if(spot.kind != Kind.breach || spot.team != team || !spot.active()) continue;
            if(done == null) done = new boolean[penalty.length];
            int x0 = IntelGrid.cellOf(spot.x - reliefRadius, width), x1 = IntelGrid.cellOf(spot.x + reliefRadius, width);
            int y0 = IntelGrid.cellOf(spot.y - reliefRadius, height), y1 = IntelGrid.cellOf(spot.y + reliefRadius, height);
            for(int cy = y0; cy <= y1; cy++){
                for(int cx = x0; cx <= x1; cx++){
                    int i = cx + cy * width;
                    if(done[i] || dst2(spot, IntelGrid.center(cx), IntelGrid.center(cy)) > reliefRadius * reliefRadius) continue;
                    done[i] = true;
                    penalty[i] = penalty[i] * reliefNumerator / reliefDenominator;
                }
            }
        }
    }

    private static float dst2(Spot spot, float x, float y){
        float dx = spot.x - x, dy = spot.y - y;
        return dx * dx + dy * dy;
    }
}
