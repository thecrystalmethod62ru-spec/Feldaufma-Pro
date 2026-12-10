package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceLoadPolicyTest {
    @Test public void backgroundCheckOnlyWhenDeviceHasCapacity(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(0,false,0);
        assertTrue(p.allowBackgroundCheck(30));
        assertFalse(p.allowBackgroundCheck(27.9));
        assertEquals(5000,p.backgroundCheckInterval(false));
        assertEquals(1500,p.backgroundCheckInterval(true));
        p.update(0,true,100);
        assertFalse(p.allowBackgroundCheck(30));
        p.update(2,false,200);
        assertFalse(p.allowBackgroundCheck(30));
    }
    @Test public void normalLoadRespectsFrameRateAndWorkDuration(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(0,false,0);
        assertEquals(350,p.captureInterval(30));
        assertEquals(750,p.captureInterval(20));
        assertEquals(1500,p.captureInterval(17));
        assertEquals(2000,p.recoveryInterval(30,6000));
        assertEquals(2500,p.recoveryInterval(30,Long.MAX_VALUE));
    }
    @Test public void foregroundRecoveryAcceleratesOnlyWithCoolStableRendering(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(0,false,0);
        assertEquals(150,p.recoveryInterval(30,34));
        assertEquals(150,p.recoveryInterval(28,60));
        assertEquals(350,p.recoveryInterval(27.9,34));
        assertEquals(750,p.recoveryInterval(20,34));
        assertEquals(350,p.captureInterval(30));
        assertEquals(300,p.recoveryInterval(30,900));
        p.update(1,false,1000);
        assertEquals(350,p.recoveryInterval(30,34));
        p.update(2,false,2000);
        assertEquals(1500,p.recoveryInterval(30,34));
    }
    @Test public void productiveSearchKeepsSubmitDeadlineAndWorkerRest(){
        LocalReferenceLoadPolicy policy=new LocalReferenceLoadPolicy();
        assertEquals(1150,policy.nextRecoveryAttempt(1030,1150,30,30,true,false));
        assertEquals(1180,policy.nextRecoveryAttempt(1060,1150,30,60,true,false));
        assertEquals(1225,policy.nextRecoveryAttempt(1075,1150,30,75,true,false));
        assertEquals(1180,policy.nextRecoveryAttempt(1030,1150,30,30,false,false));
        assertEquals(3530,policy.nextRecoveryAttempt(1030,1150,30,30,true,true));
        assertEquals(1380,policy.nextRecoveryAttempt(1030,1150,26,30,true,false));
        policy.update(1,false,0);
        assertEquals(1380,policy.nextRecoveryAttempt(1030,1150,30,30,true,false));
        policy.update(1,true,1);
        assertEquals(2030,policy.nextRecoveryAttempt(1030,1150,30,30,true,false));
    }
    @Test public void batterySaverNeverAcceleratesSlowRendering(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(0,true,0);
        assertEquals(1000,p.captureInterval(30));
        assertEquals(1500,p.captureInterval(17));
        assertEquals(1000,p.recoveryInterval(30,0));
        assertFalse(p.paused());
        p.update(0,false,2000);
        assertEquals(350,p.captureInterval(30));
    }
    @Test public void severeHeatSlowsWorkAndCriticalHeatStopsNewScans(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(2,false,0);
        assertEquals(1500,p.captureInterval(30));
        p.update(3,false,2000);
        assertEquals(4000,p.captureInterval(30));
        assertEquals(5000,p.recoveryInterval(30,0));
        assertFalse(p.paused());
        p.update(4,true,4000);
        assertTrue(p.paused());
        assertFalse(p.allowSurfaceFallback());
        assertFalse(p.warning().isEmpty());
    }
    @Test public void coolingRequiresStableLowerSeverity(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(4,false,0);
        p.update(2,false,2000);
        for(long t=4000;t<=20000;t+=2000)p.update(2,false,t);
        p.update(2,false,21000);
        assertTrue(p.paused());
        p.update(3,false,22000);
        for(long t=24000;t<=40000;t+=2000)p.update(3,false,t);
        p.update(3,false,41000);
        assertTrue(p.paused());
        p.update(3,false,42000);
        assertFalse(p.paused());
        assertEquals(4000,p.captureInterval(30));
        p.update(0,false,44000);
        p.update(4,false,45000);
        assertTrue(p.paused());
        p.update(0,false,46000);
        for(long t=48000;t<=66000;t+=2000)p.update(0,false,t);
        assertFalse(p.paused());
        assertEquals(350,p.captureInterval(30));
    }
    @Test public void unavailableThermalSensorCannotClearHeatWarning(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(4,false,0);
        p.update(-1,true,100000);
        assertTrue(p.paused());
        p.update(-1,false,200000);
        assertTrue(p.paused());
        LocalReferenceLoadPolicy oldAndroid=new LocalReferenceLoadPolicy();
        oldAndroid.update(-1,true,0);
        assertFalse(oldAndroid.paused());
        assertEquals(1000,oldAndroid.captureInterval(30));
    }
    @Test public void delayedSearchesSuspendOnlyOptionalAccelerationUntilRecovery(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        assertTrue(p.allowAdaptiveSearch(30,0));
        p.observeSearch(100,300,true);
        p.observeSearch(200,350,true);
        assertTrue(p.allowAdaptiveSearch(30,200));
        p.observeSearch(300,400,true);
        assertFalse(p.allowAdaptiveSearch(30,300));
        assertEquals(150,p.recoveryInterval(30,30));
        assertTrue(p.allowBackgroundCheck(30));
        p.observeSearch(400,50,true);
        p.observeSearch(500,50,true);
        assertFalse(p.allowAdaptiveSearch(30,500));
        p.observeSearch(600,50,true);
        assertTrue(p.allowAdaptiveSearch(30,600));
    }
    @Test public void staleFramesTriggerBackoffEvenWhenSolverIsFastAndOldPressureExpires(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.observeSearch(100,20,false);
        p.observeSearch(200,20,false);
        assertFalse(p.allowAdaptiveSearch(30,200));
        assertFalse(p.allowAdaptiveSearch(30,30200));
        assertTrue(p.allowAdaptiveSearch(30,30201));
        p.observeSearch(30300,20,true);
        assertTrue(p.allowAdaptiveSearch(30,30300));
        assertFalse(p.allowAdaptiveSearch(27,30300));
        p.update(0,true,30300);
        assertFalse(p.allowAdaptiveSearch(30,30300));
    }
    @Test public void backgroundGapDoesNotCountAsObservedCooling(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(4,false,0);
        p.update(0,false,2000);
        p.update(0,false,4000);
        p.update(0,false,60000);
        assertTrue(p.paused());
        for(long t=62000;t<80000;t+=2000){
            p.update(0,false,t);
            assertTrue(p.paused());
        }
        p.update(0,false,80000);
        assertFalse(p.paused());
    }
    @Test public void failedThermalReadingRestartsCoolingWindow(){
        LocalReferenceLoadPolicy p=new LocalReferenceLoadPolicy();
        p.update(4,false,0);
        for(long t=2000;t<=18000;t+=2000)p.update(0,false,t);
        p.update(-1,false,20000);
        p.update(0,false,22000);
        assertTrue(p.paused());
        for(long t=24000;t<=42000;t+=2000)p.update(0,false,t);
        assertFalse(p.paused());
    }
}
