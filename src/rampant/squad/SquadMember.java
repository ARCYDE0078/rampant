package rampant.squad;

import mindustry.entities.units.*;
import rampant.path.*;

/** Наш ИИ юнита, который ходит в отряде. */
public interface SquadMember extends UnitController, Routes.Routed{
    Member member();
}
