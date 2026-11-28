import rampant.logic.*;

/** Проверки правил энергии: что считать минусом и сколько он должен держаться. */
public class PowerUnitTests{
    static void run(){
        ok("без потребления минуса нет", !PowerRules.lacking(0f, 0f) && !PowerRules.lacking(5f, 0f));
        ok("мелкую нехватку не замечают", !PowerRules.lacking(4f, 100f) && PowerRules.lacking(6f, 100f));

        PowerRules.Meter meter = new PowerRules.Meter();
        ok("до первой нехватки тихо", !meter.low(0f) && !meter.recent(0f));
        float t = feed(meter, 0f, PowerRules.sustain - 30f, true);
        ok("пара секунд - ещё не минус", !meter.low(t) && !meter.recent(t));
        t = feed(meter, t, 60f, true);
        ok("несколько секунд подряд - минус", meter.low(t) && meter.recent(t));
        float ended = t;
        t = feed(meter, t, 120f, false);
        ok("энергия вернулась - минуса нет, но о нём помнят", !meter.low(t) && meter.recent(t));
        ok("а через несколько минут забывают", !meter.recent(ended + PowerRules.memory + 60f));

        //после перерыва счёт начинается заново
        t = feed(meter, t, 60f, true);
        ok("новую нехватку тоже надо переждать", !meter.low(t));
        t = feed(meter, t, PowerRules.sustain, true);
        ok("и она снова засчитывается", meter.low(t));

        //короткие просветы между залпами счёт не сбивают
        PowerRules.Meter flicker = new PowerRules.Meter();
        float now = 0f;
        for(int i = 0; i < 21; i++) flicker.note(i % 2 == 0, now += 30f);
        ok("мигающая нехватка засчитывается", flicker.low(now));

        //а редкие и долгие - нет
        PowerRules.Meter rare = new PowerRules.Meter();
        now = 0f;
        boolean low = false;
        for(int i = 0; i < 40; i++){
            rare.note(i % 4 == 0, now += 30f);
            low |= rare.low(now);
        }
        ok("редкие просадки не складываются", !low);
    }

    /** Кормит счётчик так же, как игра: раз в полсекунды. @return время последнего замера */
    private static float feed(PowerRules.Meter meter, float from, float length, boolean lacking){
        float now = from;
        while(now < from + length) meter.note(lacking, now += 30f);
        return now;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("энергия: " + name, value);
    }
}
