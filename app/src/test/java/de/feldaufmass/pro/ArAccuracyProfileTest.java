package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAccuracyProfileTest {
    @Test public void activeProfileRemainsFiveCentimetres(){
        assertEquals(ArAccuracyProfile.WORKING_5_CM,ArAccuracyProfile.ACTIVE);
        assertEquals(.05,ArAccuracyProfile.ACTIVE.maxMetres,0);
    }
    @Test public void stricterProfileRejectsFourCentimetres(){
        ArAccuracyProfile normal=ArAccuracyProfile.WORKING_5_CM,strict=ArAccuracyProfile.PRECISION_3_CM;
        assertTrue(normal.acceptsMetres(.04));assertFalse(strict.acceptsMetres(.04));
        assertTrue(strict.acceptsMetres(.03));assertFalse(strict.acceptsMetres(.03001));
        assertTrue(normal.acceptsSquared(.04*.04));assertFalse(strict.acceptsSquared(.04*.04));
        assertTrue(strict.acceptsSquared(.03*.03));assertFalse(strict.acceptsSquared(.031*.031));
        assertFalse(strict.acceptsMetres(Double.NaN));assertFalse(strict.acceptsSquared(-1));
        assertFalse(strict.acceptsSquared(Double.POSITIVE_INFINITY));
        assertEquals(.000225,strict.precisionSquared(),1e-12);
    }
    @Test public void sameProfileCapsCloudAndReconciliation(){
        ArAccuracyProfile strict=ArAccuracyProfile.PRECISION_3_CM;
        assertTrue(ArCloudAgreement.accept(.04,1));assertFalse(ArCloudAgreement.accept(.04,1,strict));
        assertEquals(.03,ArReconciliationPolicy.tolerance(300,strict),0);
        assertEquals(.01,ArReconciliationPolicy.tolerance(1,strict),0);
    }
}
