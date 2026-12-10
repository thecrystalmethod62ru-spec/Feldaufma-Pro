package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArSpatialDiagnosticsTest {
    @Test public void photoBridgeIsNotARecoveryAndCannotSurviveReset(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.bridge(true);
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.RESTORED));
        d.metricResult(true,LocalReferenceStability.ResetCause.NONE,false,false);
        d.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,true);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        d.bridge(true);d.resetSequence();
        d.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,true);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.BRIDGE_SEQUENCE_LOST));
    }
    @Test public void rejectedApplicationCannotCountAsBridgeSuccess(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.bridge(true);d.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,false);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.APPLICATION_REJECTED));
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        d.bridge(true);d.metricResult(false,LocalReferenceStability.ResetCause.MISSING_POSE,false,false);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.EVIDENCE_RESET));
        assertEquals(2,d.total(ArSpatialDiagnostics.Event.BRIDGE_SEQUENCE_LOST));
    }
    @Test public void recentRepeatsExpireWithoutLosingSessionTotals(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertTrue(d.report().contains("Ereignisse): STALE_FRAME"));
        for(int i=0;i<128;i++)d.record(ArSpatialDiagnostics.Event.RESTORED);
        assertEquals(3,d.total(ArSpatialDiagnostics.Event.STALE_FRAME));
        assertTrue(d.report().contains("STALE_FRAME: 3 · zuletzt 0"));
        assertTrue(d.report().contains("Ereignisse): –"));
    }
    @Test public void actualResetCauseAndBridgeLossAreCorrelatedWithoutGuessing(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.syncGeneration(0);
        d.bridge(true);d.metricResult(true,LocalReferenceStability.ResetCause.NONE,false,false);
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.EVIDENCE_RESET));
        d.discard(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.BRIDGE_LOST_STALE_FRAME));
        d.discard(ArSpatialDiagnostics.Event.MAP_CHANGED);
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.BRIDGE_LOST_MAP_CHANGE));
        for(int i=0;i<3;i++){
            d.bridge(true);d.metricResult(true,LocalReferenceStability.ResetCause.GEOMETRY,false,false);
        }
        AiSpatialSummary s=new AiSpatialSummary();s.merge(d.drain(0));
        s=AiSpatialSummary.decode(s.encode());
        assertEquals(3,s.count(ArSpatialDiagnostics.Event.RESET_GEOMETRY));
        assertEquals(3,s.count(ArSpatialDiagnostics.Event.BRIDGE_LOST_GEOMETRIC_SEQUENCE));
        assertTrue(s.report().contains("Geometrische Abweichung → Bestätigungsserie unterbrochen (3)"));
    }
}
