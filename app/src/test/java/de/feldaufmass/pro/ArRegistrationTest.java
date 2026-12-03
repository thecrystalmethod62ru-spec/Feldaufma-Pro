package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArRegistrationTest {
    private static ArMeasure.Point p(double x,double y,double z){
        return new ArMeasure.Point(x,y,z);
    }
    @Test public void recoversRotationAndTranslation(){
        ArMeasure.Point[] observed={p(0,0,0),p(4,1,0),p(0,2,3)};
        ArMeasure.Point[] saved={p(10,5,20),p(10,6,24),p(7,7,20)};
        ArRegistration r=ArRegistration.fit(saved,observed);
        assertEquals(0,r.rms,1e-9);
        assertTrue(r.within(.01));
        ArMeasure.Point mapped=r.map(p(2,3,1));
        assertEquals(9,mapped.x,1e-9);
        assertEquals(8,mapped.y,1e-9);
        assertEquals(22,mapped.z,1e-9);
    }
    @Test public void inconsistentReferenceDistancesAreDetected(){
        ArRegistration r=ArRegistration.fit(
            new ArMeasure.Point[]{p(0,0,0),p(5,0,0)},
            new ArMeasure.Point[]{p(0,0,0),p(3,0,0)});
        assertEquals(1,r.maxError,1e-9);
        assertFalse(r.within(.30));
    }
    @Test public void inconsistentReferenceHeightsAreDetected(){
        ArRegistration r=ArRegistration.fit(
            new ArMeasure.Point[]{p(0,0,0),p(5,1,0)},
            new ArMeasure.Point[]{p(0,0,0),p(5,0,0)});
        assertEquals(.5,r.maxError,1e-9);
        assertFalse(r.within(.30));
    }
    @Test(expected=IllegalArgumentException.class)
    public void shortBaselineRejected(){
        ArRegistration.fit(new ArMeasure.Point[]{p(0,0,0),p(.29,0,0)},
            new ArMeasure.Point[]{p(0,0,0),p(.29,0,0)});
    }
    @Test public void shortValidBaselineAccepted(){
        ArMeasure.Point[] points={p(0,0,0),p(.30,0,0)};
        assertTrue(ArRegistration.fit(points,points).within(.001));
    }
    @Test public void thirdReferenceExposesWrongCorrespondence(){
        ArRegistration r=ArRegistration.fit(
            new ArMeasure.Point[]{p(0,0,0),p(5,0,0),p(0,0,4)},
            new ArMeasure.Point[]{p(0,0,0),p(5,0,0),p(4,0,0)});
        assertFalse(r.within(.30));
    }
    @Test public void manualCorrectionPreservesGeometryAndInverse(){
        ArRegistration base=ArRegistration.single(p(10,5,20),p(2,1,3),.4);
        ArMeasure.Point pivot=p(2,1,3);
        ArRegistration corrected=base.adjusted(pivot,.2,.1,-.3,Math.PI/2);
        ArMeasure.Point a=corrected.inverse(base.map(pivot));
        assertEquals(2.2,a.x,1e-9);
        assertEquals(1.1,a.y,1e-9);
        assertEquals(2.7,a.z,1e-9);
        ArMeasure.Point b=corrected.inverse(base.map(p(5,1,3)));
        assertEquals(2.2,b.x,1e-9);
        assertEquals(5.7,b.z,1e-9);
        assertEquals(3,a.spatialTo(b),1e-9);
        assertEquals(0,corrected.map(b).spatialTo(base.map(p(5,1,3))),1e-9);
        assertFalse(corrected.within(.30));
    }
}
