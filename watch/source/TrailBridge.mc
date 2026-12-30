import Toybox.Application;
import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Timer;
import Toybox.Time;
import Toybox.WatchUi;

class Reply extends Communications.ConnectionListener {
    function initialize() { ConnectionListener.initialize(); }
    function onComplete() as Void {}
    function onError() as Void {}
}

class TrailBridge extends Application.AppBase {
    var inbox;
    var screen;
    var timer;
    hidden var copying=null;
    hidden var copyAt=22;
    hidden var destination=0;
    // Ограничиваем обработку одним фрагментом за вызов, включая восстановление.
    function copyStep() as Void {
        var data=copying as String;
        var cmd=data.substring(0,9)+destination.format("%03d")+data.substring(12,22)+data.substring(copyAt,copyAt+3);
        var done=inbox.reuse(cmd);
        copyAt+=3;destination+=1;
        if(done || inbox.failure.length()>0 || copyAt>=data.length()){
            timer.stop();timer=null;copying=null;
            if(done){
                screen.arrived();reply("OK"+inbox.version);
            }else if(inbox.failure.length()>0){reply("ERR"+inbox.failure);}
            else{reply("B"+data.substring(2,9)+destination);}
        }
        WatchUi.requestUpdate();
    }

    function initialize() { AppBase.initialize(); }
    function getInitialView() {
        inbox = new Transfer();
        inbox.start();
        screen = new TrailView(inbox);
        screen.panel.page=1;
        timer = new Timer.Timer();
        if (inbox.available()) {
            timer.start(method(:resumeMap),50,true);
        }else{timer.start(method(:greet),300,false);}
        Communications.registerForPhoneAppMessages(method(:receive));
        return [screen,new Touch(screen)];
    }
    function resumeMap() as Void {
        for(var work=0;work<700;work+=inbox.weight){
            if(inbox.restoreStep()){
                timer.stop();
                screen.home();
                greet();
                break;
            }
        }
        WatchUi.requestUpdate();
    }
    function greet() as Void { timer=null;hello(); }
    // Телефон узнаёт, что часы готовы, и сам продолжает прерванную передачу.
    function hello(){reply("H011:"+inbox.version);}
    function reply(data){
        try{Communications.transmit(data,null,new Reply());}catch(e){}
    }
    function receive(msg as Communications.PhoneAppMessage) as Void {
        var data=msg.data;
        if(data instanceof Array && data.size()==1){ data=(data as Array)[0]; }
        if(screen.panel.running){reply("ERRИдёт поход");return;}
        if(timer!=null){reply("ERRЗагрузка карты");return;}
        if(data instanceof String && data.length()==8 && data.substring(0,1).equals("Q")){
            reply(inbox.offset(data.substring(1,null)));
            return;
        }
        if(data instanceof String){
            if(data.equals("CLEAR07")){
                reply(inbox.clearAtlas());screen.home();screen.panel.reset();WatchUi.requestUpdate();return;
            }
            // W присылает телефон с компактными блоками, Y — со слоями 0.11, Z — со зданиями 0.12. Старые версии отвечают на них ошибкой.
            if(data.length()==8 && (data.substring(0,1).equals("V") || data.substring(0,1).equals("W") || data.substring(0,1).equals("Y") || data.substring(0,1).equals("Z"))){
                reply(inbox.offset(data.substring(1,null))+":"+inbox.version);return;
            }
            if(data.length()==4 && data.substring(0,1).equals("I")){
                var at=data.substring(1,null).toNumber();
                if(at!=null && at>=0 && at<384){reply(inbox.inventory(at));}else{reply("ERRИндекс");}
                return;
            }
        }
        var copy=data instanceof String && data.length()>=2 && data.substring(0,2).equals("X4");
        if(copy){
            if(data.length()<25 || data.length()>94 || (data.length()-22)%3!=0 ||
                data.substring(9,12).toNumber()==null || data.substring(12,15).toNumber()==null ||
                data.substring(9,12).toNumber()+(data.length()-22)/3>data.substring(12,15).toNumber()){
                reply("ERRНеверная ссылка");return;
            }
            copying=data;copyAt=22;destination=data.substring(9,12).toNumber();
            screen.hush();
            timer=new Timer.Timer();timer.start(method(:copyStep),65,true);return;
        }
        if(inbox.accept(data,false)){
            screen.arrived();
            reply("OK"+inbox.version);
        }else if(inbox.failure.length()>0){reply("ERR"+inbox.failure);}
        WatchUi.requestUpdate();
    }
    function onStop(state) {
        if (timer!=null) { timer.stop(); }
        if(screen!=null){screen.panel.rec.shutdown(true);screen.stopClock();}
        Communications.registerForPhoneAppMessages(null);
        Position.enableLocationEvents(Position.LOCATION_DISABLE,method(:fix));
    }
    function fix(info as Position.Info) as Void {
        if(screen==null || !screen.gps){return;}
        var age=info.when==null ? 0 : (Time.now().value()-info.when.value()).abs();
        screen.quality=age>15 ? Position.QUALITY_LAST_KNOWN : info.accuracy;
        if (info.position!=null && screen.quality>=Position.QUALITY_POOR) {
            var d=info.position.toDegrees();
            if(info.heading!=null && info.speed!=null && info.speed>0.6){screen.direction=info.heading;}
            screen.setFix((d[0]*100000).toNumber(),(d[1]*100000).toNumber());
        } else { screen.lost(); }
    }
    function locate(enabled) {
        Position.enableLocationEvents(enabled ? Position.LOCATION_CONTINUOUS : Position.LOCATION_DISABLE,method(:fix));
    }
}

class TrailView extends WatchUi.View {
    var inbox;
    var lat;
    var lon;
    var scale;
    var gps=false;
    var quality=0;
    var direction=null;
    var panel;
    var since=0;
    var lastFix=0;
    var clock=null;
    var tileCursor=0;
    var rotation=0.0;
    var cs=1.0;
    var sn=0.0;
    function tick() as Void {
        // Если события не пришли, запрашиваем свежую позицию отдельно.
        if(gps && (py==null || System.getTimer()-lastFix>3000)){
            try{Application.getApp().fix(Position.getInfo());}catch(e){}
        }
        if(py!=null && System.getTimer()-lastFix>15000){lost();}
        // В пути сдвинутая карта сама возвращается к человеку, когда экран перестали трогать.
        if(panel.running && !follow && py!=null && panel.page==0 && !info && dragX==0 && dragY==0 && System.getTimer()-touched>15000){track();}
        WatchUi.requestUpdate();
    }
    var touched=0;
    function track(){
        follow=true;
        if(pendingDraw){deferredFix=true;}else{centerFix(true);}
    }
    // Сглаженный курс для поворота карты. Одиночный скачок GPS не должен её разворачивать.
    hidden var course=null;
    var hint="";
    hidden var hintAt=0;
    function turnMap(){
        panel.turn();
        hint=panel.rotate ? "Вверх по ходу" : "Север сверху";hintAt=System.getTimer();
        if(panel.rotate && py!=null){track();}
    }
    // Далеко ли человек от центра кадра: его отметка уже у края экрана или за ним.
    hidden function away(y,x){
        if(py==null || latScale==null){return false;}
        var u=(px-x)*lonScale;var v=(py-y)*latScale;
        return u*u+v*v>(width/2-40)*(width/2-40);
    }
    function stopClock(){if(clock!=null){clock.stop();clock=null;}}
    function gpsLabel(){
        if(!gps){return "Где я?";}
        if(py==null){return "Поиск "+((System.getTimer()-since)/1000)+" с";}
        if(!follow){return "Ко мне";}
        return quality==4 ? "GPS точный" : (quality==3 ? "GPS есть" : "GPS слабый");
    }
    var follow=false;
    var dragX=0;
    var dragY=0;
    var py=null;
    var px=null;
    var info=false;
    var width=System.getDeviceSettings().screenWidth;
    var latScale;
    var lonScale;
    var island;
    hidden var raster;
    hidden var spare;
    hidden var strips as Array<Array<Number>> = [];
    hidden var strip=0;
    hidden var zoomSide=0;
    hidden var resumeTile=0;
    hidden var residualX=0.0;
    hidden var residualY=0.0;
    var reusedPixels=0;
    var tileReads=0;
    var cacheHits=0;
    hidden var cachedSheet=null;
    hidden var cache as Dictionary<Number,Array> = {};
    hidden var ring as Array<Number> = [];
    hidden var oldest=0;

    function tile(sheet,index){
        if(cachedSheet!=sheet){cache={};ring=[];oldest=0;cachedSheet=sheet;}
        var rows=cache[index];
        if(rows!=null){cacheHits+=1;return rows;}
        tileReads+=1;
        rows=inbox.readTile(sheet,index);
        if(ring.size()>=48){
            cache.remove(ring[oldest]);ring[oldest]=index;oldest=(oldest+1)%48;
        }else{ring.add(index);}
        cache[index]=rows;
        return rows;
    }
    var paper as Array<Number> = [0xF5F3EE,0x68B7DE,0xE2A21A,0xA6A39C,0x428047,0xE44528,0x947352,0xC5B9B0,0x008AC5,0x863F65];
    hidden function buffer(){
        if(inbox.visible.multi){
            return Graphics.createBufferedBitmap({:width=>width,:height=>width,
                :palette=>[0xF5F3EE,0x68B7DE,0xE2A21A,0xA6A39C,0x428047,0xE44528,0x947352,0xC5B9B0,0x008AC5,0x863F65,0xFFFFFF,0x0B191E,0xA7C99A,0xAAD8EE]});
        }
        return Graphics.createBufferedBitmap({:width=>width,:height=>width,
            :palette=>[0x0B191E,0x489FE0,0xE2B265,0x718D92,0x8ACD95,0xFF7044,0xFFFFFF,0xBEF77D,0x75B685,0x927E71,0x56DFFF,0xFEE180]});
    }
    // Копируем перекрытие. Для диагонального сдвига остаются две непересекающиеся полосы.
    // При слежении задний буфер строится до конца. Маркер GPS при этом
    // движется в проекции последнего полностью готового кадра.
    var showingPrevious=false;
    hidden var previousLat;
    hidden var previousLon;
    hidden var previousRotation;
    hidden var renderedRotation=0.0;
    hidden var deferredFix=false;

    hidden function beginFrame(sheet){
        // Пока экран не горел, человек мог уйти далеко. Старый кадр без него не показываем.
        showingPrevious=follow && !pendingDraw && rendered==sheet && renderedScale==scale && !away(renderedLat,renderedLon);
        if(showingPrevious){
            previousLat=renderedLat;previousLon=renderedLon;previousRotation=renderedRotation;
        }
        var prefix=pendingDraw && strips.size()==1 && sheet.tiled ? tileCursor : 0;
        strips=[];strip=0;reusedPixels=0;zoomSide=0;resumeTile=0;
        var dx=0;var dy=0;
        if(cachedSheet!=null && cachedSheet!=sheet){raster=null;spare=null;cachedSheet=null;cache={};ring=[];oldest=0;}
        if(rendered!=null && rendered.multi!=sheet.multi){raster=null;spare=null;}
        if(raster==null){raster=buffer();}
        else if(rendered==sheet && (!pendingDraw || prefix>0) && rotation==renderedRotation){
            if(renderedScale==scale){
                var east=(renderedLon-lon)*lonScale;
                var south=(lat-renderedLat)*latScale;
                var shiftX=east*cs+south*sn+residualX;
                var shiftY=south*cs-east*sn+residualY;
                dx=Math.round(shiftX).toNumber();dy=Math.round(shiftY).toNumber();
                residualX=shiftX-dx;residualY=shiftY-dy;
                if(dx.abs()>=width || dy.abs()>=width){dx=0;dy=0;}
            }else if(renderedLon==lon && renderedLat==lat){
                zoomSide=(width*renderedScale/scale).toNumber();
                if(zoomSide<width/4 || zoomSide>width*4){zoomSide=0;}
            }
        }
        if(showingPrevious || dx!=0 || dy!=0 || zoomSide!=0){
            if(spare==null){spare=buffer();}
            var tmp=raster;raster=spare;spare=tmp;
        }
        var dc=raster.get().getDc();
        dc.clearClip();dc.setColor(0xFFFFFF,sheet.multi ? paper[0] : 0x0B191E);dc.clear();
        if(dx!=0 || dy!=0){
            dc.drawBitmap(dx,dy,spare.get());
            reusedPixels=(width-dx.abs())*(width-dy.abs());
            if(dx!=0){strips.add([dx>0 ? 0 : width+dx,0,dx.abs(),width]);}
            if(dy!=0){strips.add([dx>0 ? dx : 0,dy>0 ? 0 : width+dy,width-dx.abs(),dy.abs()]);}
            if(prefix>0){resumeTile=prefix;strips.add([0,0,width,width]);}
        }else{residualX=0.0;residualY=0.0;strips.add([0,0,width,width]);}
        tileCursor=0;cursor=0;hits=0;pendingDraw=true;
        findInside(sheet);
        if(rendered!=sheet){
            var order=sheet.tiles as Array<Array<Number>>;
            localStart=0;
            while(sheet.layered && localStart<order.size() && order[localStart][5]%2==1){localStart+=1;}
        }
        rendered=sheet;renderedLat=lat;renderedLon=lon;renderedScale=scale;renderedRotation=rotation;
        paintCount+=1;
    }
    hidden var rendered = null;
    hidden var renderedLat;
    hidden var renderedLon;
    hidden var renderedScale;
    var paintCount = 0;
    var pendingDraw=false;
    hidden var cursor=0;
    hidden var hits=0;
    hidden var wake=null;

    function advance() as Void {
        wake=null;
        WatchUi.requestUpdate();
    }

    // Просим у телефона участок, если на подробном масштабе часам нечего показать.
    // Ждём четыре секунды на одном месте, чтобы не дёргать телефон при перелистывании.
    hidden var asker=null;
    hidden var askLat=0;
    hidden var askLon=0;
    hidden var askedAt=null;
    hidden var askedLat=0;
    hidden var askedLon=0;
    function bare(){
        var sheet=inbox.visible;
        if(panel.page>0 || panel.running || sheet==null || !sheet.layered || scale>=700 || inbox.progress().length()>0){return false;}
        var east=Math.cos(lat*0.0000001745329252);
        var areas=sheet.areas as Array<Array>;
        for(var i=0;i<areas.size();i+=1){
            var area=areas[i] as Array;
            if((lat-area[1]).abs()*1.11195<=area[3] && (lon-area[2]).abs()*1.11195*east<=area[3]){return false;}
        }
        return askedAt==null || System.getTimer()-askedAt>60000 && (lat-askedLat).abs()+(lon-askedLon).abs()>900;
    }
    hidden function watchGap(){
        if(asker!=null || !bare()){return;}
        askLat=lat;askLon=lon;
        asker=new Timer.Timer();asker.start(method(:ask),4000,false);
    }
    function hush(){if(asker!=null){asker.stop();asker=null;}}
    function ask() as Void {
        asker=null;
        if(!bare()){return;}
        if((lat-askLat).abs()+(lon-askLon).abs()>200){watchGap();return;}
        askedAt=System.getTimer();askedLat=lat;askedLon=lon;
        Application.getApp().reply("N"+(lat+9000000).toNumber().format("%08d")+(lon+18000000).toNumber().format("%08d"));
    }
    // Пришёл новый набор. Открытую карту оставляем на том же месте, если оно есть в наборе.
    function arrived(){
        var sheet=inbox.visible;
        if(panel.page==0 && lat!=null && sheet.multi && (lat-sheet.lat0).abs()*1.11195<=sheet.radius &&
            (lon-sheet.lon0).abs()*1.11195*Math.cos(lat*0.0000001745329252)<=sheet.radius){
            panel.reset();panel.page=0;return;
        }
        home();panel.reset();
    }

    function onHide() as Void {
        hush();
        if (wake!=null) {wake.stop();wake=null;}
    }
    var colours as Array<Number> = [0,0x489FE0,0xE2B265,0x718D92,0x8ACD95,0xFF7044,0x75B685,0x927E71,0x56DFFF,0xFEE180];
    var names = ["Pafos","Limassol","Larnaka","Nicosia","Troodos","Paralimni","Kyrenia"];
    var locations = [3477500,3242500,3468000,3304500,3491500,3363000,3517200,3336000,3492000,3287500,3504000,3398500,3534000,3332000];

    function initialize(store) {
        View.initialize();
        inbox=store;
        panel=new TrailPanel(self);
        island=new Sheet(3510000,3340000,130000);
        var ids=[Rez.JsonData.Island0,Rez.JsonData.Island1,Rez.JsonData.Island2,Rez.JsonData.Island3];
        for(var k=0;k<ids.size();k+=1) {
            var lines=WatchUi.loadResource(ids[k]) as Array<Array<Number>>;
            for (var i=0;i<lines.size();i+=1) { island.add(lines[i]); }
        }
        home();
    }
    function invalidateMap(){rendered=null;}
    function home() {
        if (inbox.visible==null) { inbox.visible=island; }
        var sheet=inbox.visible;
        lat=sheet.lat0; lon=sheet.lon0; scale=sheet.radius*1.1;
        follow=false; info=false;manual=false;
        if (sheet==island) { scale=127000.0; }
        if(sheet.multi && sheet.areas.size()>0){focus((sheet.areas as Array<Array>)[0]);}
        else if(sheet.multi && sheet.tracks.size()>0){focus((sheet.tracks as Array<Array>)[0]);}
    }
    function focus(entry as Array){
        lat=entry[1];lon=entry[2];scale=entry[3]*1.1;follow=false;info=false;manual=false;
    }
    function overview(){
        var sheet=inbox.visible;
        lat=sheet.lat0;lon=sheet.lon0;scale=sheet.radius*1.1;follow=false;info=false;manual=false;
    }
    function swap() {
        if (inbox.saved==null) { home(); return; }
        inbox.visible=(inbox.visible==island ? inbox.saved : island);
        home();
    }
    // Для обзорной карты выбираем более широкий масштаб. При входе в участок
    // автоматически открываем местные дороги. Ручной сдвиг всегда выключает слежение.
    var localDetail=false;
    // Масштаб выбран кнопкой при слежении. До новой команды «Где я?» его не меняем.
    var manual=false;
    function autoScale(y,x){
        var sheet=inbox.visible;
        if(!sheet.multi){return false;}
        var near=false;
        var east=Math.cos(y*0.0000001745329252);
        var areas=sheet.areas as Array<Array>;
        for(var i=0;i<areas.size();i+=1){
            var area=areas[i] as Array;
            var edge=area[3]+(localDetail ? 600 : 250);
            if((y-area[1]).abs()*1.11195<=edge && (x-area[2]).abs()*1.11195*east<=edge){near=true;break;}
        }
        localDetail=near;
        if(manual){return false;}
        var onRoute=panel.running && panel.nav!=null && panel.nav.total>0 && panel.nav.deviation<1000;
        var next=near || panel.pointMode || onRoute ? 160.0 : (sheet.layered ? 5120.0 : 16000.0);
        if(next>sheet.radius*1.1){next=sheet.radius*1.1;}
        if(next==160.0 && scale==80.0){next=80.0;}
        var changed=scale!=next;
        scale=next;
        return changed;
    }
    function setFix(y,x) {
        lastFix=System.getTimer();
        var first=py==null;
        py=y;px=x;
        panel.fix(y,x);
        if(direction!=null){
            course=course==null ? direction : course+0.5*Math.atan2(Math.sin(direction-course),Math.cos(direction-course));
        }
        if(follow && gps){
            if(pendingDraw){deferredFix=true;}
            else{centerFix(first);}
        }
        WatchUi.requestUpdate();
    }
    hidden function centerFix(first){
        var changed=autoScale(py,px);
        if(first || changed || (!inbox.visible.multi && scale>4000) || latScale==null ||
            (py-lat).abs()*latScale>18 || (px-lon).abs()*lonScale>18){
            lat=py;lon=px;
            if(!inbox.visible.multi && (scale>4000 || (first && panel.running && scale>1000))){scale=650.0;}
        }
    }
    function lost(){
        if(py!=null){since=System.getTimer();py=null;px=null;direction=null;WatchUi.requestUpdate();}
    }
    function stopGps(){
        stopClock();gps=false;follow=false;course=null;lost();
        Application.getApp().locate(false);
    }
    function toggleGps(){
        follow=true;manual=false;
        if(py!=null){lat=py;lon=px;autoScale(py,px);}
        if(!gps){
            gps=true;since=System.getTimer();
            try{
                Application.getApp().locate(true);
                clock=new Timer.Timer();clock.start(method(:tick),1000,true);
            }catch(e){stopGps();inbox.notice="GPS недоступен";}
        }
    }
    function pan(deltaX,deltaY) {
        follow=false;
        latScale=(width/2)*1.11195/scale;
        lonScale=latScale*Math.cos(lat*0.0000001745329252);
        // Карта может быть повёрнута, а палец двигает её по экрану.
        lat+= ((deltaY*cs+deltaX*sn)/latScale).toNumber();
        lon-= ((deltaX*cs-deltaY*sn)/lonScale).toNumber();
        var sheet=inbox.visible;
        if(sheet!=null && sheet!=island && sheet.radius>0){
            var dy=(sheet.radius/1.11195).toNumber();
            var dx=(dy/Math.cos(sheet.lat0*0.0000001745329252)).toNumber();
            if(lat>sheet.lat0+dy){lat=sheet.lat0+dy;}
            if(lat<sheet.lat0-dy){lat=sheet.lat0-dy;}
            if(lon>sheet.lon0+dx){lon=sheet.lon0+dx;}
            if(lon<sheet.lon0-dx){lon=sheet.lon0-dx;}
        }
        if (lat>8500000) {lat=8500000;}
        if (lat< -8500000) {lat=-8500000;}
        if (lon>18000000) {lon=18000000;}
        if (lon< -18000000) {lon=-18000000;}
    }
    function zoom(factor) {
        // На наборе со слоями слежение работает в любом масштабе. Свайп по-прежнему отключает его.
        var set=inbox.visible;
        if(!set.multi || (!set.layered && scale*factor>=200)){follow=false;}
        if((follow || panel.running) && set.layered){manual=true;}
        scale*=factor;
        if (scale<80) {scale=80.0;}
        var sheet=inbox.visible;
        var limit=sheet!=null && sheet!=island && sheet.radius>0 ? sheet.radius*1.6 : 170000.0;
        if (scale>limit) {scale=limit;}
    }
    hidden function fit(dc,label,limit){
        var font=Graphics.FONT_XTINY;
        if(dc.getTextWidthInPixels(label,font)<=limit){return label;}
        var n=label.length();
        while(n>1 && dc.getTextWidthInPixels(label.substring(0,n)+"…",font)>limit){n-=1;}
        return label.substring(0,n)+"…";
    }
    // Подсказка под заголовком карты. На экранах меньше 454 место справа занимает кнопка «+», поэтому плашка сдвигается влево.
    function banner(dc,label,color){
        var mid=width/2;
        var left=mid-Math.sqrt(mid*mid-(mid-75)*(mid-75)).toNumber();
        var right=mid-116<107 ? width-98 : width-left;
        label=fit(dc,label,right-left-12);
        var w=dc.getTextWidthInPixels(label,Graphics.FONT_XTINY)+12;
        var x=mid-w/2;
        if(x+w>right){x=right-w;}
        dc.setColor(0x142C32,Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(x,75,w,32,12);
        dc.setColor(color,Graphics.COLOR_TRANSPARENT);
        dc.drawText(x+w/2,91,Graphics.FONT_XTINY,label,Graphics.TEXT_JUSTIFY_CENTER|Graphics.TEXT_JUSTIFY_VCENTER);
    }
    // Координаты меню заданы для экрана 454. Карта работает в физических пикселях.
    function menuPx(value){return (value*width+227)/454;}
    // Ширина круглого экрана на высоте строки. Внизу место под буквами не учитывается: оно почти всегда пустое.
    function room(y,font){
        var dy=(y-width/2).abs()+Graphics.getFontHeight(font)/2;
        if(y>width/2){dy-=Graphics.getFontDescent(font);}
        return dy<width/2 ? 2*Math.sqrt(width*width/4-dy*dy)-10 : null;
    }
    function text(dc,y,label,color) {
        dc.setColor(color,Graphics.COLOR_TRANSPARENT);
        if(panel.page>0){y=menuPx(y);}
        var font=Graphics.FONT_XTINY;
        var most=room(y,font);
        if(most!=null){label=fit(dc,label,most);}
        dc.drawText(width/2,y,font,label,Graphics.TEXT_JUSTIFY_CENTER|Graphics.TEXT_JUSTIFY_VCENTER);
    }
    // Поля объекта в циклах заменены локальными переменными: на часах доступ к ним в несколько раз дешевле.
    // Возвращает число обработанных чисел, по нему ограничивается работа за один вызов.
    hidden function fillGround(dc,rows as Array<Array<Number>>,mid){
        var y0=lat;var x0=lon;var sy=latScale;var sx=lonScale;var c=cs;var s=sn;
        var work=0;
        for(var i=0;i<rows.size();i+=1){
            var p=rows[i];
            var n=p.size();
            var points=new [n/2];
            for(var j=1;j<n;j+=2){
                var u=(p[j+1]-x0)*sx;var v=(y0-p[j])*sy;
                points[j/2]=[mid+(u*c+v*s).toNumber(),mid+(v*c-u*s).toNumber()];
            }
            dc.setColor(p[0]==1 ? 0xAAD8EE : 0xA7C99A,Graphics.COLOR_TRANSPARENT);
            dc.fillPolygon(points as Array<Graphics.Point2D>);
            work+=n;
        }
        groundCount+=rows.size();
        return work;
    }
    var houseCount=0;
    // Заливает здания кадра B, задевающие прямоугольник west…east, north…south в пикселях. Запись описана в Buildings.kt.
    // Возвращает работу в тех же единицах, что strokes: по ней шаг отрисовки укладывается в сторожевой таймер.
    hidden function houses(dc,entry as Array,mid,west,north,east,south){
        if(entry.size()<3){return 1;}
        var b=entry[0] as ByteArray;
        // Экран линейно зависит от сетки: h=h0+x*xh-y*yh, w=w0-x*xw-y*yw.
        var xh=lonScale*cs;var yh=latScale*sn;var xw=lonScale*sn;var yw=latScale*cs;
        var oy=lat-(entry[1] as Number);var ox=(entry[2] as Number)-lon;
        var h0=mid+ox*xh+oy*yh;var w0=mid+oy*yw-ox*xw;
        var reach=31*(latScale>lonScale ? latScale : lonScale)*1.42;
        var i=37;var end=b.size();
        var y=0;var x=0;var work=0;
        dc.setColor(paper[7],Graphics.COLOR_TRANSPARENT);
        while(i<end){
            var head=b[i]-48;var n=head&31;
            i+=1;
            if(n==1){
                var m=b[i]-48;var shape=new [m];
                i+=1;
                for(var j=0;j<m;j+=1){
                    var r=(b[i]-48)*64+b[i+1]-48;var q=(b[i+2]-48)*64+b[i+3]-48;
                    i+=4;
                    if(j==0){y=r;x=q;}
                    shape[j]=[(h0+q*xh-r*yh).toNumber(),(w0-q*xw-r*yw).toNumber()];
                }
                dc.fillPolygon(shape as Array<Graphics.Point2D>);
                houseCount+=1;work+=3+m*2;
                continue;
            }
            if(head<32){
                y=(b[i]-48)*64+b[i+1]-48;x=(b[i+2]-48)*64+b[i+3]-48;i+=4;
            }else{
                y+=b[i]-80;x+=b[i+1]-80;i+=2;
            }
            var count=n==2 ? 3 : n;
            var h=h0+x*xh-y*yh;var w=w0-x*xw-y*yw;
            var far=reach*(count-1);
            work+=3;
            // Стена не длиннее 31 единицы, поэтому далёкое здание отсекается по первой вершине.
            if(h<west-far || h>east+far || w<north-far || w>south+far){i+=2*(count-1);continue;}
            var points=new [n==2 ? 4 : n];
            points[0]=[h.toNumber(),w.toNumber()];
            var g=h;var v=w;
            for(var j=1;j<count;j+=1){
                var dy=b[i]-80;var dx=b[i+1]-80;
                i+=2;
                g+=dx*xh-dy*yh;v-=dx*xw+dy*yw;
                points[j]=[g.toNumber(),v.toNumber()];
                if(j==1 && n==2){h-=g;w-=v;}
            }
            // Четвёртая вершина параллелограмма: третья плюс первая минус вторая.
            if(n==2){points[3]=[(g+h).toNumber(),(v+w).toNumber()];}
            dc.fillPolygon(points as Array<Graphics.Point2D>);
            houseCount+=1;work+=count*2;
        }
        return work;
    }
    function stroke(dc,p as Array<Number>,mid) {
        strokes(dc,[p] as Array<Array<Number>>,mid,0,0,width,width);
    }
    // Рисует линии, задевающие прямоугольник west…east, north…south в пикселях.
    hidden function strokes(dc,rows as Array<Array<Number>>,mid,west,north,east,south){
        var y0=lat;var x0=lon;var sy=latScale;var sx=lonScale;var c=cs;var s=sn;var zoomed=scale;
        var straight=rotation==0;
        var tones=inbox.visible.multi ? paper : colours;
        var last=0;var skip=false;var work=0;
        for(var i=0;i<rows.size();i+=1){
            var p=rows[i];
            var k=p[0];
            // Android группирует линии по виду, поэтому цвет и толщина меняются редко.
            if(k!=last){
                last=k;
                skip=(k==7 && zoomed>350) || (k>=8 && k<10 && zoomed>2300) ||
                    (k==3 && zoomed>5500) || ((k==4 || k==6) && zoomed>10000);
                if(!skip){
                    dc.setColor(k==10 ? 0x008AC5 : tones[k],Graphics.COLOR_TRANSPARENT);
                    dc.setPenWidth(k==5 ? 5 : (k==2 ? 3 : (k==3 || k==7 ? 1 : 2)));
                }
            }
            if(skip){continue;}
            var n=p.size();
            work+=n;
            var u=(p[2]-x0)*sx;
            var v=(y0-p[1])*sy;
            var x=mid+(u*c+v*s).toNumber();
            var y=mid+(v*c-u*s).toNumber();
            if(k==8 || k==9){
                if(x>west-6 && x<east+6 && y>north-6 && y<south+6){
                    dc.fillCircle(x,y,5);dc.setColor(0x0B191E,Graphics.COLOR_TRANSPARENT);dc.fillCircle(x,y,2);
                    last=0;
                }
                continue;
            }
            for(var j=3;j<n;j+=2){
                var a;var b;
                if(straight){
                    a=mid+((p[j+1]-x0)*sx).toNumber();
                    b=mid+((y0-p[j])*sy).toNumber();
                }else{
                    u=(p[j+1]-x0)*sx;v=(y0-p[j])*sy;
                    a=mid+(u*c+v*s).toNumber();
                    b=mid+(v*c-u*s).toNumber();
                }
                if((a!=x || b!=y) && !((a<west && x<west) || (b<north && y<north) || (a>east && x>east) || (b>south && y>south))){
                    dc.drawLine(x,y,a,b);
                }
                x=a;y=b;
            }
        }
        lineCount+=work;
        return work;
    }
    function onUpdate(screen) {
        width=screen.getWidth();
        if(panel.page>0){panel.draw(screen);return;}
        watchGap();
        if(deferredFix && (!pendingDraw || away(lat,lon))){
            deferredFix=false;
            if(follow && gps && py!=null){centerFix(false);}
        }
        // Без нового курса и при ручном сдвиге карта сохраняет поворот.
        var north=!panel.rotate || !gps;
        var angle=north ? 0.0 : (follow && course!=null ? course : rotation);
        // Курс около севера может пересекать границу 0/2π.
        var turn=Math.cos(angle-rotation)<0.96593 || north && rotation!=0;
        if(!pendingDraw && turn){
            rotation=angle;cs=Math.cos(angle);sn=Math.sin(angle);
        }
        var sheet=inbox.visible;
        if(rendered!=sheet || renderedLat!=lat || renderedLon!=lon || renderedScale!=scale || renderedRotation!=rotation){beginFrame(sheet);}
        var bitmap=raster.get();
        if(pendingDraw){
            var clip=strips[strip] as Array<Number>;
            var dc=bitmap.getDc();
            dc.setClip(clip[0],clip[1],clip[2],clip[3]);
            if(paintMap(dc,sheet)){
                strip+=1;pendingDraw=strip<strips.size();
                if(pendingDraw){tileCursor=strip==strips.size()-1 ? resumeTile : 0;cursor=0;}
            }
            dc.clearClip();
            if(!pendingDraw){showingPrevious=false;}
            if((pendingDraw || deferredFix || rotation!=angle && turn) && wake==null){
                wake=new Timer.Timer();wake.start(method(:advance),50,false);
            }
        }
        if(showingPrevious){
            screen.drawBitmap(dragX,dragY,spare.get());
            if(dragX==0 && dragY==0){
                var y=lat;var x=lon;var heading=rotation;
                lat=previousLat;lon=previousLon;rotation=previousRotation;
                cs=Math.cos(rotation);sn=Math.sin(rotation);
                lonScale=latScale*Math.cos(lat*0.0000001745329252);
                overlay(screen,sheet);
                lat=y;lon=x;rotation=heading;
                cs=Math.cos(rotation);sn=Math.sin(rotation);
                lonScale=latScale*Math.cos(lat*0.0000001745329252);
            }
            return;
        }
        if(dragX!=0 || dragY!=0){
            screen.setColor(0xFFFFFF,0x0B191E);screen.clear();
            screen.drawBitmap(dragX,dragY,bitmap);
            return;
        }
        // Без масштабирования растров показываем новые тайлы и GPX в целевом масштабе.
        if(pendingDraw && zoomSide>0 && (screen has :drawScaledBitmap)){
            var off=(width-zoomSide)/2;
            screen.setColor(0xFFFFFF,0x0B191E);screen.clear();
            screen.drawScaledBitmap(off,off,zoomSide,zoomSide,spare.get());
        }else{screen.drawBitmap(0,0,bitmap);}
        // Пока загружаются тайлы, GPX должен оставаться видимым.
        if(pendingDraw && sheet.tiled && !panel.pointMode){
            var parts=sheet.route as Array<Array<Number>>;
            for(var ri=0;ri<parts.size();ri+=1){stroke(screen,parts[ri],width/2);}
        }
        overlay(screen,sheet);
    }

    hidden function overlay(dc,sheet) {
        var mid=width/2;
        if (info) {
            dc.setColor(0xEEF4ED,0x0B191E);
            dc.clear();
            text(dc,mid-115,"TrailBridge   0.13.0",0xBCF284);
            text(dc,mid-65,"Свайп — сдвиг карты",0xFFFFFF);
            text(dc,mid-25,"Удержание — точка",0xFFFFFF);
            text(dc,mid+15,"Верх экрана — меню",0xFFFFFF);
            text(dc,mid+65,"© OpenStreetMap",0xB4C7CC);
            text(dc,mid+99,"ODbL 1.0",0xB4C7CC);
            text(dc,mid+130,"osm.org/copyright",0xB4C7CC);
            return;
        }
        if(sheet.multi){
            drawLabels(dc,sheet,mid);
            if(!pendingDraw && hits==0 && sheet.route.size()==0 && labelsDrawn==0 && reusedPixels==0 && !panel.pointMode){
                text(dc,mid,"Нет объектов в окне",0x10201D);
            }
        }else{drawIslandLabels(dc,sheet,mid);}
        panel.drawTarget(dc,mid);
        hud(dc,sheet,mid);
    }
    var labelsDrawn=0;
    var groundCount=0;
    // Сколько точек линий обработано. Нужен тестам и замерам.
    var lineCount=0;
    hidden function drawLabels(dc,sheet,mid){
        var used=[] as Array<Array<Number>>;
        labelsDrawn=0;
        for(var rank=0;rank<=3;rank+=1){
            if((rank==1 && scale>90000) || (rank==2 && scale>12000) || (rank==3 && scale>=700)){break;}
            for(var i=0;i<sheet.labels.size();i+=1){
                var item=(sheet.labels as Array<Array>)[i] as Array;
                if(item[2]!=rank){continue;}
                var u=(item[1]-lon)*lonScale;var v=(lat-item[0])*latScale;
                var x=mid+(u*cs+v*sn).toNumber();var y=mid+(v*cs-u*sn).toNumber();
                if(x<55 || x>width-55 || y<106 || y>width-105 || (x>width-154 && (y-mid).abs()>32)){continue;}
                var w=dc.getTextWidthInPixels(item[3],Graphics.FONT_XTINY)/2+4;
                if(x-w<8 || x+w>width-8 || gps && x-w<100 && (y-mid-87).abs()<46){continue;}
                var ok=true;
                for(var j=0;j<used.size();j+=1){
                    var prev=used[j] as Array<Number>;
                    if((x-prev[0]).abs()<w+prev[2] && (y-prev[1]).abs()<32){ok=false;break;}
                }
                if(!ok){continue;}
                dc.setColor(0x10201D,Graphics.COLOR_TRANSPARENT);dc.fillRoundedRectangle(x-w,y-14,w*2,28,8);
                dc.setColor(rank==3 ? 0xFEE180 : 0xFFFFFF,Graphics.COLOR_TRANSPARENT);
                dc.drawText(x,y,Graphics.FONT_XTINY,item[3],Graphics.TEXT_JUSTIFY_CENTER|Graphics.TEXT_JUSTIFY_VCENTER);
                used.add([x,y,w]);labelsDrawn+=1;
                if(labelsDrawn>=6){return;}
            }
        }
    }
    hidden function paintMap(dc,sheet) {
        var mid=width/2;

        latScale=mid*1.11195/scale;
        lonScale=latScale*Math.cos(lat*0.0000001745329252);
        var dy=(mid/latScale).toNumber()+1;
        var dx=(mid/lonScale).toNumber()+1;
        var background=mapBackground(sheet);
        var bounds=background.boxes as Array<Number>;
        var paths=background.paths as Array<Array<Number>>;
        var route=(panel.pointMode ? [] : sheet.route) as Array<Array<Number>>;
        if(sheet.multi && !panel.running && !panel.pointMode && sheet.tracks.size()>1){
            route=[];
            for(var g=0;g<sheet.tracks.size();g+=1){
                var segments=((sheet.tracks as Array<Array>)[g] as Array)[4] as Array;
                for(var h=0;h<segments.size();h+=1){route.add(segments[h]);}
            }
        }
        var budget=1100;
        if(rotation!=0){dy=(dy*1.42).toNumber();dx=(dx*1.42).toNumber();}
        var north=lat+dy;var south=lat-dy;var west=lon-dx;var east=lon+dx;
        var left=0;var top=0;var right=width;var bottom=width;
        if(reusedPixels>0){
            var rect=strips[strip] as Array<Number>;
            left=rect[0]-3;top=rect[1]-3;right=rect[0]+rect[2]+3;bottom=rect[1]+rect[3]+3;
            // Обратная проекция полосы с полем под толщину линий.
            var cx=rect[0]+rect[2]*0.5-mid;var cy=rect[1]+rect[3]*0.5-mid;
            var u=cx*cs-cy*sn;var v=cx*sn+cy*cs;
            var ex=(rect[2]*cs.abs()+rect[3]*sn.abs())*0.5+4;
            var ey=(rect[2]*sn.abs()+rect[3]*cs.abs())*0.5+4;
            north=lat+(ey-v)/latScale;south=lat-(ey+v)/latScale;
            west=lon+(u-ex)/lonScale;east=lon+(u+ex)/lonScale;
        }
        var read=0;
        var started=System.getTimer();
        var boxes=sheet.tiles as Array<Array<Number>>;
        var tileEnd=resumeTile>0 && strip<strips.size()-1 ? resumeTile : boxes.size();
        var multi=sheet.multi;
        var layered=sheet.layered;
        var near=scale<(layered ? 350 : 200);
        // Обзор страны нужен только на самых мелких масштабах, ниже его заменяет сеть дорог.
        var far=scale>=(layered ? overviewFrom(sheet) : 200);
        var at=tileCursor;
        while(at<tileEnd){
            var box=boxes[at];
            // Внутри участка его собственные слои заменяют сеть страны.
            if(at==localStart && layered && scale<8000 && !inside){clearAreas(dc,sheet,mid,north,south,west,east);}
            at+=1;
            // box[7] — самый мелкий масштаб, на котором в блоке ещё есть видимые линии.
            if(box[1]>north || box[2]<south || box[3]>east || box[4]<west){continue;}
            if(multi){
                var layer=box[5];
                if(layer==1){if(layered ? !far : (!far && box[7]<scale)){continue;}}
                else if(box[7]<scale){continue;}
                else if(layer==3){if(far || inside){continue;}}
                else if(layer==4){if(near){continue;}}
                else if(layer==2){if(layered ? scale>=3000 : !near){continue;}}
                else if(!near){continue;}
            }
            tileCursor=at;
            var rows=tile(sheet,box[0]) as Array<Array<Number>>;
            var layerOf=multi ? box[5] : 0;
            budget-=(layerOf==6 ? houses(dc,rows as Array,mid,left,top,right,bottom) :
                (layerOf==2 ? fillGround(dc,rows,mid) : strokes(dc,rows,mid,left,top,right,bottom)))/2;
            hits+=rows.size();
            read+=1;
            // Предел по времени держит экран отзывчивым, предел по точкам защищает от сторожевого таймера.
            if(read>=12 || budget<=0 || System.getTimer()-started>=40){return false;}
        }
        tileCursor=at;
        if(resumeTile>0 && strip<strips.size()-1){return true;}
        while(cursor<paths.size()+route.size()){
            if(budget<=0){return false;}
            var i=cursor;
            cursor+=1;
            budget-=3;
            if(i>=paths.size()){
                var part=route[i-paths.size()];
                stroke(dc,part,mid);
                budget-=part.size();
                continue;
            }
            var t=i*4;
            if(bounds[t]>north || bounds[t+1]<south || bounds[t+2]>east || bounds[t+3]<west){continue;}
            stroke(dc,paths[i],mid);
            budget-=paths[i].size();
            hits+=1;
        }
        return true;
    }
    hidden function overviewFrom(sheet){
        return sheet.radius*0.35<30000 ? sheet.radius*0.35 : 30000;
    }
    // Первый блок участков: до него идут обзор и сеть страны.
    hidden var localStart=0;
    // Весь экран лежит внутри одного участка, сеть страны под ним не видна.
    hidden var inside=false;
    hidden function findInside(sheet){
        inside=false;
        if(!sheet.layered){return;}
        var dy=scale/1.11195*(rotation!=0 ? 1.42 : 1.0);
        var areas=sheet.areas as Array<Array>;
        for(var i=0;i<areas.size() && !inside;i+=1){
            var item=areas[i] as Array;
            var ry=item[3]/1.11195;
            var rx=ry/Math.cos(item[1]*0.0000001745329252);
            inside=(lat-item[1]).abs()+dy<=ry && (lon-item[2]).abs()+dy/Math.cos(lat*0.0000001745329252)<=rx;
        }
    }
    hidden function clearAreas(dc,sheet,mid,north,south,west,east){
        dc.setColor(paper[0],Graphics.COLOR_TRANSPARENT);
        var areas=sheet.areas as Array<Array>;
        for(var i=0;i<areas.size();i+=1){
            var item=areas[i] as Array;
            var ry=item[3]/1.11195;
            var rx=ry/Math.cos(item[1]*0.0000001745329252);
            var n=item[1]+ry;var s=item[1]-ry;var w=item[2]-rx;var e=item[2]+rx;
            if(n>north){n=north;}
            if(s<south){s=south;}
            if(w<west){w=west;}
            if(e>east){e=east;}
            if(n<=s || e<=w){continue;}
            var points=[];
            var ys=[n,n,s,s];var xs=[w,e,e,w];
            for(var j=0;j<4;j+=1){
                var u=(xs[j]-lon)*lonScale;var v=(lat-ys[j])*latScale;
                points.add([mid+(u*cs+v*sn).toNumber(),mid+(v*cs-u*sn).toNumber()]);
            }
            dc.fillPolygon(points as Array<Graphics.Point2D>);
        }
    }
    hidden function mapBackground(sheet){
        var fallback=!sheet.multi && sheet.tiles.size()==0 && sheet.paths.size()==0 && sheet.lat0>=3440000 && sheet.lat0<=3580000 &&
                  sheet.lon0>=3220000 && sheet.lon0<=3475000;
        return fallback ? island : sheet;
    }
    // Сглаженные шрифты требуют полноцветного экрана, а карта хранится в палитровом буфере.
    hidden function drawIslandLabels(dc,sheet,mid){
        if(mapBackground(sheet)==island && rotation==0){
            var coords=locations as Array<Number>;
            var labels=names as Array<String>;
            for(var j=0;j<labels.size();j+=1){
                var x=mid+((coords[2*j+1]-lon)*lonScale).toNumber();
                var y=mid-((coords[2*j]-lat)*latScale).toNumber();
                if(x<0 || y<0 || x>width || y>width){continue;}
                dc.setColor(0xFFFFFF,0x0B191E);
                dc.fillCircle(x,y,3);
                if (scale<90000 || j==0 || j==3 || j==1 || j==2) {
                    var above=(j==3 || j==0 || j==2);
                    dc.drawText(x,above ? y-32 : y+3,Graphics.FONT_XTINY,labels[j],Graphics.TEXT_JUSTIFY_CENTER);
                }
            }
        }
        if(!pendingDraw && reusedPixels==0 && hits==0 && sheet.route.size()==0 && !panel.pointMode){text(dc,mid,"Нет деталей",0xE2B265);}
    }
    hidden function hud(dc,sheet,mid) {
        if(panel.running && panel.nav!=null){
            var trail=panel.nav.history as Array<Array<Number>>;
            for(var j=0;j<trail.size();j+=1){stroke(dc,trail[j],mid);}
        }
        if (gps && py!=null){
            var u=(px-lon)*lonScale;var v=(lat-py)*latScale;
            var gx=mid+(u*cs+v*sn).toNumber();
            var gy=mid+(v*cs-u*sn).toNumber();
            if (gx>=0 && gx<width && gy>=0 && gy<width) {
                dc.setColor(0xFFFFFF,Graphics.COLOR_TRANSPARENT);
                if(direction!=null){
                    var h=direction-rotation;
                    dc.fillPolygon([[gx+(24*Math.sin(h)).toNumber(),gy-(24*Math.cos(h)).toNumber()],
                        [gx+(10*Math.cos(h)).toNumber(),gy+(10*Math.sin(h)).toNumber()],
                        [gx-(10*Math.cos(h)).toNumber(),gy-(10*Math.sin(h)).toNumber()]]);
                }
                dc.fillCircle(gx,gy,10);
                dc.setColor(0x008BFF,Graphics.COLOR_TRANSPARENT); dc.fillCircle(gx,gy,7);
            }
        }
        dc.setPenWidth(1);
        dc.setColor(0x142C32,Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(mid-94,26,188,38,19);
        var title=sheet==island ? "Демо" : (sheet.route.size()>0 ? (sheet.paths.size()+sheet.tiles.size()>0 ? "Карта + GPX" : "Только GPX") : "Регион");
        if(sheet.multi){
            title=sheet.country;
            var inArea=false;
            var areas=sheet.areas as Array<Array>;
            for(var k=0;k<areas.size();k+=1){
                var item=areas[k] as Array;
                if(scale<8000 && (lat-item[1]).abs()*1.11195<=item[3] && (lon-item[2]).abs()*1.11195*lonScale/latScale<=item[3]){
                    title=item[0];inArea=true;break;
                }
            }
            if(scale<350 && !inArea){title="Нет участка";}
            if(title.length()>11){title=title.substring(0,10)+"…";}
        }
        if(pendingDraw && !showingPrevious && sheet.tiled){title="Карта "+tileCursor+"/"+sheet.tiles.size();}
        if(panel.running){title=panel.status();}
        if(inbox.notice.length()>0){title=inbox.notice;}
        text(dc,45,title,0xBEF77D);
        var dist=scale/2;
        var units=dist>=1000 ? (dist/1000).format("%.1f")+" км" : dist.toNumber()+" м";
        if(sheet.multi){
            dc.setColor(0x142C32,Graphics.COLOR_TRANSPARENT);
            dc.fillRoundedRectangle(mid-72,width-99,144,42,12);
        }
        dc.setColor(0xFFFFFF,Graphics.COLOR_TRANSPARENT);
        dc.drawLine(mid-mid/4,width-94,mid+mid/4,width-94);
        text(dc,width-74,units,0xFFFFFF);
        dc.setColor(0x142C32,Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(mid-99,width-53,198,38,18);
        text(dc,width-35,gpsLabel(),0xBEF77D);
        if(!gps){
            dc.setColor(0xBEF77D,Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(2);
            dc.drawCircle(mid-63,width-34,9);
            dc.fillCircle(mid-63,width-34,3);
            dc.drawLine(mid-76,width-34,mid-70,width-34);
            dc.drawLine(mid-63,width-47,mid-63,width-41);
            dc.drawLine(mid-56,width-34,mid-50,width-34);
            dc.drawLine(mid-63,width-27,mid-63,width-21);
        }
        if(gps){
            // Компас: красный конец показывает на север, зелёный ободок — карта повёрнута по ходу.
            var a=Math.sin(-rotation);var b=Math.cos(-rotation);var cy=mid+87;
            dc.setColor(0x214046,Graphics.COLOR_TRANSPARENT);dc.fillCircle(68,cy,29);
            if(panel.rotate){dc.setColor(0xBEF77D,Graphics.COLOR_TRANSPARENT);dc.setPenWidth(3);dc.drawCircle(68,cy,27);}
            for(var end=1;end>=-1;end-=2){
                dc.setColor(end>0 ? 0xFF7044 : 0xFFFFFF,Graphics.COLOR_TRANSPARENT);
                dc.fillPolygon([[68+(20*a*end).toNumber(),cy-(20*b*end).toNumber()],
                    [68+(7*b).toNumber(),cy+(7*a).toNumber()],[68-(7*b).toNumber(),cy-(7*a).toNumber()]]);
            }
        }
        if(hint.length()>0 && System.getTimer()-hintAt<2500){
            banner(dc,hint,0xFFFFFF);
        }else if(gps && py==null && System.getTimer()-since>30000){
            banner(dc,"Нет спутников",0xE2B265);
        }else if(gps && py==null && quality==Position.QUALITY_LAST_KNOWN){
            banner(dc,"Старая позиция",0xE2B265);
        }else if(panel.running && panel.nav!=null && panel.nav.total>0 && py!=null){
            var label=panel.nav.offRoute ? "Сход "+panel.distance(panel.nav.deviation) : "Осталось "+panel.distance(panel.nav.remaining);
            if(panel.nav.progress==0 && panel.nav.toStart>35){label="До старта "+panel.distance(panel.nav.toStart);}
            banner(dc,label,0xFFFFFF);
        }
        for(var side=-1;side<=1;side+=2){
            var by=mid+side*87;
            dc.setColor(0x214046,Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(width-68,by,29);
            dc.setColor(0xFFFFFF,Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(3);
            dc.drawLine(width-79,by,width-57,by);
            if(side<0){dc.drawLine(width-68,by-11,width-68,by+11);}
        }
    }
}

// BehaviorDelegate вызывает onSelect и для касания. Нужны исходные координаты.
class Touch extends WatchUi.InputDelegate {
    var view;
    function initialize(v){InputDelegate.initialize();view=v;}
    function onTap(evt as WatchUi.ClickEvent) as Boolean {
        if(lastDrag!=null && System.getTimer()-lastDrag<100){return true;}
        var p=evt.getCoordinates();
        tapAt(p[0],p[1]);
        WatchUi.requestUpdate();return true;
    }
    function tapAt(x,y){
        var m=view.width/2;
        view.touched=System.getTimer();
        if(view.panel.page>0){view.panel.tap(y*454/view.width);}
        else if(view.info){view.info=false;}
        else if(y<80){view.panel.page=1;}
        else if(y>view.width-80){view.toggleGps();}
        else if(view.gps && (x-68).abs()<=45 && (y-m-87).abs()<=45){view.turnMap();}
        else if((x-(view.width-68)).abs()<=45 && ((y-m).abs()-87).abs()<=45){
            view.zoom(y<m ? 0.5 : 2.0);
        }
    }
    var startX=0;
    var startY=0;
    var lastDrag=null;
    function onDrag(evt as WatchUi.DragEvent) as Boolean {
        var p=evt.getCoordinates();
        return drag(evt.getType(),p[0],p[1]);
    }
    function drag(type,x,y){
        if(view.panel.page!=0 || view.info){return false;}
        view.touched=System.getTimer();
        if(type==WatchUi.DRAG_TYPE_START){startX=x;startY=y;}
        view.dragX=x-startX;view.dragY=y-startY;
        if(type==WatchUi.DRAG_TYPE_STOP){
            // Дрожание пальца и случайное касание не должны отцеплять карту от человека.
            if(view.dragX.abs()+view.dragY.abs()>16){
                view.pan(view.dragX,view.dragY);
                lastDrag=System.getTimer();
            }
            view.dragX=0;view.dragY=0;
        }
        WatchUi.requestUpdate();return true;
    }
    function onHold(evt as WatchUi.ClickEvent) as Boolean {
        if(view.panel.page!=0 || view.info || view.panel.running || view.dragX!=0 || view.dragY!=0){return false;}
        var p=evt.getCoordinates();
        view.panel.mark(p[0],p[1]);lastDrag=System.getTimer();
        WatchUi.requestUpdate();return true;
    }
    function onKey(evt as WatchUi.KeyEvent) as Boolean {
        return keyAction(evt.getKey());
    }
    function keyAction(key) as Boolean {
        var panel=view.panel;
        view.touched=System.getTimer();
        if(panel.page==0 && !view.info && (key==WatchUi.KEY_UP || key==WatchUi.KEY_DOWN)){
            view.zoom(key==WatchUi.KEY_UP ? 0.5 : 2.0);
            WatchUi.requestUpdate();return true;
        }
        if(key==WatchUi.KEY_ENTER){
            if(panel.page==1){panel.tap(135);}else{panel.page=1;}
            WatchUi.requestUpdate();return true;
        }
        if(key!=WatchUi.KEY_ESC){return false;}
        if(panel.page==1 && !panel.running){return false;}
        if(view.info){view.info=false;}else{panel.page=panel.page==1 && panel.running ? 0 : 1;}
        WatchUi.requestUpdate();return true;
    }
    function onSwipe(evt as WatchUi.SwipeEvent) as Boolean {
        if(view.panel.page!=0){return true;}
        if(lastDrag!=null && System.getTimer()-lastDrag<200){return true;}
        view.touched=System.getTimer();
        var dir=evt.getDirection();
        var x=dir==WatchUi.SWIPE_LEFT ? -120 : (dir==WatchUi.SWIPE_RIGHT ? 120 : 0);
        var y=dir==WatchUi.SWIPE_UP ? -120 : (dir==WatchUi.SWIPE_DOWN ? 120 : 0);
        view.pan(x,y); WatchUi.requestUpdate(); return true;
    }
}
