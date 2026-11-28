package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import rampant.path.*;

/** Группа юнитов одной команды и одного способа передвижения, о которой ИИ думает как о целом. */
public final class Squad{
    public enum State{
        /** Идёт по своей дороге. */
        march,
        /** Копится перед огнём. */
        gather,
        /** Ударил: никто никого не ждёт. */
        assault,
        /** Отходит в безопасное место, а там перегруппировывается. */
        retreat,
        /** Отступать больше некуда: идёт до конца кратчайшей дорогой, и так до последнего. */
        charge
    }

    /** Особая задача отряда. */
    public enum Role{
        none,
        /** Клещи: шумит на обычной дороге - идёт напрямую и никого не ждёт. */
        decoy,
        /** Клещи: основные силы, заходят по дороге в обход. */
        flank,
        /** Налёт: идёт громить свои цели в стороне от ядра. */
        raid,
        /** Защита своей базы: идёт туда, где по ней бьют. */
        guard
    }

    /** Способ передвижения летающих; у наземных это тип проходимости игры. */
    static final int flyingKind = -1;

    public final Team team;
    final int kind;
    final Seq<Member> members = new Seq<>(false);
    State state = State.march;
    Role role = Role.none;
    /** Когда отряд появился и пробовали ли его уже делить: второй раз не пытаются. */
    float born;
    boolean pincerChecked;
    /** Середина отряда. */
    float x, y;
    float rallyX, rallyY, rallyRadius;
    /** Когда начался сбор или атака. */
    float since;
    float lastFront = Member.never, lastDanger = Member.never;
    /** Здоровье и щиты, потерянные за время сбора. */
    float lost;
    /** С какого момента собранный отряд ждёт, когда у обороны просядет энергия. */
    float heldSince = Member.never;
    /** С какого момента собранный отряд ждёт вторую половину войска. */
    float pairSince = Member.never;
    /** Когда под огнём турелей в последний раз были сразу несколько участников. */
    float lastInFire = Member.never;
    /** Считаются по тем, кто участвует в сборе: саппорты при опекаемом в счёт не идут. */
    float totalHealth, meanHitSize;
    int eligible, ready, toughness = ThreatCost.light;
    /** Пролом, на который отряд откликается. */
    @Nullable Hotspots.Spot rush;

    /** Потери здоровья и щитов за последние секунды - по ним решают, не пора ли отходить. */
    final LossWindow losses = new LossWindow();
    /** Когда последний раз кто-то терял здоровье там, куда достают турели. */
    float lastTurretHit = Member.never;
    /** Здоровье со щитами и урон в секунду всех бойцов: боевая сила отряда. */
    float alive, dps;
    /** Достают ли до кого-то из отряда юниты противника. */
    boolean unitThreat;
    /** Сколько раз уже отступали и с какого момента можно снова. */
    int retreats;
    float retreatReadyAt;
    /** Во время отступления: дороги в безопасные места, когда они посчитаны и с какого момента стоим там. */
    @Nullable Refuge refuge;
    float refugeAt, regroupAt = Member.never;
    /** Куда выведет эта дорога и прячемся ли мы в первую очередь от авиации. */
    float refugeX, refugeY;
    boolean againstAir;

    Squad(Team team, int kind){
        this.team = team;
        this.kind = kind;
    }

    public State state(){
        return state;
    }

    public Role role(){
        return role;
    }

    public boolean flying(){
        return kind == flyingKind;
    }

    public int size(){
        return members.size;
    }

    /** Только для чтения: состав меняют одни Squads. */
    public Seq<Member> members(){
        return members;
    }

    /** Сколько саппортов сейчас ходит за опекаемыми. */
    public int escorting(){
        int count = 0;
        for(int i = 0; i < members.size; i++){
            if(members.get(i).anchor() != null) count++;
        }
        return count;
    }

    /** Сколько участвует в сборе. */
    public int eligible(){
        return eligible;
    }

    /** Сколько из них уже на месте (по прошлому обходу). */
    public int ready(){
        return ready;
    }

    public int toughness(){
        return toughness;
    }

    public float x(){
        return x;
    }

    public float y(){
        return y;
    }

    public float rallyX(){
        return rallyX;
    }

    public float rallyY(){
        return rallyY;
    }

    public float rallyRadius(){
        return rallyRadius;
    }

    public @Nullable Hotspots.Spot rush(){
        return rush;
    }

    /** Уже добежали и стоят, перегруппировываясь. */
    public boolean regrouping(){
        return state == State.retreat && regroupAt != Member.never;
    }

    public int retreats(){
        return retreats;
    }

    /** Куда отступают; имеет смысл только в состоянии retreat. */
    public float refugeX(){
        return refugeX;
    }

    public float refugeY(){
        return refugeY;
    }
}
