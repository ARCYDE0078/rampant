package rampant.squad;

import mindustry.entities.units.*;
import rampant.path.*;

/** Наш ИИ юнита, который ходит в отряде. */
public interface SquadMember extends UnitController, Routes.Routed{
    Member member();

    /** Побежит ли этот юнит, когда отряд отступает: смертники бегают только вперёд, а застрявший занят своим. */
    boolean canRetreat();

    /** Брать ли его в отряд прямо сейчас: занятый перевозкой летает сам по себе. */
    boolean enlistable();

    /** Может ли идти в налёт: есть оружие против построек и он не занят одним самоподрывом. */
    boolean canRaid();

    /** Можно ли увести раненого к лекарю: только пешего или плывущего, не занятого перелётом или застреванием. */
    default boolean canRotate(){
        return false;
    }

    /** Годится ли ловить юнит игрока: только быстрый вооружённый летун, не занятый перевозкой. */
    default boolean canHunt(){
        return false;
    }

    /** Пойдёт ли защищать свою базу, когда позовут: смертники и перевозчики заняты своим. */
    default boolean canGuard(){
        return false;
    }
}
