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
    @Test public void recurringLocalFailuresIncreaseGlobalSearchFrequencyOnlyInSameScope(){
        ArLearningHistory h=new ArLearningHistory();
        assertEquals(4,h.globalInterval(false));
        for(int i=0;i<8;i++)h.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,ArLearningHistory.Outcome.CANDIDATE,200,true);
        assertEquals(2,h.globalInterval(true));assertEquals(4,h.globalInterval(false));
        for(int i=0;i<4;i++){
            h.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,ArLearningHistory.Outcome.CANDIDATE,200,false);
            h.record(ArLearningHistory.Method.NEARBY,ArLearningHistory.Outcome.CANDIDATE,50,false);
        }
        assertEquals(3,h.globalInterval(false));
        assertEquals(3,ArLearningHistory.decode(h.encode()).globalInterval(false));
    }
    @Test public void noGlobalCandidatesOrInsufficientHistoryCannotChangeScheduling(){
        ArLearningHistory h=new ArLearningHistory();
        for(int i=0;i<7;i++)h.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,ArLearningHistory.Outcome.CANDIDATE,200,false);
        assertEquals(4,h.globalInterval(false));
        for(int i=0;i<48;i++)h.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,ArLearningHistory.Outcome.MISS,200,false);
        assertEquals(4,h.globalInterval(false));
    }
    @Test public void scheduleNeverSuppressesGlobalCheckOrSearchesWithoutLocalMap(){
        assertTrue(ArLearningHistory.globalDue(false,0,4));
        assertFalse(ArLearningHistory.globalDue(true,0,2));
        assertTrue(ArLearningHistory.globalDue(true,1,2));
        assertTrue(ArLearningHistory.globalDue(true,2,3));
        assertTrue(ArLearningHistory.globalDue(true,3,100));
        assertFalse(ArLearningHistory.globalDue(true,2,4));
    }
    @Test public void optionalAccelerationHistoryIsScopedBoundedAndSurvivesRestart(){
        ArLearningHistory h=new ArLearningHistory();
        for(int i=0;i<6;i++)h.record(GLOBAL,ArLearningHistory.Outcome.MISS,100,false,true);
        assertFalse(h.allowOptionalAcceleration(false));
        assertTrue(h.allowOptionalAcceleration(true));
        h.record(GLOBAL,ArLearningHistory.Outcome.CANDIDATE,30,true,true);
        h.record(GLOBAL,ArLearningHistory.Outcome.VISUALLY_APPLIED,50,false);
        h=ArLearningHistory.decode(h.encode());
        assertFalse(h.allowOptionalAcceleration(false));
        assertEquals(6,h.advancedStats(false,true).attempts);
        assertEquals(1,h.advancedStats(false,false).applied);
        assertEquals(1,h.advancedStats(true,true).candidates);
        for(int i=0;i<24;i++)h.record(GLOBAL,ArLearningHistory.Outcome.CANDIDATE,20,false);
        assertTrue(h.allowOptionalAcceleration(false));
    }
    @Test public void optionalSearchCanNeverSuppressNormalGlobalVerification(){
        ArLearningHistory h=new ArLearningHistory();
        for(int i=0;i<8;i++)h.record(ArLearningHistory.Method.NEARBY_THEN_GLOBAL,ArLearningHistory.Outcome.CANDIDATE,200,false);
        for(int i=0;i<6;i++)h.record(GLOBAL,ArLearningHistory.Outcome.MISS,100,false,true);
        assertFalse(h.allowOptionalAcceleration(false));
        assertTrue(ArLearningHistory.globalDue(false,0,h.globalInterval(false)));
        assertTrue(ArLearningHistory.globalDue(true,3,h.globalInterval(false)));
        assertEquals(0,ArLearningHistory.decode("1;NEARBY,MISS,20,0,1").size());
        assertEquals(1,ArLearningHistory.decode("1;GLOBAL,CANDIDATE,20,0").size());
    }
}
