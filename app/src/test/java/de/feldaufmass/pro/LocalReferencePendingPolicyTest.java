package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.BitSet;

public class LocalReferencePendingPolicyTest {
    @Test public void rejectedCheckpointWaitsForNewObservation(){
        LocalReferencePendingPolicy p=new LocalReferencePendingPolicy();
        p.observed();assertTrue(p.ready(3,60,3,36));
        p.attempted();assertFalse(p.ready(3,60,3,36));
        p.observed();assertTrue(p.ready(4,80,3,36));
        p.reset();assertFalse(p.ready(4,80,3,36));
    }
    @Test public void insufficientBatchCannotCheckpoint(){
        LocalReferencePendingPolicy p=new LocalReferencePendingPolicy();p.observed();
        assertFalse(p.ready(2,100,3,36));
        assertFalse(p.ready(3,35,3,36));
        assertFalse(p.ready(3,49,4,50));
        assertTrue(p.ready(4,50,4,50));
    }
    @Test public void bufferEvictsOnlyCompleteOldestViews(){
        java.util.List<Integer> ends=Arrays.asList(1000,3000,5000);
        int first=LocalReferencePendingPolicy.firstToKeep(ends,2500);
        assertEquals(2,first);
        assertEquals(Arrays.asList(2000),LocalReferencePendingPolicy.compactEnds(ends,
                LocalReferencePendingPolicy.suffix(ends.size(),first)));
    }
    @Test public void viewLimitAlsoBoundsTinyCaptures(){
        java.util.List<Integer> ends=new ArrayList<>();
        for(int i=1;i<=64;i++)ends.add(i*12);
        assertEquals(1,LocalReferencePendingPolicy.firstToKeep(ends,12));
    }
    @Test public void partialCommitRetainsOnlyEntireUnverifiedViews(){
        BitSet accepted=new BitSet();accepted.set(0);accepted.set(2);
        BitSet keep=LocalReferencePendingPolicy.unverified(4,accepted);
        assertFalse(keep.get(0));assertTrue(keep.get(1));assertFalse(keep.get(2));assertTrue(keep.get(3));
        assertEquals(Arrays.asList(30,70),LocalReferencePendingPolicy.compactEnds(
                Arrays.asList(12,42,62,102),keep));
        assertEquals(2,keep.cardinality());
    }
    @Test public void emptyEvidenceRetainsAllViews(){
        BitSet keep=LocalReferencePendingPolicy.unverified(3,new BitSet());
        assertEquals(Arrays.asList(12,24,36),LocalReferencePendingPolicy.compactEnds(Arrays.asList(12,24,36),keep));
    }

    @Test public void alternatingViewpointsDoNotCountAsNewEvidence(){
        float[] a={0,0,0,0,0,0,1},b={.3f,0,0,0,0,0,1};
        java.util.List<float[]> views=Arrays.asList(a,b);
        assertTrue(LocalReferencePendingPolicy.repeatsView(views,new float[]{.01f,0,0},new float[]{0,0,0,-1}));
        assertTrue(LocalReferencePendingPolicy.repeatsView(views,new float[]{.3f,0,0},new float[]{0,0,0,1}));
        assertFalse(LocalReferencePendingPolicy.repeatsView(views,new float[]{.6f,0,0},new float[]{0,0,0,1}));
        assertFalse(LocalReferencePendingPolicy.repeatsView(views,new float[]{0,0,0},new float[]{0,.258819f,0,.965926f}));
    }
    @Test public void malformedViewsNeverCountAsDuplicate(){
        assertFalse(LocalReferencePendingPolicy.repeatsView(Arrays.asList(new float[7],null,new float[2]),new float[3],new float[]{0,0,0,1}));
        assertFalse(LocalReferencePendingPolicy.repeatsView(Arrays.asList(new float[]{0,0,0,0,0,0,1}),new float[]{Float.NaN,0,0},new float[]{0,0,0,1}));
    }
}
