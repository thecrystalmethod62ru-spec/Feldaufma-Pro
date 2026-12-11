package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferencePerformanceTest {
    @Test public void reportDoesNotInventMeasurementsBeforeFirstSample(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        String report=p.report();
        assertTrue(report.contains("FPS: –"));
        assertTrue(report.contains("Positionssuche: –"));
        assertTrue(report.contains("Thermalstatus Android (0–6): unbekannt"));
    }
    @Test public void rollingPercentileKeepsBoundedWindowAndSessionMaximum(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        p.record(LocalReferencePerformance.Stage.SEARCH,10000,false);
        for(int i=0;i<128;i++)p.record(LocalReferencePerformance.Stage.SEARCH,20,true);
        String report=p.report();
        assertTrue(report.contains("129 Versuche, 1 ohne Erfolg"));
        assertTrue(report.contains("P95 20 ms"));
        assertTrue(report.contains("Max 10000 ms"));
        assertTrue(report.contains("Referenz-Checkpoint: –"));
    }
    @Test public void checkpointDetailsKeepLast24AndBufferCounts(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        assertTrue(p.report().contains("Details (letzte bis zu 24): –"));
        for(int i=1;i<=26;i++)p.checkpointDetail("Fall "+i,i,i*12);
        String report=p.report();
        assertFalse(report.contains("#1 Fall 1\n"));
        assertFalse(report.contains("#2 Fall 2\n"));
        assertTrue(report.contains("#3 Fall 3"));
        assertTrue(report.contains("#26 Fall 26"));
        assertTrue(report.contains("26 Ansichten / 312 Merkmale"));
    }
    @Test public void measurementsRemainSeparatedByStage(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        p.render(29);p.render(19);p.render(27);
        p.memory(1048576,104857600,2097152);
        p.memory(524288,104857600,1048576);
        p.power(3,true);p.landmarks(42000);
        p.record(LocalReferencePerformance.Stage.CHECKPOINT,1234,true);
        p.record(LocalReferencePerformance.Stage.QUALITY,45,true);
        String report=p.report();
        assertTrue(report.contains("FPS: 27,0 · Min 19,0"));
        assertTrue(report.contains("Spitze 2,0 MiB"));
        assertTrue(report.contains("Gespeicherte Merkmale: 42000"));
        assertTrue(report.contains("Thermalstatus Android (0–6): 3"));
        assertTrue(report.contains("Referenz-Checkpoint: 1 Versuche, 0 ohne Erfolg · Ø 1234 ms"));
        assertTrue(report.contains("Qualitätsprüfung: 1 Versuche, 0 ohne Erfolg · Ø 45 ms"));
    }
    @Test public void neuralPlanningIsCounterfactualAndCannotCountAsRecovery(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        ArNeuralSearchPolicy policy=new ArNeuralSearchPolicy();
        ArRecoveryStrategy.Cause miss=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES;
        assertTrue(p.report().contains("kein Modell geladen, keine Inferenz): –"));
        p.neuralShadowDecision(policy,1,100,miss,false,true,true);
        p.power(0,false);p.memory(16*1048576L,256*1048576L,100*1048576L);
        p.neuralShadowDecision(policy,2,200,miss,false,true,true);
        p.neuralShadowDecision(policy,3,300,miss,false,true,true);
        p.power(3,false);
        p.neuralShadowDecision(policy,4,400,miss,false,true,true);
        String report=p.report();
        assertTrue(report.contains("SHADOW_TRIAL: 1"));
        assertTrue(report.contains("RESOURCE_LIMIT: 2"));
        assertTrue(report.contains("Bestätigte Wiederherstellung (Gesamtdauer): –"));
        assertEquals(0,p.spatial.total(ArSpatialDiagnostics.Event.RESTORED));
    }
    @Test public void searchPathCandidatesAreNotConfirmedRestorations(){
        LocalReferencePerformance p=new LocalReferencePerformance();
        p.recoveryStrategy(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"Lokalen Suchradius erweitern");
        assertTrue(p.report().contains("Erweitert lokal: –"));
        p.recoveryAttempt(LocalReferencePerformance.RecoveryPath.LOCAL,15,false);
        p.recoveryAttempt(LocalReferencePerformance.RecoveryPath.EXPANDED,35,true);
        p.recoveryAttempt(LocalReferencePerformance.RecoveryPath.GLOBAL,100,false);
        p.recoveryAttempt(LocalReferencePerformance.RecoveryPath.PHOTO,50,true);
        String report=p.report();
        assertTrue(report.contains("Lokal: 1 Versuche, 1 ohne Erfolg"));
        assertTrue(report.contains("Erweitert lokal: 1 Versuche, 0 ohne Erfolg"));
        assertTrue(report.contains("Global: 1 Versuche, 1 ohne Erfolg"));
        assertTrue(report.contains("Foto-Zwischenprüfung: 1 Versuche, 0 ohne Erfolg"));
        assertTrue(report.contains("Bestätigte Wiederherstellung (Gesamtdauer): –"));
        assertEquals(0,p.spatial.total(ArSpatialDiagnostics.Event.RESTORED));
    }
}
