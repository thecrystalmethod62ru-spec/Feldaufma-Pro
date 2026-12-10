package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArCameraDirectionLearningTest {
    private static long sec(long n){return n*1_000_000_000L;}
    private static double rad(double n){return Math.toRadians(n);}
    private final float[] p={0,0,0};
    @Test public void twoUnhelpfulTurnsTemporarilySuppressOnlyThatDirection(){
        ArCameraDirectionLearning h=new ArCameraDirectionLearning();
        h.issued(sec(1),p,0,200,20,1);
        h.observe(sec(2),p,rad(12),200,20,false,false);
        h.issued(sec(3),p,rad(12),200,20,1);
        h.observe(sec(4),p,rad(24),200,20,false,false);
        assertFalse(h.allow(sec(5),p,rad(24),1));
        assertTrue(h.allow(sec(5),p,rad(24),-1));
        assertTrue(h.allow(sec(5),new float[]{1,0,0},rad(24),1));
        assertTrue(h.allow(sec(10),p,rad(24),1));
    }
    @Test public void improvedMatchesClearPriorFailure(){
        ArCameraDirectionLearning h=new ArCameraDirectionLearning();
        h.issued(sec(1),p,0,200,20,1);
        h.observe(sec(2),p,rad(12),200,20,false,false);
        h.issued(sec(3),p,rad(12),200,20,1);
        h.observe(sec(4),p,rad(24),200,28,false,false);
        h.issued(sec(5),p,rad(24),200,28,1);
        h.observe(sec(6),p,rad(36),200,28,false,false);
        assertTrue(h.allow(sec(7),p,rad(36),1));
    }
    @Test public void unrelatedMotionOrChangedSceneDoesNotCountAsFailure(){
        ArCameraDirectionLearning h=new ArCameraDirectionLearning();
        h.issued(sec(1),p,0,200,20,1);
        h.observe(sec(2),p,rad(-12),200,0,false,false);
        h.issued(sec(3),p,0,200,20,1);
        h.observe(sec(4),p,rad(12),400,0,false,false);
        h.issued(sec(5),p,0,200,20,1);
        h.observe(sec(6),p,rad(12),200,20,false,false);
        assertTrue(h.allow(sec(7),p,rad(12),1));
    }
}
