package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArMapRefreshEvidenceTest {
    private static float[] pose(float x){return new float[]{x,0,0,0,0,0,1};}
    @Test public void actualNewDistributedRowsAndDiverseViewsQualifyOnce(){
        ArMapRefreshEvidence e=new ArMapRefreshEvidence();
        e.view(pose(0));e.view(pose(.5f));e.view(pose(.8f));
        for(int i=0;i<8;i++)e.landmark(i*.3,0,0);
        assertEquals(1,e.qualifiedCells().size());
        assertEquals(ArCoverageMemory.key(new double[]{0,0,0}),ArCoverageMemory.key(e.qualifiedCells().get(0)));
    }
    @Test public void repeatedViewDenseRowsAndRemoteRowsCannotAcknowledgeRefresh(){
        ArMapRefreshEvidence e=new ArMapRefreshEvidence();
        e.view(pose(0));e.view(pose(.1f));
        for(int i=0;i<8;i++)e.landmark(i*.3,0,0);
        assertTrue(e.qualifiedCells().isEmpty());
        ArMapRefreshEvidence dense=new ArMapRefreshEvidence();
        dense.view(pose(0));dense.view(pose(.5f));
        for(int i=0;i<100;i++)dense.landmark(.01,0,0);
        for(int i=0;i<8;i++)dense.landmark(10+i*.3,0,0);
        assertTrue(dense.qualifiedCells().isEmpty());
    }
}
