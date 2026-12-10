package de.feldaufmass.pro;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArWitnessContinuityTest {
    private static Set<String> cells(int start,int count){
        Set<String> s=new HashSet<>();
        for(int i=start;i<start+count;i++)s.add(i+":0:0");
        return s;
    }
    private static long sec(long n){return n*1_000_000_000L;}
    private final float[] p={0,0,0},q={0,0,0,1};
    @Test public void twoTurnoversAtSameViewTriggerIndependentSearch(){
        ArWitnessContinuity h=new ArWitnessContinuity();
        assertFalse(h.observe(sec(1),1,cells(0,20),p,q));
        assertFalse(h.observe(sec(2),1,cells(30,20),p,q));
        assertTrue(h.observe(sec(3),1,cells(30,20),p,q));
        assertFalse(h.observe(sec(4),1,cells(30,20),p,q));
    }
    @Test public void moreVisiblePointsAndSingleObstructionAreNotRepeatedTurnover(){
        ArWitnessContinuity h=new ArWitnessContinuity();
        assertFalse(h.observe(sec(1),1,cells(0,20),p,q));
        assertFalse(h.observe(sec(2),1,cells(0,40),p,q));
        assertFalse(h.observe(sec(3),1,cells(50,20),p,q));
        assertFalse(h.observe(sec(4),1,cells(0,20),p,q));
    }
    @Test public void changedViewMapAndLongGapInvalidateHistory(){
        ArWitnessContinuity h=new ArWitnessContinuity();
        assertFalse(h.observe(sec(1),1,cells(0,20),p,q));
        assertFalse(h.observe(sec(2),1,cells(30,20),p,q));
        assertFalse(h.observe(sec(3),1,cells(30,20),new float[]{.2f,0,0},q));
        assertFalse(h.observe(sec(4),2,cells(60,20),p,q));
        assertFalse(h.observe(sec(5),2,cells(0,20),p,q));
        assertFalse(h.observe(sec(12),2,cells(0,20),p,q));
    }
    @Test public void weakEvidenceCannotTriggerTurnover(){
        ArWitnessContinuity h=new ArWitnessContinuity();
        assertFalse(h.observe(sec(1),1,cells(0,20),p,q));
        assertFalse(h.observe(sec(2),1,cells(30,20),p,q));
        assertFalse(h.observe(sec(3),1,cells(40,4),p,q));
        assertFalse(h.observe(sec(4),1,cells(30,20),p,q));
    }
}
