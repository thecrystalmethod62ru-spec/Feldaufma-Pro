package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArCloudAgreementTest {
    @Test public void acceptsExistingThreshold(){assertTrue(ArCloudAgreement.accept(.05,3));}
    @Test public void rejectsReportedEightCentimetreError(){assertFalse(ArCloudAgreement.accept(.081,.9));}
    @Test public void rejectsAngularDisagreement(){assertFalse(ArCloudAgreement.accept(.02,3.01));}
    @Test public void rejectsNonFiniteAndNegative(){assertFalse(ArCloudAgreement.accept(Double.NaN,0));assertFalse(ArCloudAgreement.accept(0,Double.POSITIVE_INFINITY));assertFalse(ArCloudAgreement.accept(-1,0));}
    @Test public void includesVerticalError(){assertEquals(.08,ArCloudAgreement.distance(new float[]{0,0,0},new float[]{0,.08f,0}),1e-7);}
}
