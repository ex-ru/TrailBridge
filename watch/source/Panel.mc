import Toybox.Application;
import Toybox.Attention;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

class TrailPanel {
    var view;
    var page=0;
    var running=false;
    var reverse=false;
    var rotate=false;
    var mode=0;
    var rec;
    var nav;
    var message="";
    var modes as Array<String> = ["Поход","Ходьба","Бег","Велосипед","Без записи"];
    var started=0;
    function initialize(owner){
        view=owner;rec=new TrailRecorder();
        try{rotate=Application.Storage.getValue("courseUp")==true;}catch(e){}
    }
    function turn(){
        rotate=!rotate;
        try{Application.Storage.setValue("courseUp",rotate);}catch(e){}
    }
    function reset(){
        nav=null;reverse=false;message="";page=1;
        choice=0;pointMode=false;targetY=null;targetX=null;
    }
    function distance(m){
        return m>=1000 ? (m/1000.0).format("%.1f")+" км" : m.toNumber()+" м";
    }
    function elapsed(){
        var t=mode==4 ? (System.getTimer()-started)/1000 : rec.seconds();
        return (t/3600)+":"+((t/60)%60).format("%02d")+":"+(t%60).format("%02d");
    }
    function status(){
        if(rec.paused){return "Пауза";}
        if(nav!=null && nav.finished){return "Финиш";}
        return elapsed();
    }
    function fix(y,x){
        if(page==9){message="";}
        if(page==6 && looking && view.quality>=3){looking=false;routes();}
        if(!running || rec.paused || nav==null || view.quality<3){return;}
        var was=nav.offRoute;
        var done=nav.finished;
        nav.update(y,x);
        if(nav.history.size()>0 && nav.heading!=null){view.direction=nav.heading;}
        if((!was && nav.offRoute) || (!done && nav.finished)){
            try{Attention.vibrate([new Attention.VibeProfile(80,400),new Attention.VibeProfile(0,200),new Attention.VibeProfile(80,400)]);}catch(e){}
        }
    }
    var choice=0;
    var looking=false;
    var targetY=null;
    var targetX=null;
    var pointMode=false;
    function shortName(name){
        return name.length()>17 ? name.substring(0,16)+"…" : name;
    }
    function mark(x,y){
        var mid=view.width/2;
        var dx=x-mid;var dy=y-mid;
        if(view.latScale==null){return;}
        targetY=view.lat-((dy*view.cs+dx*view.sn)/view.latScale).toNumber();
        targetX=view.lon+((dx*view.cs-dy*view.sn)/view.lonScale).toNumber();
        page=9;message="";
    }
    function pointDistance(y,x){
        if(view.py==null){return null;}
        var a=(y-view.py)*1.11195;
        var b=(x-view.px)*1.11195*Math.cos(view.py*0.0000001745329252);
        return Math.sqrt(a*a+b*b);
    }
    function drawTarget(dc,mid){
        if(targetY==null || targetX==null){return;}
        var u=(targetX-view.lon)*view.lonScale;var v=(view.lat-targetY)*view.latScale;
        var x=u*view.cs+v*view.sn;var y=v*view.cs-u*view.sn;
        var len=Math.sqrt(x*x+y*y);
        var ratio=len>mid-55 ? (mid-55.0)/len : 1.0;
        var tx=mid+(x*ratio).toNumber();var ty=mid+(y*ratio).toNumber();
        dc.setColor(0xFEE180,Graphics.COLOR_TRANSPARENT);dc.setPenWidth(3);
        if(pointMode && view.py!=null){
            var gx=(view.px-view.lon)*view.lonScale;var gy=(view.lat-view.py)*view.latScale;
            dc.drawLine(mid+(gx*view.cs+gy*view.sn).toNumber(),mid+(gy*view.cs-gx*view.sn).toNumber(),tx,ty);
            view.banner(dc,"До точки "+distance(pointDistance(targetY,targetX)),0xFEE180);
            dc.setColor(0xE2A21A,Graphics.COLOR_TRANSPARENT);
        }
        dc.drawCircle(tx,ty,10);dc.fillCircle(tx,ty,4);
    }
    function routes(){
        var sheet=view.inbox.saved;
        choice=0;
        if(sheet==null || sheet.tracks.size()==0){page=7;return;}
        looking=view.py==null;
        if(looking && !view.gps){view.toggleGps();}
        var best=null;
        if(view.py!=null){
            for(var i=0;i<sheet.tracks.size();i+=1){
                var track=(sheet.tracks as Array<Array>)[i] as Array;
                if(track[4].size()==0){continue;}
                var first=(track[4] as Array<Array<Number>>)[0] as Array<Number>;
                var d=pointDistance(first[1],first[2]);
                if(best==null || d<best){best=d;choice=i;}
            }
        }
        page=6;
    }
    function choose(row){
        var sheet=view.inbox.saved;
        if(page==9){
            if(row==0){
                if(view.py==null){view.toggleGps();message="Дождитесь GPS";return;}
                reverse=false;pointMode=true;view.invalidateMap();
                launch();
            }else{if(row==2){targetY=null;targetX=null;}page=0;}
            return;
        }
        if(page==7){
            if(row==0){pointMode=false;targetY=null;targetX=null;launch();}
            else if(row==1 && sheet!=null && sheet.route.size()>0){reverse=!reverse;}
            else if(row==2){mode=(mode+1)%5;}
            else{page=1;}
            return;
        }
        var entries=(page==6 ? sheet.tracks : sheet.areas) as Array<Array>;
        looking=false;
        if(row==1 || row==2){choice=(choice+entries.size()+(row==1 ? -1 : 1))%entries.size();return;}
        if(row==4){page=1;return;}
        view.inbox.visible=sheet;
        if(page==8 && row==3){view.overview();page=0;return;}
        var selected=entries[choice] as Array;
        if(page==6){
            sheet.route=selected[4];view.invalidateMap();reverse=false;
        }
        view.focus(selected);
        page=(page==6 && row==0) ? 7 : 0;
    }
    function drawChoice(dc,sheet){
        if(page==9){
            view.text(dc,45,"К точке",0xC4F58A);
            var d=pointDistance(targetY,targetX);
            view.text(dc,81,message.length()>0 ? message : (d==null ? "Нужен GPS" : "Напрямую "+distance(d)),0xFFFFFF);
            button(dc,0,view.py==null ? "Найти GPS" : "Идти напрямую",true);
            button(dc,1,"К карте",false);button(dc,2,"Убрать точку",false);
            view.text(dc,333,"Без расчёта дорог",0xFEE180);return;
        }
        if(page==7){
            view.text(dc,48,"Начать путь?",0xC4F58A);
            view.text(dc,80,message.length()>0 ? message : modes[mode],0xFFFFFF);
            button(dc,0,"Старт",true);
            button(dc,1,sheet!=null && sheet.route.size()>0 ? (reverse ? "Обратный путь" : "По ходу GPX") : "Без GPX",false);
            button(dc,2,"Тип · "+modes[mode],false);
            button(dc,3,"Отмена",false);return;
        }
        var entries=(page==6 ? sheet.tracks : sheet.areas) as Array<Array>;
        var item=entries[choice] as Array;
        var title=(page==6 ? "GPX " : "Участок ")+(choice+1)+"/"+entries.size();
        var d=pointDistance(item[1],item[2]);
        if(page==6 && item[4].size()>0){var p=(item[4] as Array<Array<Number>>)[0] as Array<Number>;d=pointDistance(p[1],p[2]);}
        view.text(dc,44,title,0xC4F58A);
        view.text(dc,80,shortName(item[0]),0xFFFFFF);
        button(dc,0,(page==6 ? "Выбрать" : "Открыть")+(d!=null ? " · "+distance(d) : ""),true);
        button(dc,1,"Предыдущий",false);button(dc,2,"Следующий",false);
        button(dc,3,page==6 ? "На карте" : "Вся страна",false);button(dc,4,"Назад",false);
    }
    function launch(){
        if(view.inbox.restoring){return;}
        var sheet=view.inbox.saved;
        if(sheet==null){sheet=view.inbox.visible;}
        view.inbox.visible=sheet;
        if(sheet.multi && !pointMode && sheet.tracks.size()>0){view.focus((sheet.tracks as Array<Array>)[choice]);}else{view.home();}
        view.toggleGps();
        if(!view.gps){message="GPS недоступен";return;}
        if(!rec.begin(mode)){message=rec.error;return;}
        view.inbox.notice="";
        nav=new TrailNav(pointMode ? [] : sheet.route,reverse,sheet.multi && !pointMode && sheet.tracks.size()>0 ? ((sheet.tracks as Array<Array>)[choice] as Array)[1] : sheet.lat0);
        running=true;page=0;message="";started=System.getTimer();
        if(view.py!=null){fix(view.py,view.px);}
        if(view.py!=null && sheet.multi){view.autoScale(view.py,view.px);}
        else if(view.py!=null && view.scale>1000){view.scale=600.0;}
    }
    function finish(keep){
        if(mode!=4 && !(keep ? rec.save() : rec.discard())){message=rec.error;return;}
        if(pointMode){view.invalidateMap();}
        running=false;nav=null;page=1;pointMode=false;targetY=null;targetX=null;view.stopGps();
        message=mode==4 ? "Завершено" : (keep ? "Запись сохранена" : "Запись удалена");
        Application.getApp().hello();
    }
    function tap(y){
        var row=(y-106)/60;
        if(y<106 || y>=406){page=1;return;}
        message="";
        if(page>=6){choose(row);return;}
        if(page==2){
            if(row==0){turn();}
            if(row==1 && !running){
                if(view.gps){view.stopGps();}else{view.toggleGps();}
            }
            if(row==2){page=0;view.info=true;}
            if(row==3){if(!running && view.inbox.saved!=null && view.inbox.saved.multi){view.overview();page=0;}else if(!running && view.inbox.saved!=null){view.swap();page=0;}else{page=1;}}
            if(row==4){view.home();page=0;}
        }else if(page==3){
            if(row==0){finish(true);}
            else if(row==2 && mode!=4){page=4;}
            else{page=1;}
        }else if(page==4){
            if(row==2){finish(false);}else{page=1;}
        }else if(page==5){page=1;}
        else if(running){
            if(row==0){page=0;}
            else if(row==1 && mode!=4){
                if(!(rec.paused ? rec.resume() : rec.pause())){message=rec.error;}
                nav.gap();
            }else if(row==2){page=5;}
            else if(row==3){page=3;}
            else if(row==4){page=2;}
        }else{
            if(row==0){routes();}
            if(row==1){view.follow=false;page=0;}
            if(row==2){mode=(mode+1)%5;}
            if(row==3){
                if(view.inbox.saved!=null && view.inbox.saved.areas.size()>0){choice=0;page=8;}
                else if(view.inbox.saved!=null && view.inbox.saved.route.size()>0){reverse=!reverse;}
                else{page=0;view.toggleGps();}
            }
            if(row==4){page=2;}
        }
    }
    function button(dc,row,label,accent){
        var w=row==4 ? 224 : (row==0 ? 310 : 350);
        var y=109+row*60;
        dc.setColor(accent ? 0xC4F58A : 0x173537,Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle((view.width-view.menuPx(w))/2,view.menuPx(y),view.menuPx(w),view.menuPx(53),view.menuPx(22));
        view.text(dc,y+26,label,accent ? 0x10201D : 0xF0F6F1);
    }
    function draw(dc){
        dc.setColor(0xFFFFFF,0x0B191E);dc.clear();
        var sheet=view.inbox.saved;
        if(page>=6){drawChoice(dc,sheet);return;}
        var hasRoute=sheet!=null && sheet.route.size()>0;
        var title=running ? status() : "TrailBridge";
        var sub=view.gps ? view.gpsLabel() : (hasRoute ? "Маршрут GPX" : (sheet==null ? "Демо-карта" : "Карта региона"));
        if(!view.inbox.restoring && view.inbox.progress().length()>0){sub=view.inbox.progress();}
        else if(view.inbox.notice.length()>0){sub=view.inbox.notice;}
        if(message.length()>0){sub=message;}
        if(view.inbox.restoring){title="Загрузка";}
        view.text(dc,43,title,0xC4F58A);
        view.text(dc,80,sub,0xD6E4E1);
        if(page==2){
            button(dc,0,rotate ? "Вверх по ходу" : "Север сверху",true);
            button(dc,1,running ? "GPS в походе" : (view.gps ? "Выключить GPS" : "Включить GPS"),false);
            button(dc,2,"Справка",false);
            button(dc,3,!running && view.inbox.saved!=null ? (sheet.multi ? "Вся страна" : (view.inbox.visible==view.island ? "Мой участок" : "Демо-карта")) : "Назад",false);
            button(dc,4,"Вся карта",false);
        }else if(page==3 || page==4){
            button(dc,0,page==4 ? "Назад" : (mode==4 ? "Завершить" : "Сохранить FIT"),true);
            button(dc,1,"Отмена",false);
            if(mode!=4){button(dc,2,page==4 ? "Точно удалить" : "Не сохранять",false);}
        }else if(page==5){
            view.text(dc,142,"Пройдено  "+distance(nav.progress),0xFFFFFF);
            view.text(dc,192,"Осталось  "+distance(nav.remaining),0xFFFFFF);
            view.text(dc,242,view.py==null ? "Поиск GPS" : "До старта  "+distance(nav.toStart),0xFFFFFF);
            view.text(dc,292,view.py==null ? "—" : "До трека  "+distance(nav.deviation),0xFFFFFF);
            button(dc,4,"Назад",true);
        }else if(running){
            button(dc,0,"К карте",true);
            button(dc,1,mode==4 ? "Без записи" : (rec.paused ? "Продолжить" : "Пауза"),false);
            button(dc,2,"Прогресс",false);
            button(dc,3,"Завершить",false);
            button(dc,4,"Настройки",false);
        }else{
            button(dc,0,hasRoute ? "Маршруты GPX" : "Начать путь",true);
            button(dc,1,"Смотреть карту",false);
            button(dc,2,"Тип · "+modes[mode],false);
            button(dc,3,sheet!=null && sheet.areas.size()>0 ? "Участки" : (hasRoute ? (reverse ? "Обратный путь" : "По ходу GPX") : "Где я?"),false);
            button(dc,4,"Настройки",false);
        }
    }
}
