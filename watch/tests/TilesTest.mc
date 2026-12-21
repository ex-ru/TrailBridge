import Toybox.Lang;
import Toybox.WatchUi;
import Toybox.System;
import Toybox.Test;

(:test)
function tiledRoundTrip(logger as Test.Logger) as Boolean {
    var ids=tileIds() as Array;
    var inbox=new Transfer();
    inbox.start();
    while(inbox.restoring){inbox.restoreStep();}
    var id="";
    var count=0;
    for(var i=0;i<ids.size();i+=1){
        var batch=WatchUi.loadResource(ids[i]) as Array<String>;
        if(i==0){id=batch[0].substring(2,9);}
        if(i==2){
            var restored=new Transfer();
            restored.start();
            while(restored.restoring){restored.restoreStep();}
            Test.assert(restored.offset(id).equals("R"+id+"16"));
            inbox=restored;
        }
        for(var j=0;j<batch.size();j+=1){
            var done=inbox.accept(batch[j],false);
            if(!inbox.failure.equals("")){logger.error(inbox.failure);return false;}
            count+=1;
            Test.assert(done==(i==ids.size()-1 && j==batch.size()-1));
        }
    }
    Test.assert(inbox.saved.tiles.size()>32 && inbox.saved.paths.size()==0);
    Test.assert(inbox.saved.route.size()>0);
    var reload=new Transfer();
    reload.start();
    while(reload.restoring){reload.restoreStep();}
    Test.assert(reload.version.equals(id));
    var sheet=reload.saved;
    var tiles=sheet.tiles as Array<Array<Number>>;
    Test.assert(reload.readTile(sheet,tiles[0][0]).size()>0);
    var nav=new TrailNav(sheet.route,false,sheet.lat0);
    Test.assert(nav.total>29000 && nav.total<32000);
    var view=new TrailView(reload);
    view.panel.nav=nav;
    view.panel.running=true;
    view.follow=true;view.gps=true;view.quality=4;
    view.setFix(nav.startY,nav.startX);
    Test.assert(nav.toStart<1 && !nav.offRoute);
    view.setFix(nav.startY,nav.startX+50);
    Test.assert(nav.history.size()>0 && view.direction!=null);
    view.panel.rotate=true;
    var bitmap=Toybox.Graphics.createBufferedBitmap({:width=>Toybox.System.getDeviceSettings().screenWidth,:height=>Toybox.System.getDeviceSettings().screenHeight}).get() as Toybox.Graphics.BufferedBitmap;
    var dc=bitmap.getDc();
    view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.tileCursor==tiles.size());
    Test.assert(view.rotation!=0);
    view.setFix(nav.startY+400,nav.startX+10);
    Test.assert(nav.offRoute);
    view.lost();Test.assert(view.py==null);
    view.panel.rotate=false;view.follow=false;
    view.home();view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    var cold=view.tileReads;
    view.pan(10,8);view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    var read=view.tileReads-cold;
    logger.debug("pan reused="+view.reusedPixels+" reads="+read+" total="+tiles.size());
    Test.assert(view.reusedPixels>190000.0*view.width*view.width/(454*454) && read<tiles.size()/2);
    view.zoom(0.5);view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.reusedPixels==0);
    var testIndex=tiles[0][0];
    view.tile(sheet,testIndex);var readBefore=view.tileReads;
    view.tile(sheet,testIndex);Test.assert(view.tileReads==readBefore);
    view.onHide();
    logger.debug("T3 restored "+count+" frames, heap="+System.getSystemStats().usedMemory+" route="+nav.total);
    return true;
}
