import Toybox.Lang;
import Toybox.Test;
import Toybox.WatchUi;
import Toybox.System;
import Toybox.Graphics;

function speed(logger as Test.Logger,view,tag) {
    var bitmap=Graphics.createBufferedBitmap({:width=>Toybox.System.getDeviceSettings().screenWidth,:height=>Toybox.System.getDeviceSettings().screenHeight,
        :palette=>[0x0B191E,0x489FE0,0xE2B265,0x718D92,0x8ACD95,0xFF7044,0xFFFFFF,0xBEF77D,0x75B685,0x927E71,0x56DFFF,0xFEE180]}).get() as Graphics.BufferedBitmap;
    var dc=bitmap.getDc();
    var start=System.getTimer();
    for (var i=0;i<2;i+=1) {
        view.onUpdate(dc);
        while (view.pendingDraw) {view.onUpdate(dc);}
        view.zoom(0.75);
        view.pan(10,10);
    }
    logger.debug(tag+" 2 frames ms="+(System.getTimer()-start)+" heap="+System.getSystemStats().usedMemory);
    view.onUpdate(dc);
    while (view.pendingDraw) {view.onUpdate(dc);}
    var previously=view.paintCount;
    var now=System.getTimer();
    for (var r=0;r<5;r+=1){view.onUpdate(dc);}
    logger.debug(tag+" 5 cached ms="+(System.getTimer()-now));
    Test.assert(view.paintCount==previously);
    view.gps=true; view.follow=true;
    view.setFix(view.lat+200,view.lon);
    view.onUpdate(dc);
    view.setFix(view.lat+1,view.lon);
    view.lost();
    view.gps=false;
    view.follow=false;
    view.info=true;
    view.onUpdate(dc);
    view.info=false;
    view.onHide();
}

(:test)
function testTransfer(logger as Test.Logger) as Boolean {
    var inbox = new Transfer();
    var view = new TrailView(inbox);
    speed(logger,view,"Cyprus");
    var sets = [Rez.JsonData.Mountain0,Rez.JsonData.Mountain1,Rez.JsonData.Mountain2,Rez.JsonData.Mountain3,
                Rez.JsonData.Urban0,Rez.JsonData.Urban1,Rez.JsonData.Urban2,Rez.JsonData.Urban3];
    for(var i=0;i<8;i+=1) {
        var frames=WatchUi.loadResource(sets[i]) as Array<String>;
        if (i==4) {
            var before=inbox.version;
            Test.assert(!inbox.accept(frames[0],false));
            Test.assert(!inbox.accept(frames[2],false));
            Test.assert(inbox.version.equals(before));
            var previous=new Transfer();
            previous.start();
            for(var k=0;k<32;k+=1){previous.restoreStep();}
            Test.assert(previous.version.equals(before));
            Test.assert(previous.saved.route.size()==2);
            previous=null;
        }
        for(var j=0;j<8;j+=1) {
            var ok=inbox.accept(frames[j],false);
            if (ok!=((i%4)==3 && j==7)) {logger.error("failed "+i+"/"+j+" "+inbox.notice);return false;}
        }
        logger.debug("block "+i+" used="+System.getSystemStats().usedMemory);
        if(i==3 || i==7) {
            view.home();
            speed(logger,view,i==3?"Troodos":"Nicosia");
        }
    }
    Test.assert(inbox.saved.route.size()==0);
    Test.assert(inbox.saved.paths.size()>500);
    var finalId=inbox.version;
    inbox=null;
    var check=new Transfer();
    check.start();
    for(var s=0;s<32;s+=1){check.restoreStep();}
    Test.assert(check.version.equals(finalId));
    for(var n=0;n<4;n+=1){
        var batch=WatchUi.loadResource(sets[n]) as Array<String>;
        for(var z=0;z<8;z+=1){
            var v=batch[z];
            if (n==3 && z==7) { v=v.substring(0,v.length()-1)+(v.substring(v.length()-1,null).equals("0")?"1":"0"); }
            Test.assert(!check.accept(v,false));
        }
    }
    Test.assert(check.notice.equals("Ошибка суммы"));
    Test.assert(check.version.equals(finalId));
    return true;
}
