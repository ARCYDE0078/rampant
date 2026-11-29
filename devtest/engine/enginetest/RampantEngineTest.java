package enginetest;

import arc.*;
import arc.util.*;
import mindustry.game.EventType.*;
import rampant.*;
import rampant.logic.*;

/**
 * Стенд на НАСТОЯЩЕМ движке (headless-сервер): мод подключается как есть, карты строятся кодом,
 * логика крутится вручную по одному тику. Запуск: devtest/engine.sh [имя набора...]
 */
public class RampantEngineTest extends mindustry.mod.Mod{
    public RampantEngineTest(){
        RampantMod mod = new RampantMod();
        Events.on(ServerLoadEvent.class, e -> {
            Rig rig = new Rig(mod);
            try{
                Time.setDeltaProvider(() -> 1f);
                String only = System.getProperty("rampant.suite", "");
                //остальные наборы проверяют тактики сами по себе: настроения и очки им только мешали бы.
                //Директора включает (и потом снова выключает) только набор «мозг»
                Core.settings.put(Director.setMoods, false);
                if(runs(only, "intel")) suite("слои разведки", () -> new IntelTests(rig).run(), rig);
                if(runs(only, "fire")) suite("урон турелей", () -> new FireTests(rig).run(), rig);
                if(runs(only, "walls")) suite("стены на дороге", () -> new WallTests(rig).run(), rig);
                if(runs(only, "xp")) suite("опыт ИИ", () -> new ExperienceTests(rig).run(), rig);
                if(runs(only, "perf")) suite("скорость", () -> new PerfTests(rig).run(), rig);
                if(runs(only, "routes")) suite("маршруты", () -> new RoutingTests(rig).run(), rig);
                if(runs(only, "squads")) suite("отряды", () -> new SquadTests(rig).run(), rig);
                if(runs(only, "retreat")) suite("отступление", () -> new RetreatTests(rig).run(), rig);
                if(runs(only, "rotation")) suite("смена передовой", () -> new RotationTests(rig).run(), rig);
                if(runs(only, "kiting")) suite("дальнобойные", () -> new KiteTests(rig).run(), rig);
                if(runs(only, "volley")) suite("залпы", () -> new VolleyTests(rig).run(), rig);
                if(runs(only, "shields")) suite("щиты", () -> new ShieldTests(rig).run(), rig);
                if(runs(only, "breach")) suite("пролом", () -> new BreachTests(rig).run(), rig);
                if(runs(only, "dodge")) suite("уклонение", () -> new DodgeTests(rig).run(), rig);
                if(runs(only, "mines")) suite("мины", () -> new MineTests(rig).run(), rig);
                if(runs(only, "power")) suite("энергия", () -> new PowerTests(rig).run(), rig);
                if(runs(only, "combined")) suite("вместе", () -> new CombinedTests(rig).run(), rig);
                if(runs(only, "flight")) suite("полёт", () -> new FlightTests(rig).run(), rig);
                if(runs(only, "transport")) suite("транспорт", () -> new TransportTests(rig).run(), rig);
                if(runs(only, "airdrop")) suite("прицельный десант", () -> new AirdropTests(rig).run(), rig);
                if(runs(only, "tease")) suite("дразнилки", () -> new TeaseTests(rig).run(), rig);
                if(runs(only, "vanguard")) suite("щитоносцы", () -> new VanguardTests(rig).run(), rig);
                if(runs(only, "midline")) suite("середина строя", () -> new MidlineTests(rig).run(), rig);
                if(runs(only, "perimeter")) suite("осада с воздуха", () -> new PerimeterTests(rig).run(), rig);
                if(runs(only, "cut")) suite("резка подвоза", () -> new CutTests(rig).run(), rig);
                if(runs(only, "pincers")) suite("клещи", () -> new PincerTests(rig).run(), rig);
                if(runs(only, "spread")) suite("рассредоточение", () -> new SpreadTests(rig).run(), rig);
                if(runs(only, "raids")) suite("налёты", () -> new RaidTests(rig).run(), rig);
                if(runs(only, "baits")) suite("приманки", () -> new BaitTests(rig).run(), rig);
                if(runs(only, "hunt")) suite("охота", () -> new HuntTests(rig).run(), rig);
                if(runs(only, "guard")) suite("защита базы", () -> new GuardTests(rig).run(), rig);
                if(runs(only, "hop")) suite("подскок", () -> new HopTests(rig).run(), rig);
                if(runs(only, "brain")) suite("мозг", () -> new BrainTests(rig).run(), rig);
            }finally{
                Log.info("[RAMPANTTEST] ИТОГ: @ прошло, @ упало", rig.passed, rig.failed);
                Core.app.exit();
            }
        });
    }

    private static boolean runs(String only, String name){
        return only.isEmpty() || (" " + only + " ").contains(" " + name + " ");
    }

    private static void suite(String name, Runnable body, Rig rig){
        Log.info("[RAMPANTTEST] ===== @", name);
        try{
            body.run();
        }catch(Throwable t){
            Log.err("[RAMPANTTEST] набор оборвался", t);
            rig.failed++;
        }
    }
}
