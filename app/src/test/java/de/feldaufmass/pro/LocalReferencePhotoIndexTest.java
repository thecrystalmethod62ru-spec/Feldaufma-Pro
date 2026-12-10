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
}
