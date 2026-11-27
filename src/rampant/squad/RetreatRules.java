package rampant.squad;

/** Когда отряду отступать и когда перестать это делать. Чистая Java. */
public final class RetreatRules{
    /** Под огнём турелей отходят, потеряв за окно такую долю здоровья: это уже не прорыв, а мясорубка. */
    public static final float fireShare = 0.3f;
    /** От юнитов противника, которые сильнее, уходят гораздо раньше: от них можно увести погоню. */
    public static final float unitShare = 0.1f;
    /**
     * Во сколько раз противник должен быть сильнее, чтобы от него отходить. Со своими турелями за спиной
     * отходить выгодно и при равенстве: под ними бой выйдет неравным уже в нашу пользу.
     */
    public static final float oddsAlone = 1.25f, oddsCovered = 0.9f;
    /** Сколько после отступления отряд не отступает снова. */
    public static final float cooldownTicks = 60f * 10f;
    /** После стольких отступлений вместо очередного - атака до конца. */
    public static final int maxRetreats = 3;
    /** Дольше этого не бегут, даже если не все добежали. */
    public static final float runTimeout = 60f * 12f;
    /** Столько стоят на безопасном месте: собирают отставших и пополнение. */
    public static final float regroupTicks = 60f * 8f;
    /** Какая доля отряда должна добежать, чтобы перегруппировка началась. */
    public static final float arriveShare = 0.7f;
    /** Как часто на бегу пересчитывать, где безопасно: погоня не стоит на месте. */
    public static final float refugeTicks = 120f;
    /** У самого ядра противника и у своего пролома не отступают (мировые единицы). */
    public static final float finalPush = 200f, breaking = 160f;

    /** От огня турелей бегут, только если выход из-под него не дальше этого: иначе быстрее пробиться. */
    public static final float fireReach = 320f;
    /** Юнитов противника не дальше этого от середины отряда считают участниками боя. */
    public static final float foeRadius = 280f;
    /** Свои турели не дальше этого - значит, прикрытие рядом. */
    public static final float coverRadius = 320f;

    public enum Cause{ none, fire, units }

    private RetreatRules(){}

    /** Боевая сила по закону Ланчестера: важны и урон, и то, сколько продержишься. */
    public static float strength(float dps, float health){
        return dps > 0f && health > 0f ? (float)Math.sqrt((double)dps * health) : 0f;
    }

    /**
     * Почему отряду стоит отойти прямо сейчас.
     *
     * @param lossShare  какую долю здоровья отряд потерял за окно
     * @param turretFire били ли по нему за это время турели
     * @param ours       сила отряда
     * @param theirs     сила юнитов противника рядом
     * @param covered    есть ли поблизости свои турели
     */
    public static Cause cause(float lossShare, boolean turretFire, float ours, float theirs, boolean covered){
        if(lossShare >= unitShare && theirs > 0f && theirs >= ours * (covered ? oddsCovered : oddsAlone)) return Cause.units;
        if(turretFire && lossShare >= fireShare) return Cause.fire;
        return Cause.none;
    }

    /** @param distance сколько по прямой бежать до безопасного места */
    public static boolean worthRunning(Cause cause, float distance){
        return cause != Cause.fire || distance <= fireReach;
    }

    /** Отступать больше нельзя - остаётся только идти до конца. */
    public static boolean exhausted(int retreats){
        return retreats >= maxRetreats;
    }

    /** Пора ли заканчивать бег и перегруппировываться. */
    public static boolean arrived(int fighters, int safe, float elapsed){
        return elapsed >= runTimeout || safe >= Math.max(1, (int)Math.ceil(fighters * arriveShare - 0.001f));
    }
}
