package de.feldaufmass.pro;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;

/** Starts lightweight diagnostics at process launch. Does not start a
 * camera, microphone, neural model, network request or background service. */
public final class FeldaufmassApplication extends Application {
    private static volatile FeldaufmassApplication instance;
    private static final String KEY="eventsV1", SPATIAL_KEY="spatialSummaryV1";
    private AiSpatialSummary spatialSummary=new AiSpatialSummary();
    private long diagnosticGeneration;
    private SharedPreferences prefs;
    private volatile AiDiagnosticHistory history;
    private int startedActivities;
    private volatile boolean foreground;
    @Override public void onCreate(){
        super.onCreate();
        try{
            prefs=getSharedPreferences("ai_diagnostics",MODE_PRIVATE);
            history=AiDiagnosticHistory.decode(prefs.getString(KEY,null));
            spatialSummary=AiSpatialSummary.decode(prefs.getString(SPATIAL_KEY,null));
            instance=this;
            record(AiDiagnosticHistory.Event.APP_START);
            registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks(){
                @Override public void onActivityCreated(Activity a,Bundle b){}
                @Override public void onActivityStarted(Activity a){startedActivities++;foreground=true;}
                @Override public void onActivityResumed(Activity a){lifecycle(a,true);}
                @Override public void onActivityPaused(Activity a){lifecycle(a,false);}
                @Override public void onActivityStopped(Activity a){startedActivities=Math.max(0,startedActivities-1);foreground=startedActivities>0;}
                @Override public void onActivitySaveInstanceState(Activity a,Bundle b){}
                @Override public void onActivityDestroyed(Activity a){}
            });
            Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
            if(previous!=null)Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
                try{
                    // Best effort only; keep the platform's fatal-error handler.
                    // An abrupt process kill can prevent persistence.
                    record(AiDiagnosticHistory.Event.UNCAUGHT_EXCEPTION);
                }catch(Throwable ignored){}
                finally{previous.uncaughtException(thread,error);}
            });
        }catch(RuntimeException ignored){instance=null;}
        AiLearningJob.schedule(this);
    }
    static boolean isForeground(){FeldaufmassApplication a=instance;return a==null||a.foreground;}
    private static void lifecycle(Activity a,boolean resumed){
        if(a instanceof MainActivity)record(resumed?AiDiagnosticHistory.Event.MAIN_RESUME:AiDiagnosticHistory.Event.MAIN_PAUSE);
        else if(a instanceof ArMeasureActivity)record(resumed?AiDiagnosticHistory.Event.AR_RESUME:AiDiagnosticHistory.Event.AR_PAUSE);
    }
    static void record(AiDiagnosticHistory.Event event){
        FeldaufmassApplication a=instance;if(a==null)return;
        try{a.append(event);}catch(RuntimeException ignored){}
    }
    private synchronized void append(AiDiagnosticHistory.Event event){
        history.record(System.currentTimeMillis(),event);
        prefs.edit().putString(KEY,history.encode()).apply();
    }
    static long diagnosticGeneration(){
        FeldaufmassApplication a=instance;if(a==null)return -1;
        synchronized(a){return a.diagnosticGeneration;}
    }
    static void collectSpatial(ArSpatialDiagnostics source){
        FeldaufmassApplication a=instance;if(a==null||source==null)return;
        synchronized(a){
            java.util.Map<ArSpatialDiagnostics.Event,Long> delta=source.drain(a.diagnosticGeneration);
            if(delta.isEmpty())return;
            a.spatialSummary.merge(delta);
            try{a.prefs.edit().putString(SPATIAL_KEY,a.spatialSummary.encode()).apply();}
            catch(RuntimeException ignored){/* in-memory summary remains available */}
        }
    }
    static String diagnosticReport(){
        FeldaufmassApplication a=instance;
        if(a==null)return "Diagnose nicht verfügbar";
        synchronized(a){return a.history.report()+"\n"+a.spatialSummary.report()+"\n"+AiLearningJob.report(a);}
    }
    static void clearDiagnostics(){
        FeldaufmassApplication a=instance;if(a==null)return;
        synchronized(a){a.history=new AiDiagnosticHistory();a.spatialSummary=new AiSpatialSummary();a.diagnosticGeneration++;
            a.prefs.edit().remove(KEY).remove(SPATIAL_KEY).apply();}
    }
}
