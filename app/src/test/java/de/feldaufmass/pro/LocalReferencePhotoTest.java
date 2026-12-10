package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferencePhotoTest {
    @Test public void slotsFollowSpatialCellsAndViewingDirection(){
        float[] a={0,0,0,0,0,0,1};
        assertEquals(LocalReferencePhoto.slot(a),LocalReferencePhoto.slot(new float[]{3.9f,0,0,0,0,0,-1}));
        assertNotEquals(LocalReferencePhoto.slot(a),LocalReferencePhoto.slot(new float[]{4,0,0,0,0,0,1}));
        assertNotEquals(LocalReferencePhoto.slot(a),LocalReferencePhoto.slot(new float[]{0,0,0,0,1,0,0}));
        assertNotEquals(LocalReferencePhoto.slot(a),LocalReferencePhoto.slot(new float[]{-0.1f,0,0,0,0,0,1}));
    }
    @Test public void invalidPoseDoesNotProduceFileKey(){
        assertNull(LocalReferencePhoto.slot(null));
        assertNull(LocalReferencePhoto.slot(new float[]{0,0,0,0,0,0,0}));
        assertNull(LocalReferencePhoto.slot(new float[]{Float.NaN,0,0,0,0,0,1}));
    }
    @Test public void alternateSlotIsBoundedAndLegacyNamesRemainValid(){
        float[] p={0,0,0,0,0,0,1};
        assertNotEquals(LocalReferencePhoto.slot(p),LocalReferencePhoto.alternateSlot(p));
        assertTrue(LocalReferencePhoto.validSlot(LocalReferencePhoto.slot(p),p));
        assertTrue(LocalReferencePhoto.validSlot(LocalReferencePhoto.alternateSlot(p),p));
        assertFalse(LocalReferencePhoto.validSlot(LocalReferencePhoto.alternateSlot(new float[]{4,0,0,0,0,0,1}),p));
        assertNull(LocalReferencePhoto.alternateSlot(null));
    }
    @Test public void dynamicSlotsAreUniqueBoundedAndCompatible(){
        float[] p={0,0,0,0,0,0,1};
        java.util.Set<String> keys=new java.util.HashSet<>();
        for(int n=0;n<LocalReferencePhoto.MAX_PERSPECTIVES;n++){
            String key=LocalReferencePhoto.perspectiveSlot(p,n);
            assertTrue(keys.add(key));assertTrue(LocalReferencePhoto.validSlot(key,p));
        }
        assertEquals(8,keys.size());
        assertEquals(LocalReferencePhoto.slot(p),LocalReferencePhoto.perspectiveSlot(p,0));
        assertEquals(LocalReferencePhoto.alternateSlot(p),LocalReferencePhoto.perspectiveSlot(p,1));
        assertNull(LocalReferencePhoto.perspectiveSlot(p,8));
    }
}
