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
    @Test public void smallImageDisplacementIsMatchedWithPenalty(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL;
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
        long mask=LocalReferencePhotoIndex.shift(-1L,1,0);
        LocalReferencePhotoIndex.Signature moved=new LocalReferencePhotoIndex.Signature(
            LocalReferencePhotoIndex.shift(h,1,0),LocalReferencePhotoIndex.shift(v,1,0),100,mask,mask);
        assertTrue(moved.distance(ref)>20);
        assertEquals(6,moved.alignedDistance(ref));
        LocalReferencePhotoIndex.Entry e=new LocalReferencePhotoIndex.Entry(ref,new float[]{0,0,0,0,0,0,1});
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(moved,Arrays.asList(e),()->false).status);
        LocalReferencePhotoIndex.Entry far=new LocalReferencePhotoIndex.Entry(ref,new float[]{20,0,0,0,0,0,1});
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(moved,Arrays.asList(e,far),()->false).status);
    }
    @Test public void alignmentNeverWrapsEdgesAcrossRows(){
        assertEquals(0,LocalReferencePhotoIndex.shift(0x80L,1,0));
        assertEquals(0,LocalReferencePhotoIndex.shift(0x100L,-1,0));
        assertEquals(0,LocalReferencePhotoIndex.shift(0xff00000000000000L,0,1));
        assertEquals(0,LocalReferencePhotoIndex.shift(0xffL,0,-1));
        assertEquals(0xfefefefefefefefeL,LocalReferencePhotoIndex.shift(-1L,1,0));
    }
    @Test public void oneObstructedQuadrantRetainsDistributedAgreement(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL,occluded=0x000000000f0f0f0fL;
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
        LocalReferencePhotoIndex.Signature query=new LocalReferencePhotoIndex.Signature(h^occluded,v^occluded,100);
        assertEquals(32,query.distance(ref));assertEquals(10,query.occlusionDistance(ref));
        LocalReferencePhotoIndex.Entry near=new LocalReferencePhotoIndex.Entry(ref,new float[]{0,0,0,0,0,0,1});
        LocalReferencePhotoIndex.Entry far=new LocalReferencePhotoIndex.Entry(ref,new float[]{30,0,0,0,0,0,1});
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(query,Arrays.asList(near),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(query,Arrays.asList(near,far),()->false).status);
    }
    @Test public void twoObstructionsOrInsufficientDistributedEvidenceCannotPassFallback(){
        long top=0x00000000ffffffffL;
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(0,0,100);
        assertEquals(129,new LocalReferencePhotoIndex.Signature(top,top,100).occlusionDistance(ref));
        assertEquals(129,new LocalReferencePhotoIndex.Signature(0,0,100,top,top).occlusionDistance(ref));
    }
    @Test public void stableReferenceIsReplacedOnlyWithBetterMatchingTexture(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL;
        LocalReferencePhotoIndex.Signature previous=new LocalReferencePhotoIndex.Signature(h,v,100,0xeeeeeeeeeeeeeeeeL,0xeeeeeeeeeeeeeeeeL);
        LocalReferencePhotoIndex.Signature improved=new LocalReferencePhotoIndex.Signature(h,v,100);
        assertTrue(LocalReferencePhotoIndex.preferReplacement(null,previous));
        assertTrue(LocalReferencePhotoIndex.preferReplacement(previous,improved));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(improved,previous));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(previous,previous));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(previous,new LocalReferencePhotoIndex.Signature(~h,~v,100)));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(previous,new LocalReferencePhotoIndex.Signature(h,v,5)));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(previous,null));
    }
    @Test public void adaptiveCaptureSkipsOnlyStrongNearbyDuplicates(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL;
        LocalReferencePhotoIndex.Signature strong=new LocalReferencePhotoIndex.Signature(h,v,100);
        LocalReferencePhotoIndex.Signature weak=new LocalReferencePhotoIndex.Signature(h,v,100,0xeeeeeeeeeeeeeeeeL,0);
        assertTrue(LocalReferencePhotoIndex.redundantCapture(strong,strong,.12));
        assertFalse(LocalReferencePhotoIndex.redundantCapture(strong,strong,.26));
        assertFalse(LocalReferencePhotoIndex.redundantCapture(strong,strong,Double.NaN));
        assertFalse(LocalReferencePhotoIndex.redundantCapture(null,strong,0));
        assertFalse(LocalReferencePhotoIndex.redundantCapture(weak,strong,.12));
        assertFalse(LocalReferencePhotoIndex.redundantCapture(strong,new LocalReferencePhotoIndex.Signature(~h,~v,100),.12));
    }
    @Test public void headerCacheReusesUnchangedFilesAndInvalidatesExplicitWrites() throws Exception {
        java.io.File dir=java.nio.file.Files.createTempDirectory("photo-index").toFile();
        java.io.File a=new java.io.File(dir,"a.ref"),b=new java.io.File(dir,"b.ref");
        try{
            java.nio.file.Files.write(a.toPath(),new byte[]{1,2});
            java.nio.file.Files.write(b.toPath(),new byte[]{3});
            LocalReferencePhotoIndex.HeaderCache cache=new LocalReferencePhotoIndex.HeaderCache();
            LocalReferencePhotoIndex.Entry e=entry(0,0);
            cache.remember(a,e);cache.remember(b,null);
            assertTrue(cache.known(a));assertSame(e,cache.get(a));
            assertTrue(cache.known(b));assertNull(cache.get(b));
            cache.invalidate(a.getName());assertFalse(cache.known(a));
            cache.remember(a,e);
            java.nio.file.Files.write(a.toPath(),new byte[]{1,2,3});
            assertFalse(cache.known(a));
            cache.retain(new java.io.File[]{a});assertFalse(cache.known(b));
            cache.clear();assertFalse(cache.known(a));
        }finally{a.delete();b.delete();dir.delete();}
    }
    @Test public void distantAmbiguityRemainsCheckedOnLargePhotoIndex(){
        java.util.ArrayList<LocalReferencePhotoIndex.Entry> entries=new java.util.ArrayList<>();
        LocalReferencePhotoIndex.Signature q=new LocalReferencePhotoIndex.Signature(0,0,100);
        entries.add(entry(0,0));
        for(int i=1;i<=10000;i++)entries.add(entry(-1L,i*4f));
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(q,entries,()->false).status);
        entries.add(entry(0,40004));
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(q,entries,()->false).status);
    }
    @Test public void secondPerspectiveRequiresBothMovementAndDistinctStrongAppearance(){
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(0,0,100);
        LocalReferencePhotoIndex.Signature different=new LocalReferencePhotoIndex.Signature(-1L,-1L,100);
        LocalReferencePhotoIndex.Entry e=new LocalReferencePhotoIndex.Entry(ref,new float[]{0,0,0,0,0,0,1});
        float[] far={1,0,0,0,0,0,1},near={.2f,0,0,0,0,0,1};
        assertTrue(LocalReferencePhotoIndex.distinctPerspective(e,different,far));
        assertFalse(LocalReferencePhotoIndex.distinctPerspective(e,different,near));
        assertFalse(LocalReferencePhotoIndex.distinctPerspective(e,ref,far));
        assertFalse(LocalReferencePhotoIndex.distinctPerspective(e,new LocalReferencePhotoIndex.Signature(0,0,5),far));
        assertFalse(LocalReferencePhotoIndex.distinctPerspective(e,different,new float[]{Float.NaN,0,0,0,0,0,1}));
    }
    @Test public void dynamicPhotoCountGrowsOnlyForNewVerifiedPerspectives(){
        LocalReferencePhotoIndex.Entry[] entries=new LocalReferencePhotoIndex.Entry[8];
        boolean[] occupied=new boolean[8];
        LocalReferencePhotoIndex.Signature a=new LocalReferencePhotoIndex.Signature(0,0,100);
        LocalReferencePhotoIndex.Signature b=new LocalReferencePhotoIndex.Signature(-1L,-1L,100);
        LocalReferencePhotoIndex.Signature c=new LocalReferencePhotoIndex.Signature(0,-1L,100);
        float[] p={0,0,0,0,0,0,1},q={1,0,0,0,0,0,1},r={2,0,0,0,0,0,1};
        assertEquals(0,LocalReferencePhotoIndex.selectPerspective(entries,occupied,a,p));
        entries[0]=new LocalReferencePhotoIndex.Entry(a,p);occupied[0]=true;
        assertEquals(-1,LocalReferencePhotoIndex.selectPerspective(entries,occupied,a,q));
        assertEquals(1,LocalReferencePhotoIndex.selectPerspective(entries,occupied,b,q));
        entries[1]=new LocalReferencePhotoIndex.Entry(b,q);occupied[1]=true;
        assertEquals(2,LocalReferencePhotoIndex.selectPerspective(entries,occupied,c,r));
        assertEquals(-1,LocalReferencePhotoIndex.selectPerspective(entries,occupied,b,r));
        assertEquals(-1,LocalReferencePhotoIndex.selectPerspective(entries,occupied,c,q));
        occupied[2]=true; // unreadable file: do not overwrite
        assertEquals(3,LocalReferencePhotoIndex.selectPerspective(entries,occupied,c,r));
        java.util.Arrays.fill(occupied,true);
        assertEquals(-1,LocalReferencePhotoIndex.selectPerspective(entries,occupied,c,r));
    }
    @Test public void betterSimilarPhotoUpdatesItsOwnSlotInsteadOfGrowingCollection(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL;
        LocalReferencePhotoIndex.Signature weak=new LocalReferencePhotoIndex.Signature(h,v,100,0xeeeeeeeeeeeeeeeeL,0xeeeeeeeeeeeeeeeeL);
        LocalReferencePhotoIndex.Signature strong=new LocalReferencePhotoIndex.Signature(h,v,100);
        float[] p={0,0,0,0,0,0,1};
        LocalReferencePhotoIndex.Entry[] entries={new LocalReferencePhotoIndex.Entry(weak,p),null};
        assertEquals(0,LocalReferencePhotoIndex.selectPerspective(entries,new boolean[]{true,false},strong,p));
    }
    @Test public void smallDisplacementAndOneObstructionCanCoexist(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL;
        long blocked=0x000000000f0f0f0fL;
        long mask=LocalReferencePhotoIndex.shift(-1L,1,0);
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
        LocalReferencePhotoIndex.Signature query=new LocalReferencePhotoIndex.Signature(
                LocalReferencePhotoIndex.shift(h,1,0)^blocked,
                LocalReferencePhotoIndex.shift(v,1,0)^blocked,100,mask,mask);
        assertEquals(16,query.alignedDistance(ref));
        LocalReferencePhotoIndex.Entry near=new LocalReferencePhotoIndex.Entry(ref,new float[]{0,0,0,0,0,0,1});
        LocalReferencePhotoIndex.Entry far=new LocalReferencePhotoIndex.Entry(ref,new float[]{30,0,0,0,0,0,1});
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(query,Arrays.asList(near),()->false).status);
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(query,Arrays.asList(near,far),()->false).status);
    }
    @Test public void combinedFallbackRejectsTwoObstructedQuadrants(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL,blocked=0x00000000ffffffffL;
        long mask=LocalReferencePhotoIndex.shift(-1L,1,0);
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
        LocalReferencePhotoIndex.Signature query=new LocalReferencePhotoIndex.Signature(
                LocalReferencePhotoIndex.shift(h,1,0)^blocked,
                LocalReferencePhotoIndex.shift(v,1,0)^blocked,100,mask,mask);
        assertTrue(query.alignedDistance(ref)>20);
    }
    @Test public void preparedQueryPreservesExactScoresForRandomAndShiftedSignatures(){
        java.util.Random random=new java.util.Random(8261);
        for(int i=0;i<2000;i++){
            long h=random.nextLong(),v=random.nextLong();
            long mh=random.nextLong(),mv=random.nextLong();
            LocalReferencePhotoIndex.Signature q=new LocalReferencePhotoIndex.Signature(h,v,100,mh,mv);
            LocalReferencePhotoIndex.PreparedQuery prepared=new LocalReferencePhotoIndex.PreparedQuery(q);
            LocalReferencePhotoIndex.Signature arbitrary=new LocalReferencePhotoIndex.Signature(
                    random.nextLong(),random.nextLong(),100,random.nextLong(),random.nextLong());
            assertEquals(q.alignedDistance(arbitrary),prepared.distance(arbitrary));
            for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){
                LocalReferencePhotoIndex.Signature moved=new LocalReferencePhotoIndex.Signature(
                        LocalReferencePhotoIndex.shift(h,x,y),LocalReferencePhotoIndex.shift(v,x,y),100,
                        LocalReferencePhotoIndex.shift(mh,x,y),LocalReferencePhotoIndex.shift(mv,x,y));
                assertEquals(q.alignedDistance(moved),prepared.distance(moved));
            }
        }
    }
    @Test public void preparedQueryRetainsOcclusionFallbackAndDistantAmbiguity(){
        long h=0x9b274dc18e62b539L,v=0x36a1ec58b749d20fL,blocked=0x000000000f0f0f0fL;
        LocalReferencePhotoIndex.Signature ref=new LocalReferencePhotoIndex.Signature(h,v,100);
        long mask=LocalReferencePhotoIndex.shift(-1L,1,0);
        LocalReferencePhotoIndex.Signature query=new LocalReferencePhotoIndex.Signature(
                LocalReferencePhotoIndex.shift(h,1,0)^blocked,LocalReferencePhotoIndex.shift(v,1,0)^blocked,100,mask,mask);
        assertEquals(query.alignedDistance(ref),new LocalReferencePhotoIndex.PreparedQuery(query).distance(ref));
        java.util.ArrayList<LocalReferencePhotoIndex.Entry> entries=new java.util.ArrayList<>();
        entries.add(new LocalReferencePhotoIndex.Entry(ref,new float[]{0,0,0,0,0,0,1}));
        for(int i=1;i<=20000;i++)entries.add(entry(-1L,i*4f));
        assertEquals(LocalReferencePhotoIndex.Status.MATCH,LocalReferencePhotoIndex.rankDetailed(query,entries,()->false).status);
        entries.add(new LocalReferencePhotoIndex.Entry(ref,new float[]{80004,0,0,0,0,0,1}));
        assertEquals(LocalReferencePhotoIndex.Status.AMBIGUOUS,LocalReferencePhotoIndex.rankDetailed(query,entries,()->false).status);
    }
    @Test public void changingOnePerspectiveDoesNotInvalidateOtherHeaders() throws Exception {
        java.io.File dir=java.nio.file.Files.createTempDirectory("photo-slots").toFile();
        java.io.File a=new java.io.File(dir,"a.ref"),b=new java.io.File(dir,"a_alt.ref");
        java.io.File backup=new java.io.File(b.getPath()+".bak");
        try{
            java.nio.file.Files.write(a.toPath(),new byte[]{1});
            java.nio.file.Files.write(b.toPath(),new byte[]{2});
            LocalReferencePhotoIndex.HeaderCache cache=new LocalReferencePhotoIndex.HeaderCache();
            cache.remember(a,entry(0,0));cache.remember(b,entry(1,1));
            cache.invalidate(a.getName());
            assertFalse(cache.known(a));assertTrue(cache.known(b));
            java.nio.file.Files.write(backup.toPath(),new byte[]{3});
            assertFalse(cache.known(b));
        }finally{backup.delete();a.delete();b.delete();dir.delete();}
    }
    @Test public void persistedHeadersRoundTripAndRejectCorruption() throws Exception {
        java.io.File dir=java.nio.file.Files.createTempDirectory("photo-persist").toFile();
        java.io.File a=new java.io.File(dir,"0_0_0_4_1.ref"),b=new java.io.File(dir,"0_0_0_4_1_alt2.ref");
        try{
            java.nio.file.Files.write(a.toPath(),new byte[]{1,2});
            java.nio.file.Files.write(b.toPath(),new byte[]{3});
            LocalReferencePhotoIndex.HeaderCache cache=new LocalReferencePhotoIndex.HeaderCache();
            cache.remember(a,entry(123,0));cache.remember(b,null);
            byte[] bytes=cache.encode();
            LocalReferencePhotoIndex.HeaderCache restored=new LocalReferencePhotoIndex.HeaderCache();
            assertTrue(restored.decode(bytes));assertTrue(restored.known(a));assertFalse(restored.known(b));
            assertEquals(123L,restored.get(a).signature.horizontal);
            java.nio.file.Files.write(a.toPath(),new byte[]{1,2,3});
            assertFalse(restored.known(a));
            bytes[10]^=1;
            LocalReferencePhotoIndex.HeaderCache invalid=new LocalReferencePhotoIndex.HeaderCache();
            assertFalse(invalid.decode(bytes));assertFalse(invalid.known(a));
        }finally{a.delete();b.delete();dir.delete();}
    }
    @Test public void optionalIndexPreservesHeapHeadroomAndRejectsOverflow(){
        long mib=1024L*1024;
        assertFalse(LocalReferencePhotoIndex.memoryPermits(15*mib,0));
        assertTrue(LocalReferencePhotoIndex.memoryPermits(16*mib,0));
        assertFalse(LocalReferencePhotoIndex.memoryPermits(16*mib,1));
        assertTrue(LocalReferencePhotoIndex.memoryPermits(32*mib,16*mib));
        assertFalse(LocalReferencePhotoIndex.memoryPermits(32*mib,16*mib+1));
        assertFalse(LocalReferencePhotoIndex.memoryPermits(64*mib,Long.MAX_VALUE));
        assertFalse(LocalReferencePhotoIndex.memoryPermits(64*mib,-1));
    }
    @Test public void memoryTrimDefersRebuildAndRepeatedSignalsExtendCooldown(){
        LocalReferencePhotoIndex index=new LocalReferencePhotoIndex();
        assertFalse(index.memoryCoolingDown(1000));
        index.trimForPressure(1000);
        assertTrue(index.memoryCoolingDown(5999));
        assertFalse(index.memoryCoolingDown(6000));
        index.trimForPressure(4000);
        assertTrue(index.memoryCoolingDown(8999));
        assertFalse(index.memoryCoolingDown(9000));
        index.clear();
        assertFalse(index.memoryCoolingDown(4001));
    }
    @Test public void locallyChangedRegionCannotReplaceHistoricalPhotoDespiteGlobalSimilarity(){
        long oldMask=0xeeeeeeeeeeeeeeeeL;
        LocalReferencePhotoIndex.Signature old=new LocalReferencePhotoIndex.Signature(0,0,100,oldMask,oldMask);
        LocalReferencePhotoIndex.Signature obstruction=new LocalReferencePhotoIndex.Signature(0x0000000000020e0eL,0,100);
        assertTrue(old.distance(obstruction)<=12);
        assertTrue(obstruction.quality()>=old.quality()+8);
        assertFalse(LocalReferencePhotoIndex.preservesEstablishedRegions(old,obstruction));
        assertFalse(LocalReferencePhotoIndex.preferReplacement(old,obstruction));
        LocalReferencePhotoIndex.Signature improved=new LocalReferencePhotoIndex.Signature(0,0,100);
        assertTrue(LocalReferencePhotoIndex.preferReplacement(old,improved));
        long remaining=~0x000000000f0f0f0fL;
        assertFalse(LocalReferencePhotoIndex.preservesEstablishedRegions(old,
                new LocalReferencePhotoIndex.Signature(0,0,100,remaining,remaining)));
    }
}
