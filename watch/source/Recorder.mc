import Toybox.Activity;
import Toybox.ActivityRecording;
import Toybox.Lang;
import Toybox.Time;


// Управляет только FIT-сессией. GPS и отрисовкой управляет TrailBridge.
class TrailRecorder {
    var session = null;
    var active = false;
    var paused = false;
    var mode = 4;
    var error = "";
    hidden var startedAt = null;
    hidden var pausedAt = null;
    hidden var pausedTotal = 0;


    function initialize() {}

    hidden function report(message) {
        error = message;
        return false;
    }


    function seconds() {
        if (startedAt == null) { return 0; }
        var now = paused && pausedAt != null ? pausedAt : Time.now();
        var elapsed = now.value() - startedAt.value() - pausedTotal;
        return elapsed < 0 ? 0 : elapsed;
    }

    function begin(activityMode) {
        error = "";
        if (active || session != null) { return report("Запись уже запущена"); }
        if (activityMode == null || activityMode < 0 || activityMode > 4) {
            return report("Неизвестный тип активности");
        }
        if (activityMode == 4) {
            mode = activityMode;
            return true;
        }
        try {
            var sport = Activity.SPORT_HIKING;
            var sub = Activity.SUB_SPORT_GENERIC;
            if (activityMode == 1) { sport = Activity.SPORT_WALKING; }
            else if (activityMode == 2) { sport = Activity.SPORT_RUNNING; }
            else if (activityMode == 3) { sport = Activity.SPORT_CYCLING; }
            var candidate = ActivityRecording.createSession({
                :name => "TrailBridge",
                :sport => sport,
                :subSport => sub
            });

            if (!candidate.start()) { return report("Garmin не запустил запись"); }
            session = candidate;
            mode = activityMode;
            active = true;
            paused = false;
            startedAt = Time.now();
            pausedAt = null;
            pausedTotal = 0;
            error = "";
            return true;
        } catch (e) {
            session = null;
            active = false;
            paused = false;
            return report("Ошибка запуска записи");
        }
    }

    function pause() {
        error = "";
        if (!active || paused || session == null) {
            return report("Запись не запущена или уже на паузе");
        }
        try {
            if (!session.stop()) { return report("Garmin не поставил запись на паузу"); }
            paused = true;
            pausedAt = Time.now();
            return true;
        } catch (e) {
            return report("Ошибка паузы записи");
        }
    }

    function resume() {
        error = "";
        if (!active || !paused || session == null) {
            return report("Запись не на паузе");
        }
        try {
            if (!session.start()) { return report("Garmin не продолжил запись"); }
            if (pausedAt != null) {
                var elapsed = Time.now().value() - pausedAt.value();
                if (elapsed > 0) { pausedTotal += elapsed; }
            }
            pausedAt = null;
            paused = false;
            return true;
        } catch (e) {
            return report("Ошибка продолжения записи");
        }
    }

    function save(){return finish(true);}
    function discard(){return finish(false);}
    hidden function finish(keep) {
        error="";
        if(!active || session==null){return report("Нет записи");}
        try{
            if(!paused && !pause()){return false;}
            if(!(keep ? session.save() : session.discard())){return report("Повторите завершение");}
            active=false;paused=false;session=null;startedAt=null;pausedAt=null;
            return true;
        }catch(e){return report("Ошибка завершения");}
    }
    function shutdown(saveActive) {
        if (!active || session == null) { return true; }
        return saveActive ? save() : discard();
    }
}
