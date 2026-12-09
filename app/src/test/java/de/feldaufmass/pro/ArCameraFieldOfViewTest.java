package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArCameraFieldOfViewTest {
    @Test public void centeredNinetyDegrees(){
        assertEquals(90,ArCameraFieldOfView.degrees(1000,500,500),1e-9);
    }
    @Test public void widerLensHasLargerField(){
        assertTrue(ArCameraFieldOfView.degrees(1000,300,500)>ArCameraFieldOfView.degrees(1000,700,500));
    }
    @Test public void offCenterUsesBothRays(){
        assertEquals(Math.toDegrees(Math.atan(.2)+Math.atan(1.8)),ArCameraFieldOfView.degrees(1000,500,100),1e-9);
    }
    @Test public void invalidMetadataIsNotAnAngle(){
        assertTrue(Double.isNaN(ArCameraFieldOfView.degrees(1000,0,500)));
        assertTrue(Double.isNaN(ArCameraFieldOfView.degrees(1000,500,1100)));
        assertTrue(Double.isNaN(ArCameraFieldOfView.degrees(1000,Double.NaN,500)));
    }
}
