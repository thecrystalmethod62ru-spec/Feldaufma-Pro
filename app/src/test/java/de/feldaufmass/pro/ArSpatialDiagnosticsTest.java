package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArSpatialDiagnosticsTest {
    @Test public void photoBridgeIsNotARecoveryAndCannotSurviveReset(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.bridge(true);
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.RESTORED));
        d.metricResult(true,1,2,false,false);
        d.metricResult(true,2,3,true,true);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        d.bridge(true);d.resetSequence();
        d.metricResult(true,2,3,true,true);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.BRIDGE_SEQUENCE_LOST));
    }
    @Test public void rejectedApplicationCannotCountAsBridgeSuccess(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.bridge(true);d.metricResult(true,2,3,true,false);
        assertEquals(1,d.total(ArSpatialDiagnostics.Event.APPLICATION_REJECTED));
        assertEquals(0,d.total(ArSpatialDiagnostics.Event.RESTORED_AFTER_BRIDGE));
        d.bridge(true);d.metricResult(false,1,0,false,false);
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
}
