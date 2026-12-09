package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArWorkspacePoseGateTest {
    private static Pose p(float x){return Pose.makeTranslation(x,0,0);}
    @Test public void transientJumpNeverBecomesWorkspace(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        assertEquals(0,g.observe(1,p(.12f)).tx(),0);assertTrue(g.pending());
        assertEquals(0,g.observe(50_000_001,p(.12f)).tx(),0);
        assertEquals(0,g.observe(100_000_001,p(0)).tx(),0);assertFalse(g.pending());
    }
    @Test public void onlyFreshConsistentFramesCanConfirm(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        for(int i=0;i<8;i++)assertEquals(0,g.observe(1,p(.12f)).tx(),0);
        for(int i=1;i<4;i++)assertEquals(0,g.observe(1+i*50_000_000L,p(.12f)).tx(),0);
        assertEquals(.12f,g.observe(200_000_001,p(.12f)).tx(),0);assertFalse(g.pending());
    }
    @Test public void pauseAndDisagreementRestartEvidence(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        for(int i=0;i<4;i++)g.observe(1+i*50_000_000L,p(.12f));
        g.interrupt();
        assertEquals(0,g.observe(200_000_001,p(.12f)).tx(),0);
        assertEquals(0,g.observe(250_000_001,p(.18f)).tx(),0);
        assertEquals(0,g.observe(500_000_001,p(.18f)).tx(),0);assertTrue(g.pending());
    }
    @Test public void smallCorrectionsAndResetRemainAvailable(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        assertEquals(.005f,g.observe(1,p(.005f)).tx(),0);
        assertFalse(g.pending());g.seed(p(4));
        assertEquals(4,g.observe(2,p(5)).tx(),0);assertTrue(g.pending());
    }
}
