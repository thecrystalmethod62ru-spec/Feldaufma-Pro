package de.feldaufmass.pro;

import android.content.Context;
import com.google.ar.core.Pose;
import java.util.concurrent.*;

/** One in-flight visual search. No live ARCore resources are shared with
 * the worker, and only the render thread may apply an accepted pose. */
final class LocalReferenceAsyncRecovery implements AutoCloseable {
    static final class Result {
        final long epoch,timestamp,mapRevision;
        final int generation;
        final Pose camera;
        final LocalReferenceRecovery.Estimate estimate;
        final Exception error;
        final long elapsedMs;
        final int features,matches;
        final boolean clustered,advancedGlobal;
        final String imageHint;
        final ArRecoveryStrategy.Cause failure;
        final ArLearningHistory.Method learningMethod;
        Result(long epoch,int generation,long timestamp,Pose camera,
               LocalReferenceRecovery.Estimate estimate,Exception error,long elapsedMs,long mapRevision,
               int features,int matches,boolean clustered){
            this(epoch,generation,timestamp,camera,estimate,error,elapsedMs,mapRevision,features,matches,clustered,ArLearningHistory.Method.UNKNOWN);
        }
        Result(long epoch,int generation,long timestamp,Pose camera,LocalReferenceRecovery.Estimate estimate,Exception error,long elapsedMs,long mapRevision,int features,int matches,boolean clustered,ArLearningHistory.Method learningMethod){
            this(epoch,generation,timestamp,camera,estimate,error,elapsedMs,mapRevision,features,matches,clustered,learningMethod,"");
        }
        Result(long epoch,int generation,long timestamp,Pose camera,LocalReferenceRecovery.Estimate estimate,Exception error,long elapsedMs,long mapRevision,int features,int matches,boolean clustered,ArLearningHistory.Method learningMethod,String imageHint){
            this(epoch,generation,timestamp,camera,estimate,error,elapsedMs,mapRevision,features,matches,clustered,learningMethod,imageHint,ArRecoveryStrategy.Cause.UNKNOWN);
        }
        Result(long epoch,int generation,long timestamp,Pose camera,LocalReferenceRecovery.Estimate estimate,Exception error,long elapsedMs,long mapRevision,int features,int matches,boolean clustered,ArLearningHistory.Method learningMethod,String imageHint,ArRecoveryStrategy.Cause failure){
            this(epoch,generation,timestamp,camera,estimate,error,elapsedMs,mapRevision,features,matches,clustered,learningMethod,imageHint,failure,false);
        }
        Result(long epoch,int generation,long timestamp,Pose camera,LocalReferenceRecovery.Estimate estimate,Exception error,long elapsedMs,long mapRevision,int features,int matches,boolean clustered,ArLearningHistory.Method learningMethod,String imageHint,ArRecoveryStrategy.Cause failure,boolean advancedGlobal){
            this.advancedGlobal=advancedGlobal;
            this.failure=failure==null?ArRecoveryStrategy.Cause.UNKNOWN:failure;
            this.imageHint=imageHint==null?"":imageHint;
            this.epoch=epoch;this.generation=generation;this.timestamp=timestamp;this.mapRevision=mapRevision;
            this.camera=camera;this.estimate=estimate;this.error=error;this.elapsedMs=elapsedMs;
            this.features=features;this.matches=matches;this.clustered=clustered;this.learningMethod=learningMethod;
        }
    }
    private final Context context;
    private final String project;
    private final LocalReferencePerformance performance;
    private final boolean compareSearch;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"OpenCV-Recovery");
        t.setPriority(Thread.NORM_PRIORITY-1);return t;
    });
    private Future<Result> running;
    private volatile long epoch;
    private volatile boolean closed;
    private final java.util.concurrent.atomic.AtomicBoolean trimRequested=new java.util.concurrent.atomic.AtomicBoolean();
    // Queue optional cleanup even when no further camera frames arrive.
    // Keep the search Future intact and coalesce repeated pressure signals.
    synchronized void requestMemoryTrim(){
        if(closed||!trimRequested.compareAndSet(false,true))return;
        executor.execute(()->{
            try{
                if(!closed&&recovery!=null)recovery.trimOptionalMemory();
            }catch(RuntimeException e){
                android.util.Log.w("OpenCV-Recovery","Optional memory trim failed",e);
            }finally{trimRequested.set(false);}
        });
    }
    // Access exclusively on the executor.
    private LocalReferenceRecovery recovery;
    private long workerEpoch=-1;
    private volatile boolean recordingAlignment;
    LocalReferenceAsyncRecovery(Context context,String project){this(context,project,new LocalReferencePerformance());}
    LocalReferenceAsyncRecovery(Context context,String project,LocalReferencePerformance performance){
        this(context,project,performance,true);
    }
    LocalReferenceAsyncRecovery(Context context,String project,LocalReferencePerformance performance,boolean compareSearch){
        this.context=context.getApplicationContext();this.project=project;this.performance=performance;this.compareSearch=compareSearch;
    }
    private void ensureRecovery(){
        if(recovery==null){recovery=new LocalReferenceRecovery(context,project);if(compareSearch){recovery.enableSearchComparison(performance);recovery.enablePhotoContinuity();}}
    }
    synchronized void traceAction(boolean start,java.util.function.Consumer<java.io.File> done,
                                  java.util.function.Consumer<Exception> failed){
        if(closed){failed.accept(new IllegalStateException("AR-Sitzung geschlossen"));return;}
        executor.execute(()->{
            try{
                if(closed)throw new IllegalStateException("AR-Sitzung geschlossen");
                ensureRecovery();
                LocalReferenceTrace trace=recovery.trace();
                if(start)trace.start();else trace.stop();
                recordingAlignment=start;
                done.accept(trace.file());
            }catch(Exception e){failed.accept(e);}
        });
    }
    synchronized void recordAlignment(Result result,java.util.List<float[]> points,int count,int required,double shift,String diagnostic,boolean verified,boolean applied,String recoveryTrigger,String anchorDiagnostic){
        if(closed||!recordingAlignment)return;
        // The GL thread owns this freshly allocated geometry list; copy its
        // coordinates before handing them to the trace worker.
        java.util.ArrayList<float[]> snapshot=new java.util.ArrayList<>(points.size());
        for(float[] p:points)snapshot.add(p.clone());
        executor.execute(()->{
            if(recovery!=null)recovery.trace().productionAlignment(result.timestamp,result.generation,result.mapRevision,
                snapshot,count,required,shift,diagnostic,verified,applied,recoveryTrigger,anchorDiagnostic);
        });
    }
    boolean recordingWorkspace(){return recordingAlignment&&!closed;}
    synchronized void recordWorkspace(Result result,int anchor,Pose raw,Pose independent,float[][] points){
        if(!recordingWorkspace())return;
        executor.execute(()->recovery.trace().workspace(result.timestamp,result.generation,result.mapRevision,
                anchor,raw,independent,points));
    }
    // The render thread calls this only after a successful metric registration.
    // Persist the coarse cell on the existing worker, never on the GL thread.
    synchronized void rememberVerifiedRecovery(float[] center,boolean difficult,long revision){
        if(closed||center==null||center.length!=3)return;
        double[] copy={center[0],center[1],center[2]};
        executor.execute(()->new LocalReferenceStore(context,project).rememberVerifiedRecovery(copy,difficult,revision));
    }
    synchronized void rememberVerifiedWitnesses(float[] center,Result result){
        if(closed||center==null||center.length!=3||result==null||result.error!=null
                ||result.estimate==null||result.estimate.photoAdvisory
                ||result.epoch!=epoch)return;
        long[] ids=result.estimate.witnessIds();
        if(ids.length==0)return;
        double[] copy={center[0],center[1],center[2]};
        long revision=result.mapRevision;
        executor.execute(()->new LocalReferenceStore(context,project).rememberVerifiedWitnesses(copy,ids,revision));
    }
    synchronized void rememberRevalidation(float[] center,boolean needed,long revision){
        if(closed||center==null||center.length!=3)return;
        double[] copy={center[0],center[1],center[2]};
        executor.execute(()->new LocalReferenceStore(context,project).rememberRevalidation(copy,needed,revision));
    }
    synchronized void invalidate(){epoch++;}
    synchronized boolean busy(){return running!=null&&!running.isDone();}
    synchronized boolean available(){return !closed&&running==null;}
    synchronized boolean submit(LocalReferenceFeatures.ImageData image,Pose camera,long timestamp,int generation){
        return submit(image,camera,timestamp,generation,ArLearningHistory.DEFAULT_GLOBAL_INTERVAL);
    }
    synchronized boolean submit(LocalReferenceFeatures.ImageData image,Pose camera,long timestamp,int generation,int globalInterval){
        return submit(image,camera,timestamp,generation,globalInterval,globalInterval);
    }
    synchronized boolean submit(LocalReferenceFeatures.ImageData image,Pose camera,long timestamp,int generation,int globalInterval,int baselineInterval){
        if(!available())return false;
        long ticket=epoch;
        Pose captured=new Pose(camera.getTranslation(),camera.getRotationQuaternion());
        running=executor.submit(()->{
            long start=android.os.SystemClock.elapsedRealtime();
            long revision=LocalReferenceStore.currentRevision();
            LocalReferenceRecovery.Estimate estimate=null;Exception error=null;
            try{
                ensureRecovery();
                if(workerEpoch!=ticket){recovery.resetSearch();workerEpoch=ticket;}
                recovery.setGlobalIntervals(compareSearch?globalInterval:ArLearningHistory.DEFAULT_GLOBAL_INTERVAL,
                        compareSearch?baselineInterval:ArLearningHistory.DEFAULT_GLOBAL_INTERVAL);
                estimate=recovery.recover(image,captured,timestamp,()->closed||epoch!=ticket);
            }catch(Exception e){error=e;}
            long elapsed=android.os.SystemClock.elapsedRealtime()-start;
            if(!closed&&epoch==ticket&&revision==LocalReferenceStore.currentRevision())
                performance.record(LocalReferencePerformance.Stage.SEARCH,elapsed,estimate!=null&&!estimate.photoAdvisory&&error==null);
            return new Result(ticket,generation,timestamp,captured,estimate,error,elapsed,revision,
                    recovery==null?0:recovery.guideFeatures(),recovery==null?0:recovery.guideMatches(),
                    recovery!=null&&recovery.guideClustered(),recovery==null?ArLearningHistory.Method.UNKNOWN:recovery.learningMethod(),
                    recovery==null?"":recovery.guideImageHint(),recovery==null||error!=null?ArRecoveryStrategy.Cause.UNKNOWN:recovery.guideFailure(),
                    recovery!=null&&error==null&&recovery.advancedGlobal());
        });
        return true;
    }
    static boolean current(long submittedEpoch,long currentEpoch,int submittedGeneration,int currentGeneration){
        return submittedEpoch==currentEpoch&&submittedGeneration==currentGeneration;
    }
    synchronized Result poll(int generation) throws Exception {
        if(running==null||!running.isDone())return null;
        Future<Result> completed=running;running=null;
        Result result=completed.get();
        return !closed&&current(result.epoch,epoch,result.generation,generation)
                &&result.mapRevision==LocalReferenceStore.currentRevision()?result:null;
    }
    synchronized void discardCompleted(){
        if(running!=null&&running.isDone())running=null;
    }
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;epoch++;
        // Native objects are released on their owning thread after any
        // in-flight native operation, never concurrently with that operation.
        executor.execute(()->{if(recovery!=null){recovery.close();recovery=null;}});
        executor.shutdown();
    }
}
