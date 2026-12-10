package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

/** Combined production-policy scenarios. Synthetic evidence, not live camera validation. */
public class ArSpatialAiResilienceTest {
    private static final long SECOND=1_000_000_000L;
    private static final float[] Q={0,0,0,1};
    private static final long[] QUADRANTS={0x000000000f0f0f0fL,0x00000000f0f0f0f0L,
        0x0f0f0f0f00000000L,0xf0f0f0f000000000L};
    private static Pose pose(float x){return Pose.makeTranslation(x,0,0);}
    private static Pose yaw(double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Pose(new float[3],new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
    }
    private static LocalReferencePhotoIndex.Entry entry(LocalReferencePhotoIndex.Signature s,float x){
        return new LocalReferencePhotoIndex.Entry(s,new float[]{x,0,0,0,0,0,1});
    }
    @Test public void obstructedOrShiftedPhotosNeverOverrideIndependentConfirmation(){
        for(ArAccuracyProfile accuracy:ArAccuracyProfile.values())for(int seed=0;seed<64;seed++){
            Random random=new Random(seed+9123);
            long h=random.nextLong(),v=random.nextLong(),mask=QUADRANTS[seed%4];
            LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
            LocalReferencePhotoIndex.Signature q;
            if(seed%2==0)q=new LocalReferencePhotoIndex.Signature(h^mask,v^mask,70);
            else{
                int dx=seed%4==1?1:-1;
                long shared=LocalReferencePhotoIndex.shift(-1L,dx,0);
                q=new LocalReferencePhotoIndex.Signature(LocalReferencePhotoIndex.shift(h,dx,0),
                    LocalReferencePhotoIndex.shift(v,dx,0),70,shared,shared);
            }
            float length=new float[]{10,300,1000,5000}[seed%4];
            String context=accuracy+" seed="+seed+" route="+length;
            List<float[]> geometry=Arrays.asList(new float[]{0,0,0},new float[]{length,0,0});
            LocalReferencePhotoIndex.Entry near=entry(ref,0),far=entry(ref,length);
            assertEquals(context,LocalReferencePhotoIndex.Status.MATCH,
                LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(near),()->false).status);
            assertEquals(context,LocalReferencePhotoIndex.Status.AMBIGUOUS,
                LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(near,far),()->false).status);
            LocalReferenceStability gate=new LocalReferenceStability(accuracy);
            assertFalse(context,gate.bridgePhoto(SECOND,pose(0),geometry));
            assertNull(context,gate.acceptRecovery(2*SECOND,pose(0),25,30,geometry,new float[3],16));
            assertFalse(context,gate.bridgePhoto(3*SECOND,yaw(.5),geometry));
            assertEquals(context,0,gate.count());
            assertNull(context,gate.acceptRecovery(4*SECOND,pose(0),25,30,geometry,new float[3],16));
            assertTrue(context,gate.bridgePhoto(5*SECOND,pose(.01f),geometry));
            assertEquals(context,1,gate.count());
            assertNull(context,gate.acceptRecovery(6*SECOND,pose(0),25,30,geometry,new float[3],16));
            Pose confirmed=gate.acceptRecovery(7*SECOND,pose(0),25,30,geometry,new float[3],16);
            assertNotNull(context,confirmed);assertEquals(context,0,confirmed.tx(),0);
        }
    }
    @Test public void repeatedDeficitsAndLearningDoNotAuthorizeUnverifiedCapture(){
        for(ArAccuracyProfile accuracy:ArAccuracyProfile.values())for(int seed=0;seed<64;seed++){
            boolean provisional=seed%2==0;
            ArLearningHistory history=new ArLearningHistory();
            for(int i=0;i<12;i++)history.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,
                ArLearningHistory.Outcome.CANDIDATE,100+i,provisional);
            history=ArLearningHistory.decode(history.encode());
            assertEquals(2,history.globalInterval(provisional));assertEquals(4,history.globalInterval(!provisional));
            assertTrue(ArLearningHistory.globalDue(false,0,history.globalInterval(provisional)));
            ArLocalCoverage weak=new ArLocalCoverage(100,20,3,3,seed%70,5);
            assertEquals(ArLocalCoverage.Deficit.PROVENANCE,weak.deficit);
            assertTrue(ArCoverageMemory.recurring(weak.deficit,weak.deficit));
            ArTrackingRisk risk=new ArTrackingRisk(accuracy);
            Object anchor=new Object();
            risk.observe(0,1,anchor,1,Q,false);
            risk.requestReinforcement(0);
            assertFalse(risk.reinforce(0));
            risk.checked(100,anchor,Double.NaN);risk.checked(200,anchor,Double.NaN);
            assertTrue(risk.checkSoon());assertFalse(risk.reinforce(200));
            risk.checked(300,anchor,accuracy.maxMetres*.8);
            assertFalse(risk.reinforce(300));
            risk.checked(400,anchor,accuracy.maxMetres*.2);
            assertTrue(risk.reinforce(400));
            LocalReferenceLoadPolicy load=new LocalReferenceLoadPolicy();
            load.update(3,false,400);assertFalse(load.allowReferenceReinforcement(30));
            assertFalse(load.allowBackgroundCheck(30));
            assertFalse(risk.reinforce(5401));
            risk.observe(5500,2,anchor,5500000001L,Q,false);
            risk.requestReinforcement(5500);assertFalse(risk.reinforce(5500));
        }
    }
    @Test public void poorEvidenceAndInvalidGeometryCannotBeRescuedByAppearance(){
        assertFalse(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.classify(8,"ORB Treffer 2/12"),""));
        assertFalse(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.classify(200,"PnP fehlgeschlagen"),""));
        assertFalse(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.classify(200,"ORB Treffer 7/12"),"Blendung vermeiden"));
        assertTrue(ArRecoveryStrategy.photoAdvisory(ArRecoveryStrategy.classify(200,"ORB Treffer 7/12"),""));
        for(ArAccuracyProfile accuracy:ArAccuracyProfile.values()){
            LocalReferenceStability gate=new LocalReferenceStability(accuracy);
            List<float[]> geometry=Arrays.asList(new float[]{0,0,0},new float[]{5000,0,0});
            assertNull(gate.acceptRecovery(SECOND,pose(0),25,30,geometry,new float[3],16));
            assertFalse(gate.bridgePhoto(22*SECOND,pose(0),geometry));
            assertEquals(0,gate.count());
            assertNull(gate.acceptRecovery(23*SECOND,pose(0),25,30,geometry,new float[3],16));
            assertTrue(gate.bridgePhoto(24*SECOND,pose(.005f),geometry));
            assertFalse(gate.bridgePhoto(25*SECOND,pose(.005f),geometry));
            assertEquals(0,gate.count());
        }
    }
    @Test public void difficultVerifiedRecoveryFeedsOnlySafeLocalPhotoReinforcement(){
        for(ArAccuracyProfile accuracy:ArAccuracyProfile.values()){
            for(float length:new float[]{10,300,1000,5000}){
                String context=accuracy+" route="+length;
                ArSpatialDiagnostics diagnostics=new ArSpatialDiagnostics();
                diagnostics.startRecoveryAdvice();
                for(int n=0;n<3;n++)diagnostics.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
                assertTrue(context,diagnostics.recoveryPhotoPriority(15000));
                LocalReferenceStability gate=new LocalReferenceStability(accuracy);
                List<float[]> geometry=Arrays.asList(new float[]{0,0,0},new float[]{length,0,0});
                assertNull(context,gate.acceptRecovery(SECOND,pose(0),25,30,geometry,new float[3],16));
                assertTrue(context,gate.bridgePhoto(2*SECOND,pose(.005f),geometry));
                diagnostics.bridge(true);
                assertNull(context,gate.acceptRecovery(3*SECOND,pose(0),25,30,geometry,new float[3],16));
                Pose confirmed=gate.acceptRecovery(4*SECOND,pose(0),25,30,geometry,new float[3],16);
                assertNotNull(context,confirmed);
                ArRecoveryPhotoPriority priority=new ArRecoveryPhotoPriority();
                float[] center={length,0,0};
                if(diagnostics.recoveryPhotoPriority(18000))priority.start(18000,7,"original",center);
                diagnostics.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,true);
                assertEquals(context,1L,diagnostics.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
                assertFalse(context,diagnostics.recoveryPhotoPriority(18000));
                int score=ArCoverageMemory.nextRecoveryScore(0,true);
                assertEquals(context,2,score);
                ArTrackingRisk risk=new ArTrackingRisk(accuracy);
                LocalReferenceLoadPolicy load=new LocalReferenceLoadPolicy();
                Object anchor=new Object();
                risk.observe(18000,7,anchor,1,Q,false);
                assertFalse(context,priority.permitted(18000,7,"original",center,load.allowReferenceReinforcement(30),risk));
                risk.checked(18100,anchor,accuracy.maxMetres*.2);
                assertTrue(context,priority.permitted(18100,7,"original",center,load.allowReferenceReinforcement(30),risk));
                assertFalse(context,priority.permitted(18100,7,"original",new float[]{length-2,0,0},true,risk));
                assertFalse(context,priority.permitted(18100,8,"original",center,true,risk));
                assertFalse(context,priority.permitted(18100,7,"manual",center,true,risk));
                assertFalse(context,priority.permitted(18100,7,"original",center,load.allowReferenceReinforcement(24),risk));
                load.update(3,false,18200);
                assertFalse(context,priority.permitted(18200,7,"original",center,load.allowReferenceReinforcement(30),risk));
                risk.checked(18300,anchor,accuracy.maxMetres*1.1);
                assertFalse(context,priority.permitted(18300,7,"original",center,true,risk));
                assertEquals(context,0,ArCoverageMemory.nextRecoveryScore(ArCoverageMemory.nextRecoveryScore(score,false),false));
            }
        }
    }
}
