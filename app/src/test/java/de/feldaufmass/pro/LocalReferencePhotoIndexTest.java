package de.feldaufmass.pro;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class LocalReferencePhotoIndexTest {
    private static LocalReferencePhotoIndex.Entry entry(long hash,float x){
        return new LocalReferencePhotoIndex.Entry(new LocalReferencePhotoIndex.Signature(hash,0,100),new float[]{x,0,0,0,0,0,1});
    }
    @Test public void exposureOffsetKeepsGradientSignature(){
        byte[] a=new byte[81],b=new byte[81];
        for(int i=0;i<a.length;i++){a[i]=(byte)(20+i);b[i]=(byte)(60+i);}
        LocalReferencePhotoIndex.Signature x=LocalReferencePhotoIndex.signature(a,9,9),y=LocalReferencePhotoIndex.signature(b,9,9);
        assertTrue(x.usable());assertEquals(0,x.distance(y));
        assertFalse(LocalReferencePhotoIndex.signature(new byte[81],9,9).usable());
    }
    @Test public void similarDistantScenesAreAmbiguous(){
        LocalReferencePhotoIndex.Signature q=new LocalReferencePhotoIndex.Signature(0,0,100);
        assertNull(LocalReferencePhotoIndex.rank(q,Arrays.asList(entry(0,0),entry(1,20)),()->false));
        assertNotNull(LocalReferencePhotoIndex.rank(q,Arrays.asList(entry(0,0),entry(1,2),entry(-1L,20)),()->false));
        assertNull(LocalReferencePhotoIndex.rank(q,Arrays.asList(entry(0,0)),()->true));
    }
    @Test public void searchDiagnosticDistinguishesAmbiguityAndMissingReferences(){
        LocalReferencePhotoIndex.Signature q=new LocalReferencePhotoIndex.Signature(0,0,100);
        assertEquals(LocalReferencePhotoIndex.Status.NO_PHOTOS,LocalReferencePhotoIndex.rankDetailed(q,java.util.Collections.emptyList(),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(entry(0,0),entry(1,20)),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.NO_MATCH,LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(entry(-1L,20)),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(entry(0,0)),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.CANCELLED,LocalReferencePhotoIndex.rankDetailed(q,Arrays.asList(entry(0,0)),()->true).status);
    }
    @Test public void unstableWeakEdgesDoNotDominateSimilarity(){
        LocalReferencePhotoIndex.Signature a=new LocalReferencePhotoIndex.Signature(0,0,100,-1L,0);
        LocalReferencePhotoIndex.Signature b=new LocalReferencePhotoIndex.Signature(0,-1L,100,-1L,0);
        assertTrue(a.usable());assertTrue(b.usable());assertEquals(0,a.distance(b));
        LocalReferencePhotoIndex.Signature reversed=new LocalReferencePhotoIndex.Signature(-1L,0,100,-1L,0);
        assertEquals(128,a.distance(reversed));
        assertEquals(0,a.distance(new LocalReferencePhotoIndex.Signature(0,-1L,100)));
    }
    @Test public void tooLittleSharedTextureCannotCreateAMatch(){
        LocalReferencePhotoIndex.Signature a=new LocalReferencePhotoIndex.Signature(0,0,100,-1L,0);
        LocalReferencePhotoIndex.Signature b=new LocalReferencePhotoIndex.Signature(0,0,100,0,-1L);
        assertTrue(a.usable());assertTrue(b.usable());assertEquals(129,a.distance(b));
        LocalReferencePhotoIndex.Entry e=new LocalReferencePhotoIndex.Entry(b,new float[]{0,0,0,0,0,0,1});
        assertEquals(LocalReferencePhotoIndex.Status.NO_MATCH,LocalReferencePhotoIndex.rankDetailed(a,Arrays.asList(e),()->false).status);
        assertFalse(new LocalReferencePhotoIndex.Signature(0,0,100,1,1).usable());
    }
    @Test public void exposureGainRetainsReliableGradientDirection(){
        byte[] a=new byte[81],b=new byte[81];
        for(int i=0;i<81;i++){a[i]=(byte)(20+i);b[i]=(byte)(35+2*i);}
        LocalReferencePhotoIndex.Signature x=LocalReferencePhotoIndex.signature(a,9,9),y=LocalReferencePhotoIndex.signature(b,9,9);
        assertTrue(x.usable());assertTrue(y.usable());assertEquals(0,x.distance(y));
    }
}
