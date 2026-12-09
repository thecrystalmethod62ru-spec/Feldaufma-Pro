package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceDescriptorMatchTest {
    @Test public void conditionalMatchRequiresRatioEvidenceAndMetricAgreement(){
        LocalReferenceDescriptorMatch.Rank r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(1,56,true,.0001);assertFalse(r.accepted());
        r.offer(2,90,false,.01);assertTrue(r.accepted());
        assertEquals(1,r.first);
        r.offer(3,40,false,.01);assertFalse(r.accepted());
    }
    @Test public void ambiguousAndEqualDescriptorsCannotAuthorizeOverlap(){
        LocalReferenceDescriptorMatch.Rank r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(0,35,true,.0001);r.offer(1,36,true,.0001);
        assertTrue(r.ambiguous());assertFalse(r.accepted());
        r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(0,0,true,0);r.offer(1,0,true,0);
        assertFalse(r.accepted());
    }
    @Test public void isolatedStrongMatchKeepsOriginalLimit(){
        LocalReferenceDescriptorMatch.Rank r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(0,48,true,.0001);assertTrue(r.accepted());
        r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(0,65,true,0);r.offer(1,120,true,.0001);assertFalse(r.accepted());
    }
    @Test public void rankingAndHammingRespectPackedRows(){
        byte[] a=new byte[64],b=new byte[64];
        java.util.Arrays.fill(a,32,64,(byte)255);
        assertEquals(256,LocalReferenceDescriptorMatch.hamming(a,32,b,0));
        assertEquals(0,LocalReferenceDescriptorMatch.hamming(a,0,b,32));
        LocalReferenceDescriptorMatch.Rank r=new LocalReferenceDescriptorMatch.Rank();
        r.offer(2,120,false,.01);r.offer(1,60,true,.0001);r.offer(0,88,false,.01);
        assertEquals(60,r.best);assertEquals(88,r.second);assertTrue(r.accepted());
    }
}
