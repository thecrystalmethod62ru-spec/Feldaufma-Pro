package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArVisualCorrectionGateTest {
    private static Pose p(float x){return Pose.makeTranslation(x,0,0);}
    private static Pose yaw(float x,double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Pose(new float[]{x,0,0},new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
    }
    private static ArWorkspacePoseGate.Geometry geometry(){
        ArWorkspacePoseGate.Geometry g=new ArWorkspacePoseGate.Geometry();
        g.add(0,0,0);g.add(0,0,2);g.add(1,0,1);return g;
    }
    @Test public void commonWorldRebaseDoesNotChangeLocalCorrection(){
        Pose expected=yaw(1,25),independent=expected.compose(p(.03f));
        Pose rebase=yaw(4,-70);
        Pose first=ArVisualCorrectionGate.relative(expected,independent);
        Pose second=ArVisualCorrectionGate.relative(rebase.compose(expected),rebase.compose(independent));
        assertEquals(.03,first.tx(),.00001);
        assertEquals(0,geometry().displacement(first,second),.00001);
    }
    @Test public void requiresThreeIndependentConsistentCandidates(){
        ArVisualCorrectionGate gate=new ArVisualCorrectionGate();
        Object anchor=new Object();ArWorkspacePoseGate.Geometry g=geometry();
        assertNull(gate.accept(1,p(.03f),12,20,g,1,1,anchor));
        assertNull(gate.accept(500_000_001,p(.032f),12,20,g,1,1,anchor));
        assertNotNull(gate.accept(1_000_000_001,p(.028f),12,20,g,1,1,anchor));
    }
    @Test public void lateAnchorJumpCannotCarryASmallVerifiedOffsetAcrossTheRoute(){
        Pose displayed=p(0),relative=p(.018f);
        ArWorkspacePoseGate.Geometry g=geometry();
        assertTrue(ArVisualCorrectionGate.bounded(relative,g));
        assertTrue(ArVisualCorrectionGate.boundedTransition(displayed,p(.02f).compose(relative),g));
        assertFalse(ArVisualCorrectionGate.boundedTransition(displayed,p(.08f).compose(relative),g));
        g.add(1000,0,0);
        assertFalse(ArVisualCorrectionGate.boundedTransition(displayed,yaw(0,.01),g));
    }
    @Test public void sequentialBackgroundCorrectionsCannotRenewTheirOwnDriftBudget(){
        ArWorkspacePoseGate gate=new ArWorkspacePoseGate();
        ArWorkspacePoseGate.Geometry g=geometry();
        gate.seed(p(0));
        assertTrue(gate.acceptBackground(p(.02f),p(.02f),g));
        assertTrue(gate.acceptBackground(p(.04f),p(.02f),g));
        assertFalse(gate.acceptBackground(p(.06f),p(.02f),g));
        assertTrue(gate.recheckRequired());
        assertEquals(.04,gate.observe(1,p(.06f),g).tx(),1e-6);
        gate.seed(p(.06f));
        assertFalse(gate.pending());
        assertTrue(gate.acceptBackground(p(.07f),p(.01f),g));
    }

    @Test public void lowerConsensusNeedsFourFramesAndRejectsDuplicate(){
        ArVisualCorrectionGate gate=new ArVisualCorrectionGate();
        Object anchor=new Object();ArWorkspacePoseGate.Geometry g=geometry();
        for(int i=1;i<=3;i++)assertNull(gate.accept(i,p(.03f),15,35,g,1,1,anchor));
        assertNull(gate.accept(3,p(.03f),15,35,g,1,1,anchor));
        assertNotNull(gate.accept(4,p(.03f),15,35,g,1,1,anchor));
    }
    @Test public void contradictoryOrOversizedCorrectionsNeverConfirm(){
        ArVisualCorrectionGate gate=new ArVisualCorrectionGate();
        Object anchor=new Object();ArWorkspacePoseGate.Geometry g=geometry();
        for(int i=1;i<10;i++)assertNull(gate.accept(i,p(i%2==0?.04f:-.04f),12,20,g,1,1,anchor));
        for(int i=10;i<15;i++)assertNull(gate.accept(i,p(.06f),12,20,g,1,1,anchor));
        assertFalse(ArVisualCorrectionGate.bounded(yaw(0,2),g));
    }
    @Test public void mapSessionAnchorAndTimeChangesDiscardPriorEvidence(){
        ArVisualCorrectionGate gate=new ArVisualCorrectionGate();
        Object a=new Object(),b=new Object();ArWorkspacePoseGate.Geometry g=geometry();
        assertNull(gate.accept(1,p(.02f),12,20,g,1,1,a));
        assertNull(gate.accept(2,p(.02f),12,20,g,1,1,a));
        assertNull(gate.accept(3,p(.02f),12,20,g,2,1,a));
        assertNull(gate.accept(4,p(.02f),12,20,g,2,2,a));
        assertNull(gate.accept(5,p(.02f),12,20,g,2,2,b));
        assertNull(gate.accept(4_000_000_005L,p(.02f),12,20,g,2,2,b));
        assertEquals(1,gate.count());
    }
}
