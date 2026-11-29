package rampant.squad;

import arc.util.*;
import mindustry.gen.*;

/** Что отряды помнят про одного юнита. Живёт в его ИИ и вместе с ним пропадает. */
public final class Member{
    static final float never = -1e9f;

    final SquadMember owner;
    Unit unit;
    @Nullable Squad squad;
    /** Охота на юнит игрока, пока юнит в ней: тогда он не в отряде. */
    @Nullable Hunts.Hunt hunt;
    /** С какого момента охотник сам под огнём. */
    float burnSince = never;
    /** Когда юнит последний раз отметился, что стоит на месте сбора. */
    float readyAt = never;
    /** Здоровье и щит при прошлом обходе - по ним считаются потери отряда. */
    float vitality;
    /** Кого прикрываем (только саппорты) и когда выбирали. */
    @Nullable Unit anchor;
    float anchorAt = never;
    /** Номер пролома, до которого уже добежали: дальше снова обычная дорога. */
    int rushDone;
    /** Задний ряд строя: в отряде хватает тех, кто бьёт ближе и пойдёт впереди. */
    boolean rearguard;
    /** Сбит ли щит на лбу и ещё не набрал заряд, чтобы снова идти вперёд. */
    boolean shieldDown;
    /** Под какой турелью дразним, или null. */
    @Nullable Teases.Post tease;
    /** Кого прикрываем из осаждающих, пока юнит в эскорте: тогда он не в отряде. */
    @Nullable Perimeter.Escort escort;
    /** Сколько уже прождал приманок и когда ждал в последний раз. Смена отряда терпения не прибавляет. */
    float baitWaited, baitAt = never;
    /** Смена передовой: к какому лекарю отходим, а у самого лекаря - ближайший из идущих к нему. */
    @Nullable Member medic, patient;
    /** С какого момента отходим, лучшая доля здоровья за это время и когда она в последний раз выросла. */
    float mendSince, mendBest, mendProgressAt;
    /** После неудачного лечения снова не отходим до этого момента. */
    float mendReadyAt = never;

    public Member(SquadMember owner){
        this.owner = owner;
    }

    /** Юнит всё ещё жив, в игре и им управляем мы. Подобранный транспортом на время «пропадает». */
    boolean present(){
        return unit != null && unit.isAdded() && !unit.dead && unit.controller() == owner;
    }

    public @Nullable Unit unit(){
        return unit;
    }

    public @Nullable Squad squad(){
        return squad;
    }

    /** Опекаемый, пока он годится: жив, в игре и в той же команде. */
    public @Nullable Unit anchor(){
        Unit a = anchor;
        return a != null && unit != null && a.isAdded() && !a.dead && a.team == unit.team ? a : null;
    }

    /** Лекарь, к которому отходит этот раненый, или null. */
    public @Nullable Unit medic(){
        return medic != null && medic.present() ? medic.unit : null;
    }

    /** Место ли ему в заднем ряду (по прошлому обходу отрядов). */
    public boolean rearguard(){
        return rearguard;
    }

    /** Щитоносец, чей щит сбит и ещё не набрал заряд. */
    public boolean shieldDown(){
        return shieldDown;
    }

    /** Под какую турель поставлен дразнить, или null. */
    public @Nullable Teases.Post tease(){
        return tease;
    }

    /** Прикрывает ли осаждающего: такому не до отрядов, налётов и охоты. */
    public boolean escorting(){
        return escort != null;
    }

    public int rushDone(){
        return rushDone;
    }
}
