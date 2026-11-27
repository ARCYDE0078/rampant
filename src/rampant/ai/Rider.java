package rampant.ai;

import mindustry.entities.units.*;

/** Наш ИИ, юнита с которым может подхватить воздушный транспорт. */
public interface Rider extends UnitController{
    Ride ride();

    /** Свободен ли сейчас: отступающего, воюющего издалека или прикрывающего кого-то не забирают. */
    boolean boardable();
}
