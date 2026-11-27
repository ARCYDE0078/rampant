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
        assault
    }

    /** Способ передвижения летающих; у наземных это тип проходимости игры. */
    static final int flyingKind = -1;

    public final Team team;
    final int kind;
    final Seq<Member> members = new Seq<>(false);
    State state = State.march;
    /** Середина отряда. */
    float x, y;
    float rallyX, rallyY, rallyRadius;
    /** Когда начался сбор или атака. */
    float since;
    float lastFront = Member.never, lastDanger = Member.never;
    /** Здоровье и щиты, потерянные за время сбора. */
    float lost;
    /** Считаются по тем, кто участвует в сборе: саппорты при опекаемом в счёт не идут. */
    float totalHealth, meanHitSize;
    int eligible, ready, toughness = ThreatCost.light;
    /** Пролом, на который отряд откликается. */
    @Nullable Hotspots.Spot rush;

    Squad(Team team, int kind){
        this.team = team;
        this.kind = kind;
    }

    public State state(){
        return state;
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
}
