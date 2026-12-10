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
    private static Pose yaw(float x,double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Pose(new float[]{x,0,0},new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
    }
    @Test public void shortRouteCorrectionsUseMetricToleranceAndTemporalEvidence(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,0);geom.add(0,0,.2);
        Pose raw=yaw(.0118f,.624);
        assertTrue(geom.displacement(p(0),raw)<.02);
        assertEquals(.0118f,g.observe(1,raw,geom).tx(),0);
        assertFalse(g.pending());assertFalse(g.recheckRequired());
        Pose medium=yaw(.038f,.624);
        assertTrue(geom.displacement(p(0),medium)<.05);
        for(int i=1;i<=4;i++)assertEquals(.0118f,g.observe(1+i*50_000_000L,medium,geom).tx(),0);
        assertTrue(g.pending());
        assertEquals(.038f,g.observe(250_000_001,medium,geom).tx(),0);
        assertFalse(g.pending());assertFalse(g.recheckRequired());assertTrue(g.backgroundCheckAdvised());
    }
    @Test public void longRouteRejectsEvenSubTenthDegreeRotation(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,0);geom.add(0,0,300);
        Pose raw=yaw(0,.09);
        assertTrue(geom.displacement(p(0),raw)>.4);
        for(int i=0;i<5;i++)assertEquals(0,g.observe(1+i*50_000_000L,raw,geom).getRotationQuaternion()[1],0);
        assertTrue(g.recheckRequired());
    }
    @Test public void boundedRotationsCannotAccumulatePastBaselineGeometry(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,5);
        for(int i=1;i<=3;i++){
            Pose raw=yaw(0,i*.18);
            assertEquals(raw.getRotationQuaternion()[1],g.observe(i*50_000_000L,raw,geom).getRotationQuaternion()[1],0);
        }
        Pose tooFar=yaw(0,.72);
        assertTrue(geom.displacement(p(0),tooFar)>.05);
        assertEquals(yaw(0,.54).getRotationQuaternion()[1],g.observe(200_000_000L,tooFar,geom).getRotationQuaternion()[1],0);
        assertTrue(g.pending());assertTrue(g.warningPreviewAllowed());
    }
    @Test public void largeGeometryBoxNeverUnderstatesCornerDisplacement(){
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        for(int i=0;i<70;i++)geom.add(i,0,i%3);
        Pose raw=yaw(.01f,.624);
        ArWorkspacePoseGate.Geometry single=new ArWorkspacePoseGate.Geometry();
        single.add(69,0,2);
        assertTrue(geom.displacement(p(0),raw)>=single.displacement(p(0),raw));
    }
    @Test public void invalidGeometryFailsClosed(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(Double.NaN,0,0);
        assertEquals(0,g.observe(1,p(.005f),geom).tx(),0);
        assertTrue(g.pending());
    }
    @Test public void workingToleranceNeverAcceptsMoreThanFiveCentimetres(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();geom.add(0,0,0);geom.add(0,0,1);
        for(int i=0;i<5;i++)g.observe(1+i*50_000_000L,p(.04f),geom);
        assertFalse(g.pending());assertTrue(g.backgroundCheckAdvised());
        assertEquals(.04,g.acceptedGeometryMetres(),.00001);
        for(int i=5;i<10;i++)assertEquals(.04f,g.observe(1+i*50_000_000L,p(.06f),geom).tx(),0);
        assertTrue(g.recheckRequired());assertTrue(g.warningPreviewAllowed());
        g.observe(500_000_001,p(.15f),geom);assertFalse(g.warningPreviewAllowed());
    }
    @Test public void sameFrameDisplacementSurvivesCommonWorldCoordinateChange(){
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,0);geom.add(1,2,3);geom.add(300,0,0);
        Pose expected=yaw(.02f,1),independent=yaw(.03f,1.01);
        Pose rebase=yaw(2,35);
        assertEquals(geom.displacement(expected,independent),
            geom.displacement(rebase.compose(expected),rebase.compose(independent)),.0001);
        assertEquals(0,geom.displacement(rebase.compose(expected),rebase.compose(expected)),0);
    }
    @Test public void smallCorrectionsAndResetRemainAvailable(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        assertEquals(.005f,g.observe(1,p(.005f)).tx(),0);
        assertFalse(g.pending());g.seed(p(4));
        assertEquals(4,g.observe(2,p(5)).tx(),0);assertTrue(g.pending());
    }

    @Test public void growingRouteRechecksPreviouslyAcceptedVisualRotation(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,0);geom.add(0,0,1);
        Pose correction=yaw(0,1);
        assertTrue(g.acceptBackground(correction,correction,geom));
        assertFalse(g.pending());
        geom.add(0,0,10);
        assertTrue(geom.displacement(p(0),correction)>.05);
        assertEquals(correction.getRotationQuaternion()[1],g.observe(1,correction,geom).getRotationQuaternion()[1],0);
        assertTrue(g.pending());assertTrue(g.recheckRequired());
        assertFalse(g.warningPreviewAllowed());
        assertFalse(g.acceptBackground(p(0),correction.inverse(),geom));
        g.seed(correction);
        assertFalse(g.pending());assertFalse(g.recheckRequired());
        g.observe(2,correction,geom);
        assertFalse(g.pending());
    }
    @Test public void expandingWithinBudgetDoesNotRequireFullRegistration(){
        ArWorkspacePoseGate g=new ArWorkspacePoseGate();g.seed(p(0));
        ArWorkspacePoseGate.Geometry geom=new ArWorkspacePoseGate.Geometry();
        geom.add(0,0,1);
        Pose correction=yaw(0,.1);
        assertTrue(g.acceptBackground(correction,correction,geom));
        geom.add(0,0,10);
        g.observe(1,correction,geom);
        assertFalse(g.pending());assertFalse(g.recheckRequired());
    }
}
