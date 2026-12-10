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
        p.update(2,false,21000);
        assertTrue(p.paused());
        p.update(3,false,22000);
        p.update(3,false,41000);
        assertTrue(p.paused());
        p.update(3,false,42000);
        assertFalse(p.paused());
        assertEquals(4000,p.captureInterval(30));
        p.update(0,false,44000);
        p.update(4,false,45000);
        assertTrue(p.paused());
        p.update(0,false,46000);
        p.update(0,false,66000);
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
}
