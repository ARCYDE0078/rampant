import rampant.logic.*;

/** Проверки правил щита: восстановление, когда хватает огня, откуда бить, и пул заявок. */
public class ShieldUnitTests{
    static void run(){
        //силовой проектор из игры: 1.5 за тик без охлаждения, с жидкостью ещё в 1.2 раза и по теплоёмкости
        ok("щит без охлаждения возвращает 90 в секунду", close(ShieldRules.regen(1.5f, 1.2f, -1f, 1f), 90f));
        ok("с водой - 108", close(ShieldRules.regen(1.5f, 1.2f, 0.4f, 1f), 108f));
        ok("с криожидкостью - около 157", close(ShieldRules.regen(1.5f, 1.2f, 0.9f, 1f), 156.6f));
        ok("разгон ускоряет и восстановление", close(ShieldRules.regen(1.5f, 1.2f, -1f, 2.5f), 225f));

        ok("пяти крепостей (100) мало", !ShieldRules.enough(100f, 90f, false));
        ok("шести (120) - всё ещё мало: нужен запас", !ShieldRules.enough(112f, 90f, false));
        ok("а с запасом в четверть уже берутся", ShieldRules.enough(112.5f, 90f, false));
        ok("начатое не бросают, пока восстановление перекрыто", ShieldRules.enough(100f, 90f, true));
        ok("и бросают, когда уже не перекрыто", !ShieldRules.enough(89f, 90f, true));
        ok("без огня не берутся даже за щит без восстановления", !ShieldRules.enough(0f, 0f, false)
            && !ShieldRules.enough(0f, 0f, true));

        float reach = 240f, radius = 101.7f, size = 24f;
        ok("по куполу бьют дальше, чем по самому проектору",
            ShieldRules.breakOuter(reach, radius) > ShieldRules.directOuter(reach, size) + 60f);
        ok("снаряд оттуда долетает до купола даже по узкой стороне шестиугольника",
            ShieldRules.breakOuter(reach, radius) - radius * ShieldRules.inradius < reach);
        ok("встают ближе предела", ShieldRules.breakStand(reach, radius) < ShieldRules.breakOuter(reach, radius)
            && ShieldRules.directStand(reach, size) < ShieldRules.directOuter(reach, size));
        ok("и вне самого купола", ShieldRules.breakStand(reach, radius) > radius);
        ok("с крошечной дальностью точка не уходит внутрь проектора",
            ShieldRules.directStand(4f, size) >= size / 2f);

        ShieldPool pool = new ShieldPool();
        pool.offer(1, 10, 20f, 100f);
        pool.offer(1, 11, 40f, 100f);
        pool.offer(2, 12, 5f, 100f);
        ok("огонь по одному щиту складывается", pool.total(1, 100f) == 60f && pool.total(2, 100f) == 5f);
        pool.offer(1, 10, 25f, 130f);
        ok("повторная заявка заменяет прежнюю", pool.total(1, 130f) == 65f);
        ok("неповторённая живёт свой срок", pool.total(1, 100f + ShieldRules.offerTicks) == 65f);
        ok("а потом выбывает", pool.total(1, 101f + ShieldRules.offerTicks) == 25f);
        ok("без заявок - ноль", pool.total(1, 1000f) == 0f && pool.total(7, 100f) == 0f);
        pool.offer(1, 10, 20f, 5000f);
        ok("часы начались заново - старая заявка не в счёт", pool.total(1, 3f) == 0f);
        pool.offer(1, 10, 20f, 10f);
        pool.clear();
        ok("очистка забывает всё", pool.total(1, 10f) == 0f);
    }

    private static boolean close(float a, float b){
        return Math.abs(a - b) < 0.05f;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
