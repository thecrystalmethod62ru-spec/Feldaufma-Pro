package de.feldaufmass.pro;

import android.os.SystemClock;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.ar.core.Pose;
import org.junit.*;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;
import org.opencv.core.*;
import java.util.*;
import static org.junit.Assert.*;

/** Synthetic descriptor/geometry and assistant-policy benchmark.
 * No live ARCore tracking or photorealistic construction-site simulation. */
@RunWith(AndroidJUnit4.class)
public class ArRecoveryResilienceStressTest {
    private static final String TAG="ArRecoveryStress";
    private static final int N=120,TRIALS=8,FRAMES=6;
    private static final List<float[]> ROUTE=Arrays.asList(new float[]{0,0,0},new float[]{5,0,0},new float[]{10,0,0});
    @Before public void init(){assertTrue(OpenCVLoader.initLocal());}
    private static Pose candidate(LocalReferenceExperiment.Result r,float cameraX){
        if(r==null)return null;
        double[] a=r.rotationVector;
        double angle=Math.sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]);
        double scale=angle<1e-12?.5:Math.sin(angle/2)/angle;
        Pose cv=new Pose(new float[]{(float)r.translation[0],(float)r.translation[1],(float)r.translation[2]},
                new float[]{(float)(a[0]*scale),(float)(a[1]*scale),(float)(a[2]*scale),(float)Math.cos(angle/2)});
        // Known synthetic camera orientation: CV axes in project coordinates.
        return Pose.makeTranslation(cameraX,0,0).compose(cv);
    }
    private static double error(Pose pose){
        double max=0;
        for(float[] p:ROUTE){
            float[] q=pose.transformPoint(p);
            double dx=q[0]-p[0],dy=q[1]-p[1],dz=q[2]-p[2];
            max=Math.max(max,Math.sqrt(dx*dx+dy*dy+dz*dz));
        }
        return max;
    }
    @Test public void landmarkLossWithOutliersAndChangedDescriptors(){
        int totalFalse=0,baseline=0,absentConfirmed=0;
        for(int loss:new int[]{0,30,50,70,90,100}){
            int recovered=0,falseConfirmed=0,neverConfirmed=0,solverMisses=0,framesUsed=0;
            long timeMs=0,confirmedTimeMs=0;
            double worst=0;
            for(int trial=0;trial<TRIALS;trial++){
                Random random=new Random(41601L+trial);
                List<Point3> map=new ArrayList<>();
                byte[][] descriptors=new byte[N][32];
                Mat ref=new Mat(N,32,CvType.CV_8UC1),k=Mat.eye(3,3,CvType.CV_64F);
                k.put(0,0,500);k.put(1,1,500);k.put(0,2,320);k.put(1,2,240);
                try{
                    List<Integer> order=new ArrayList<>();
                    for(int i=0;i<N;i++){
                        map.add(new Point3((random.nextDouble()-.5)*3,(random.nextDouble()-.5)*2,4+random.nextDouble()*2));
                        random.nextBytes(descriptors[i]);ref.put(i,0,descriptors[i]);order.add(i);
                    }
                    Collections.shuffle(order,random);
                    int visible=N*(100-loss)/100;
                    LocalReferenceStability gate=new LocalReferenceStability();
                    ArSpatialDiagnostics diagnostics=new ArSpatialDiagnostics();
                    ArRecoveryAssistant assistant=new ArRecoveryAssistant();
                    boolean confirmed=false;
                    long start=SystemClock.elapsedRealtime();
                    for(int frame=0;frame<FRAMES;frame++){
                        float cx=frame*.10f;
                        Mat query=new Mat(N,32,CvType.CV_8UC1);
                        List<Point> uv=new ArrayList<>();
                        try{
                            for(int i=0;i<N;i++){
                                byte[] d=new byte[32];double u,v;
                                if(i<visible){
                                    int id=order.get(i);d=descriptors[id].clone();
                                    // Modest descriptor perturbation models appearance change;
                                    // every fifth visible match may be a moving-object outlier.
                                    if(loss>0){for(int bit=0;bit<4;bit++)d[bit]^=(byte)(1<<((trial+frame+bit)%8));}
                                    Point3 p=map.get(id);
                                    u=320+500*(p.x-cx)/p.z;v=240+500*p.y/p.z;
                                    if(loss>0&&i%5==0){u=40+random.nextDouble()*560;v=30+random.nextDouble()*420;}
                                }else{random.nextBytes(d);u=40+random.nextDouble()*560;v=30+random.nextDouble()*420;}
                                query.put(i,0,d);uv.add(new Point(u,v));
                            }
                            LocalReferenceExperiment.Result result=LocalReferenceExperiment.solve(ref,map,query,uv,k);
                            if(result==null){solverMisses++;diagnostics.solverFailure(ArRecoveryStrategy.classify(N,LocalReferenceExperiment.diagnostic()));}
                            Pose verified=gate.acceptRecovery((frame+1)*1_000_000_000L,candidate(result,cx),
                                    result==null?0:result.inliers,result==null?0:result.matches,ROUTE,new float[]{cx,0,0},
                                    result==null?0:result.inliers);
                            diagnostics.metricResult(result!=null,gate.lastResetCause(),verified!=null,verified!=null);
                            framesUsed++;
                            if(verified!=null){
                                confirmed=true;double metres=error(verified);worst=Math.max(worst,metres);
                                if(!Double.isFinite(metres)||metres>.05)falseConfirmed++;else recovered++;
                                if(loss==100)absentConfirmed++;
                                confirmedTimeMs+=SystemClock.elapsedRealtime()-start;
                                break;
                            }
                        }finally{query.release();}
                    }
                    timeMs+=SystemClock.elapsedRealtime()-start;
                    if(!confirmed){
                        neverConfirmed++;
                        assistant.assess(0,trial,true,false,true,false,false,false);
                        assertEquals(ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED,
                            assistant.assess(12000,trial,true,false,true,false,false,false));
                    }
                }finally{ref.release();k.release();}
            }
            Log.i(TAG,String.format(Locale.ROOT,
                "loss_pct=%d trials=%d correct=%d false_confirmed=%d unconfirmed=%d solver_misses=%d frames=%d total_ms=%d confirmed_total_ms=%d worst_confirmed_cm=%.3f",
                loss,TRIALS,recovered,falseConfirmed,neverConfirmed,solverMisses,framesUsed,timeMs,confirmedTimeMs,100*worst));
            totalFalse+=falseConfirmed;if(loss==0)baseline=recovered;
        }
        assertEquals("clean reference must recover",TRIALS,baseline);
        assertEquals("all reference descriptors absent",0,absentConfirmed);
        assertEquals("confirmed route exceeds 5 cm ground truth",0,totalFalse);
    }
    @Test public void repeatedFailuresChangeStrategyAndNeverForceConfirmation(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        ArRecoveryAssistant a=new ArRecoveryAssistant();
        LocalReferenceStability gate=new LocalReferenceStability();
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,a.assess(0,1,true,false,true,false,false,false));
        for(int i=0;i<3;i++){
            d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
            assertNull(gate.acceptRecovery(i+1,null,0,0,ROUTE,new float[3],0));
            d.metricResult(false,gate.lastResetCause(),false,false);
        }
        assertEquals(ArSpatialDiagnostics.Advice.FIXED_FEATURES,d.recoveryAdvice());
        assertTrue(ArRecoveryStrategy.expandLocal(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES));
        assertTrue(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,""));
        assertTrue(d.recoveryPhotoPriority(15000));
        d.startRecoveryAdvice();
        for(int i=0;i<3;i++){
            d.solverFailure(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED);
            d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        }
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        assertFalse(d.recoveryPhotoPriority(15000));
        for(int i=0;i<3;i++)d.adaptiveGlobalOutcome(true,false,false);
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        assertEquals(ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED,a.assess(12000,1,true,false,true,false,false,false));
        assertEquals(0,gate.count());
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.RESTORED));
        Log.i(TAG,"policy missing_matches=expand_global_photo geometry_conflicts=accelerate_global unproductive_extra_search=backoff manual_advice_ms=12000 forced_confirmation=0");
    }
    @Test public void darkGlareAndLowContrastNeverBecomeMetricEvidence(){
        byte[] image=new byte[32*24];
        for(int brightness:new int[]{10,250,120}){
            Arrays.fill(image,(byte)brightness);
            String hint=LocalReferenceFeatures.scanHint(image,32,24);
            assertFalse(hint.isEmpty());
            assertFalse(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,hint));
            ArSpatialDiagnostics d=new ArSpatialDiagnostics();
            for(int i=0;i<3;i++)d.observeScene(1000+i*500,hint,false,false);
            assertFalse(d.allowSceneAcceleration(2000));
            Log.i(TAG,"scene_brightness="+brightness+" hint="+hint+" extra_search=false");
        }
    }
    /** Execute alternative searches according to the same decision methods
     * used by recovery, not an assertion that assumes the next search works. */
    @Test public void adaptiveSearchExecutesChosenAlternativeAndReportsOutcome(){
        final int rows=96,visible=32;
        for(int scenario=0;scenario<3;scenario++){
            String label=new String[]{"expanded_region","distant_region","no_known_region"}[scenario];
            Random random=new Random(64021+scenario);
            List<Point3> map=new ArrayList<>();
            byte[][] descriptors=new byte[rows][32];
            Mat ref=new Mat(rows,32,CvType.CV_8UC1),k=Mat.eye(3,3,CvType.CV_64F);
            Mat local=ref.rowRange(0,32),expanded=ref.rowRange(0,64);
            try{
                k.put(0,0,500);k.put(1,1,500);k.put(0,2,320);k.put(1,2,240);
                for(int n=0;n<rows;n++){
                    map.add(new Point3((random.nextDouble()-.5)*3,(random.nextDouble()-.5)*2,4+random.nextDouble()*2));
                    random.nextBytes(descriptors[n]);ref.put(n,0,descriptors[n]);
                }
                ArSpatialDiagnostics diagnostics=new ArSpatialDiagnostics();
                ArRecoveryAssistant assistant=new ArRecoveryAssistant();
                LocalReferenceStability gate=new LocalReferenceStability();
                Pose confirmed=null;
                int localAttempts=0,expandedAttempts=0,globalAttempts=0,photoEligible=0;
                long start=SystemClock.elapsedRealtime();
                for(int frame=0;frame<6&&confirmed==null;frame++){
                    float cx=frame*.10f;
                    Mat query=new Mat(visible,32,CvType.CV_8UC1);
                    List<Point> uv=new ArrayList<>();
                    try{
                        for(int n=0;n<visible;n++){
                            byte[] d=new byte[32];double u,v;
                            if(scenario<2){
                                int id=(scenario+1)*32+n;d=descriptors[id].clone();
                                Point3 p=map.get(id);
                                u=320+500*(p.x-cx)/p.z;v=240+500*p.y/p.z;
                            }else{
                                random.nextBytes(d);u=40+random.nextDouble()*560;v=30+random.nextDouble()*420;
                            }
                            query.put(n,0,d);uv.add(new Point(u,v));
                        }
                        LocalReferenceExperiment.Result result=LocalReferenceExperiment.solve(local,map.subList(0,32),query,uv,k);
                        localAttempts++;
                        String action="LOCAL";
                        if(result==null){
                            ArRecoveryStrategy.Cause cause=ArRecoveryStrategy.classify(visible,LocalReferenceExperiment.diagnostic());
                            boolean expand=ArRecoveryStrategy.expandLocal(cause);
                            Log.i(TAG,"decision scenario="+label+" frame="+frame+" failure="+cause+" next="+(expand?"EXPANDED":"GLOBAL"));
                            if(expand){
                                expandedAttempts++;
                                result=LocalReferenceExperiment.solve(expanded,map.subList(0,64),query,uv,k);
                                action="EXPANDED";
                            }
                            if(result==null){
                                globalAttempts++;
                                result=LocalReferenceExperiment.solve(ref,map,query,uv,k);
                                action="GLOBAL";
                            }
                        }
                        if(result==null){
                            ArRecoveryStrategy.Cause cause=ArRecoveryStrategy.classify(visible,LocalReferenceExperiment.diagnostic());
                            diagnostics.solverFailure(cause);
                            boolean eligible=ArRecoveryStrategy.photoAdvisory(cause,"");
                            if(eligible)photoEligible++;
                            Log.i(TAG,"decision scenario="+label+" frame="+frame+" failure="+cause+
                                    " photo_eligible="+eligible+" photo_executed=false advice="+diagnostics.recoveryAdvice());
                        }
                        confirmed=gate.acceptRecovery((frame+1)*1_000_000_000L,candidate(result,cx),
                                result==null?0:result.inliers,result==null?0:result.matches,ROUTE,new float[]{cx,0,0},
                                result==null?0:result.inliers);
                        diagnostics.metricResult(result!=null,gate.lastResetCause(),confirmed!=null,confirmed!=null);
                        Log.i(TAG,"decision scenario="+label+" frame="+frame+" executed="+action+
                                " candidate="+(result!=null)+" votes="+gate.count()+" confirmed="+(confirmed!=null));
                    }finally{query.release();}
                }
                assistant.assess(0,scenario,true,false,true,false,false,false);
                ArRecoveryAssistant.Stage stage=assistant.assess(12000,scenario,confirmed==null,false,true,false,false,false);
                double cm=confirmed==null?-1:100*error(confirmed);
                Log.i(TAG,String.format(Locale.ROOT,"decision_summary scenario=%s local=%d expanded=%d global=%d photo_eligible=%d confirmed=%s error_cm=%.3f elapsed_ms=%d assistant=%s",
                    label,localAttempts,expandedAttempts,globalAttempts,photoEligible,confirmed!=null,cm,SystemClock.elapsedRealtime()-start,stage));
                if(scenario<2){
                    assertNotNull(label,confirmed);assertTrue(label,Double.isFinite(cm)&&cm<=5);
                    assertTrue(expandedAttempts>0);
                    if(scenario==0)assertEquals(0,globalAttempts);else assertTrue(globalAttempts>0);
                }else{
                    assertNull(confirmed);assertTrue(photoEligible>0);
                    assertEquals(ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED,stage);
                    assertEquals(0,gate.count());
                }
            }finally{local.release();expanded.release();ref.release();k.release();}
        }
    }
}
