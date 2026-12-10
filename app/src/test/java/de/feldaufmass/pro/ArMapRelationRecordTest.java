package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArMapRelationRecordTest {
    private static final String SCOPE=ArReferenceMapScope.manual(java.util.UUID.fromString("12345678-0000-0000-0000-000000000001"));
    private ArMapRelationRecord record(){
        return new ArMapRelationRecord(SCOPE,ArMapRelationRecord.fingerprint("draft"),ArMapRelationRecord.fingerprint("baseline"),
            Pose.makeTranslation(.02f,0,0),.005,.02,1234,ArReconciliationPolicy.Decision.REVIEW_POSSIBLE);
    }
    @Test public void sha256IsStable(){
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",ArMapRelationRecord.fingerprint("abc"));
    }
    @Test public void evidenceIsBoundToScopeAndBothGeometrySnapshots(){
        ArMapRelationRecord r=record();
        assertTrue(r.matches(SCOPE,"draft","baseline"));
        assertFalse(r.matches(SCOPE,"changed","baseline"));
        assertFalse(r.matches(SCOPE,"draft","changed"));
        assertFalse(r.matches("", "draft","baseline"));
        assertFalse(r.matches(SCOPE,null,"baseline"));
    }
    @Test public void directionAndUncertaintyAreRetained(){
        ArMapRelationRecord r=record();
        assertEquals(.02,r.provisionalToOriginal.tx(),1e-6);
        assertEquals(.005,r.spreadMetres,1e-9);
        assertEquals(ArReconciliationPolicy.Decision.REVIEW_POSSIBLE,r.decision);
    }
    @Test(expected=IllegalArgumentException.class) public void invalidEvidenceIsRejected(){
        new ArMapRelationRecord(SCOPE,ArMapRelationRecord.fingerprint("draft"),ArMapRelationRecord.fingerprint("baseline"),
            Pose.makeTranslation(0,0,0),Double.NaN,.02,1234,ArReconciliationPolicy.Decision.REVIEW_POSSIBLE);
    }
}
