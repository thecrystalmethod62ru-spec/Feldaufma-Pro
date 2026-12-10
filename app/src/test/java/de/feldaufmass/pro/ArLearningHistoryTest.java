package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArLearningHistoryTest {
    private static final ArLearningHistory.Method GLOBAL=ArLearningHistory.Method.GLOBAL;
    @Test public void provisionalResultsNeverCountAsOriginal(){
        ArLearningHistory h=new ArLearningHistory();
        h.record(GLOBAL,ArLearningHistory.Outcome.VISUALLY_APPLIED,50,true);
        h.record(GLOBAL,ArLearningHistory.Outcome.CANDIDATE,100,false);
        assertEquals(0,h.stats(GLOBAL,false).applied);
        assertEquals(1,h.stats(GLOBAL,true).applied);
        assertEquals(1,h.stats(GLOBAL,false).candidates);
    }
    @Test public void journalSurvivesRoundTrip(){
        ArLearningHistory h=new ArLearningHistory();
        h.record(GLOBAL,ArLearningHistory.Outcome.MISS,40,false);
        h.record(GLOBAL,ArLearningHistory.Outcome.VISUALLY_APPLIED,60,false);
        ArLearningHistory restored=ArLearningHistory.decode(h.encode());
        assertEquals(2,restored.size());
        assertEquals(1,restored.stats(GLOBAL,false).applied);
        assertEquals(50,restored.stats(GLOBAL,false).averageMs(),0);
    }
    @Test public void historyIsBounded(){
        ArLearningHistory h=new ArLearningHistory();
        h.record(GLOBAL,ArLearningHistory.Outcome.VISUALLY_APPLIED,10,false);
        for(int i=0;i<ArLearningHistory.CAPACITY;i++)h.record(GLOBAL,ArLearningHistory.Outcome.MISS,20,false);
        assertEquals(ArLearningHistory.CAPACITY,h.size());
        assertEquals(0,h.stats(GLOBAL,false).applied);
    }
    @Test public void malformedHistoryFailsClosed(){
        assertEquals(0,ArLearningHistory.decode("1;GLOBAL,CANDIDATE,10,0;bad").size());
        assertEquals(0,ArLearningHistory.decode("2;GLOBAL,CANDIDATE,10,0").size());
    }
}
