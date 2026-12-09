package de.feldaufmass.pro;

import java.util.*;
import org.junit.Test;
import org.opencv.core.Point3;
import static org.junit.Assert.*;

public class LocalReferenceVisualLinkTest {
    private static final double[] CV={1,0,0,0,-1,0,0,0,-1};
    private static float[] pose(float x,float y,float z){return new float[]{x,y,z,0,0,0,1};}
    @Test public void cameraAxisConversionDoesNotInventShift(){
        LocalReferenceVisualLink.Agreement a=new LocalReferenceVisualLink.Agreement(pose(1,2,3),CV,new double[]{-1,2,3});
        assertEquals(0,a.translation,1e-10);assertEquals(0,a.angle,1e-10);
        assertEquals(0,a.shift(new Point3(4,5,6)),1e-10);
        assertTrue(a.cameraAcceptable(false));assertTrue(a.pointAcceptable(new Point3(4,5,6),false));
    }
    @Test public void wrongMetricPoseCannotBeRescuedByVisualMatches(){
        LocalReferenceVisualLink.Agreement a=new LocalReferenceVisualLink.Agreement(pose(0,0,0),CV,new double[]{-.03,0,0});
        assertEquals(.03,a.translation,1e-10);assertFalse(a.cameraAcceptable(true));
        a=new LocalReferenceVisualLink.Agreement(pose(0,0,0),CV,new double[]{-.015,0,0});
        assertTrue(a.cameraAcceptable(true));assertFalse(a.cameraAcceptable(false));
    }
    @Test public void rotationLimitAndPointLeverArmAreIndependent(){
        double angle=Math.toRadians(.3),c=Math.cos(angle),s=Math.sin(angle);
        double[] r={c,0,s,0,-1,0,s,0,-c};
        LocalReferenceVisualLink.Agreement a=new LocalReferenceVisualLink.Agreement(pose(0,0,0),r,new double[3]);
        assertEquals(angle,a.angle,1e-9);assertTrue(a.cameraAcceptable(false));
        assertTrue(a.pointAcceptable(new Point3(1,0,0),false));
        assertFalse(a.pointAcceptable(new Point3(5,0,0),false));
    }
    @Test public void twoViewsNeedTranslationAndSharedWitnesses(){
        Set<Integer> a=new HashSet<>(Arrays.asList(1,2,3,4,5));
        Set<Integer> b=new HashSet<>(Arrays.asList(1,2,3,4,6));
        assertFalse(LocalReferenceVisualLink.independent(pose(0,0,0),pose(.05f,0,0),a,b));
        assertTrue(LocalReferenceVisualLink.independent(pose(0,0,0),pose(.15f,0,0),a,b));
        b.remove(4);
        assertFalse(LocalReferenceVisualLink.independent(pose(0,0,0),pose(.15f,0,0),a,b));
    }
    @Test public void unconfirmedAndLegacyLinksCannotSeedVisualFallback(){
        assertTrue(LocalReferenceVisualLink.eligible(0,1));
        assertFalse(LocalReferenceVisualLink.eligible(1,1));
        assertTrue(LocalReferenceVisualLink.eligible(1,2));
        assertFalse(LocalReferenceVisualLink.eligible(LocalReferenceSelection.UNKNOWN_LEVEL,255));
    }
}
