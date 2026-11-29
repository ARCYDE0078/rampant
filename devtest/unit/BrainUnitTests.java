import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/** Проверки правил «мозга»: память о потерях, настроения, очки директора и уровни ума. */
public class BrainUnitTests{
    static void run(){
        memory();
        moods();
        rallyByMood();
        prices();
        calendar();
        book();
        mind();
    }

    private static void memory(){
        float max = MemoryRules.groundMax;
        int top = Math.round(max * ThreatCost.scale);
        ok("память: без потерь дорога обычная", MemoryRules.penalty(0f, max) == 0);
        ok("память: до порога - тоже", MemoryRules.penalty(MemoryRules.threshold, max) == 0);
        ok("память: чуть выше порога уже дороже", MemoryRules.penalty(MemoryRules.threshold + 2f, max) > 0);
        boolean grows = true;
        int last = 0;
        for(float deaths = 0f; deaths < 200f; deaths += 0.5f){
            int now = MemoryRules.penalty(deaths, max);
            if(now < last || now > top) grows = false;
            last = now;
        }
        ok("память: растёт с потерями и не выше потолка", grows && last == top);
        ok("память: на опорном значении около двух третей",
            Math.abs(MemoryRules.penalty(MemoryRules.threshold + MemoryRules.ref, max) - top * 0.632f) <= 1f);
        ok("память: мусор вместо числа не штрафует", MemoryRules.penalty(Float.NaN, max) == 0);
        ok("память: вдвое слабее самих турелей",
            MemoryRules.groundMax <= ThreatCost.groundMax / 2f && MemoryRules.airMax <= ThreatCost.airMax / 2f);

        int[] penalty = {5, 7, 0};
        MemoryRules.add(penalty, new float[]{0f, 1000f, 1000f}, max);
        ok("память: прибавляется к уже насчитанному", penalty[0] == 5 && penalty[1] == 7 + top && penalty[2] == top);
    }

    private static void moods(){
        Mood attack = Mood.attack;
        ok("настроения: «атака» - это игра без директора",
            attack.maneuvers && attack.income == 1f && attack.raidCooldown == 1f && attack.patience == 1f
            && attack.nerve == 1f && attack.readyShare == SquadRules.readyShare);
        boolean plain = true;
        for(Maneuver maneuver : Maneuver.values()){
            if(attack.priceOf(maneuver) != 1f) plain = false;
        }
        ok("настроения: в «атаке» цены обычные", plain);
        ok("настроения: в затишье без хитростей", !Mood.calm.maneuvers);
        boolean others = true;
        for(Mood mood : Mood.values()){
            if(mood != Mood.calm && !mood.maneuvers) others = false;
        }
        ok("настроения: во всех прочих хитрить можно", others);
        ok("настроения: в налётах они дешевле и чаще",
            Mood.raids.priceOf(Maneuver.raid) < 1f && Mood.raids.priceOf(Maneuver.drop) < 1f
            && Mood.raids.priceOf(Maneuver.pincers) > 1f && Mood.raids.raidCooldown < 1f);
        ok("настроения: осада терпелива и бережлива",
            Mood.siege.patience > 1f && Mood.siege.nerve < 1f && Mood.siege.readyShare > attack.readyShare);
        ok("настроения: натиск богат, тороплив и упрям",
            Mood.onslaught.income == 2f && Mood.onslaught.patience < 1f && Mood.onslaught.nerve > 1f
            && Mood.onslaught.readyShare < attack.readyShare);
    }

    private static void rallyByMood(){
        ok("сбор: обычной доли хватает четверым из пяти", SquadRules.needed(5) == 4);
        ok("сбор: в осаде ждут всех пятерых", SquadRules.needed(5, Mood.siege.readyShare) == 5);
        ok("сбор: в натиске хватает шести из десяти", SquadRules.needed(10, Mood.onslaught.readyShare) == 6);
        ok("сбор: хотя бы один нужен всегда", SquadRules.needed(0, 0.6f) == 1);

        boolean same = true;
        for(int ready = 0; ready <= 10; ready++){
            for(float elapsed : new float[]{0f, 200f, SquadRules.rallyTimeout - 1f, SquadRules.rallyTimeout}){
                for(boolean front : new boolean[]{true, false}){
                    for(float lost : new float[]{0f, 10f, 100f}){
                        if(SquadRules.rally(10, ready, front, elapsed, lost, 1000f)
                            != SquadRules.rally(10, ready, front, elapsed, lost, 1000f,
                                Mood.attack.readyShare, Mood.attack.patience)) same = false;
                    }
                }
            }
        }
        ok("сбор: в «атаке» решения прежние", same);

        float timeout = SquadRules.rallyTimeout;
        ok("сбор: осада в обычный срок ещё ждёт",
            SquadRules.rally(10, 1, true, timeout, 0f, 1000f, 0.9f, 1.5f) == SquadRules.Verdict.wait);
        ok("сбор: и бьёт в полтора раза позже",
            SquadRules.rally(10, 1, true, timeout * 1.5f, 0f, 1000f, 0.9f, 1.5f) == SquadRules.Verdict.attack);
        ok("сбор: натиск бьёт вдвое раньше",
            SquadRules.rally(10, 1, true, timeout * 0.5f, 0f, 1000f, 0.6f, 0.5f) == SquadRules.Verdict.attack);
        ok("сбор: пропавший огонь от терпения не зависит",
            SquadRules.rally(10, 1, false, SquadRules.frontLostTicks + 1f, 0f, 1000f, 0.9f, 1.5f)
                == SquadRules.Verdict.cancel);
    }

    private static void prices(){
        ok("директор: клещи 4, налёт 3, десант 1",
            price(Maneuver.pincers, Mood.attack) == 4f && price(Maneuver.raid, Mood.attack) == 3f
            && price(Maneuver.drop, Mood.attack) == 1f);
        ok("директор: настроение меняет цену",
            price(Maneuver.raid, Mood.raids) == 1.5f && price(Maneuver.pincers, Mood.siege) == 2f);
        ok("директор: выученное множится на цену",
            DirectorRules.price(Maneuver.raid, Mood.attack, 1.5f) == 4.5f);
        ok("директор: стартового запаса хватает на любой приём",
            DirectorRules.startPoints >= Maneuver.pincers.basePrice);
        ok("директор: даже самый подорожавший приём по карману",
            Maneuver.pincers.basePrice * Mood.raids.priceOf(Maneuver.pincers) * DirectorRules.maxFactor
                <= DirectorRules.maxPoints);

        ok("директор: удача удешевляет", DirectorRules.learn(1f, true) < 1f);
        ok("директор: провал удорожает", DirectorRules.learn(1f, false) > 1f);
        float good = 1f, bad = 1f;
        for(int i = 0; i < 50; i++){
            good = DirectorRules.learn(good, true);
            bad = DirectorRules.learn(bad, false);
        }
        ok("директор: бесплатным приём не становится", good == DirectorRules.minFactor);
        ok("директор: и неподъёмным тоже", bad == DirectorRules.maxFactor);
        ok("директор: со временем забывается", DirectorRules.relax(bad) < bad && DirectorRules.relax(bad) > 1f
            && DirectorRules.relax(good) > good && DirectorRules.relax(good) < 1f);
        ok("директор: обычная цена так и остаётся", DirectorRules.relax(1f) == 1f);
        ok("директор: мусор вместо множителя зажимается",
            DirectorRules.clampFactor(Float.NaN) == DirectorRules.minFactor
            && DirectorRules.clampFactor(Float.POSITIVE_INFINITY) == DirectorRules.maxFactor);
    }

    private static float price(Maneuver maneuver, Mood mood){
        return DirectorRules.price(maneuver, mood, 1f);
    }

    private static void calendar(){
        ok("настроения: затишье коротко, 1-2 волны",
            DirectorRules.duration(Mood.calm, 0f) == 1 && DirectorRules.duration(Mood.calm, 0.99f) == 2);
        ok("настроения: прочие держатся 2-3 волны",
            DirectorRules.duration(Mood.siege, 0f) == 2 && DirectorRules.duration(Mood.siege, 0.99f) == 3);

        boolean lawful = true, restful = true, hard = true;
        for(Mood previous : Mood.values()){
            for(int wave : new int[]{1, DirectorRules.onslaughtWave - 1, DirectorRules.onslaughtWave, 80}){
                for(boolean canRaid : new boolean[]{false, true}){
                    for(int step = 0; step <= 100; step++){
                        float roll = step / 100f;
                        Mood next = DirectorRules.next(previous, wave, roll, canRaid, false);
                        if(next == previous || (next == Mood.raids && !canRaid)
                            || (next == Mood.onslaught && wave < DirectorRules.onslaughtWave)) lawful = false;
                        if(previous == Mood.onslaught && next != Mood.calm) restful = false;
                        Mood wild = DirectorRules.next(previous, wave, roll, canRaid, true);
                        if(wild == Mood.calm || wild == previous || (wild == Mood.raids && !canRaid)
                            || (wild == Mood.onslaught && wave < DirectorRules.onslaughtWave)) hard = false;
                    }
                }
            }
        }
        ok("настроения: смена не повторяется и не забегает вперёд", lawful);
        ok("настроения: после натиска - затишье", restful);
        ok("настроения: в беспощадном режиме затиший нет", hard);

        boolean[] seen = new boolean[Mood.values().length];
        for(int step = 0; step < 1000; step++){
            seen[DirectorRules.next(Mood.attack, 20, step / 1000f, true, false).ordinal()] = true;
        }
        ok("настроения: после атаки возможно любое другое",
            seen[Mood.calm.ordinal()] && seen[Mood.raids.ordinal()] && seen[Mood.siege.ordinal()]
            && seen[Mood.onslaught.ordinal()] && !seen[Mood.attack.ordinal()]);
    }

    private static void book(){
        DirectorBook fresh = new DirectorBook();
        ok("книга: начинается с атаки и стартового запаса",
            fresh.mood == Mood.attack && fresh.wavesLeft == DirectorRules.firstWaves
            && fresh.points(2) == DirectorRules.startPoints && fresh.learned(Maneuver.raid) == 1f);

        fresh.setPoints(2, 100f);
        ok("книга: запас ограничен сверху", fresh.points(2) == DirectorRules.maxPoints);
        fresh.gain(2, -100f);
        ok("книга: и не уходит в минус", fresh.points(2) == 0f);
        fresh.setPoints(3, Float.NaN);
        ok("книга: мусор вместо очков - ноль", fresh.points(3) == 0f);

        DirectorBook written = new DirectorBook();
        written.mood = Mood.siege;
        written.wavesLeft = 3;
        written.setLearned(Maneuver.pincers, 1.2f);
        written.setLearned(Maneuver.drop, 0.85f);
        written.setPoints(2, 7.5f);
        written.setPoints(200, 0.25f);
        DirectorBook read = DirectorBook.decode(written.encode());
        ok("книга: настроение переживает запись", read.mood == Mood.siege && read.wavesLeft == 3);
        ok("книга: выученные цены - тоже", read.learned(Maneuver.pincers) == 1.2f
            && read.learned(Maneuver.raid) == 1f && read.learned(Maneuver.drop) == 0.85f);
        ok("книга: и очки команд", read.points(2) == 7.5f && read.points(200) == 0.25f
            && read.points(5) == DirectorRules.startPoints);
        ok("книга: запись без очков читается", DirectorBook.decode(emptyWith(Mood.raids)).mood == Mood.raids);

        String[] broken = {null, "", "мусор", "2|siege|2|1,1,1|", "1|nomood|2|1,1,1|", "1|siege|x|1,1,1|",
            "1|siege|2|1,1,1|2:abc", "1|siege|2|1,1,1|nocolon", "1|siege|2|a,1,1|", "1|siege|2|1,1,1"};
        boolean clean = true;
        for(String text : broken){
            DirectorBook book = DirectorBook.decode(text);
            if(book.mood != Mood.attack || book.wavesLeft != DirectorRules.firstWaves
                || book.points(2) != DirectorRules.startPoints) clean = false;
        }
        ok("книга: испорченная запись - чистый лист", clean);

        DirectorBook odd = DirectorBook.decode("1|siege|-4|99,0,1,5|999:3,-1:3,2:500");
        ok("книга: странные числа зажимаются",
            odd.mood == Mood.siege && odd.wavesLeft == 1 && odd.learned(Maneuver.pincers) == DirectorRules.maxFactor
            && odd.learned(Maneuver.raid) == DirectorRules.minFactor && odd.points(2) == DirectorRules.maxPoints);
    }

    private static String emptyWith(Mood mood){
        DirectorBook book = new DirectorBook();
        book.mood = mood;
        return book.encode();
    }

    private static void mind(){
        ok("ум: потолок за краями зажимается",
            MindRules.cap(-3) == MindRules.cap(0) && MindRules.cap(9) == MindRules.cap(MindRules.unlimited));
        boolean levels = true;
        for(int level = 0; level < MindRules.unlimited; level++){
            if(MindRules.levelOf(MindRules.cap(level)) != level) levels = false;
        }
        ok("ум: под потолком враг остаётся на своём уровне", levels);
        ok("ум: без опыта новобранцы, с большим - элита",
            MindRules.levelOf(0f) == 0 && MindRules.levelOf(1e6f) == MindRules.unlimited);

        //что именно доступно под каждым потолком - это обещано игроку в описании настройки
        ok("ум: новобранцы обходят турели и копятся", open(0).equals("airAvoid groundAvoid mines rally"));
        ok("ум: бойцы добавляют поддержку, память, отход и дальний бой",
            open(1).equals("airAvoid groundAvoid mines rally support breach callBreach guard memory dodge retreat rotation kiting"));
        ok("ум: ветераны добавляют залпы, перелёт, щитоносцев, середину строя, осаду, перевозки, десант и резку подвоза", open(2).equals(
            "airAvoid groundAvoid mines rally support breach callBreach guard memory dodge retreat rotation kiting volley shields novaFlight vanguard midline powerStrike perimeter transport airdrop cutSupply"));
        ok("ум: без предела доступно всё", open(MindRules.unlimited).split(" ").length == Tactic.values().length);
        ok("ум: память открывается между прорывом и отходом", Tactic.memory.threshold == 700
            && Tactic.callBreach.threshold < Tactic.memory.threshold
            && Tactic.memory.threshold < Tactic.retreat.threshold);
    }

    private static String open(int level){
        StringBuilder out = new StringBuilder();
        for(Tactic tactic : Tactic.values()){
            if(tactic.unlockedAt(MindRules.cap(level))) out.append(tactic.name()).append(' ');
        }
        return out.toString().trim();
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
