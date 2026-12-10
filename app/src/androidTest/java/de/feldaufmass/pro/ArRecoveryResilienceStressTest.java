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

    private static final int IMAGE_W=640,IMAGE_H=480;
    private static byte[] texturedScene(int seed){
        Random random=new Random(seed);
        byte[] image=new byte[IMAGE_W*IMAGE_H];
        Arrays.fill(image,(byte)128);
        for(int i=0;i<420;i++){
            int x=random.nextInt(IMAGE_W-28),y=random.nextInt(IMAGE_H-28);
            int w=5+random.nextInt(23),h=5+random.nextInt(23);
            int value=32+random.nextInt(192);
            for(int j=y;j<y+h;j++)for(int k=x;k<x+w;k++)image[j*IMAGE_W+k]=(byte)value;
        }
        return image;
    }
    private static byte[] changedScene(byte[] reference,int contrastPct,int occlusionPct,int seed){
        Random random=new Random(seed);
        byte[] image=new byte[reference.length];
        int cut=IMAGE_W*occlusionPct/100;
        for(int y=0;y<IMAGE_H;y++)for(int x=0;x<IMAGE_W;x++){
            int sx=x-8,sy=y-4;
            int value=sx<0||sy<0?128:reference[sy*IMAGE_W+sx]&255;
            value=128+(value-128)*contrastPct/100;
            value+=random.nextInt(5)-2;
            if(x<cut)value=90+random.nextInt(77);
            image[y*IMAGE_W+x]=(byte)Math.max(0,Math.min(255,value));
        }
        return image;
    }
    private static LocalReferenceFeatures.ImageData image(byte[] pixels,long time){
        return new LocalReferenceFeatures.ImageData(pixels,IMAGE_W,IMAGE_H,500,500,320,240,time);
    }
    // Count mutual-ratio matches and check known image displacement.
    // These are 2D correspondences, not accepted metric positions.
    private static int[] imageMatches(LocalReferenceFeatures.Sample reference,LocalReferenceFeatures.Sample query,int occlusionPct){
        if(reference.descriptors.rows()<2||query.descriptors.rows()<2)return new int[2];
        org.opencv.features2d.DescriptorMatcher matcher=org.opencv.features2d.DescriptorMatcher.create(
                org.opencv.features2d.DescriptorMatcher.BRUTEFORCE_HAMMING);
        List<MatOfDMatch> forward=new ArrayList<>(),backward=new ArrayList<>();
        int[] counts=new int[2];
        try{
            matcher.knnMatch(reference.descriptors,query.descriptors,forward,2);
            matcher.knnMatch(query.descriptors,reference.descriptors,backward,2);
            int[] reverse=new int[query.descriptors.rows()];Arrays.fill(reverse,-1);
            for(MatOfDMatch pair:backward){
                DMatch[] a=pair.toArray();
                if(a.length==2&&a[0].distance<.75*a[1].distance)reverse[a[0].queryIdx]=a[0].trainIdx;
            }
            for(MatOfDMatch pair:forward){
                DMatch[] a=pair.toArray();
                if(a.length!=2||a[0].distance>=.75*a[1].distance||reverse[a[0].trainIdx]!=a[0].queryIdx)continue;
                Point p=reference.pixels.get(a[0].queryIdx),q=query.pixels.get(a[0].trainIdx);
                double dx=q.x-p.x-8,dy=q.y-p.y-4;
                boolean correct=q.x>=IMAGE_W*occlusionPct/100&&dx*dx+dy*dy<=9;
                counts[correct?0:1]++;
            }
            return counts;
        }finally{
            for(MatOfDMatch pair:forward)pair.release();
            for(MatOfDMatch pair:backward)pair.release();
            matcher.clear();
        }
    }
    @Test public void actualOrbSensitivityComparisonOnGeneratedImages(){
        // Deterministic images, not live camera footage. Report improvement
        // or degradation, rather than asserting that a lower threshold wins.
        int baselineCorrect=0;
        try(LocalReferenceFeatures detector=new LocalReferenceFeatures()){
            for(int contrast:new int[]{100,45,20})for(int occlusion:new int[]{0,30,70,90}){
                long[] ms=new long[2];int[] features=new int[2],correct=new int[2],wrong=new int[2];
                for(int seed=0;seed<4;seed++){
                    byte[] ref=texturedScene(1601+seed);
                    byte[] current=changedScene(ref,contrast,occlusion,2601+seed);
                    try(LocalReferenceFeatures.Sample saved=detector.extract(image(ref,1))){
                        assertTrue(saved.descriptors.rows()>=12);
                        // Alternate execution order to reduce systematic warm-up bias.
                        for(int pass=0;pass<2;pass++){
                            int mode=(pass+seed)%2;
                            long start=SystemClock.elapsedRealtime();
                            try(LocalReferenceFeatures.Sample sample=detector.extract(image(current,2),mode==0?0:6)){
                                ms[mode]+=SystemClock.elapsedRealtime()-start;
                                features[mode]+=sample.descriptors.rows();
                                int[] matches=imageMatches(saved,sample,occlusion);
                                correct[mode]+=matches[0];wrong[mode]+=matches[1];
                            }
                        }
                    }
                }
                if(contrast==100&&occlusion==0)baselineCorrect=correct[0];
                Log.i(TAG,String.format(Locale.ROOT,
                    "orb_comparison contrast_pct=%d occlusion_pct=%d trials=4 standard_features=%d sensitive_features=%d standard_correct=%d sensitive_correct=%d standard_wrong=%d sensitive_wrong=%d standard_extract_ms=%d sensitive_extract_ms=%d",
                    contrast,occlusion,features[0],features[1],correct[0],correct[1],wrong[0],wrong[1],ms[0],ms[1]));
            }
        }
        assertTrue("known translation must yield correct baseline matches",baselineCorrect>=12);
    }

    /** Actual native solver plus persisted cross-day history. Simulated
     * scheduling, not live ARCore, and no new map points are committed here. */
    @Test public void crossDayChangedSiteUsesHistoryWithoutForcingPose() throws Exception {
        final int rows=120;
        for(int scenario=0;scenario<4;scenario++){
            String label=new String[]{"unchanged","partly_changed","old_witnesses_gone","unknown_site"}[scenario];
            Random random=new Random(92817);
            List<Point3> map=new ArrayList<>();
            byte[][] descriptors=new byte[rows][32];
            long[] ids=new long[rows];
            Mat ref=new Mat(rows,32,CvType.CV_8UC1),k=Mat.eye(3,3,CvType.CV_64F);
            Mat local=ref.rowRange(0,60);
            try{
                k.put(0,0,500);k.put(1,1,500);k.put(0,2,320);k.put(1,2,240);
                for(int n=0;n<rows;n++){
                    Point3 p=new Point3((random.nextDouble()-.5)*3,(random.nextDouble()-.5)*2,4+random.nextDouble()*2);
                    map.add(p);random.nextBytes(descriptors[n]);ref.put(n,0,descriptors[n]);
                    ids[n]=ArWitnessHistory.identifier(p.x,p.y,p.z,descriptors[n]);
                }
                ArWitnessHistory history=new ArWitnessHistory();
                long[] original=Arrays.copyOf(ids,24);
                history.observe(100,original);history.observe(100,original);
                history.observe(101,original);
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                history.write(new java.io.DataOutputStream(bytes));
                history=ArWitnessHistory.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
                LocalReferenceStability gate=new LocalReferenceStability();
                Pose verified=null;
                boolean global=false;
                int localCount=0,globalCount=0,historyDecisions=0,misses=0;
                long start=SystemClock.elapsedRealtime();
                for(int frame=0;frame<6&&verified==null;frame++){
                    float cx=.06f*frame;
                    Mat query=new Mat(60,32,CvType.CV_8UC1);
                    List<Point> uv=new ArrayList<>();
                    try{
                        for(int n=0;n<60;n++){
                            int id=-1;
                            if(scenario==0&&n<32)id=n;
                            if(scenario==1&&n<32)id=n<4?n:n+24;
                            if(scenario==2&&n<32)id=n+64;
                            byte[] d=new byte[32];double u,v;
                            if(id>=0){
                                d=descriptors[id].clone();
                                Point3 p=map.get(id);
                                u=320+500*(p.x-cx)/p.z;v=240+500*p.y/p.z;
                            }else{
                                random.nextBytes(d);u=40+random.nextDouble()*560;v=30+random.nextDouble()*420;
                            }
                            query.put(n,0,d);uv.add(new Point(u,v));
                        }
                        boolean usedGlobal=global;
                        LocalReferenceExperiment.Result result;
                        if(!global){
                            localCount++;result=LocalReferenceExperiment.solve(local,map.subList(0,60),query,uv,k);
                        }else{globalCount++;result=LocalReferenceExperiment.solve(ref,map,query,uv,k);}
                        if(result==null&&!usedGlobal){
                            globalCount++;usedGlobal=true;result=LocalReferenceExperiment.solve(ref,map,query,uv,k);
                        }
                        global=false;
                        if(result==null){misses++;global=true;}
                        else if(!usedGlobal){
                            long[] seen=new long[result.inlierReferenceRows.length];
                            for(int n=0;n<seen.length;n++)seen[n]=ids[result.inlierReferenceRows[n]];
                            if(history.recommendsGlobal(102,seen)){historyDecisions++;global=true;}
                        }
                        verified=gate.acceptRecovery((frame+1)*1_000_000_000L,candidate(result,cx),
                                result==null?0:result.inliers,result==null?0:result.matches,ROUTE,new float[]{cx,0,0},
                                result==null?0:result.inliers);
                    }finally{query.release();}
                }
                double cm=verified==null?-1:100*error(verified);
                Log.i(TAG,String.format(Locale.ROOT,
                    "cross_day scenario=%s local=%d global=%d history_global=%d misses=%d confirmed=%s error_cm=%.3f elapsed_ms=%d",
                    label,localCount,globalCount,historyDecisions,misses,verified!=null,cm,SystemClock.elapsedRealtime()-start));
                if(scenario<3){
                    assertNotNull(label,verified);assertTrue(label,Double.isFinite(cm)&&cm<=5);
                    if(scenario==0){assertEquals(0,historyDecisions);assertEquals(0,globalCount);}
                    if(scenario==1){assertTrue(historyDecisions>0);assertTrue(globalCount>0);}
                    if(scenario==2)assertTrue(globalCount>0);
                }else{assertNull(verified);assertEquals(0,gate.count());}
            }finally{local.release();ref.release();k.release();}
        }
    }
}
