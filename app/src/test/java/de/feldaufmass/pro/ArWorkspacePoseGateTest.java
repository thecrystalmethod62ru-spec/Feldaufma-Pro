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
    @Test public void onlyFreshConsistentFramesRequestVisualRecheck(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        for(int i=0;i<8;i++)assertEquals(0,g.observe(1,p(.12f)).tx(),0);
        for(int i=1;i<4;i++)assertEquals(0,g.observe(1+i*50_000_000L,p(.12f)).tx(),0);
        assertEquals(0,g.observe(200_000_001,p(.12f)).tx(),0);assertTrue(g.pending());assertTrue(g.recheckRequired());
    }
    @Test public void pauseAndDisagreementRestartEvidence(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        for(int i=0;i<4;i++)g.observe(1+i*50_000_000L,p(.12f));
        g.interrupt();
        assertEquals(0,g.observe(200_000_001,p(.12f)).tx(),0);
        assertEquals(0,g.observe(250_000_001,p(.18f)).tx(),0);
        assertEquals(0,g.observe(500_000_001,p(.18f)).tx(),0);assertTrue(g.pending());
    }
    @Test public void cumulativeSmallStepsCannotBypassGate(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        assertEquals(.009f,g.observe(1,p(.009f)).tx(),0);
        assertEquals(.018f,g.observe(50_000_001,p(.018f)).tx(),0);
        assertEquals(.018f,g.observe(100_000_001,p(.027f)).tx(),0);
        assertTrue(g.pending());
        assertEquals(.018f,g.observe(150_000_001,p(.036f)).tx(),0);
        assertEquals(.018f,g.observe(200_000_001,p(.045f)).tx(),0);
        assertEquals(.009f,g.observe(250_000_001,p(.009f)).tx(),0);
        assertFalse(g.pending());
    }
    @Test public void freshVisualRegistrationEstablishesNewBaseline(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        for(int i=0;i<5;i++)g.observe(1+i*50_000_000L,p(.12f));
        assertTrue(g.recheckRequired());
        assertEquals(0,g.observe(250_000_001,p(.12f)).tx(),0);
        g.seed(p(.12f));
        assertFalse(g.pending());assertFalse(g.recheckRequired());
        assertEquals(.129f,g.observe(250_000_001,p(.129f)).tx(),0);
        assertEquals(.138f,g.observe(300_000_001,p(.138f)).tx(),0);
        assertEquals(.138f,g.observe(350_000_001,p(.147f)).tx(),0);
        assertTrue(g.pending());
    }
    @Test public void reportedRotationJumpCannotMoveWorkspaceWithoutVisualRegistration(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        double half=Math.toRadians(.627)/2;
        Pose shifted=new Pose(new float[]{.0104f,0,0},new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
        for(int i=0;i<50;i++){
            Pose held=g.observe(1+i*33_333_333L,shifted);
            assertEquals(0,held.tx(),0);
            assertEquals(0,held.getRotationQuaternion()[1],0);
        }
        assertTrue(g.pending());assertTrue(g.recheckRequired());
        g.interrupt();
        assertTrue(g.recheckRequired());
        assertEquals(0,g.observe(2_000_000_001L,p(0)).tx(),0);
        assertFalse(g.pending());assertFalse(g.recheckRequired());
    }
    @Test public void smallCorrectionsAndResetRemainAvailable(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        assertEquals(.005f,g.observe(1,p(.005f)).tx(),0);
        assertFalse(g.pending());g.seed(p(4));
        assertEquals(4,g.observe(2,p(5)).tx(),0);assertTrue(g.pending());
    }
}
