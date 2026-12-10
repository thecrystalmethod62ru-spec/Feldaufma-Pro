package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArExpansionLearningTest {
    private final double[] center={0,0,0};
    private void misses(ArExpansionLearning p){
        for(int i=1;i<=3;i++)p.observe(i*1000L,7,center,false,true);
    }
    @Test public void threeMissesWithGlobalCandidatesPermitOnlyOneSkip(){
        ArExpansionLearning p=new ArExpansionLearning();
        p.observe(1000,7,center,false,true);
        p.observe(2000,7,center,false,true);
        assertFalse(p.skipOnce(2500,7,center));
        p.observe(3000,7,center,false,true);
        assertTrue(p.skipOnce(3100,7,center));
        assertFalse(p.skipOnce(3200,7,center));
    }
    @Test public void changedMapLocationOrExpiredEvidenceCannotSuppressExpansion(){
        ArExpansionLearning p=new ArExpansionLearning();
        misses(p);assertFalse(p.skipOnce(3100,8,center));
        misses(p);assertFalse(p.skipOnce(3100,7,new double[]{2.1,0,0}));
        misses(p);assertFalse(p.skipOnce(18001,7,center));
        misses(p);assertFalse(p.skipOnce(2000,7,center));
        misses(p);assertFalse(p.skipOnce(3100,7,new double[]{Double.NaN,0,0}));
    }
    @Test public void unsuccessfulGlobalSearchOrUsefulExpansionClearsLearning(){
        ArExpansionLearning p=new ArExpansionLearning();
        misses(p);p.observe(3100,7,center,false,false);
        assertFalse(p.skipOnce(3200,7,center));
        misses(p);p.observe(3100,7,center,true,false);
        assertFalse(p.skipOnce(3200,7,center));
    }
    @Test public void scopeDoesNotDriftWithRepeatedNearbyObservations(){
        ArExpansionLearning p=new ArExpansionLearning();
        p.observe(1000,7,center,false,true);
        p.observe(2000,7,new double[]{1.9,0,0},false,true);
        p.observe(3000,7,new double[]{3.8,0,0},false,true);
        assertFalse(p.skipOnce(3100,7,new double[]{3.8,0,0}));
    }
}
