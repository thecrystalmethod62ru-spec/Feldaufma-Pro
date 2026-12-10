package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArWitnessHistoryCheckTest {
    private static long sec(long n){return n*1_000_000_000L;}
    @Test public void repeatedChecksAreLimitedEvenWhenCrossingCellBoundary(){
        ArWitnessHistoryCheck p=new ArWitnessHistoryCheck();
        double[] a={3.99,0,0},b={4.01,0,0};
        assertTrue(p.allow(sec(1),1,a));
        assertTrue(p.allow(sec(2),1,b));
        assertFalse(p.allow(sec(3),1,a));
        assertFalse(p.allow(sec(4),1,b));
        assertTrue(p.allow(sec(5),1,a));
        assertTrue(p.allow(sec(6),1,b));
    }
    @Test public void mapRevisionAndSessionResetPermitFreshCheck(){
        ArWitnessHistoryCheck p=new ArWitnessHistoryCheck();
        double[] a={0,0,0};
        assertTrue(p.allow(sec(1),1,a));
        assertFalse(p.allow(sec(2),1,a));
        assertTrue(p.allow(sec(2),2,a));
        assertFalse(p.allow(sec(3),2,a));
        p.reset();
        assertTrue(p.allow(sec(3),2,a));
    }
    @Test public void invalidCoordinatesCannotConsumeCheckBudget(){
        ArWitnessHistoryCheck p=new ArWitnessHistoryCheck();
        assertFalse(p.allow(sec(1),1,new double[]{Double.NaN,0,0}));
        assertFalse(p.allow(0,1,new double[]{0,0,0}));
        assertTrue(p.allow(sec(1),1,new double[]{0,0,0}));
    }
}
