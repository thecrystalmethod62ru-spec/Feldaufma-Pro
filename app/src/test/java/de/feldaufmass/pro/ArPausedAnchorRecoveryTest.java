package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArPausedAnchorRecoveryTest {
    @Test public void stablePausedAnchorTriggersOnlyAfterFiveSeconds(){
        ArPausedAnchorRecovery recovery=new ArPausedAnchorRecovery();
        assertFalse(recovery.observe(0,true));
        assertFalse(recovery.observe(4999,true));
        assertTrue(recovery.observe(5000,true));
        assertFalse(recovery.observe(5001,true));
        assertTrue(recovery.observe(10000,true));
    }
    @Test public void localAnchorRecoveryCancelsFallback(){
        ArPausedAnchorRecovery recovery=new ArPausedAnchorRecovery();
        assertFalse(recovery.observe(100,true));
        assertFalse(recovery.observe(4900,false));
        assertFalse(recovery.observe(5000,true));
        assertFalse(recovery.observe(9999,true));
        assertTrue(recovery.observe(10000,true));
    }
    @Test public void backgroundTimeDoesNotCountTowardGrace(){
        ArPausedAnchorRecovery recovery=new ArPausedAnchorRecovery();
        recovery.observe(100,true);recovery.observe(3000,true);
        recovery.reset();
        assertFalse(recovery.observe(60000,true));
        assertFalse(recovery.observe(64999,true));
        assertTrue(recovery.observe(65000,true));
    }
    @Test public void clockRollbackCannotTriggerPrematureFallback(){
        ArPausedAnchorRecovery recovery=new ArPausedAnchorRecovery();
        recovery.observe(10000,true);
        assertFalse(recovery.observe(50,true));
        assertFalse(recovery.observe(5049,true));
        assertTrue(recovery.observe(5050,true));
    }
}
