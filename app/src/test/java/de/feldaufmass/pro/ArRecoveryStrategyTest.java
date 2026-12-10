package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArRecoveryStrategyTest {
    @Test public void classifySolverEvidenceWithoutGuessingPhysicalCause(){
        assertEquals(ArRecoveryStrategy.Cause.TOO_FEW_FEATURES,ArRecoveryStrategy.classify(11,"ORB Treffer 1/12"));
        assertEquals(ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,ArRecoveryStrategy.classify(100,"ORB Treffer 7/12"));
        assertEquals(ArRecoveryStrategy.Cause.CLUSTERED,ArRecoveryStrategy.classify(200,"Merkmale zu eng verteilt"));
        assertEquals(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED,ArRecoveryStrategy.classify(200,"Projektionsfehler 8.0 px"));
        assertEquals(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED,ArRecoveryStrategy.classify(200,"Ungültige Tiefe"));
        assertEquals(ArRecoveryStrategy.Cause.INVALID_INPUT,ArRecoveryStrategy.classify(200,"Ungültige Kamerakalibrierung"));
        assertEquals(ArRecoveryStrategy.Cause.UNKNOWN,ArRecoveryStrategy.classify(200,null));
    }
    @Test public void expansionOnlyForMissingCorrespondencesOrUnknown(){
        for(ArRecoveryStrategy.Cause c:ArRecoveryStrategy.Cause.values())
            assertEquals(c==ArRecoveryStrategy.Cause.TOO_FEW_MATCHES||c==ArRecoveryStrategy.Cause.UNKNOWN,ArRecoveryStrategy.expandLocal(c));
    }
    @Test public void photoCannotBypassGeometryOrPoorImage(){
        for(ArRecoveryStrategy.Cause c:ArRecoveryStrategy.Cause.values()){
            assertEquals(c==ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,ArRecoveryStrategy.photoAdvisory(c,""));
            assertFalse(ArRecoveryStrategy.photoAdvisory(c,"Mehr Licht"));
        }
    }
    @Test public void weakLandmarkSupportCannotNarrowNextSearch(){
        assertFalse(ArRecoveryStrategy.retainLocalSearch(30,14));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(12,7));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(11,11));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(12,13));
        assertTrue(ArRecoveryStrategy.retainLocalSearch(16,8));
        assertTrue(ArRecoveryStrategy.retainLocalSearch(30,15));
        boolean cache=ArRecoveryStrategy.retainLocalSearch(30,10);
        assertTrue(ArLearningHistory.globalDue(cache,0,4));
        assertTrue(ArLearningHistory.globalDue(cache,0,2));
        assertFalse(ArLearningHistory.globalDue(ArRecoveryStrategy.retainLocalSearch(30,20),0,4));
    }
    @Test public void concentratedStableSupportKeepsGlobalSearch(){
        assertFalse(ArRecoveryStrategy.retainLocalSearch(30,20,1));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(30,20,3));
        assertTrue(ArRecoveryStrategy.retainLocalSearch(30,20,4));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(30,10,8));
        assertFalse(ArRecoveryStrategy.retainLocalSearch(16,8,9));
        boolean cache=ArRecoveryStrategy.retainLocalSearch(30,20,3);
        assertTrue(ArLearningHistory.globalDue(cache,0,4));
    }
}
