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

    @Test public void smoothWideGradientSuggestsHoldingCameraStill() {
        int w=512,h=512;
        byte[] image=new byte[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int phase=x%256;
            image[y*w+x]=(byte)(64+Math.min(phase,256-phase));
        }
        assertTrue(LocalReferenceFeatures.scanHint(image,w,h).contains("unscharf"));
    }

    @Test public void specificHintsSurviveOverlayMapping() {
        for(String hint:new String[]{"Mehr Licht oder hellere Struktur anvisieren",
            "Blendung vermeiden – Blickwinkel ändern",
            "Kontrastreiche, feste Struktur anvisieren",
            "Kamera ruhig halten – Bild wirkt unscharf oder strukturarm"}){
            String diagnostic="Nur 4/12 3D-Merkmale · ORB 40 – "+hint;
            assertEquals(hint,LocalReferenceCameraGuide.captureHint(diagnostic,false));
            assertEquals(hint,LocalReferenceCameraGuide.captureHint(diagnostic,true));
        }
        assertEquals("",LocalReferenceCameraGuide.captureHint("Kamera bereit",false));
    }
    @Test public void isolatedExposureExtremesDoNotHideModerateContrast(){
        byte[] image=new byte[32*24];
        for(int i=0;i<image.length;i++)image[i]=(byte)(i%2==0?80:160);
        assertEquals(10,LocalReferenceFeatures.adaptiveFastThreshold(image,32,24));
        for(int i=0;i<32;i++)image[i]=(byte)(i%2==0?0:255);
        assertEquals(10,LocalReferenceFeatures.adaptiveFastThreshold(image,32,24));
        for(int i=0;i<image.length;i++)image[i]=(byte)(i%2==0?20:230);
        assertEquals(20,LocalReferenceFeatures.adaptiveFastThreshold(image,32,24));
        Arrays.fill(image,(byte)80);
        assertEquals(8,LocalReferenceFeatures.adaptiveFastThreshold(image,32,24));
        assertEquals(20,LocalReferenceFeatures.adaptiveFastThreshold(null,32,24));
        assertEquals(8,LocalReferenceFeatures.adaptiveFastThreshold(new byte[]{100},1,1));
    }
}
