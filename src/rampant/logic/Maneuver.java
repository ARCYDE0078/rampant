package rampant.logic;

/** Приём, за который директор платит очками. */
public enum Maneuver{
    pincers(4f),
    raid(3f),
    drop(1f);

    public final float basePrice;

    Maneuver(float basePrice){
        this.basePrice = basePrice;
    }
}
