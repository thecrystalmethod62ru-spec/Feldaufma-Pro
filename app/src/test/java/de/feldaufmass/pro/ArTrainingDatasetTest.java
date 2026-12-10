package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArTrainingDatasetTest {
    @Test public void cumulativeDataSurvivesBeyondRollingHistory(){
        ArTrainingDataset d=new ArTrainingDataset();
        for(int i=0;i<1000;i++)d.record(ArLearningHistory.Method.GLOBAL,ArLearningHistory.Outcome.MISS,20,false);
        assertEquals(1000,d.total());
        assertEquals(d.exportJson(),ArTrainingDataset.decode(d.encode()).exportJson());
        assertTrue(d.exportJson().contains("\"miss\":1000"));
    }
    @Test public void exportsSeparateProvisionalAndOriginal(){
        ArTrainingDataset d=new ArTrainingDataset();
        d.record(ArLearningHistory.Method.NEARBY,ArLearningHistory.Outcome.CANDIDATE,10,false);
        d.record(ArLearningHistory.Method.NEARBY,ArLearningHistory.Outcome.VISUALLY_APPLIED,15,true);
        String out=d.exportJson();
        assertTrue(out.contains("\"provisional\":false"));
        assertTrue(out.contains("\"provisional\":true"));
        assertTrue(out.contains("\"absolute_accuracy_verified\":false"));
    }
    @Test public void malformedStateDoesNotProduceTrainingClaims(){
        assertEquals(0,ArTrainingDataset.decode("1;bad").total());
    }
    @Test public void exportSeriesIsStableButIndependent(){
        ArTrainingDataset a=new ArTrainingDataset(),b=new ArTrainingDataset();
        assertNotEquals(a.exportJson(),b.exportJson());
        assertEquals(a.exportJson(),ArTrainingDataset.decode(a.encode()).exportJson());
    }
}
