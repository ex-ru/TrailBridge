import Toybox.Application;
import Toybox.Lang;
import Toybox.StringUtil;
import Toybox.WatchUi;

// Каждый пакет содержит целые линии. До проверки суммы текущая карта остаётся на экране.
class Transfer {
    var visible = null;
    var notice = "";
    var version = "";
    var saved = null;
    hidden var slot = 0;
    hidden var nextPart = 0;
    hidden var total = 0;
    hidden var token = "";
    hidden var header = "";
    hidden var pending = null;
    hidden var hash = 0;
    hidden var staged=0;
    hidden var restoringStage=false;
    var restoring=false;
    var failure="";
    var skipped=0;
    hidden var tileIndex=null;
    hidden var indexAt=0;

    // Индекс активного банка создаётся только после проверки всего набора.
    // Данные тайлов читаются с диска при первом попадании в окно.
    hidden function cacheIndex(bank){
        var boxes=pending.tiles as Array<Array<Number>>;
        var k="atlasIndex"+bank;
        try{
            for(var i=0;i<boxes.size();i+=80){
                var end=i+80<boxes.size() ? i+80 : boxes.size();
                Application.Storage.setValue(k+"_"+i,boxes.slice(i,end));
            }
            Application.Storage.setValue(k,[token,boxes.size()]);
        }catch(e){}
    }
    hidden function loadIndex(){
        if(slot==0){return;}
        try{
            var k="atlasIndex"+slot;
            var summary=Application.Storage.getValue(k);
            if(!(summary instanceof Array) || summary.size()!=2 || summary[1]>384){return;}
            var first=Application.Storage.getValue(key(slot,0));
            if(!(first instanceof String) || !first.substring(0,9).equals("T4"+summary[0])){return;}
            var items=[];
            for(var i=0;i<summary[1];i+=80){
                var block=Application.Storage.getValue(k+"_"+i) as Array;
                for(var j=0;j<block.size();j+=1){items.add(block[j]);}
            }
            if(items.size()==summary[1] && (items.size()==0 || items[0].size()>=9)){tileIndex=items;indexAt=0;}
        }catch(e){tileIndex=null;}
    }

    function start() {
        try {
            var v = Application.Storage.getValue("active2");
            if (v == 1 || v == 2) { slot = v; }
            var checkpoint=Application.Storage.getValue("partial3");
            if(checkpoint instanceof Array && checkpoint.size()==2 && checkpoint[0]!=slot && checkpoint[1]>0 && checkpoint[1]<384){
                staged=checkpoint[1];
            }
            loadIndex();
            restoringStage=slot==0;
            restoring=slot!=0 || staged>0;
        } catch(e) { notice = "Ошибка чтения"; }
    }

    function key(bank, index) { return "p" + bank + "_" + index; }
    // Начатая и ещё не законченная передача, для первого экрана.
    function progress(){return pending!=null && nextPart>0 ? "Загружено "+nextPart+"/"+total : "";}
    function available() { return slot != 0 || staged>0; }
    function offset(id) {
        if(restoring){return "ERRЗагрузка карты";}
        notice="";
        return "R"+id+(pending!=null && token.equals(id) ? nextPart : 0);
    }

    // 80 отпечатков за запрос. У 0.6 нет отпечатков в индексе, перечитаем его один раз.
    function inventory(at){
        var reply="I"+at.format("%03d");
        if(saved==null || !saved.multi){return reply;}
        var a=saved.stamps as Array<Number>;
        for(var i=at;i<a.size() && i<at+80;i+=1){reply+=a[i].format("%07d");}
        return reply;
    }
    function clearAtlas(){
        try{
            Application.Storage.clearValues();
            slot=0;staged=0;version="";saved=null;visible=null;tileIndex=null;
            stopTransfer("");
            return "OKCLEAR07";
        }catch(e){return "ERRОшибка удаления";}
    }
    function reuse(data){
        try{
            if(saved==null || !saved.multi || data.length()<25 || data.length()>34 ||
                (data.length()-22)%3!=0 || !version.equals(data.substring(15,22))){return stopTransfer("Карта изменилась");}
            var start=data.substring(9,12).toNumber();
            var size=data.substring(12,15).toNumber();
            if(start+(data.length()-22)/3>size){return stopTransfer("Номер части");}
            for(var i=22;i<data.length();i+=3){
                var pos=data.substring(i,i+3).toNumber();
                if(pos<0 || pos>=saved.stamps.size()){return stopTransfer("Нет части");}
                var source=Application.Storage.getValue(key(slot,pos)) as String;
                var packet="T4"+data.substring(2,9)+start.format("%03d")+data.substring(12,15)+source.substring(15,null);
                if(accept(packet,false)){return true;}
                if(failure.length()>0){return false;}
                start+=1;
            }
            return false;
        }catch(e){return stopTransfer("Ошибка копирования");}
    }

    function stopTransfer(reason) {
        nextPart = 0;
        pending = null;
        notice = reason;
        failure=reason;
        return false;
    }

    // Символы переводим в числа одним системным вызовом. Поэлементный toNumber() на часах заметно дороже.
    // Смещения основания 48 вынесены в y0 и x0, поэтому в цикле остаются только сдвиги разрядов.
    // null означает повреждённый блок. Проверка символов и суммы выполняется при приёме.
    hidden function lines(b as Array<Number>,a,y0,x0,f,compact){
        var rows=[] as Array<Array<Number>>;
        var end=b.size();
        if(compact){
            y0-=3120*f;x0-=3120*f;
            while(a<end){
                if(a+6>end){return null;}
                var kind=b[a]-48;var size=2*(b[a+1]-48);
                a+=2;
                if(kind<1 || kind>9 || size<(kind>7 ? 2 : 4) || a+2*size>end){return null;}
                var row=new [1+size] as Array<Number>;
                row[0]=kind;
                for(var j=1;j<=size;j+=2){
                    row[j]=y0+(b[a]*64+b[a+1])*f;
                    row[j+1]=x0+(b[a+2]*64+b[a+3])*f;
                    a+=4;
                }
                rows.add(row);
            }
            return rows;
        }
        y0-=330800*f;x0-=330800*f;
        while(a<end){
            if(a+3>end){return null;}
            var kind=b[a]-48;var count=b[a+1]*64+b[a+2]-3120;
            a+=3;
            if(kind<1 || kind>9 || count<2 || count>115 || a+6*count>end){return null;}
            var row=new [1+2*count] as Array<Number>;
            row[0]=kind;
            for(var j=1;j<=2*count;j+=2){
                row[j]=y0+(b[a]*4096+b[a+1]*64+b[a+2])*f;
                row[j+1]=x0+(b[a+3]*4096+b[a+4]*64+b[a+5])*f;
                a+=6;
            }
            rows.add(row);
        }
        return rows;
    }

    hidden function decode(block, first, target) {
        var b = block.toUtf8Array() as Array<Number>;
        var sum=hash;
        for (var i=0; i<b.size(); i+=1) {
            var code = b[i];
            if (code<48 || code>111) { return false; }
            sum = (sum*31 + code) % 1000003;
        }
        hash=sum;
        var rows=lines(b,first,target.lat0,target.lon0,1,false) as Array<Array<Number>>?;
        if(rows==null){return false;}
        for(var j=0;j<rows.size();j+=1){target.add(rows[j]);}
        return true;
    }

    hidden function titleOf(text){
        var a=text.toUtf8Array() as Array<Number>;
        var result="";
        for(var i=0;i+2<a.size();i+=3){
            var n=a[i]*4096+a[i+1]*64+a[i+2]-199728;
            if(n>=32 && n<65536){result+=n.toChar().toString();}
        }
        return result;
    }
    // Проходит кадр зданий и возвращает его границы от угла: ymin, ymax, xmin, xmax. Запись описана в Buildings.kt.
    // null — кадр повреждён.
    function walkHouses(b as Array<Number>){
        var i=37;var end=b.size();
        var ymin=9999;var ymax=-9999;var xmin=9999;var xmax=-9999;
        var py=0;var px=0;
        while(i<end){
            var head=b[i]-48;var n=head&31;
            i+=1;
            var count=n;
            if(n==1){
                if(i>=end){return null;}
                count=b[i]-48;i+=1;
                if(count<3 || count>63 || i+count*4>end){return null;}
            }else{
                if(n==2){count=3;}
                if(n==0 || i+(head>=32 ? 0 : 2)+count*2>end){return null;}
            }
            var y=py;var x=px;var ay=0;var ax=0;
            for(var j=0;j<count;j+=1){
                if(n==1 || (j==0 && head<32)){
                    y=(b[i]-48)*64+b[i+1]-48;x=(b[i+2]-48)*64+b[i+3]-48;i+=4;
                }else{
                    y+=b[i]-80;x+=b[i+1]-80;i+=2;
                }
                if(j==0){py=y;px=x;}
                if(j==1){ay=y;ax=x;}
                if(y<ymin){ymin=y;}
                if(y>ymax){ymax=y;}
                if(x<xmin){xmin=x;}
                if(x>xmax){xmax=x;}
            }
            if(n==2){
                y+=py-ay;x+=px-ax;
                if(y<ymin){ymin=y;}
                if(y>ymax){ymax=y;}
                if(x<xmin){xmin=x;}
                if(x>xmax){xmax=x;}
            }
        }
        return ymin<-1 || xmin<-1 || ymax>4096 || xmax>4096 ? null : [ymin,ymax,xmin,xmax] as Array<Number>;
    }
    hidden function atlasFrame(packet,part){
        var b=packet.toUtf8Array() as Array<Number>;
        var stamp=0;
        var sum=hash;
        for(var j=15;j<b.size();j+=1){
            var n=b[j];
            if(n<48 || n>111){return false;}
            sum=(sum*31+n)%1000003;
            stamp=(stamp*131+n)%9999991;
        }
        hash=sum;
        pending.stamps.add(stamp);
        var y=packet.substring(15,23).toNumber()-9000000;
        var x=packet.substring(23,31).toNumber()-18000000;
        var r=packet.substring(31,36).toNumber();
        var kind=packet.substring(36,37);
        var data=packet.substring(37,null);
        if(y.abs()>8500000 || x.abs()>18000000 || r<1){return false;}
        if(part==0){
            if(!kind.equals("C") || r>30000){return false;}
            pending.country=titleOf(data);
            pending.radius=r*1000;
            return true;
        }
        if(kind.equals("A") || kind.equals("R")){
            if(r<500 || r>20000 || data.length()>66){return false;}
            var list=kind.equals("A") ? pending.areas : pending.tracks;
            if(list.size()>=12){return false;}
            list.add([titleOf(data),y,x,r,[]]);
            return true;
        }
        if(kind.equals("N")){
            var pos=0;
            while(pos<data.length()){
                var len=data.substring(pos+17,pos+19).toNumber();
                if(len<3 || len>66 || pos+19+len>data.length() || pending.labels.size()>=160){return false;}
                pending.labels.add([data.substring(pos,pos+8).toNumber()-9000000,
                    data.substring(pos+8,pos+16).toNumber()-18000000,
                    data.substring(pos+16,pos+17).toNumber(),titleOf(data.substring(pos+19,pos+19+len))]);
                pos+=19+len;
            }
            return true;
        }
        if(kind.equals("B")){
            var edge=(r==1 ? walkHouses(b) : null) as Array<Number>?;
            if(edge==null){return false;}
            pending.indexTile(part,[y+edge[0],y+edge[1],x+edge[2],x+edge[3]] as Array<Number>);
            var home=(pending.tiles as Array<Array<Number>>)[pending.tiles.size()-1] as Array<Number>;
            home.add(6);home.add(hash);home.add(350);home.add(stamp);
            return true;
        }
        // E, P, K и M — компактные блоки, D и O — блоки 0.7–0.9.
        // K — сеть дорог страны, M — слой участка для средних масштабов. Старшая цифра множителя M — его уровень.
        var middle=kind.equals("M");
        var network=kind.equals("K");
        var level=0;
        if(middle){
            level=r/1000;r=r%1000;
            if(level<1 || level>3 || r<1){return false;}
        }
        var compact=kind.equals("E") || kind.equals("P") || network || middle;
        var overview=kind.equals("O") || kind.equals("P");
        if(!compact && !overview && !kind.equals("F") && !kind.equals("G") && !kind.equals("D")){return false;}
        var target=new Sheet(y,x,r);
        if((overview || compact) && r>200){return false;}
        var rows=lines(b,37,y,x,overview || compact ? r : 1,compact) as Array<Array<Number>>?;
        if(rows==null){return false;}
        for(var m=0;m<rows.size();m+=1){target.add(rows[m]);}
        if(kind.equals("G")){
            if(pending.tracks.size()==0 || target.paths.size()>0){return false;}
            var group=(pending.tracks as Array<Array>)[pending.tracks.size()-1] as Array;
            for(var i=0;i<target.route.size();i+=1){
                pending.vertices+=(target.route[i].size()-1)/2;
                if(pending.vertices>6000){return false;}
                group[4].add(target.route[i]);
            }
        }else if(target.paths.size()>0){
            pending.indexTile(part,target.boxes);
            var box=(pending.tiles as Array<Array<Number>>)[pending.tiles.size()-1] as Array<Number>;
            box.add(network ? 3 : (middle ? 4 : (overview ? 1 : (kind.equals("F") ? 2 : 0))));
            if(network){pending.layered=true;}
            box.add(hash);
            var ceiling=0;
            for(var q=0;q<target.paths.size();q+=1){
                var k=(target.paths[q] as Array<Number>)[0];
                var lim=k==7 ? 350 : ((k==8 || k==9) ? 2300 : (k==3 ? 5500 : ((k==4 || k==6) ? 10000 : 999999)));
                if(ceiling<lim){ceiling=lim;}
            }
            if(middle){ceiling=level==1 ? 8000 : (level==2 ? 2000 : 1000);}
            box.add(ceiling);box.add(stamp);
        }
        return true;
    }
    function accept(packet, replay) {
        try {
            failure="";
            if (!(packet instanceof String) || packet.length()<40 || packet.length()>757) { return stopTransfer("Неверный формат"); }
            var multi=packet.substring(0,2).equals("T4");
            if(!multi && (packet.length()<49 || packet.length()>756)){return stopTransfer("Неверный формат");}
            var tiled=multi || packet.substring(0,2).equals("T3");
            if(!tiled && !packet.substring(0,2).equals("T2")){return stopTransfer("Неверный формат");}
            var at=tiled ? 15 : 13;
            var id = packet.substring(2,9);
            var part = packet.substring(9,tiled ? 12 : 11).toNumber();
            var size = packet.substring(tiled ? 12 : 11,at).toNumber();
            var meta = packet.substring(at,at+21);
            if (part==null || size==null || size<1 || size>(tiled ? 384 : 32) || part<0 || part>=size) {
                return stopTransfer("Номер части");
            }
            if(!replay && pending!=null && token.equals(id) && total==size){
                // Bluetooth иногда доставляет часть дважды или с опозданием. Принятое при этом не сбрасываем.
                if(part<nextPart){return false;}
                if(part>nextPart){failure="Повторите отправку";return false;}
            }
            if (part==0) {
                nextPart=0;
                total=size;
                token=id;
                header=meta;
                hash=0;
                var lat=meta.substring(0,8).toNumber();
                var lon=meta.substring(8,16).toNumber();
                var radius=meta.substring(16,21).toNumber();
                if (lat==null || lon==null || radius==null || lat<500000 || lat>17500000 ||
                    lon<0 || lon>36000000 || (!multi && (radius<500 || radius>20000))) { return stopTransfer("Вне области"); }
                pending=new Sheet(lat-9000000,lon-18000000,radius);
                pending.tiled=tiled;pending.multi=multi;
                pending.bank=replay && !restoringStage ? slot : (slot==1 ? 2 : 1);
                if(!replay){
                    Application.Storage.deleteValue("partial3");
                    Application.Storage.deleteValue("atlasIndex"+pending.bank);
                }
            }
            // Часть другого набора не повод забыть начатый: телефон переспросит номер.
            if(!replay && (pending==null || !token.equals(id))){failure="Повторите отправку";return false;}
            if (pending==null || tiled!=pending.tiled || part!=nextPart || size!=total || !token.equals(id) || pending.multi!=multi || (!multi && !meta.equals(header))) {
                return stopTransfer("Повторите отправку");
            }
            var bank = slot==1 ? 2 : 1;
            if(multi){
                if(!atlasFrame(packet,part)){return stopTransfer("Ошибка атласа");}
            }else{
            var target=(tiled ? new Sheet(pending.lat0,pending.lon0,pending.radius) : pending) as Sheet;
            if (!decode(packet.substring(part==0 ? at : at+21,null),part==0 ? 21 : 0,target)) {
                return stopTransfer("Ошибка линий");
            }
            if(tiled){
                for(var t=0;t<target.route.size();t+=1){
                    pending.vertices+=(target.route[t].size()-1)/2;
                    if(pending.vertices>2550 || pending.route.size()>=120){return stopTransfer("GPX слишком велик");}
                    pending.add(target.route[t]);
                }
                if(target.paths.size()>0){pending.indexTile(part,target.boxes);}
            }
            }
            if (!replay) { Application.Storage.setValue(key(bank,part),packet); }
            nextPart+=1;
            notice = "Карта " + nextPart + "/" + total;
            if (nextPart<total) {
                if(tiled && !replay){Application.Storage.setValue("partial3",[bank,nextPart]);}
                return false;
            }
            if (!hash.format("%07d").equals(token)) { return stopTransfer("Ошибка суммы"); }
            if (!replay) {
                if(multi){cacheIndex(bank);}
                Application.Storage.setValue("active2",bank);
                slot=bank;
                try{Application.Storage.deleteValue("partial3");}catch(ignored){}
            }
            if(multi && pending.tracks.size()>0){pending.route=((pending.tracks as Array<Array>)[0] as Array)[4];}
            saved=pending;
            visible=saved;
            version=token;
            stopTransfer("");
            return true;
        } catch(e) {
            return stopTransfer("Ошибка хранения");
        }
    }

    function readTile(sheet,index){
        try{
            var packet=Application.Storage.getValue(key(sheet.bank,index));
            if(packet!=null){
                var y=sheet.lat0;var x=sheet.lon0;var f=1;var compact=false;
                if(sheet.multi){
                    y=packet.substring(15,23).toNumber()-9000000;
                    x=packet.substring(23,31).toNumber()-18000000;
                    var kind=packet.substring(36,37);
                    // Здания разбираются при рисовании: байты занимают в памяти в несколько раз меньше готовых линий.
                    if(kind.equals("B")){
                        return [StringUtil.convertEncodedString(packet,{
                            :fromRepresentation=>StringUtil.REPRESENTATION_STRING_PLAIN_TEXT,
                            :toRepresentation=>StringUtil.REPRESENTATION_BYTE_ARRAY}),y,x];
                    }
                    compact=kind.equals("E") || kind.equals("P") || kind.equals("K") || kind.equals("M");
                    if(compact || kind.equals("O")){f=packet.substring(31,36).toNumber()%1000;}
                }
                var rows=lines(packet.toUtf8Array() as Array<Number>,sheet.multi ? 37 : 36,y,x,f,compact) as Array<Array<Number>>?;
                if(rows!=null){
                    if(sheet.multi){return rows;}
                    // В T3 линии GPX лежат вместе с картой и уже находятся в памяти.
                    var map=[] as Array<Array<Number>>;
                    for(var i=0;i<rows.size();i+=1){if(rows[i][0]!=5){map.add(rows[i]);}}
                    return map;
                }
            }
        }catch(e){}
        notice="Ошибка чтения";
        return [];
    }

    // Объём последнего блока. Короткие блоки можно восстанавливать по нескольку за вызов.
    var weight=0;
    function restoreStep() {
        try {
            var bank=restoringStage ? (slot==1 ? 2 : 1) : slot;
            if(!restoringStage && tileIndex!=null && pending!=null && pending.multi){
                var boxes=tileIndex as Array<Array<Number>>;
                while(indexAt<boxes.size() && boxes[indexAt][0]==nextPart && nextPart<total-1){
                    if(boxes[indexAt][5]==3){pending.layered=true;}
                    pending.tiles.add(boxes[indexAt]);pending.stamps.add(boxes[indexAt][8]);hash=boxes[indexAt][6];
                    indexAt+=1;nextPart+=1;skipped+=1;
                }
            }
            var packet=Application.Storage.getValue(key(bank,nextPart));
            if (packet==null) { stopTransfer("Неполная карта"); restoring=false;return true; }
            weight=packet.length();
            if (accept(packet,true)) {
                if(!restoringStage && staged>0){restoringStage=true;return false;}
                restoring=false;return true;
            }
            if(restoringStage && nextPart==staged){notice="";restoring=false;return true;}
            if(pending==null){restoring=false;return true;}
            return false;
        } catch(e) { stopTransfer("Ошибка чтения");restoring=false; return true; }
    }
}

// Для каждой линии храним границы в целочисленных координатах. Отсечение до проекции.
class Sheet {
    var stamps as Array<Number> = [];
    var tiled=false;
    var multi=false;
    // Набор 0.11: есть сеть дорог страны и средний слой участков.
    var layered=false;
    var country="";
    var areas as Array<Array> = [];
    var tracks as Array<Array> = [];
    var labels as Array<Array> = [];
    var bank=0;
    var vertices=0;
    var tiles as Array<Array<Number>> = [];
    function indexTile(part,b as Array<Number>){
        var a=[part,b[0],b[1],b[2],b[3]];
        for(var i=4;i<b.size();i+=4){
            for(var k=0;k<4;k+=2){
                if(b[i+k]<a[k+1]){a[k+1]=b[i+k];}
                if(b[i+k+1]>a[k+2]){a[k+2]=b[i+k+1];}
            }
        }
        tiles.add(a);
    }
    var lat0;
    var lon0;
    var radius;
    var paths as Array<Array<Number>> = [];
    var boxes as Array<Number> = [];
    var route as Array<Array<Number>> = [];

    function initialize(lat,lon,r) {
        lat0=lat; lon0=lon; radius=r;
    }

    function add(row as Array<Number>) {
        if (row[0]==5) { route.add(row); return; }
        var ymin=row[1]; var ymax=ymin; var xmin=row[2]; var xmax=xmin;
        for(var i=3;i<row.size();i+=2) {
            var y=row[i]; var x=row[i+1];
            if (y<ymin) { ymin=y; }
            if (y>ymax) { ymax=y; }
            if (x<xmin) { xmin=x; }
            if (x>xmax) { xmax=x; }
        }
        boxes.add(ymin); boxes.add(ymax); boxes.add(xmin); boxes.add(xmax);
        paths.add(row);
    }
}
