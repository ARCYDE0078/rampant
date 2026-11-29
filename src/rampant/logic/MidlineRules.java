package rampant.logic;

/**
 * Середина строя. Юнит с противоснарядным орудием (в обычной игре Клерой) и юнит, бьющий по земле из-за
 * чужих спин (Антикус), идут не первыми: пропускают вперёд тех, кто покрепче. А передние, пока им самим
 * не горячо, не убегают под огонь без прикрытия от снарядов.
 * Чистая Java без движка. Расстояния - в мировых единицах (8 - одна клетка), «шаги» - клетки дороги.
 */
public final class MidlineRules{
    /** С такой дальности по земле юниту незачем идти первым. Та же граница, что у осады с воздуха. */
    public static final float longReach = PerimeterRules.standoffReach;
    /** Какую долю своих передних вокруг надо пропустить вперёд. */
    public static final float aheadShare = 0.5f;
    /** На столько шагов дороги передний должен быть ближе к цели, чтобы считаться впереди. */
    public static final int frontSteps = 2;
    /** Своих дальше этого строй не касается: они заняты своим. */
    public static final float reach = VanguardRules.reach;
    /** Какая доля радиуса противоснарядного орудия - это ещё надёжное прикрытие того, кто впереди. */
    private static final float coverShare = 0.6f;
    /** С какой скоростью идёт тот, кто пропускает или ждёт: не стоит, иначе запер бы своих в проходе. */
    public static final float slowPace = SpreadRules.slowPace;

    private MidlineRules(){}

    /**
     * Место ли юниту в середине.
     *
     * @param cover       радиус его противоснарядного орудия, 0 - такого нет
     * @param groundRange дальность его орудий по земле
     */
    public static boolean member(boolean flying, float cover, float groundRange){
        return !flying && (cover > 0f || groundRange >= longReach);
    }

    /**
     * Есть ли за кем идти. Передние вокруг должны набирать заметную часть моего здоровья: за одним дроном
     * гиганту не спрятаться.
     */
    public static boolean guarded(float frontHealth, float health){
        return SpreadRules.rearguard(frontHealth, health);
    }

    /** Впереди ли свой (ему идти theirs шагов) того, кому идти mine шагов. */
    public static boolean ahead(int theirs, int mine){
        return mine - theirs >= frontSteps;
    }

    /** Пропустил ли уже достаточно: ahead из front передних впереди. */
    public static boolean placed(int ahead, int front){
        return ahead >= (int)Math.ceil(front * aheadShare);
    }

    /** На сколько шагов позади переднего противоснарядное орудие с таким радиусом его ещё прикрывает. */
    public static int coverSteps(float cover){
        return Math.max(frontSteps + 1, (int)(cover * coverShare / 8f));
    }

    /** Прикрыт ли идущий впереди: тому, кто с орудием, идти gunner шагов, а ему самому mine. */
    public static boolean covers(int gunner, int mine, float cover){
        return gunner - mine <= coverSteps(cover);
    }
}
