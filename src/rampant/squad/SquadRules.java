package rampant.squad;

import rampant.path.*;

/** Числа и решения отрядов. Чистая Java - проверяется отдельно от игры. */
public final class SquadRules{
    /** В отряд берут тех, кто появился не дальше этого от его середины (мировые единицы, 20 клеток). */
    public static final float joinRadius = 160f;
    /** Кто оторвался дальше этого, из отряда выбывает: иначе один отряд растянулся бы на всю карту. */
    public static final float leaveRadius = 640f;
    public static final int maxSize = 32;
    /** Меньшим числом копиться незачем. */
    public static final int minToRally = 3;

    /** Отстающих ждём не дольше этого (тики), иначе один застрявший держал бы всех. */
    public static final float rallyTimeout = 60f * 20f;
    /** Какая доля отряда должна подойти, чтобы ударить раньше срока. */
    public static final float readyShare = 0.8f;
    /** Потеряли такую долю всего здоровья, пока копились, - значит, ждать уже негде. */
    public static final float hurtShare = 0.03f;
    /** Столько тиков никто не видит огня впереди - турели разрушены или опустели, сбор отменяется. */
    public static final float frontLostTicks = 60f * 3f;
    /** После атаки отряд не копится заново хотя бы столько... */
    public static final float cooldownTicks = 60f * 45f;
    /** ...и не раньше, чем столько тиков никто в нём не был под огнём. Иначе он замирал бы посреди боя. */
    public static final float calmTicks = 60f * 5f;
    /** Отметка юнита «я на месте» действует столько тиков. */
    public static final float freshTicks = 30f;

    /** Огонь считается серьёзным, когда его штраф на дороге достигает этой доли от потолка. */
    public static final float dangerShare = 0.2f;
    /** На сколько вперёд по дороге смотреть в поисках огня: клетки карты по земле, крупные клетки в воздухе. */
    public static final int groundLookAhead = 5, airLookAhead = 3;

    public enum Verdict{ wait, attack, cancel }

    private SquadRules(){}

    /** Стоит ли такой огонь того, чтобы копиться перед ним: гигантам пара слабых турель не повод. */
    public static boolean dangerous(float dps, int toughness){
        return dps > 0f && 1.0 - Math.exp(-dps / ThreatCost.dpsRef(toughness)) >= dangerShare;
    }

    /** Живучесть отряда - «средняя по счёту»: из двух классов берётся осторожный. */
    public static int medianToughness(int light, int medium, int heavy){
        int half = (light + medium + heavy - 1) / 2;
        if(half < light) return ThreatCost.light;
        return half < light + medium ? ThreatCost.medium : ThreatCost.heavy;
    }

    /** Круг вокруг точки сбора, в котором юнит уже «подошёл»: чем больше и крупнее отряд, тем он шире. */
    public static float rallyRadius(int count, float meanHitSize){
        return 40f + meanHitSize * (float)Math.sqrt(Math.max(1, count)) * 1.2f;
    }

    /** Сколько юнитов из eligible должны быть на месте. */
    public static int needed(int eligible){
        return needed(eligible, readyShare);
    }

    /** @param share какая доля отряда нужна для удара */
    public static int needed(int eligible, float share){
        //вычитание гасит погрешность: 5 * 0.8f чуть больше 4 и без него дало бы 5
        return Math.max(1, (int)Math.ceil(eligible * share - 0.001f));
    }

    /**
     * Что делать копящемуся отряду.
     *
     * @param eligible     сколько в нём юнитов
     * @param ready        сколько уже стоит на месте
     * @param frontSeen    видел ли кто-нибудь недавно огонь впереди
     * @param elapsed      сколько тиков копимся
     * @param lost         сколько здоровья и щитов потеряно за это время
     * @param totalHealth  всё здоровье отряда
     */
    public static Verdict rally(int eligible, int ready, boolean frontSeen, float elapsed, float lost, float totalHealth){
        return rally(eligible, ready, frontSeen, elapsed, lost, totalHealth, readyShare, 1f);
    }

    /**
     * То же с поправками на настроение врага.
     *
     * @param share    какая доля отряда нужна для удара
     * @param patience во сколько раз дольше обычного ждать отставших
     */
    public static Verdict rally(int eligible, int ready, boolean frontSeen, float elapsed, float lost, float totalHealth,
                                float share, float patience){
        if(lost > 0f && lost >= totalHealth * hurtShare) return Verdict.attack;
        //пропавший огонь от настроения не зависит: копиться не перед чем
        if(!frontSeen && elapsed > frontLostTicks) return Verdict.cancel;
        if(ready >= needed(eligible, share) || elapsed >= rallyTimeout * patience) return Verdict.attack;
        return Verdict.wait;
    }

    /** Можно ли отряду после атаки снова считаться просто идущим. */
    public static boolean calmedDown(float sinceAttack, float sinceDanger){
        return sinceAttack >= cooldownTicks && sinceDanger >= calmTicks;
    }
}
