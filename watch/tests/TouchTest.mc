import Toybox.Lang;
import Toybox.Test;
import Toybox.WatchUi;

(:test)
function testTouchRouting(logger as Test.Logger) as Boolean {
    var view=new TrailView(new Transfer());
    var input=new Touch(view);
    // В 0.5 onSelect перехватывал все касания до получения координат.
    Test.assert(!(input has :onSelect));
    var panel=view.panel;
    panel.page=1;
    input.tapAt(view.width/2,view.menuPx(375));
    Test.assert(panel.page==2 && !panel.running);
    input.tapAt(view.width/2,view.menuPx(315));
    Test.assert(panel.page==1);
    input.tapAt(view.width/2,view.menuPx(195));
    Test.assert(panel.page==0 && !panel.running);
    var initial=view.scale;
    Test.assert(input.keyAction(WatchUi.KEY_UP) && view.scale==initial/2);
    Test.assert(input.keyAction(WatchUi.KEY_DOWN) && view.scale==initial);
    panel.running=true;
    var scale=view.scale;
    input.tapAt(view.width-68,view.width/2-87);
    Test.assert(view.scale==scale/2 && panel.page==0);
    input.tapAt(view.width-68,view.width/2+87);
    Test.assert(view.scale==scale && panel.page==0);
    input.tapAt(view.width/2,view.menuPx(45));
    input.tapAt(view.width/2,view.menuPx(255));
    Test.assert(panel.page==5);
    panel.page=0; view.gps=true; view.follow=true;
    // Дрожание пальца не отцепляет карту.
    var still=view.lat;
    input.drag(WatchUi.DRAG_TYPE_START,200,200);
    input.drag(WatchUi.DRAG_TYPE_STOP,208,207);
    Test.assert(view.follow && view.lat==still && view.dragX==0);
    // Компас переключает ориентацию, выбор сохраняется после перезапуска.
    var turned=panel.rotate;
    input.tapAt(68,view.width/2+87);
    Test.assert(panel.rotate!=turned && view.hint.length()>0 && new TrailPanel(view).rotate==panel.rotate);
    input.tapAt(68,view.width/2+87);
    Test.assert(panel.rotate==turned);
    view.follow=true;
    input.drag(WatchUi.DRAG_TYPE_START,200,200);
    input.drag(WatchUi.DRAG_TYPE_CONTINUE,225,230);
    Test.assert(view.dragX==25 && view.dragY==30);
    var origin=view.lat;
    input.drag(WatchUi.DRAG_TYPE_STOP,240,250);
    var before=view.lat;
    Test.assert(before!=origin && !view.follow && view.dragX==0);
    input.tapAt(view.width/2,view.menuPx(227));
    view.follow=true;
    input.tapAt(view.width-68,view.width/2-87);
    view.setFix(before+100,view.lon+100);
    Test.assert(!view.follow && view.lat==before && view.scale==scale/2);
    input.keyAction(WatchUi.KEY_ESC);
    Test.assert(panel.page==1);
    input.tapAt(view.width/2,view.menuPx(315));
    Test.assert(panel.page==3 && panel.running);
    input.tapAt(view.width/2,view.menuPx(195));
    Test.assert(panel.page==1 && panel.running);
    return true;
}
