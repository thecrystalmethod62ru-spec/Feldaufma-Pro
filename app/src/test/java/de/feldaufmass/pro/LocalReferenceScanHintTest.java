package de.feldaufmass.pro;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceScanHintTest {
    @Test public void exposureAndContrastHints() {
        byte[] image=new byte[32*24];
        Arrays.fill(image,(byte)10);
        assertTrue(LocalReferenceFeatures.scanHint(image,32,24).contains("Licht"));
        Arrays.fill(image,(byte)250);
        assertTrue(LocalReferenceFeatures.scanHint(image,32,24).contains("Blendung"));
        Arrays.fill(image,(byte)120);
        assertTrue(LocalReferenceFeatures.scanHint(image,32,24).contains("Kontrastreiche"));
        for(int i=0;i<image.length;i++)image[i]=(byte)(i%2==0?64:192);
        assertEquals("",LocalReferenceFeatures.scanHint(image,32,24));
    }
    @Test public void malformedDimensionsDoNotCauseImageAccess() {
        assertEquals("",LocalReferenceFeatures.scanHint(null,32,24));
        assertEquals("",LocalReferenceFeatures.scanHint(new byte[8],32,24));
        assertEquals("",LocalReferenceFeatures.scanHint(new byte[0],0,0));
    }
}
