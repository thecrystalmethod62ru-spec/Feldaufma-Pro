package de.feldaufmass.pro;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, read-only experience maintenance. Observational data is never
 * used to change production matching thresholds or project geometry. */
public final class AiLearningJob extends JobService {
    private static final int ID=81723;
    private static final int MAX_PROJECTS=64;
    private static final String PREF="ai_learning_maintenance";
    private static final long PERIOD=24*60*60*1000L;
    private final Handler main=new Handler(Looper.getMainLooper());
    private AtomicBoolean active;
    static void schedule(Context context){
        try{
            JobScheduler scheduler=context.getSystemService(JobScheduler.class);
            if(scheduler==null||scheduler.getPendingJob(ID)!=null)return;
            JobInfo info=new JobInfo.Builder(ID,new ComponentName(context,AiLearningJob.class))
                .setPeriodic(PERIOD).setRequiresCharging(true).setRequiresDeviceIdle(true)
                .setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build();
            scheduler.schedule(info);
        }catch(RuntimeException ignored){}
    }
    private boolean mayRun(AtomicBoolean stop){
        if(stop.get()||FeldaufmassApplication.isForeground())return false;
        PowerManager power=getSystemService(PowerManager.class);
        return power!=null&&!power.isInteractive();
    }
    @Override public boolean onStartJob(JobParameters params){
        if(FeldaufmassApplication.isForeground())return false;
        AtomicBoolean stop=new AtomicBoolean();
        active=stop;
        new Thread(()->{
            boolean retry=false;
            try{
                if(!mayRun(stop))retry=true;
                else{
                    SharedPreferences prefs=getSharedPreferences(PREF,MODE_PRIVATE);
                    ArrayList<String> ids=new ArrayList<>(new HashSet<>(getSharedPreferences("project_registry",MODE_PRIVATE)
                        .getStringSet("ids",Collections.emptySet())));
                    ids.remove("legacy");Collections.sort(ids);ids.add(0,"legacy");
                    // Round-robin bounded batches, so a large registry does not
                    // starve older projects; no IDs are included in the report.
                    int start=Math.floorMod(prefs.getInt("cursor",0),ids.size());
                    int visited=0,withData=0;
                    long attempts=0;
                    for(int i=0;i<Math.min(MAX_PROJECTS,ids.size());i++){
                        if(!mayRun(stop)){retry=true;break;}
                        String id=ids.get((start+i)%ids.size());
                        long n=new ArDraftStore(this,id).loadTrainingDataset().total();
                        if(n>0){withData++;attempts+=n;}visited++;
                    }
                    if(!retry&&mayRun(stop)){
                        final int v=visited, data=withData, next=(start+visited)%ids.size(), total=ids.size();
                        final long n=attempts;
                        main.post(()->{
                            if(active!=stop||stop.get())return;
                            if(!mayRun(stop)){active=null;jobFinished(params,true);return;}
                            prefs.edit().putInt("cursor",next).putLong("last",System.currentTimeMillis())
                                .putInt("visited",v).putInt("withData",data).putInt("total",total)
                                .putLong("attempts",n).apply();
                            FeldaufmassApplication.record(AiDiagnosticHistory.Event.LEARNING_MAINTENANCE_COMPLETED);
                            active=null;jobFinished(params,false);
                        });
                        return;
                    }
                    retry=true;
                }
            }catch(RuntimeException failure){
                FeldaufmassApplication.record(AiDiagnosticHistory.Event.LEARNING_MAINTENANCE_FAILED);
                retry=true;
            }
            final boolean again=retry;
            main.post(()->{
                if(active!=stop||stop.get())return;
                active=null;jobFinished(params,again);
            });
        },"ai-learning-maintenance").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        if(active!=null){active.set(true);active=null;}
        return true;
    }
    static String report(Context context){
        SharedPreferences p=context.getSharedPreferences(PREF,MODE_PRIVATE);
        long last=p.getLong("last",0);
        if(last<=0)return "Automatische Lernwartung: noch nicht ausgeführt (Laden + Leerlauf).";
        return "Automatische Lernwartung · letzter Lauf: "+new java.util.Date(last)
            +"\nGeprüfte Projekte im letzten Durchlauf: "+p.getInt("visited",0)+"/"+p.getInt("total",0)
            +" · mit Lerndaten: "+p.getInt("withData",0)
            +"\nErfasste kumulative Suchversuche in dieser Stichprobe: "+p.getLong("attempts",0)
            +"\nNur Statistikprüfung; keine Modell- oder Parameteränderung.";
    }
}
