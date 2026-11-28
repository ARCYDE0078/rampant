import rampant.logic.*;

/** Прицельный десант: долетит ли носитель до цели за обороной. */
public class AirdropUnitTests{
    static void run(){
        UnitTests.ok("чистой дорогой долетит", AirdropRules.survivable(0f, 100f));
        UnitTests.ok("с запасом долетит", AirdropRules.survivable(79f, 100f));
        UnitTests.ok("впритык не рискует: прогноз неточен", !AirdropRules.survivable(80f, 100f));
        UnitTests.ok("а на верную гибель тем более", !AirdropRules.survivable(500f, 100f));
        UnitTests.ok("задание не бесконечно", AirdropRules.missionTicks > 0f && AirdropRules.missionTicks <= 60f * 120f);
        //порядок открытия: сначала просто перевозки, потом прицельные
        UnitTests.ok("прицельный десант открывается после перевозок", Tactic.transport.threshold < Tactic.airdrop.threshold);
    }
}
