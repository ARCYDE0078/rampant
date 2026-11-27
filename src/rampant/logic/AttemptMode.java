package rampant.logic;

/** Как номер попытки на секторе влияет на врага. Порядок - как в настройке. */
public enum AttemptMode{
    /** До «Нормальной» - поблажка, с «Тяжёлой» - враг помнит. */
    auto,
    remember,
    ignore,
    mercy;

    public static AttemptMode byIndex(int i){
        AttemptMode[] all = values();
        return i >= 0 && i < all.length ? all[i] : auto;
    }
}
