package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class AiSpatialSummaryTest {
    @Test public void batchesAreConsumedOnceAndSurviveRestart(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();d.syncGeneration(0);
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        AiSpatialSummary s=new AiSpatialSummary();s.merge(d.drain(0));s.merge(d.drain(0));
        s=AiSpatialSummary.decode(s.encode());
        assertEquals(3,s.count(ArSpatialDiagnostics.Event.STALE_FRAME));
        assertTrue(s.report().contains("Suchlatenz prüfen (3)"));
    }
    @Test public void clearGenerationCannotReimportOldPendingEvents(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();d.syncGeneration(0);
        d.record(ArSpatialDiagnostics.Event.WORKER_ERROR);
        assertTrue(d.drain(1).isEmpty());
        d.record(ArSpatialDiagnostics.Event.WORKER_ERROR);
        AiSpatialSummary s=new AiSpatialSummary();s.merge(d.drain(1));
        assertEquals(1,s.count(ArSpatialDiagnostics.Event.WORKER_ERROR));
    }
    @Test public void invalidRecordsDoNotProduceFalseEvidence(){
        assertEquals(0,AiSpatialSummary.decode("1;STALE_FRAME,3;STALE_FRAME,4").count(ArSpatialDiagnostics.Event.STALE_FRAME));
        assertEquals(0,AiSpatialSummary.decode("1;STALE_FRAME,-1").count(ArSpatialDiagnostics.Event.STALE_FRAME));
        assertEquals(0,AiSpatialSummary.decode("1;STALE_FRAME,1000000001").count(ArSpatialDiagnostics.Event.STALE_FRAME));
    }
}
