package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArLocalCoverageTest {
    @Test public void qualityRequiresReliableSpatialCoverageNotJustPointCount(){
        ArLocalCoverage weak=new ArLocalCoverage(1000,30,8,8,0,0);
        assertEquals("ausreichend",weak.quality);assertEquals(ArLocalCoverage.Deficit.PROVENANCE,weak.deficit);
        assertEquals("ausreichend",new ArLocalCoverage(100,20,3,3,72,5).quality);
        ArLocalCoverage strong=new ArLocalCoverage(100,20,3,3,72,12);
        assertEquals("gut",strong.quality);assertEquals(ArLocalCoverage.Deficit.NONE,strong.deficit);
    }
    @Test public void samplingGuidanceIdentifiesSpecificDeficits(){
        assertEquals(ArLocalCoverage.Deficit.LANDMARKS,new ArLocalCoverage(30,8,3,3,30,8).deficit);
        assertEquals(ArLocalCoverage.Deficit.SPREAD,new ArLocalCoverage(80,4,3,3,80,4).deficit);
        assertEquals(ArLocalCoverage.Deficit.POSITIONS,new ArLocalCoverage(80,12,1,3,80,12).deficit);
        assertEquals(ArLocalCoverage.Deficit.DIRECTIONS,new ArLocalCoverage(80,12,3,1,80,12).deficit);
        assertEquals("unzureichend",new ArLocalCoverage(80,12,1,3,80,12).quality);
    }
    @Test public void weakAreaPriorityExpiresAndCannotFollowCameraToAnotherCell(){
        ArLocalCoverage weak=new ArLocalCoverage(30,8,2,2,30,8);
        float[] p={0,0,0};
        assertTrue(weak.prioritize(1000,0,true,p,new float[]{1,0,0}));
        assertFalse(weak.prioritize(1000,0,false,p,p));
        assertFalse(weak.prioritize(1000,0,true,p,new float[]{1.5f,0,0}));
        assertFalse(weak.prioritize(10001,0,true,p,p));
        assertFalse(weak.prioritize(0,1,true,p,p));
        assertFalse(weak.prioritize(1000,-1,true,p,p));
        assertFalse(new ArLocalCoverage(100,20,3,3,90,20).prioritize(1000,0,true,p,p));
    }
}
