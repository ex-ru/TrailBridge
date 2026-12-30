import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

class ActivitySmoke extends TrailBridge {
    var runner;
    var step=0;
    var gpsEvents=0;
    function initialize(){TrailBridge.initialize();}
    function getInitialView(){
        var v=TrailBridge.getInitialView();
        runner=new Timer.Timer();
        runner.start(method(:testStep),1000,true);
        return v;
    }
    function fix(info as Toybox.Position.Info) as Void {
        TrailBridge.fix(info);
        gpsEvents+=1;
        if(gpsEvents<=2){System.println("GPS quality="+screen.quality+" fix="+screen.py+","+screen.px);}
    }
    // Перед стартом приложение предлагает выбрать маршрут и подтвердить путь.
    function go(p){
        p.page=1;
        for(var i=0;i<3 && !p.running;i+=1){p.tap(135);}
    }
    function testStep() as Void {
        if(inbox.restoring){return;}
        var p=screen.panel;
        if(step==0){
            if(inbox.saved!=null){System.println("RESTORED "+inbox.saved.tiles.size()+" route "+inbox.saved.route.size());}
            go(p);
            System.println("START "+p.running+" FIT "+p.rec.active+" GPS "+screen.gps+" "+p.message);
        }
        if(step==3 || step==10){
            var pos=Toybox.Position.getInfo();
            System.println("POSITION "+pos.accuracy+" fix="+screen.py+","+screen.px+" gps="+screen.gps+" tiles="+screen.tileCursor);
        }
        if(step==4){p.page=1;p.tap(190);System.println("PAUSE "+p.rec.paused+" "+p.message);}
        if(step==6){p.tap(190);System.println("RESUME "+p.rec.active+" paused="+p.rec.paused+" "+p.message);}
        if(step==7){p.tap(250);System.println("STATS "+p.page+" distance="+p.nav.total);}
        if(step==8){p.page=1;p.tap(130);}
        if(step==12){
            p.page=1;p.tap(305);p.tap(130);
            System.println("FINISH "+p.message+" active="+p.rec.active+" events="+gpsEvents);
        }
        if(step==14){
            for(var i=0;i<4;i+=1){p.tap(250);}
            p.tap(305);
            go(p);
            System.println("REVERSE "+p.reverse+" navigation="+p.running+" FIT="+p.rec.active);
        }
        if(step==16){
            p.page=1;p.tap(305);p.tap(130);
            System.println("DONE running="+p.running+" gps="+screen.gps);
            runner.stop();
        }
        step+=1;
        WatchUi.requestUpdate();
    }
}
