package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArDetectorRetryPolicyTest {
    private static long sec(long n){return n*1_000_000_000L;}
    private static void miss(ArDetectorRetryPolicy p,long n){
        assertEquals(0,p.threshold(sec(n)));
        p.observe(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"",false);
    }
    @Test public void twoMissesTriggerOneTrialThenReturnToNormal(){
        ArDetectorRetryPolicy p=new ArDetectorRetryPolicy();
        miss(p,1);miss(p,2);
        assertEquals(6,p.threshold(sec(3)));
        p.observe(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"",false);
        miss(p,4);miss(p,5);miss(p,6);
        assertEquals(6,p.threshold(sec(7)));
        p.observe(ArRecoveryStrategy.Cause.UNKNOWN,"",true);
        assertEquals(0,p.threshold(sec(8)));
    }
    @Test public void badImageOrGeometricRejectionDoesNotTriggerMoreSensitivity(){
        ArDetectorRetryPolicy p=new ArDetectorRetryPolicy();
        miss(p,1);
        assertEquals(0,p.threshold(sec(2)));
        p.observe(ArRecoveryStrategy.Cause.TOO_FEW_FEATURES,"Mehr Licht",false);
        miss(p,3);
        assertEquals(0,p.threshold(sec(4)));
        p.observe(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED,"",false);
        assertEquals(0,p.threshold(sec(5)));
    }
    @Test public void longGapAndDuplicateTimestampClearPendingTrial(){
        ArDetectorRetryPolicy p=new ArDetectorRetryPolicy();
        miss(p,1);miss(p,2);
        assertEquals(0,p.threshold(sec(13)));
        miss(p,14);miss(p,15);
        assertEquals(0,p.threshold(sec(15)));
        assertEquals(0,p.threshold(sec(16)));
    }
    @Test public void twoUnproductiveSensitivityTrialsIncreaseCooldownButDoNotStopNormalSearch(){
        ArDetectorRetryPolicy p=new ArDetectorRetryPolicy();
        miss(p,1);miss(p,2);
        assertEquals(6,p.threshold(sec(3)));
        p.observe(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"",false);
        miss(p,4);miss(p,5);miss(p,6);
        assertEquals(6,p.threshold(sec(7)));
        p.observe(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"",false);
        for(int i=8;i<19;i++)miss(p,i);
        assertEquals(6,p.threshold(sec(19)));
        p.observe(ArRecoveryStrategy.Cause.UNKNOWN,"",true);
        miss(p,20);miss(p,21);miss(p,22);
        assertEquals(6,p.threshold(sec(23)));
    }
}
