package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArRegistrationArchiveTest {
    private static ArMeasure.Point p(double x,double y,double z){
        return new ArMeasure.Point(x,y,z);
    }
    @Test public void rotatedAndTranslatedSession(){
        ArMeasure.Point[] observed={p(0,0,0),p(4,0,0),p(0,1,3)};
        ArMeasure.Point[] saved={p(10,2,20),p(10,2,24),p(7,3,20)};
        ArRegistration registration=ArRegistration.fit(saved,observed);
        assertTrue(registration.within(.001));
        ArMeasure.Point target=registration.map(p(2,-1,1));
        assertEquals(9,target.x,1e-9);
        assertEquals(1,target.y,1e-9);
        assertEquals(22,target.z,1e-9);
        assertEquals(0,registration.inverse(target).spatialTo(p(2,-1,1)),1e-9);
    }
    @Test public void mismatchedHeightRejected(){
        ArMeasure.Point[] observed={p(0,0,0),p(4,0,0),p(0,1,3)};
        ArMeasure.Point[] saved={p(0,0,0),p(4,0,0),p(0,2,3)};
        assertFalse(ArRegistration.fit(saved,observed).within(.30));
    }
    @Test(expected=IllegalArgumentException.class)
    public void shortBaselineRejected(){
        ArMeasure.Point[] points={p(0,0,0),p(.20,0,0),p(0,0,.20)};
        ArRegistration.fit(points,points);
    }
    @Test public void inconsistentReferenceSpacingRejected(){
        ArMeasure.Point[] observed={p(0,0,0),p(4,0,0),p(0,0,3)};
        ArMeasure.Point[] saved={p(0,0,0),p(6,0,0),p(0,0,3)};
        assertFalse(ArRegistration.fit(saved,observed).within(.30));
    }
}
