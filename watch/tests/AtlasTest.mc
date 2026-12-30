import Toybox.Lang;
import Toybox.Test;
import Toybox.WatchUi;
import Toybox.Graphics;

(:test)
function testAtlas(logger as Test.Logger) as Boolean {
    var walker=new Transfer();
    // Параллелограмм от угла кадра: три вершины по знакам смещения, четвёртая вычисляется.
    var home=new [47] as Array<Number>;
    for(var h=0;h<37;h+=1){home[h]=48;}
    var body=[50,48,48,48,48,90,80,80,100,48] as Array<Number>;
    for(var h=0;h<10;h+=1){home[37+h]=body[h];}
    // Лишний знак в конце — начало новой записи без данных.
    Test.assert(walker.walkHouses(home)==null);
    var edge=walker.walkHouses(home.slice(0,46)) as Array<Number>;
    Test.assert(edge!=null && edge[0]==0 && edge[1]==10 && edge[2]==0 && edge[3]==20);
    Test.assert(walker.walkHouses(home.slice(0,45))==null);

    var ids=atlasIds() as Array;
    var inbox=new Transfer();
    inbox.start();while(inbox.restoring){inbox.restoreStep();}
    for(var i=0;i<ids.size();i+=1){
        var batch=WatchUi.loadResource(ids[i]) as Array<String>;
        for(var j=0;j<batch.size();j+=1){
            var done=inbox.accept(batch[j],false);
            if(!inbox.failure.equals("")){logger.error(inbox.failure);return false;}
            Test.assert(done==(i==ids.size()-1 && j==batch.size()-1));
        }
    }
    var store=new Transfer();store.start();while(store.restoring){store.restoreStep();}
    var sheet=store.saved;
    Test.assert(store.progress().equals(""));
    Test.assert(sheet!=null && sheet.multi && sheet.country.equals("Кипр"));
    Test.assert(sheet.areas.size()==2 && sheet.tracks.size()==2 && sheet.labels.size()>0);
    var view=new TrailView(store);
    var panel=view.panel;
    view.py=3477870;view.px=3243660;
    panel.page=1;panel.tap(135);Test.assert(panel.page==6 && !panel.running);
    panel.tap(255);panel.tap(135);Test.assert(panel.page==7 && !panel.running && view.lon>3300000);
    panel.tap(315);panel.tap(315);Test.assert(panel.page==8);
    panel.tap(135);Test.assert(panel.page==0 && view.lon<3300000);
    var bitmap=Graphics.createBufferedBitmap({:width=>Toybox.System.getDeviceSettings().screenWidth,:height=>Toybox.System.getDeviceSettings().screenHeight}).get() as Graphics.BufferedBitmap;
    var dc=bitmap.getDc();
    var now=0;
    Test.assert(sheet.layered);
    // Обзор страны: только крупные линии, без участков.
    view.scale=40000.0;
    view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    var coarse=view.tileReads;
    Test.assert(coarse>0 && coarse<=27 && view.groundCount==0);
    // Средние масштабы: линии есть на каждом шаге, а чтений немного.
    var steps=[20480.0,10240.0,5120.0,2560.0,1280.0,640.0,320.0];
    for(var i=0;i<steps.size();i+=1){
        var was=view.tileReads;var drawn=view.lineCount;now=Toybox.System.getTimer();
        view.scale=steps[i];
        view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
        logger.debug("scale="+steps[i]+" reads="+(view.tileReads-was)+" points="+(view.lineCount-drawn)+" ms="+(Toybox.System.getTimer()-now));
        Test.assert(view.lineCount>drawn && view.tileReads-was<=60);
        // Здания появляются с 320 м в полуэкране, то есть с линейки 160 м.
        Test.assert((view.houseCount>0)==(steps[i]<350));
    }
    logger.debug("Houses="+view.houseCount);
    coarse=view.lineCount;
    view.scale=160.0;
    view.onUpdate(dc);
    Test.assert(view.pendingDraw || view.lineCount>coarse);
    view.pan(8,6);view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.reusedPixels>190000.0*view.width*view.width/(454*454));
    logger.debug("T4 labels="+sheet.labels.size()+" visible="+view.labelsDrawn+" reads="+view.tileReads);
    logger.debug("Indexed frames="+store.skipped);
    Test.assert(view.tileReads>0 && view.labelsDrawn>0 && store.skipped>30);
    Test.assert(view.groundCount>0);
    var before=view.tileReads;
    view.pan(10,8);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.reusedPixels>190000.0*view.width*view.width/(454*454));
    logger.debug("T4 small pan disk="+(view.tileReads-before)+" hits="+view.cacheHits);
    var disk=view.tileReads;now=Toybox.System.getTimer();
    view.zoom(0.5);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    logger.debug("T4 zoom disk="+(view.tileReads-disk)+" ms="+(Toybox.System.getTimer()-now));
    Test.assert(view.tileReads==disk);
    // Надпись GPS помещается целиком при любом качестве.
    view.gps=true;view.follow=true;
    for(var q=2;q<=4;q+=1){
        view.quality=q;
        var wide=dc.getTextWidthInPixels(view.gpsLabel(),Graphics.FONT_XTINY);
        logger.debug("GPS label "+wide+" of "+view.room(view.width-35,Graphics.FONT_XTINY));
        Test.assert(wide<=view.room(view.width-35,Graphics.FONT_XTINY));
    }
    // Новая координата на каждом вызове, даже пока догружаются полосы.
    view.gps=true;view.follow=true;view.quality=4;
    view.setFix(3477870,3243660);
    view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    for(var zoom=0;zoom<2;zoom+=1){
        if(zoom==1){view.zoom(2.0);}
        var expected=zoom==0 ? 80.0 : 160.0;
        Test.assert(view.follow && view.scale==expected);
        view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
        for(var mode=0;mode<2;mode+=1){
            panel.rotate=mode==1;
            view.direction=0.6;
            view.setFix(3477870,3243660);
            view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
            var oldPaint=view.paintCount;
            var oldReads=view.tileReads;
            view.setFix(3477888,3243682);
            view.onUpdate(dc);
            Test.assert(view.reusedPixels>150000.0*view.width*view.width/(454*454) && view.pendingDraw && view.showingPrevious);
            var moves=0;
            while(view.pendingDraw && moves<80){
                moves+=1;
                view.direction=0.6+0.03*moves;
                view.setFix(3477888+moves*2,3243682+moves*2);
                view.onUpdate(dc);
                Test.assert(view.paintCount==oldPaint+1 && view.scale==expected);
                Test.assert(view.showingPrevious==view.pendingDraw);
            }
            Test.assert(!view.pendingDraw && moves>0);
            view.direction=1.3;
            view.setFix(3477910,3243710);
            view.onUpdate(dc);
            Test.assert(view.lat==3477910 && view.lon==3243710);
            while(view.pendingDraw){
                Test.assert(view.showingPrevious);
                view.onUpdate(dc);
            }
            logger.debug("moving scale="+expected+" rotate="+mode+" steps="+moves+" reads="+(view.tileReads-oldReads));
        }
    }
    // Экран погас, человек ушёл за край кадра: старый кадр не показываем, даже если новый был не дорисован.
    panel.rotate=false;view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    view.setFix(3478310,3244110);view.onUpdate(dc);
    Test.assert(view.lat==3478310 && !view.showingPrevious);
    Test.assert(view.pendingDraw);
    view.setFix(3478910,3244710);view.onUpdate(dc);
    Test.assert(view.lat==3478910 && !view.showingPrevious);
    while(view.pendingDraw){view.onUpdate(dc);}
    // Карта поворачивается по ходу, одиночный скачок курса её не разворачивает.
    view.direction=1.5;
    for(var i=0;i<12;i+=1){view.setFix(3478910,3244710);}
    panel.rotate=true;view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert((view.rotation-1.5).abs()<0.01);
    var steady=view.rotation;
    view.direction=1.9;view.setFix(3478910,3244718);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.rotation==steady);
    for(var i=0;i<6;i+=1){view.setFix(3478910,3244718);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}}
    Test.assert(view.rotation>steady+0.26);
    // Без нового курса карта не возвращается на север.
    view.direction=1.5;
    for(var i=0;i<12;i+=1){view.setFix(3478910,3244718);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}}
    steady=view.rotation;view.lost();view.onUpdate(dc);
    Test.assert(view.rotation==steady);
    view.setFix(3478910,3244718);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    // Сдвиг вправо по экрану ведёт к тому, что слева. Восток сейчас почти вверху, значит слева север.
    var northward=view.lat;
    view.pan(60,0);view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(!view.follow && view.lat>northward && view.rotation==steady);
    // В пути карта возвращается сама через 15 секунд без касаний. Без пути остаётся на месте.
    var idle=Toybox.System.getTimer()-16000;
    view.py=3478910;view.px=3244710;
    view.touched=idle;view.lastFix=Toybox.System.getTimer();panel.page=0;view.tick();
    Test.assert(!view.follow);
    panel.running=true;view.touched=Toybox.System.getTimer();view.tick();
    Test.assert(!view.follow);
    view.touched=idle;view.tick();
    Test.assert(view.follow && view.lat==3478910 && view.lon==3244710);
    panel.running=false;view.manual=false;
    panel.rotate=false;view.direction=null;
    view.overview();view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.scale>80000 && view.labelsDrawn>0);
    view.gps=true;view.follow=true;view.quality=4;
    view.setFix(3517000,3336000);Test.assert(!view.localDetail && view.scale==5120.0);
    // Выбранный кнопкой масштаб не сбрасывается при слежении.
    view.zoom(0.5);view.setFix(3517010,3336010);Test.assert(view.follow && view.scale==2560.0);
    view.manual=false;view.setFix(3517000,3336000);Test.assert(view.scale==5120.0);
    view.setFix(3468500,3304500);view.onUpdate(dc);
    while(view.pendingDraw){view.onUpdate(dc);}
    Test.assert(view.lon==3304500 && view.localDetail && view.scale<200 && view.labelsDrawn>0);
    view.focus((sheet.areas as Array<Array>)[0]);
    view.onUpdate(dc);while(view.pendingDraw){view.onUpdate(dc);}
    panel.mark(view.width/2+3,view.width/2-22);Test.assert(panel.page==9 && panel.targetY>view.lat);
    panel.tap(255);Test.assert(panel.targetY==null);
    view.py=3468500;view.px=3304500;panel.routes();
    Test.assert(panel.choice==1);
    panel.tap(135);Test.assert(!panel.running && panel.page==7);
    panel.mode=4;panel.tap(135);
    Test.assert(panel.running && panel.nav.total>0 && panel.nav.startY==3468500);
    panel.running=false;panel.page=0;
    panel.mark(view.width/2+23,view.width/2-7);panel.tap(135);
    Test.assert(panel.pointMode && panel.running && panel.nav.total==0 && panel.pointDistance(panel.targetY,panel.targetX)>0);
    panel.drawTarget(dc,view.width/2);
    var beforeId=store.version;
    var head=WatchUi.loadResource(ids[0]) as Array<String>;
    Test.assert(!store.accept(head[0],false));
    Test.assert(!store.accept(head[0],false) && store.failure.equals(""));
    Test.assert(!store.accept(head[2],false) && store.failure.equals("Повторите отправку"));
    Test.assert(!store.accept("T49999999"+head[2].substring(9,null),false) && store.failure.equals("Повторите отправку"));
    Test.assert(store.offset(head[0].substring(2,9)).equals("R"+head[0].substring(2,9)+"1"));
    Test.assert(store.version.equals(beforeId) && store.saved==sheet);
    var restored=new Transfer();restored.start();while(restored.restoring){restored.restoreStep();}
    Test.assert(restored.version.equals(beforeId) && restored.offset(beforeId).equals("R"+beforeId+"1"));
    var commands=WatchUi.loadResource(Rez.JsonData.DeltaCommands) as Array<String>;
    var stamps=WatchUi.loadResource(Rez.JsonData.DeltaIndex) as Array<String>;
    Test.assert(restored.inventory(0).equals("I000"+stamps[0]));
    Test.assert(!restored.reuse(commands[0]));
    var retry=new Transfer();retry.start();while(retry.restoring){retry.restoreStep();}
    var goal=commands[0].substring(2,9);
    Test.assert(retry.offset(goal).equals("R"+goal+"4"));
    for(var step=1;step<commands.size();step+=1){
        Test.assert(retry.reuse(commands[step])==(step==commands.size()-1));
        Test.assert(retry.failure.equals(""));
    }
    Test.assert(retry.version.equals(goal) && retry.saved.tracks.size()==1 && retry.saved.areas.size()==2);
    Test.assert(retry.clearAtlas().equals("OKCLEAR07"));
    var clean=new Transfer();clean.start();Test.assert(!clean.available());
    view.onHide();
    return true;
}
