package rampant.intel;

/** Снимок одной турели противника на момент последнего обхода. */
public class TurretInfo{
    /** Позиция тайла (Point2.pack) - ключ турели. */
    public int pos;
    public float x, y;
    public float range, minRange;
    /** Урон в секунду по наземным и воздушным; 0 - без патронов, без питания или не бьёт этот тип. */
    public float dpsGround, dpsAir;
    /** Радиус взрыва заряженного сейчас боеприпаса (вместе с осколками); 0 - бьёт без взрыва или молчит. */
    public float splash;
    /** Видел ли её хоть один юнит ИИ. Важно только в режиме разведки. */
    public boolean seen;
}
