package rampant.logic;

/**
 * Залп: стоящие рядом стрелки с долгим зарядом придерживают огонь и бьют все разом.
 * Всё в мировых единицах и тиках. Чистая Java.
 */
public final class VolleyRules{
    /**
     * Залповым считается орудие, которое долго копит выстрел и долго перезаряжается: у такого каждый
     * выстрел - событие, и синхронность видна и имеет смысл. Из ванильных это ворон; решают числа,
     * а не имя, поэтому патчи карт и чужие юниты работают сами.
     */
    public static final float minCharge = 60f, minReload = 240f;
    /** Стрелки не дальше этого друг от друга (в том числе по цепочке) бьют одним залпом. */
    public static final float link = 200f;
    /** Сколько ждать отставших сверх перезарядки, прежде чем стрелять без них. */
    public static final float slack = 60f;

    private VolleyRules(){}

    public static boolean charged(float firstShotDelay, float reload){
        return firstShotDelay >= minCharge && reload >= minReload;
    }

    /** Дольше этого готовый не ждёт: за перезарядку с запасом успевает любой, кто вообще может. */
    public static float patience(float reload){
        return reload + slack;
    }

    /** Желающий выстрелить: у него есть цель в досягаемости. */
    public static class Seat{
        public float x, y;
        public int team;
        /** Заряжен и наведён: выстрелит сразу, как только разрешат. */
        public boolean ready;
        /** Сколько уже готов и ждёт, и сколько согласен ждать. */
        public float waited, patience;
        /** Ответ: пора стрелять. */
        public boolean go;
        private int group;
        private boolean fire;
    }

    /**
     * Решает, кому пора. Желающие одной команды, стоящие рядом, - одна группа; группа стреляет, когда
     * готовы все. Если кто-то из готовых прождал дольше своего терпения, готовые стреляют без отставших.
     * Одинокий готовый стреляет сразу.
     *
     * @param count сколько первых мест в seats занято
     */
    public static void release(Seat[] seats, int count){
        for(int i = 0; i < count; i++) seats[i].group = i;
        for(int i = 0; i < count; i++){
            Seat a = seats[i];
            for(int j = i + 1; j < count; j++){
                Seat b = seats[j];
                if(a.team != b.team) continue;
                float dx = a.x - b.x, dy = a.y - b.y;
                if(dx * dx + dy * dy <= link * link) join(seats, i, j);
            }
        }

        //решение копится у главы группы, потом раздаётся всем
        for(int i = 0; i < count; i++) seats[i].fire = false;
        for(int i = 0; i < count; i++){
            Seat seat = seats[i];
            if(seat.ready && seat.waited >= seat.patience) seats[root(seats, i)].fire = true;
        }
        for(int i = 0; i < count; i++){
            int head = root(seats, i);
            if(!seats[head].fire && allReady(seats, count, head)) seats[head].fire = true;
        }
        for(int i = 0; i < count; i++){
            seats[i].go = seats[i].ready && seats[root(seats, i)].fire;
        }
    }

    private static boolean allReady(Seat[] seats, int count, int head){
        for(int i = 0; i < count; i++){
            if(!seats[i].ready && root(seats, i) == head) return false;
        }
        return true;
    }

    private static int root(Seat[] seats, int i){
        while(seats[i].group != i){
            //сокращаем путь на ходу
            seats[i].group = seats[seats[i].group].group;
            i = seats[i].group;
        }
        return i;
    }

    private static void join(Seat[] seats, int a, int b){
        int first = root(seats, a), second = root(seats, b);
        if(first != second) seats[second].group = first;
    }
}
