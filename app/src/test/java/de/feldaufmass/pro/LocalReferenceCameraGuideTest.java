package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceCameraGuideTest {
    private static final float[] ORIGIN={0,0,0};
    private static float[] yaw(double degrees){
        double half=Math.toRadians(degrees)/2;
        return new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)};
    }
    @Test public void relativeDirectionRequiresImprovementAndComparableMotion(){
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        assertFalse(guide.observe(1_000_000_000L,ORIGIN,yaw(0),200,4,false,false).startsWith("Vorsichtig"));
        assertTrue(guide.observe(2_000_000_000L,ORIGIN,yaw(-12),200,9,false,false).contains("rechts"));
        assertFalse(guide.observe(3_000_000_000L,ORIGIN,yaw(-22),200,8,false,false).startsWith("Vorsichtig"));
        assertTrue(guide.observe(4_000_000_000L,ORIGIN,yaw(-10),200,14,false,false).contains("links"));
        assertFalse(guide.observe(5_000_000_000L,new float[]{1,0,0},yaw(0),200,30,false,false).startsWith("Vorsichtig"));
        guide.reset();
        assertFalse(guide.observe(6_000_000_000L,ORIGIN,yaw(20),200,40,false,false).startsWith("Vorsichtig"));
    }
    @Test public void candidateAndWeakEvidenceTakePriority(){
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        assertTrue(guide.observe(1,ORIGIN,yaw(0),40,2,false,false).contains("Strukturierte"));
        assertTrue(guide.observe(2,ORIGIN,yaw(0),200,15,false,true).contains("breiter"));
        assertTrue(guide.observe(3,ORIGIN,yaw(0),200,20,true,false).contains("ruhig"));
    }
    @Test public void overlayCuesExpireWhenCameraTurnsOrFrameBecomesOld(){
        assertEquals(LocalReferenceCameraGuide.Cue.LEFT,LocalReferenceCameraGuide.cue("Vorsichtig weiter nach links schwenken",false));
        assertEquals(LocalReferenceCameraGuide.Cue.RIGHT,LocalReferenceCameraGuide.cue("Vorsichtig weiter nach rechts schwenken",false));
        assertEquals(LocalReferenceCameraGuide.Cue.SLOW,LocalReferenceCameraGuide.cue("Kamera ruhig halten",true));
        assertEquals(LocalReferenceCameraGuide.Cue.HOLD,LocalReferenceCameraGuide.cue("Kamera ruhig halten – Position wird bestätigt",false));
        assertEquals(LocalReferenceCameraGuide.Cue.NONE,LocalReferenceCameraGuide.cue("",false));
        assertTrue(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,Math.toRadians(179),Math.toRadians(-179)));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,4_000_000_000L,0,0));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,0,Math.toRadians(12)));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,0,Double.NaN));
    }
    @Test public void angularSpeedUsesFrameTimeAndQuaternionSignInvariant(){
        assertTrue(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,yaw(15)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,yaw(2)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_000_000_000L,yaw(90)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,new float[]{0,0,0,-1}));
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(new float[]{(float)Math.sqrt(.5),0,0,(float)Math.sqrt(.5)})));
    }
}
