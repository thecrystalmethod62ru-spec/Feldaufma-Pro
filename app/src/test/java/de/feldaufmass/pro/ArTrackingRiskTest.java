package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArTrackingRiskTest {
    private static final float[] Q={0,0,0,1};
    @Test public void risingDriftWarnsBeforeWorkingLimitAndClearsOnGoodCheck(){
        Object anchor=new Object();ArTrackingRisk risk=new ArTrackingRisk(ArAccuracyProfile.WORKING_5_CM);
        risk.observe(0,1,anchor,1,Q,false);
        risk.checked(100,anchor,.031);assertEquals(ArTrackingRisk.Level.NONE,risk.level());
        risk.checked(200,anchor,.033);assertEquals(ArTrackingRisk.Level.DRIFT,risk.level());assertTrue(risk.checkSoon());
        risk.checked(300,anchor,.01);assertEquals(ArTrackingRisk.Level.NONE,risk.level());
    }
    @Test public void precisionProfileScalesEarlyWarningAndDoesNotCarryAcrossAnchors(){
        Object a=new Object(),b=new Object();ArTrackingRisk risk=new ArTrackingRisk(ArAccuracyProfile.PRECISION_3_CM);
        risk.observe(0,1,a,1,Q,false);
        risk.checked(100,a,.02);risk.checked(200,a,.02);
        assertEquals(ArTrackingRisk.Level.DRIFT,risk.level());
        risk.observe(300,1,b,300000001L,Q,false);assertEquals(ArTrackingRisk.Level.NONE,risk.level());
        risk.checked(400,a,.05);assertEquals(ArTrackingRisk.Level.NONE,risk.level());
    }
    @Test public void missingEvidenceIsNotMetricDriftAndExpires(){
        Object a=new Object();ArTrackingRisk risk=new ArTrackingRisk();
        risk.observe(0,1,a,1,Q,false);
        risk.checked(100,a,Double.NaN);risk.checked(200,a,Double.NaN);
        assertEquals(ArTrackingRisk.Level.WEAK_EVIDENCE,risk.level());assertTrue(risk.checkSoon());assertFalse(risk.reinforce(200));
        risk.observe(12500,1,a,12500000001L,Q,false);assertEquals(ArTrackingRisk.Level.NONE,risk.level());
    }
    @Test public void fastMovementNeedsSustainedSignalAndClearsAfterQuietPeriod(){
        Object a=new Object();ArTrackingRisk risk=new ArTrackingRisk();
        for(int i=0;i<=3;i++){
            double half=Math.toRadians(30*i)/2;
            risk.observe(i*200,1,a,1+i*200000000L,new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)},false);
        }
        assertEquals(ArTrackingRisk.Level.MOTION,risk.level());assertFalse(risk.checkSoon());
        float[] q={0,(float)Math.sin(Math.PI/4),0,(float)Math.cos(Math.PI/4)};
        for(int i=4;i<=8;i++)risk.observe(i*200,1,a,1+i*200000000L,q,false);
        assertEquals(ArTrackingRisk.Level.NONE,risk.level());
    }
    @Test public void reinforcementRequiresFreshIndependentAgreement(){
        Object a=new Object();ArTrackingRisk risk=new ArTrackingRisk(ArAccuracyProfile.WORKING_5_CM);
        risk.observe(0,1,a,1,Q,true);
        assertFalse(risk.reinforce(0));
        risk.checked(100,a,.01);assertTrue(risk.reinforce(200));
        assertFalse(risk.reinforce(5101));
        risk.checked(5200,a,.031);assertFalse(risk.reinforce(5200));
        risk.checked(5300,a,.01);assertTrue(risk.reinforce(5300));
        risk.observe(5400,2,a,5400000001L,Q,true);assertFalse(risk.reinforce(5400));
    }
    @Test public void missingEvidenceRequestsReinforcementOnlyAfterRecoveryOfAgreement(){
        Object a=new Object();ArTrackingRisk risk=new ArTrackingRisk();
        risk.observe(0,1,a,1,Q,false);
        risk.checked(100,a,Double.NaN);risk.checked(200,a,Double.NaN);
        assertTrue(risk.checkSoon());assertFalse(risk.reinforce(200));
        risk.checked(300,a,.01);assertTrue(risk.reinforce(300));
        assertFalse(risk.reinforce(10300));
    }
    @Test public void resourcePolicyDoesNotAllowReinforcementUnderLoad(){
        LocalReferenceLoadPolicy policy=new LocalReferenceLoadPolicy();
        assertTrue(policy.allowReferenceReinforcement(30));
        assertFalse(policy.allowReferenceReinforcement(24));
        policy.update(0,true,0);assertFalse(policy.allowReferenceReinforcement(30));
        policy.update(1,false,10);assertFalse(policy.allowReferenceReinforcement(30));
    }
    @Test public void localCoverageReinforcementRequiresIndependentAgreementWithoutExtendingRiskTimer(){
        Object a=new Object();ArTrackingRisk risk=new ArTrackingRisk(ArAccuracyProfile.WORKING_5_CM);
        risk.observe(0,1,a,1,Q,false);
        assertFalse(risk.reinforceForCoverage(0));
        risk.checked(100,a,.01);
        assertTrue(risk.reinforceForCoverage(200));
        assertFalse(risk.reinforce(200));
        assertFalse(risk.reinforceForCoverage(5101));
        risk.checked(5200,a,.04);
        assertFalse(risk.reinforceForCoverage(5200));
    }
}
