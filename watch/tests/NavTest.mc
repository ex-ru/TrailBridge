import Toybox.Lang;
import Toybox.Test;

(:test)
function testNavigation(logger as Test.Logger) as Boolean {
    var route=[[5,3500000,3300000,3500000,3310000,3500000,3320000]] as Array<Array<Number>>;
    var nav=new TrailNav(route,false,3500000);
    Test.assert(nav.total>18190 && nav.total<18250);
    nav.update(3500000,3300000);
    Test.assert(nav.toStart<1 && nav.progress<1);
    nav.update(3500000,3310000);
    Test.assert(nav.progress>100 && nav.remaining>100);
    nav.update(3500000,3310000);
    nav.update(3500000,3310000);
    nav.update(3500000,3310000);
    nav.update(3500000,3320000);
    nav.update(3500000,3320000);
    nav.update(3500000,3320000);
    Test.assert(nav.finished);

    var away=new TrailNav(route,false,3500000);
    away.update(3500000,3300000);
    away.update(3501000,3305000);
    Test.assert(away.offRoute && away.deviation>35);
    away.update(3500001,3305000);
    Test.assert(!away.offRoute);

    var back=new TrailNav(route,true,3500000);
    back.update(3500000,3320000);
    Test.assert(back.toStart<1 && back.heading!=null);
    back.update(3500000,3310000);
    Test.assert(back.progress>100);

    var split=[[5,3500000,3300000,3500000,3310000],[5,3500000,3315000,3500000,3320000]] as Array<Array<Number>>;
    var separated=new TrailNav(split,false,3500000);
    Test.assert(separated.total>13600 && separated.total<13700);
    var loop=[[5,3500000,3300000,3500500,3300000,3500500,3300500,3500000,3300500,3500000,3300000]] as Array<Array<Number>>;
    var ring=new TrailNav(loop,false,3500000);
    for(var i=0;i<4;i+=1){ring.update(3500000,3300018);}
    Test.assert(!ring.finished && ring.progress<25);
    ring.update(3500500,3300000);
    ring.update(3500500,3300500);
    ring.update(3500000,3300500);
    for(var j=0;j<3;j+=1){ring.update(3500000,3300000);}
    Test.assert(ring.finished);
    logger.debug("navigation geometry and progress passed");
    return true;
}
