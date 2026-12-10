package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.opencv.core.Point3;
import static org.junit.Assert.*;

public class ArReliableWitnessTest {
    @Test public void denselyRepeatedDescriptorsDoNotInflateStableSupport(){
        List<Point3> points=new ArrayList<>();
        int[] rows=new int[24];
        for(int i=0;i<24;i++){
            points.add(new Point3(.001+i*.0001,.001,.001));
            rows[i]=i;
        }
        int fine=LocalReferenceRecovery.distinctReliableCells(points,rows,i->true,.025);
        int coarse=LocalReferenceRecovery.distinctReliableCells(points,rows,i->true,.25);
        assertEquals(1,fine);assertEquals(1,coarse);
        assertFalse(ArRecoveryStrategy.retainLocalSearch(24,fine,coarse));
        assertEquals(1,LocalReferenceStability.provenanceExtraFrames(24,fine));
    }
    @Test public void distributedReliablePointsPreserveNormalSearch(){
        List<Point3> points=new ArrayList<>();
        int[] rows=new int[16];
        for(int i=0;i<16;i++){
            points.add(new Point3(.013+i*.3,.013,.013));rows[i]=i;
        }
        int fine=LocalReferenceRecovery.distinctReliableCells(points,rows,i->true,.025);
        int coarse=LocalReferenceRecovery.distinctReliableCells(points,rows,i->true,.25);
        assertEquals(16,fine);assertEquals(16,coarse);
        assertTrue(ArRecoveryStrategy.retainLocalSearch(16,fine,coarse));
        assertEquals(0,LocalReferenceStability.provenanceExtraFrames(16,fine));
    }
    @Test public void invalidRepeatedAndUnreliableRowsAreNotWitnesses(){
        List<Point3> points=Arrays.asList(new Point3(.01,0,0),new Point3(.5,0,0),
            new Point3(Double.NaN,0,0),new Point3(.9,0,0));
        assertEquals(1,LocalReferenceRecovery.distinctReliableCells(points,
            new int[]{0,0,1,2,3,-1,9},i->i!=1&&i!=3,.025));
    }
}
