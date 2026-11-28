package rampant.ui;

import arc.*;
import arc.graphics.*;
import arc.scene.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import mindustry.game.EventType.*;
import mindustry.graphics.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;
import rampant.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Включение ИИ и беспощадный режим - ещё и в окне сложности кампании. Это те же самые настройки, что
 * и в разделе RAMPANT: общие для всех планет и своих карт.
 */
final class CampaignUi{
    /** Имя блока: по нему видно, что в окне он уже есть. */
    private static final String name = "rampant-campaign";

    private CampaignUi(){}

    static void build(){
        CampaignRulesDialog dialog = ui.campaignRules;
        if(dialog == null) return;
        //игра строит список заново при каждом открытии
        dialog.shown(() -> attach(dialog));
        //и при смене размера окна; своё добавляем следующим кадром, когда список уже готов
        Events.on(ResizeEvent.class, e -> Core.app.post(() -> {
            if(dialog.isShown()) attach(dialog);
        }));
    }

    private static void attach(CampaignRulesDialog dialog){
        Table list = list(dialog.cont);
        if(list.find(child -> name.equals(child.name)) != null) return;
        list.table(box -> {
            box.left().defaults().left();
            box.add("@rampant.category").color(Pal.accent).padTop(8f).padBottom(4f).row();
            toggle(box, Brain.setEnabled, true);
            toggle(box, Experience.setAllTactics, false);
        }).name(name);
        list.row();
    }

    /** Галочки игры лежат в прокрутке. Если в чьей-то сборке окно устроено иначе - добавим снизу окна. */
    private static Table list(Table cont){
        for(Element child : cont.getChildren()){
            if(child instanceof ScrollPane pane && pane.getWidget() instanceof Table table) return table;
        }
        cont.row();
        return cont;
    }

    private static void toggle(Table box, String setting, boolean def){
        CheckBox added = box.check("@setting." + setting + ".name", Core.settings.getBool(setting, def),
                value -> Core.settings.put(setting, value))
            //ту же настройку могли переключить в разделе RAMPANT
            .update(check -> check.setChecked(Core.settings.getBool(setting, def)))
            .get();
        added.left();
        describe(added, "@setting." + setting + ".description");
        box.row();
    }

    /** Своя подсказка с переносом строк: игровая тянет длинное описание в одну строку за край экрана. */
    private static void describe(Element element, String text){
        element.addListener(new Tooltip(tip -> tip.background(Styles.black8).margin(8f)
            .add(text).color(Color.lightGray).width(tipWidth()).wrap()){{
            allowMobile = true;
        }});
    }

    private static float tipWidth(){
        return Math.min(460f, Core.graphics.getWidth() / 1.5f / Scl.scl(1f));
    }
}
