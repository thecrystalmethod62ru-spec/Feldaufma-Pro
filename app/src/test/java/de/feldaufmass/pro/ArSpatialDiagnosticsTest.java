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
    @Test public void recoveryAdviceRequiresRepeatsAndDoesNotUseHistoricalTotals(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.syncGeneration(1);
        for(int i=0;i<2;i++)d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertEquals(ArSpatialDiagnostics.Advice.NONE,d.recoveryAdvice());
        d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertEquals(ArSpatialDiagnostics.Advice.FRESH_FRAME,d.recoveryAdvice());
        d.startRecoveryAdvice();
        assertEquals(ArSpatialDiagnostics.Advice.NONE,d.recoveryAdvice());
        assertEquals(3,d.total(ArSpatialDiagnostics.Event.STALE_FRAME));
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.RESET_GEOMETRY);
        assertEquals(ArSpatialDiagnostics.Advice.STABLE_VIEW,d.recoveryAdvice());
        d.record(ArSpatialDiagnostics.Event.RESTORED);
        assertEquals(ArSpatialDiagnostics.Advice.NONE,d.recoveryAdvice());
    }
    @Test public void adviceWindowIsBoundedAndGenerationScoped(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.syncGeneration(1);
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.NO_METRIC_POSE);
        assertEquals(ArSpatialDiagnostics.Advice.FIXED_FEATURES,d.recoveryAdvice());
        for(int i=0;i<128;i++)d.record(ArSpatialDiagnostics.Event.PHOTO_BRIDGE_ACCEPTED);
        assertEquals(ArSpatialDiagnostics.Advice.NONE,d.recoveryAdvice());
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.MAP_CHANGED);
        assertEquals(ArSpatialDiagnostics.Advice.MAP_WAIT,d.recoveryAdvice());
        d.syncGeneration(2);
        assertEquals(ArSpatialDiagnostics.Advice.NONE,d.recoveryAdvice());
    }
    @Test public void geometricConflictsIncreaseGlobalVerificationOnlyUnderSafeLoad(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.record(ArSpatialDiagnostics.Event.RESET_GEOMETRY);
        d.record(ArSpatialDiagnostics.Event.RESET_ROTATION);
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        d.record(ArSpatialDiagnostics.Event.RESET_GEOMETRY);
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        assertEquals(2,d.recoveryGlobalInterval(3,true));
        assertEquals(4,d.recoveryGlobalInterval(4,false));
        assertEquals(2,d.recoveryGlobalInterval(2,false));
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        d.startRecoveryAdvice();
        assertEquals(4,d.recoveryGlobalInterval(4,true));
    }
    @Test public void adaptiveGlobalIntervalIsBoundedAndClearedOnSuccessfulRestore(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        assertEquals(2,d.recoveryGlobalInterval(-1,true));
        assertEquals(4,d.recoveryGlobalInterval(100,true));
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.RESET_ROTATION);
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        d.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,true);
        assertEquals(4,d.recoveryGlobalInterval(4,true));
    }
    @Test public void difficultVisualRecoveryCanRequestPhotosButTechnicalDelaysCannot(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.NO_METRIC_POSE);
        assertFalse(d.recoveryPhotoPriority(14999));
        assertTrue(d.recoveryPhotoPriority(15000));
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertFalse(d.recoveryPhotoPriority(30000));
        d.startRecoveryAdvice();
        assertFalse(d.recoveryPhotoPriority(30000));
        for(int i=0;i<3;i++)d.record(ArSpatialDiagnostics.Event.PHOTO_BRIDGE_REJECTED);
        assertTrue(d.recoveryPhotoPriority(30000));
        d.metricResult(true,LocalReferenceStability.ResetCause.NONE,true,true);
        assertFalse(d.recoveryPhotoPriority(30000));
    }
    @Test public void typedSolverRejectionDoesNotBecomePhotoDeficit(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++){
            d.solverFailure(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED);
            d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        }
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.SOLVER_GEOMETRY_REJECTED));
        assertEquals(ArSpatialDiagnostics.Advice.STABLE_VIEW,d.recoveryAdvice());
        assertFalse(d.recoveryPhotoPriority(20000));
        d.startRecoveryAdvice();
        for(int i=0;i<3;i++){
            d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
            d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        }
        assertEquals(ArSpatialDiagnostics.Advice.FIXED_FEATURES,d.recoveryAdvice());
        assertTrue(d.recoveryPhotoPriority(20000));
        for(int i=0;i<3;i++)d.solverFailure(ArRecoveryStrategy.Cause.INVALID_INPUT);
        assertEquals(ArSpatialDiagnostics.Advice.TECHNICAL,d.recoveryAdvice());
        assertFalse(d.recoveryPhotoPriority(20000));
    }
    @Test public void mixedGeometricFailuresCountOncePerDecisionAndDoNotRequestPhotos(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++){
            d.solverFailure(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED);
            d.metricResult(false,LocalReferenceStability.ResetCause.GEOMETRY,false,false);
        }
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.PATTERN_GEOMETRY_CONFLICT));
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        assertFalse(d.recoveryPhotoPriority(20000));
        for(int i=0;i<3;i++)d.discard(ArSpatialDiagnostics.Event.STALE_FRAME);
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.PATTERN_TIMING_LIMIT));
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        d.startRecoveryAdvice();
        assertEquals(4,d.recoveryGlobalInterval(4,true));
    }
    @Test public void solverCauseCannotLeakAcrossBridgeDiscardOrRecovery(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
        d.bridge(true);
        d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        assertEquals(0L,d.total(ArSpatialDiagnostics.Event.PATTERN_VISUAL_LIMIT));
        d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
        d.discard(ArSpatialDiagnostics.Event.MAP_CHANGED);
        d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        assertEquals(0L,d.total(ArSpatialDiagnostics.Event.PATTERN_VISUAL_LIMIT));
        d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
        d.startRecoveryAdvice();
        d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        assertEquals(0L,d.total(ArSpatialDiagnostics.Event.PATTERN_VISUAL_LIMIT));
        d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
        d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        assertEquals(1L,d.total(ArSpatialDiagnostics.Event.PATTERN_VISUAL_LIMIT));
    }
    @Test public void optionalGlobalAccelerationBacksOffAfterUnproductiveAdvancedSearches(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++)d.metricResult(true,LocalReferenceStability.ResetCause.GEOMETRY,false,false);
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        for(int i=0;i<3;i++)d.adaptiveGlobalOutcome(false,false,false);
        assertEquals(0L,d.total(ArSpatialDiagnostics.Event.EXTRA_GLOBAL_MISS));
        for(int i=0;i<3;i++)d.adaptiveGlobalOutcome(true,false,false);
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.EXTRA_GLOBAL_MISS));
        assertEquals(1L,d.total(ArSpatialDiagnostics.Event.EXTRA_GLOBAL_COOLDOWN));
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        assertEquals(2,d.recoveryGlobalInterval(2,true));
        for(int i=0;i<3;i++){d.adaptiveGlobalOutcome(false,false,false);assertEquals(4,d.recoveryGlobalInterval(4,true));}
        d.adaptiveGlobalOutcome(false,false,false);
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        d.adaptiveGlobalOutcome(true,true,false);
        d.adaptiveGlobalOutcome(true,true,true);
        assertEquals(1L,d.total(ArSpatialDiagnostics.Event.EXTRA_GLOBAL_CANDIDATE));
        assertEquals(1L,d.total(ArSpatialDiagnostics.Event.EXTRA_GLOBAL_APPLIED));
        d.startRecoveryAdvice();
        assertEquals(4,d.recoveryGlobalInterval(4,true));
    }
    @Test public void poorCurrentImagesDoNotJustifyExtraSearchOrPersistentPhotoPriority(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++){
            d.observeScene(1000+i*500,"Mehr Licht oder hellere Struktur anvisieren",false,false);
            d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_FEATURES);
            d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        }
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.SCENE_DARK));
        assertFalse(d.allowSceneAcceleration(2000));
        assertFalse(d.recoveryPhotoPriority(20000));
        d.observeScene(2500,"Mehr Licht oder hellere Struktur anvisieren",true,false);
        assertTrue(d.allowSceneAcceleration(2500));
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.SCENE_DARK));
        d.startRecoveryAdvice();
        for(int i=0;i<3;i++){
            d.observeScene(3000+i*500,"",false,false);
            d.solverFailure(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES);
            d.metricResult(false,LocalReferenceStability.ResetCause.NONE,false,false);
        }
        assertTrue(d.allowSceneAcceleration(4000));
        assertTrue(d.recoveryPhotoPriority(20000));
    }
    @Test public void sceneEvidenceExpiresAndCannotCrossRecoveryBoundary(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++)d.observeScene(100+i,"Blendung vermeiden – Blickwinkel ändern",false,false);
        assertFalse(d.allowSceneAcceleration(102));
        assertTrue(d.allowSceneAcceleration(10103));
        d.observeScene(10200,"",false,true);
        assertTrue(d.allowSceneAcceleration(10200));
        assertEquals(1L,d.total(ArSpatialDiagnostics.Event.SCENE_POOR_DISTRIBUTION));
        d.startRecoveryAdvice();
        assertTrue(d.allowSceneAcceleration(10200));
    }
    @Test public void recurringWeakProvenanceRequestsGlobalCheckWithoutDiscardingCompetitors(){
        ArSpatialDiagnostics d=new ArSpatialDiagnostics();
        for(int i=0;i<3;i++)d.observeLandmarkProvenance(24,7,true);
        d.observeLandmarkProvenance(11,2,false);
        d.observeLandmarkProvenance(20,21,false);
        assertEquals(0L,d.total(ArSpatialDiagnostics.Event.WEAK_LANDMARK_PROVENANCE));
        for(int i=0;i<3;i++)d.observeLandmarkProvenance(24,12,false);
        assertEquals(4,d.recoveryGlobalInterval(4,true));
        for(int i=0;i<3;i++)d.observeLandmarkProvenance(24,7,false);
        assertEquals(3L,d.total(ArSpatialDiagnostics.Event.WEAK_LANDMARK_PROVENANCE));
        assertEquals(2,d.recoveryGlobalInterval(4,true));
        assertEquals(4,d.recoveryGlobalInterval(4,false));
        d.startRecoveryAdvice();
        assertEquals(4,d.recoveryGlobalInterval(4,true));
    }
}
