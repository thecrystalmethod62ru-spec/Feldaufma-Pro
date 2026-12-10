package de.feldaufmass.pro;

import android.content.Context;
import com.google.ar.core.Pose;
import java.util.concurrent.*;

/** Serial ownership of the capture engine. Only the idle render thread
 * collects live ARCore data; the worker owns it during disk operations. */
final class LocalReferenceAsyncCapture implements AutoCloseable {
    static final class Result {
        final LocalReferenceRecovery.ReferenceStats stats;
        final Pose position;
        final boolean checkpoint,rejected,captured,sparse;
        final int views,landmarks;
        final String diagnostic;
        final Exception error;
        final long elapsedMs;
        Result(LocalReferenceRecovery.ReferenceStats stats,Pose position,boolean checkpoint,
               boolean rejected,String diagnostic,Exception error,long elapsedMs){
            this(stats,position,checkpoint,rejected,diagnostic,error,elapsedMs,false,false,0,0);
        }
        Result(LocalReferenceRecovery.ReferenceStats stats,Pose position,boolean checkpoint,
               boolean rejected,String diagnostic,Exception error,long elapsedMs,boolean captured,boolean sparse,int views,int landmarks){
            this.stats=stats;this.position=position;this.checkpoint=checkpoint;this.rejected=rejected;
            this.diagnostic=diagnostic;this.error=error;this.elapsedMs=elapsedMs;
            this.captured=captured;this.sparse=sparse;this.views=views;this.landmarks=landmarks;
        }
    }
    private final LocalReferenceRecovery recovery;
    private final LocalReferencePerformance performance;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"OpenCV-Capture");t.setPriority(Thread.NORM_PRIORITY-1);return t;
    });
    private Future<Result> running;
    private boolean closed;
    private final java.util.concurrent.atomic.AtomicBoolean trimRequested=new java.util.concurrent.atomic.AtomicBoolean();
    void requestMemoryTrim(){trimRequested.set(true);}
    private void trimIfRequested(){if(trimRequested.getAndSet(false))recovery.trimOptionalMemory();}
    private volatile long captureEpoch;
    synchronized void invalidateCapture(){
        captureEpoch++;
        if(closed)return;
        // Serialize cleanup after any in-flight checkpoint. A partial batch
        // from the old tracking session cannot seed the next one.
        if(running==null){recovery.cancelCapture();return;}
        running=executor.submit(()->{
            recovery.cancelCapture();
            return new Result(null,null,false,false,"",null,0);
        });
    }
    LocalReferenceAsyncCapture(Context context,String project){this(context,project,new LocalReferencePerformance());}
    LocalReferenceAsyncCapture(Context context,String project,LocalReferencePerformance performance){
        this.performance=performance;
        recovery=new LocalReferenceRecovery(context.getApplicationContext(),project);
    }
    synchronized LocalReferenceRecovery idle(){
        return !closed&&running==null?recovery:null;
    }
    synchronized boolean busy(){return running!=null&&!running.isDone();}
    synchronized Result poll() throws Exception {
        if(running==null||!running.isDone())return null;
        Future<Result> done=running;running=null;return done.get();
    }
    private Result perform(Pose position,boolean save,boolean discard){
        long start=android.os.SystemClock.elapsedRealtime();
        LocalReferenceRecovery.ReferenceStats stats=null;Exception error=null;
        boolean checkpoint=false,rejected=false;String diagnostic="";
        try{
            trimIfRequested();
            if(save&&recovery.readyCheckpoint()){
                checkpoint=true;
                long began=android.os.SystemClock.elapsedRealtime();boolean ok=false;
                try{
                    recovery.checkpoint();
                    rejected=recovery.extensionRejected;diagnostic=recovery.captureDiagnostic();ok=!rejected;
                }finally{
                    performance.record(LocalReferencePerformance.Stage.CHECKPOINT,android.os.SystemClock.elapsedRealtime()-began,ok);
                    String detail=recovery.checkpointDiagnostic();
                    performance.checkpointDetail(detail.isEmpty()?"Checkpoint ohne Ergebnis (Speicher-/Sitzungsfehler möglich)":detail,
                            recovery.views(),recovery.landmarks());
                }
            }
            if(position!=null){
                long began=android.os.SystemClock.elapsedRealtime();boolean ok=false;
                try{stats=recovery.savedReferenceStats(position);performance.landmarks(stats.landmarks);ok=true;}
                finally{performance.record(LocalReferencePerformance.Stage.QUALITY,android.os.SystemClock.elapsedRealtime()-began,ok);}
            }
        }catch(Exception e){
            error=e;
            android.util.Log.w("OpenCV-Capture",discard?"Final checkpoint failed":"Reference operation failed",e);
        }finally{if(discard)recovery.cancelCapture();}
        return new Result(stats,position,checkpoint,rejected,diagnostic,error,
            android.os.SystemClock.elapsedRealtime()-start);
    }
    synchronized boolean submit(Pose position,boolean save){
        if(closed||running!=null)return false;
        Pose snapshot=position==null?null:new Pose(position.getTranslation(),position.getRotationQuaternion());
        running=executor.submit(()->perform(snapshot,save,false));return true;
    }
    synchronized boolean submitFrame(LocalReferenceRecovery.CaptureFrame frame,int minViews,int minLandmarks){
        if(closed||running!=null||frame==null)return false;
        long epoch=captureEpoch;
        running=executor.submit(()->{
            long start=android.os.SystemClock.elapsedRealtime();
            try{
                trimIfRequested();
                int outcome=0;
                try{outcome=recovery.collectSnapshot(frame,()->epoch==captureEpoch);}
                finally{performance.record(LocalReferencePerformance.Stage.CAPTURE,android.os.SystemClock.elapsedRealtime()-start,outcome>0&&epoch==captureEpoch);}
                if(epoch!=captureEpoch){recovery.cancelCapture();return new Result(null,null,false,false,"",null,0);}
                if(outcome>0&&recovery.readyCheckpoint(minViews,minLandmarks))
                    return perform(frame.position,true,false);
                return new Result(null,frame.position,false,false,recovery.captureDiagnostic(),null,
                    android.os.SystemClock.elapsedRealtime()-start,outcome>0,outcome<0,recovery.views(),recovery.landmarks());
            }catch(Exception e){return new Result(null,frame.position,false,false,"",e,android.os.SystemClock.elapsedRealtime()-start);}
        });
        return true;
    }
    // Called after GLSurfaceView has paused. Queue a final valid checkpoint
    // after any existing job, and never wait for disk I/O on the UI thread.
    synchronized void pause(boolean save){pause(save,false);}
    synchronized void pause(boolean save,boolean retainIncomplete){
        if(closed)return;
        // Retention is only for a temporarily paused activity with the same
        // session; the caller must revalidate the workspace before reuse.
        running=executor.submit(()->perform(null,save,!save||!retainIncomplete));
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        executor.execute(recovery::close);executor.shutdown();
    }
}
