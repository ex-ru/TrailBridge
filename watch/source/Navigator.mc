import Toybox.Lang;
import Toybox.Math;

// Длины в метрах. Разрывы GPX не создают виртуальных отрезков.
class TrailNav {
    var total=0.0;
    var progress=0.0;
    var remaining=0.0;
    var toStart=0.0;
    var deviation=0.0;
    var offRoute=false;
    var finished=false;
    var heading=null;
    var history=[];
    var startY;
    var startX;
    hidden var lines as Array<Array<Number>>;
    hidden var lengths as Array<Array<Float>> = [];
    hidden var east;
    hidden var rev;
    hidden var lastY=null;
    hidden var lastX;
    hidden var arrival=0;
    hidden var lastAlong=null;

    function initialize(route as Array<Array<Number>>,reverse as Boolean,origin as Number) {
        east=1.11195*Math.cos(origin*0.0000001745329252);
        lines=route;
        rev=reverse;
        for(var s=0;s<lines.size();s+=1){
            var p=lines[s];
            if(s==0 || reverse){
                var j=reverse ? p.size()-2 : 1;
                startY=p[j];startX=p[j+1];
            }
            var run=[];
            for(var i=3;i<p.size();i+=2){
                var dx=(p[i+1]-p[i-1])*east;
                var dy=(p[i]-p[i-2])*1.11195;
                total+=Math.sqrt(dx*dx+dy*dy);
                run.add(total);
            }
            lengths.add(run);
        }
        remaining=total;
    }
    function gap(){lastY=null;}
    function update(y as Number,x as Number) {
        if(lastY!=null){
            var mx=(x-lastX)*east;var my=(y-lastY)*1.11195;
            if(mx*mx+my*my>=16){
                heading=Math.atan2(mx,my);
                history.add([10,lastY,lastX,y,x]);
                if(history.size()>300){history=history.slice(1,null);}
                lastY=y;lastX=x;
            }
        }else{lastY=y;lastX=x;}
        if(total<0.1){return;}
        var sx=(x-startX)*east;var sy=(y-startY)*1.11195;
        toStart=Math.sqrt(sx*sx+sy*sy);
        var best=1.0e20;var along=0.0;var base=0.0;var bearing=0.0;
        var nearest=1.0e20;
        for(var s=0;s<lines.size();s+=1){
            var p=lines[s] as Array<Number>;
            var lens=lengths[s];
            for(var i=3;i<p.size();i+=2){
                var end=lens[(i-3)/2];var len=end-base;
                var before=base;base=end;
                if(len<0.1){continue;}
                var px=(x-p[i-1])*east;var py=(y-p[i-2])*1.11195;
                var dx=(p[i+1]-p[i-1])*east;var dy=(p[i]-p[i-2])*1.11195;
                var f=(px*dx+py*dy)/(len*len);
                if(f<0){f=0.0;}else if(f>1){f=1.0;}
                var ex=px-f*dx;var ey=py-f*dy;
                var dist=ex*ex+ey*ey;
                var at=before+len*f;
                if(rev){at=total-at;}
                var jump=(at-(lastAlong==null ? 0.0 : lastAlong)).abs();
                var score=dist+(jump>100 ? 100.0 : jump*0.1);
                // У кольцевого маршрута финиш совпадает со стартом.
                if(toStart<=20 && at>total*0.85 && (lastAlong==null || lastAlong<total*0.5)){score+=900.0;}
                if(toStart<=20 && at<total*0.15 && lastAlong!=null && lastAlong>total*0.65){score+=900.0;}
                if(score<best){
                    nearest=dist;best=score;along=at;
                    bearing=rev ? Math.atan2(-dx,-dy) : Math.atan2(dx,dy);
                }
            }
        }
        deviation=Math.sqrt(nearest);
        if(heading==null){heading=bearing;}
        if(deviation>35){offRoute=true;}else if(deviation<18){offRoute=false;}
        if(!offRoute){lastAlong=along;progress=along;remaining=total-along;}
        if(remaining<15 && deviation<20 && progress>total*0.85){
            arrival+=1;if(arrival>=3){finished=true;}
        }else{arrival=0;}
    }
}
