package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class LocalReferenceStabilityTest {
    private static final List<float[]> ROUTE=Arrays.asList(new float[]{0,0,0},new float[]{1000,0,0});
    private static Pose pose(float x){return new Pose(new float[]{x,0,0},new float[]{0,0,0,1});}
    private static Pose yaw(double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Pose(new float[3],new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
    }

    @Test public void rejectedFrameClearsSequenceAndDeviationButNotTimestamp(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(10,pose(0),20,30,ROUTE));
        assertNull(gate.accept(20,pose(.02f),20,30,ROUTE));
        assertEquals(2,gate.count());
        // Direct relative displacement avoids rounding world coordinates.
        assertEquals(2,gate.deviationCm(),.00001);
        assertNull(gate.accept(30,null,0,30,ROUTE));
        assertEquals(0,gate.count());
        assertEquals(0,gate.deviationCm(),0);
        assertNull(gate.accept(29,pose(0),20,30,ROUTE));
        assertNull(gate.accept(30,pose(0),20,30,ROUTE));
        assertEquals(0,gate.count());
        assertNull(gate.accept(31,pose(0),20,30,ROUTE));
        assertNull(gate.accept(32,pose(0),20,30,ROUTE));
        assertNotNull(gate.accept(33,pose(0),20,30,ROUTE));
    }

    @Test public void malformedGeometryCannotStartOrAdvanceConfirmation(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),20,30,Collections.emptyList()));
        assertNull(gate.accept(2,pose(0),20,30,Collections.singletonList(new float[]{Float.NaN,0,0})));
        assertNull(gate.accept(3,pose(0),20,30,Collections.singletonList(new float[]{0,0})));
        assertEquals(0,gate.count());
        assertNull(gate.accept(4,pose(0),20,30,ROUTE));
        assertNull(gate.accept(5,pose(0),20,30,Collections.singletonList(null)));
        assertEquals(0,gate.count());
        assertNull(gate.accept(4,pose(0),20,30,ROUTE));
        assertEquals(0,gate.count());
    }

    @Test public void distantEndpointPreventsPrematureConfirmation(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,yaw(0),20,30,ROUTE));
        assertNull(gate.accept(2,yaw(.01),20,30,ROUTE));
        assertEquals(1,gate.count()); // 17 cm displacement at 1 km.
        assertNull(gate.accept(3,yaw(.01),20,30,ROUTE));
        assertNotNull(gate.accept(4,yaw(.01),20,30,ROUTE));
    }

    @Test public void weakMatchRequiresFourDistinctFramesEvenAfterStrongerMatches(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),15,35,ROUTE));
        assertNull(gate.accept(2,pose(0),20,30,ROUTE));
        assertNull(gate.accept(2,pose(0),20,30,ROUTE));
        assertNull(gate.accept(3,pose(0),20,30,ROUTE));
        assertNotNull(gate.accept(4,pose(0),20,30,ROUTE));
        gate.reset();
        assertNull(gate.accept(1,pose(0),20,30,ROUTE));
        assertEquals(1,gate.count());
    }

    @Test public void allConfirmationFramesMustAgreeNotJustFirstFrame(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),20,30,ROUTE));
        assertNull(gate.accept(2,pose(.04f),20,30,ROUTE));
        assertNull(gate.accept(3,pose(-.04f),20,30,ROUTE));
        assertEquals(1,gate.count());
        assertNull(gate.accept(4,pose(-.04f),20,30,ROUTE));
        assertNotNull(gate.accept(5,pose(-.04f),20,30,ROUTE));
        assertNull(gate.accept(6,pose(-.04f),20,30,ROUTE));
        assertEquals(1,gate.count());
    }

    @Test public void millimetreTranslationRemainsVisibleAtFiveKilometres(){
        LocalReferenceStability gate=new LocalReferenceStability();
        List<float[]> far=Collections.singletonList(new float[]{5000,0,0});
        assertNull(gate.accept(1,pose(0),20,30,far));
        assertNull(gate.accept(2,pose(.001f),20,30,far));
        assertEquals(.1,gate.deviationCm(),.00001);
        assertEquals(2,gate.count());
    }

    @Test public void oppositeQuaternionSignsRepresentSameOrientation(){
        LocalReferenceStability gate=new LocalReferenceStability();
        Pose negative=new Pose(new float[3],new float[]{0,0,0,-1});
        assertNull(gate.accept(1,pose(0),20,30,ROUTE));
        assertNull(gate.accept(2,negative,20,30,ROUTE));
        assertNotNull(gate.accept(3,pose(0),20,30,ROUTE));
        assertEquals(0,gate.deviationCm(),0);
    }

    @Test public void delayedFramesCannotCompleteOldConfirmation(){
        LocalReferenceStability gate=new LocalReferenceStability();
        long s=1_000_000_000L;
        assertNull(gate.accept(s,pose(0),20,30,ROUTE));
        assertNull(gate.accept(2*s,pose(0),20,30,ROUTE));
        assertNull(gate.accept(23*s,pose(0),20,30,ROUTE));
        assertEquals(1,gate.count());
        assertNull(gate.accept(22*s,pose(0),20,30,ROUTE));
        assertEquals(1,gate.count());
        assertNull(gate.accept(24*s,pose(0),20,30,ROUTE));
        assertNotNull(gate.accept(25*s,pose(0),20,30,ROUTE));
    }
    @Test public void slowWeakSequenceExpiresEvenWithoutAnExcessiveSingleGap(){
        LocalReferenceStability gate=new LocalReferenceStability();
        long s=1_000_000_000L;
        assertNull(gate.accept(s,pose(0),15,35,ROUTE));
        assertNull(gate.accept(17*s,pose(0),15,35,ROUTE));
        assertNull(gate.accept(33*s,pose(0),15,35,ROUTE));
        assertEquals(3,gate.count());
        assertNull(gate.accept(49*s,pose(0),15,35,ROUTE));
        assertEquals(1,gate.count());
    }

    @Test public void stationaryRecoveryConfirmsAfterThreeConsistentFrames(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,new float[3]));
        assertNull(gate.accept(2,pose(0),25,30,ROUTE,new float[3]));
        assertNotNull(gate.accept(3,pose(0),25,30,ROUTE,new float[3]));
        assertFalse(gate.awaitingParallax());
    }
    @Test public void translatedViewMustAlsoAgreeOnProjectGeometry(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,new float[3]));
        assertNull(gate.accept(2,pose(0),25,30,ROUTE,new float[3]));
        assertNull(gate.accept(3,pose(.22f),25,30,ROUTE,new float[]{.12f,0,0}));
        assertEquals(1,gate.count());
        assertNull(gate.accept(4,pose(.22f),25,30,ROUTE,new float[]{.12f,0,0}));
        assertNotNull(gate.accept(5,pose(.22f),25,30,ROUTE,new float[]{.24f,0,0}));
    }
    @Test public void invalidCameraPositionResetsVisualEvidence(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,new float[3]));
        assertNull(gate.accept(2,pose(0),25,30,ROUTE,new float[]{Float.NaN,0,0}));
        assertEquals(0,gate.count());
        assertFalse(gate.awaitingParallax());
    }
    @Test public void recoveryUsesConsensusNotTheLastFrame(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(1,pose(0),25,30,ROUTE));
        assertNull(gate.accept(2,pose(.01f),25,30,ROUTE));
        Pose result=gate.accept(3,pose(.045f),25,30,ROUTE);
        assertNotNull(result);
        assertEquals(.055/3,result.tx(),.000001);
        assertEquals(4.5,gate.deviationCm(),.00001);
    }
    @Test public void consensusAlignsOppositeQuaternionSigns(){
        LocalReferenceStability gate=new LocalReferenceStability();
        Pose negative=new Pose(new float[]{.01f,0,0},new float[]{0,0,0,-1});
        assertNull(gate.accept(1,pose(0),25,30,ROUTE));
        assertNull(gate.accept(2,negative,25,30,ROUTE));
        Pose result=gate.accept(3,pose(.02f),25,30,ROUTE);
        assertNotNull(result);assertEquals(.01f,result.tx(),.000001);
        assertEquals(1f,Math.abs(result.getRotationQuaternion()[3]),.000001);
    }
    @Test public void pausedCaptureRequiresEssentiallyUnchangedWorkspace(){
        assertTrue(LocalReferenceStability.sameCaptureFrame(pose(0),pose(.01f)));
        assertFalse(LocalReferenceStability.sameCaptureFrame(pose(0),pose(.03f)));
        assertTrue(LocalReferenceStability.sameCaptureFrame(yaw(0),yaw(.1)));
        assertFalse(LocalReferenceStability.sameCaptureFrame(yaw(0),yaw(.5)));
        assertFalse(LocalReferenceStability.sameCaptureFrame(null,pose(0)));
        assertFalse(LocalReferenceStability.sameCaptureFrame(pose(0),null));
    }
    @Test public void fullHdHighSpreadRequiresTwoAdditionalConsistentFrames(){
        LocalReferenceStability gate=new LocalReferenceStability();
        float[] camera=new float[3];
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,camera,true));
        assertNull(gate.accept(2,pose(.04f),25,30,ROUTE,camera,true));
        assertNull(gate.accept(3,pose(.01f),25,30,ROUTE,camera,true));
        assertNull(gate.accept(4,pose(.02f),25,30,ROUTE,camera,true));
        Pose result=gate.accept(5,pose(.03f),25,30,ROUTE,camera,true);
        assertNotNull(result);assertEquals(.02f,result.tx(),.000001);
        assertEquals(4,gate.deviationCm(),.00001);
    }
    @Test public void fullHdTightAgreementDoesNotRequireExtraFrames(){
        LocalReferenceStability gate=new LocalReferenceStability();
        float[] camera=new float[3];
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,camera,true));
        assertNull(gate.accept(2,pose(.01f),25,30,ROUTE,camera,true));
        assertNotNull(gate.accept(3,pose(.015f),25,30,ROUTE,camera,true));
    }
    @Test public void fullHdExtraFramesNeverRelaxMetricAgreement(){
        LocalReferenceStability gate=new LocalReferenceStability();
        float[] camera=new float[3];
        assertNull(gate.accept(1,pose(0),25,30,ROUTE,camera,true));
        assertNull(gate.accept(2,pose(.04f),25,30,ROUTE,camera,true));
        assertNull(gate.accept(3,pose(.01f),25,30,ROUTE,camera,true));
        assertNull(gate.accept(4,pose(.10f),25,30,ROUTE,camera,true));
        assertEquals(1,gate.count());
    }
    @Test public void delayedWorkerResultCannotConfirmPosition(){
        long s=1_000_000_000L;
        assertTrue(LocalReferenceStability.resultFresh(s,21*s));
        assertFalse(LocalReferenceStability.resultFresh(s,21*s+1));
        assertFalse(LocalReferenceStability.resultFresh(2*s,s));
        assertFalse(LocalReferenceStability.resultFresh(0,s));
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.accept(s,pose(0),20,30,ROUTE));
        gate.discardResult(2*s);
        assertEquals(0,gate.count());
        assertNull(gate.accept(2*s,pose(0),20,30,ROUTE));
        assertEquals(0,gate.count());
        assertNull(gate.accept(3*s,pose(0),20,30,ROUTE));
        assertEquals(1,gate.count());
    }

    @Test public void stableLandmarkMajorityKeepsNormalConfirmation(){
        LocalReferenceStability gate=new LocalReferenceStability();
        for(int i=1;i<=2;i++)assertNull(gate.acceptRecovery(i,pose(0),20,30,ROUTE,new float[3],12));
        assertNotNull(gate.acceptRecovery(3,pose(0),20,30,ROUTE,new float[3],12));
    }
    @Test public void weakProvenanceRequiresExtraFrameEvenIfLaterEvidenceImproves(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.acceptRecovery(1,pose(0),20,30,ROUTE,new float[3],4));
        for(int i=2;i<=3;i++)assertNull(gate.acceptRecovery(i,pose(0),20,30,ROUTE,new float[3],12));
        assertEquals(4,gate.requiredCount());
        assertNotNull(gate.acceptRecovery(4,pose(0),20,30,ROUTE,new float[3],12));
    }
    @Test public void weakProvenanceNeverBypassesGeometryOrInvalidMatches(){
        LocalReferenceStability gate=new LocalReferenceStability();
        assertNull(gate.acceptRecovery(1,pose(0),8,30,ROUTE,new float[3],0));
        assertEquals(0,gate.count());
        assertNull(gate.acceptRecovery(2,pose(0),20,30,ROUTE,new float[3],-1));
        assertEquals(4,gate.requiredCount());
        assertNull(gate.acceptRecovery(3,pose(.08f),20,30,ROUTE,new float[3],4));
        assertEquals(1,gate.count());
    }
    @Test public void photoBridgeNeverAddsAVoteOrChangesConsensus(){
        LocalReferenceStability gate=new LocalReferenceStability();
        float[] camera=new float[3];
        assertFalse(gate.bridgePhoto(1,pose(0),ROUTE));
        assertNull(gate.acceptRecovery(2,pose(0),20,30,ROUTE,camera,12));
        assertTrue(gate.bridgePhoto(3,pose(.02f),ROUTE));
        assertEquals(1,gate.count());
        assertNull(gate.acceptRecovery(4,pose(0),20,30,ROUTE,camera,12));
        Pose confirmed=gate.acceptRecovery(5,pose(0),20,30,ROUTE,camera,12);
        assertNotNull(confirmed);assertEquals(0,confirmed.tx(),0);
    }
    @Test public void photoBridgeCannotChainOrExceedHalfOfPrecisionProfile(){
        LocalReferenceStability gate=new LocalReferenceStability(ArAccuracyProfile.PRECISION_3_CM);
        float[] camera=new float[3];
        assertNull(gate.acceptRecovery(1,pose(0),20,30,ROUTE,camera,12));
        assertFalse(gate.bridgePhoto(2,pose(.02f),ROUTE));assertEquals(0,gate.count());
        assertNull(gate.acceptRecovery(3,pose(0),20,30,ROUTE,camera,12));
        assertTrue(gate.bridgePhoto(4,pose(.01f),ROUTE));
        assertFalse(gate.bridgePhoto(5,pose(.01f),ROUTE));assertEquals(0,gate.count());
    }
    @Test public void diagnosticDistinguishesRealResetFromRepeatedFrame(){
        LocalReferenceStability gate=new LocalReferenceStability();
        gate.accept(1,pose(0),25,30,ROUTE);
        gate.accept(1,pose(.2f),25,30,ROUTE);
        assertEquals(LocalReferenceStability.ResetCause.NONE,gate.lastResetCause());
        assertEquals(1,gate.count());
        gate.accept(2,pose(.2f),25,30,ROUTE);
        assertEquals(LocalReferenceStability.ResetCause.GEOMETRY,gate.lastResetCause());
        gate.accept(3,null,0,30,ROUTE);
        assertEquals(LocalReferenceStability.ResetCause.MISSING_POSE,gate.lastResetCause());
        gate.accept(4,pose(0),25,30,ROUTE);
        gate.accept(22_000_000_004L,pose(0),25,30,ROUTE);
        assertEquals(LocalReferenceStability.ResetCause.EXPIRED,gate.lastResetCause());
    }
}
