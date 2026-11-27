package rampant.logic;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.game.*;

import static mindustry.Vars.*;

/**
 * «Директор»: настроения врага и очки, за которые покупаются клещи, налёты и десант. Волны карты он не
 * трогает - только решает, когда врагу хитрить, и запоминает, что против этой обороны получается.
 * <p>
 * Когда директор не работает (выключен настройкой, на карте нет волн или враг ещё не научился копиться),
 * всё идёт так, будто его нет: настроение обычное, манёвры бесплатны. Правила - в {@link DirectorRules},
 * то, что нужно помнить, - в {@link DirectorBook}; оно лежит в тегах карты и сохраняется вместе с ней.
 */
public class Director{
    public static final String tagBook = "rampant-director";
    /** Настройка мода. */
    public static final String setMoods = "rampant-moods";
    /** Доход по времени начисляется такими порциями: переписывать теги карты каждый кадр незачем. */
    private static final float payoutTicks = 600f;
    private static final Maneuver[] maneuvers = Maneuver.values();

    private final Experience experience;
    private final Rand rand = new Rand();
    private DirectorBook book;
    private float payoutTimer;
    private boolean running, hardcore;

    public Director(Experience experience){
        this.experience = experience;
    }

    /** Новая карта: книга прочитается из её тегов при первой нужде. */
    public void reset(){
        book = null;
        payoutTimer = 0f;
        running = hardcore = false;
    }

    /**
     * Раз в кадр.
     *
     * @param active считает ли мод что-нибудь
     * @param rallyKnown научился ли враг копиться: до этого хитрить ему всё равно нечем
     */
    public void refresh(boolean active, boolean rallyKnown){
        running = active && rallyKnown && state.rules.waves && Core.settings.getBool(setMoods, true);
        hardcore = running && experience.allTactics();
    }

    public boolean running(){
        return running;
    }

    public DirectorBook book(){
        if(book == null) book = DirectorBook.decode(state.rules.tags.get(tagBook, ""));
        return book;
    }

    private void save(){
        state.rules.tags.put(tagBook, book().encode());
    }

    public Mood mood(){
        if(!running) return Mood.attack;
        Mood mood = book().mood;
        //хардкор включили посреди затишья - ждать его конца не заставляем
        return hardcore && mood == Mood.calm ? Mood.attack : mood;
    }

    /** В хардкоре манёвры ничего не стоят: там враг в полную силу. */
    public boolean free(){
        return !running || hardcore;
    }

    public float price(Maneuver maneuver){
        return DirectorRules.price(maneuver, mood(), book().learned(maneuver));
    }

    /** Можно ли команде прямо сейчас затеять такое. */
    public boolean allows(Maneuver maneuver, Team team){
        if(!running) return true;
        if(!mood().maneuvers) return false;
        return hardcore || book().points(team.id) >= price(maneuver);
    }

    /** Манёвр начался - платим. */
    public void pay(Maneuver maneuver, Team team){
        if(free()) return;
        book().gain(team.id, -price(maneuver));
        save();
    }

    /** Чем кончился манёвр: удачный впредь дешевле, провальный дороже. */
    public void report(Maneuver maneuver, boolean success){
        if(!running) return;
        book().setLearned(maneuver, DirectorRules.learn(book().learned(maneuver), success));
        save();
    }

    /**
     * Пришла волна: доход, немного забываем выученное и, если срок вышел, меняем настроение.
     *
     * @param canRaid умеет ли уже враг ходить в налёты или перевозить войска
     */
    public void onWave(Seq<Team> teams, boolean canRaid){
        if(!running) return;
        DirectorBook book = book();
        for(Maneuver maneuver : maneuvers){
            book.setLearned(maneuver, DirectorRules.relax(book.learned(maneuver)));
        }
        if(--book.wavesLeft <= 0){
            Mood next = DirectorRules.next(book.mood, state.wave, rand.nextFloat(), canRaid, hardcore);
            book.mood = next;
            book.wavesLeft = DirectorRules.duration(next, rand.nextFloat());
            //без подсказки смена поведения выглядела бы случайностью
            Experience.announce("rampant.mood." + next.name());
        }
        //доход уже по новому настроению: иначе первая волна натиска не отличалась бы от прежних
        for(int i = 0; i < teams.size; i++){
            book.gain(teams.get(i).id, DirectorRules.waveIncome * mood().income);
        }
        save();
    }

    /** Раз в кадр: понемногу капает и между волнами. */
    public void tick(float delta, Seq<Team> teams){
        if(!running) return;
        payoutTimer += delta;
        if(payoutTimer < payoutTicks) return;
        payoutTimer = 0f;
        float amount = DirectorRules.minuteIncome * mood().income * payoutTicks / DirectorRules.minuteTicks;
        for(int i = 0; i < teams.size; i++) book().gain(teams.get(i).id, amount);
        save();
    }
}
