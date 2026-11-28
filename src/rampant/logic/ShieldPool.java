package rampant.logic;

import java.util.*;

/**
 * Кто сколько огня готов дать по каждому щиту. Заявка живёт недолго: стрелок повторяет её на каждом
 * решении, а погибший или ушедший выбывает сам. Чистая Java.
 */
public final class ShieldPool{
    private static final class Offer{
        float power, until;
    }

    private final HashMap<Integer, HashMap<Integer, Offer>> offers = new HashMap<>();

    public void offer(int shield, int unit, float power, float now){
        HashMap<Integer, Offer> list = offers.get(shield);
        if(list == null) offers.put(shield, list = new HashMap<>());
        Offer offer = list.get(unit);
        if(offer == null) list.put(unit, offer = new Offer());
        offer.power = power;
        offer.until = now + ShieldRules.offerTicks;
    }

    /** Общий урон в секунду от действующих заявок. */
    public float total(int shield, float now){
        HashMap<Integer, Offer> list = offers.get(shield);
        if(list == null) return 0f;
        float total = 0f;
        for(Iterator<Offer> it = list.values().iterator(); it.hasNext(); ){
            Offer offer = it.next();
            //часы мира могли начаться заново: заявка из «будущего» тоже недействительна
            if(offer.until < now || offer.until > now + ShieldRules.offerTicks) it.remove();
            else total += offer.power;
        }
        if(list.isEmpty()) offers.remove(shield);
        return total;
    }

    public void clear(){
        offers.clear();
    }
}
