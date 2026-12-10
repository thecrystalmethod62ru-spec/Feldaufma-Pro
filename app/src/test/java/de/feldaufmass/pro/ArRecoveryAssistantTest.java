package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArRecoveryAssistantTest {
    @Test public void provisionalSingleControlRequiresExactlyOneMatchedPoint(){
        assertTrue(ArRecoveryAssistant.canUseSingleControl(false,1,1));
        assertFalse(ArRecoveryAssistant.canUseSingleControl(true,1,1));
        assertFalse(ArRecoveryAssistant.canUseSingleControl(false,1,0));
        assertFalse(ArRecoveryAssistant.canUseSingleControl(false,0,0));
        assertFalse(ArRecoveryAssistant.canUseSingleControl(false,2,2));
    }
    private final ArRecoveryAssistant a=new ArRecoveryAssistant();
    private ArRecoveryAssistant.Stage search(long now,int generation){
        return a.assess(now,generation,true,false,true,false,false,false);
    }
    @Test public void manualAdviceNeverRequiresWaitingForAnEstimate(){
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(0,1));
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(11999,1));
        assertEquals(ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED,search(12000,1));
    }
    @Test public void missingReferenceAndFailedInitRecommendManualImmediately(){
        assertEquals(ArRecoveryAssistant.Stage.NO_REFERENCE,a.assess(0,1,true,false,true,false,false,true));
        assertEquals(ArRecoveryAssistant.Stage.UNAVAILABLE,a.assess(1,1,true,false,true,true,false,false));
        assertEquals(ArRecoveryAssistant.Stage.PAUSED,a.assess(2,1,true,false,true,false,true,false));
    }
    @Test public void manualSelectionAndTrackingLossHavePriority(){
        assertEquals(ArRecoveryAssistant.Stage.MANUAL_ACTIVE,a.assess(0,1,true,true,true,true,true,true));
        assertEquals(ArRecoveryAssistant.Stage.TRACKING_WAIT,a.assess(1,1,true,false,false,true,true,true));
    }
    @Test public void generationChangeAndClockRollbackRestartAdviceTimer(){
        search(100,1);
        assertEquals(ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED,search(12100,1));
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(12101,2));
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(0,2));
    }
    @Test public void completedRecoveryAndManualCancellationResetTimer(){
        search(0,1);
        assertEquals(ArRecoveryAssistant.Stage.IDLE,a.assess(20000,1,false,false,true,false,false,false));
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(20001,1));
        assertEquals(ArRecoveryAssistant.Stage.MANUAL_ACTIVE,a.assess(40000,1,true,true,true,false,false,false));
        assertEquals(ArRecoveryAssistant.Stage.SEARCH,search(40001,1));
    }
}
