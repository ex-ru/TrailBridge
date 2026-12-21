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
    input.tapAt(227,375);
    Test.assert(panel.page==2 && !panel.running);
    input.tapAt(227,315);
    Test.assert(panel.page==1);
    input.tapAt(227,195);
    Test.assert(panel.page==0 && !panel.running);
    panel.running=true;
    var scale=view.scale;
    input.tapAt(386,140);
    Test.assert(view.scale==scale/2 && panel.page==0);
    input.tapAt(386,314);
    Test.assert(view.scale==scale && panel.page==0);
    input.tapAt(227,45);
    input.tapAt(227,255);
    Test.assert(panel.page==5);
    panel.page=0; view.gps=true; view.follow=true;
    input.drag(WatchUi.DRAG_TYPE_START,200,200);
    input.drag(WatchUi.DRAG_TYPE_CONTINUE,225,230);
    Test.assert(view.dragX==25 && view.dragY==30);
    var origin=view.lat;
    input.drag(WatchUi.DRAG_TYPE_STOP,240,250);
    var before=view.lat;
    Test.assert(before!=origin && !view.follow && view.dragX==0);
    input.tapAt(227,227);
    view.follow=true;
    input.tapAt(386,140);
    view.setFix(before+100,view.lon+100);
    Test.assert(!view.follow && view.lat==before && view.scale==scale/2);
    input.keyAction(WatchUi.KEY_ESC);
    Test.assert(panel.page==1);
    input.tapAt(227,315);
    Test.assert(panel.page==3 && panel.running);
    input.tapAt(227,195);
    Test.assert(panel.page==1 && panel.running);
    return true;
}
