package de.feldaufmass.pro;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import android.content.Context;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
import org.junit.*;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;
import org.opencv.core.*;
import java.util.*;
import static org.junit.Assert.*;

/** Synthetic storage/descriptor stress test. Does not certify field accuracy. */
@RunWith(AndroidJUnit4.class)
public class LocalReferenceStressTest {
    private static final String TAG="OpenCVStress";
    private static final int ROWS_PER_CELL=100;
    private static final int LOCAL_LIMIT=128;
    private static final int QUERIES=64;

    @Before public void init(){assertTrue(OpenCVLoader.initLocal());}
    private static long now(){return SystemClock.elapsedRealtime();}
    private static void report(String stage,int total,long started,int loaded){
        Runtime runtime=Runtime.getRuntime();
        Log.i(TAG,String.format(Locale.ROOT,
            "stage=%s total=%d loaded=%d elapsed_ms=%d java_bytes=%d native_bytes=%d",
            stage,total,loaded,now()-started,runtime.totalMemory()-runtime.freeMemory(),
            Debug.getNativeHeapAllocatedSize()));
    }
    private static Point3 point(int row){
        int cell=row/ROWS_PER_CELL,offset=row%ROWS_PER_CELL;
        return new Point3(cell*4.0+0.2+(offset%10)*0.35,
            0.2+(offset/10)*0.35,1.2);
    }
    private static byte[] descriptor(int row,int initial){
        // A distant exact duplicate must be rejected even across matcher blocks.
        int source=row==initial-1?0:row;
        byte[] bytes=new byte[32];
        new Random(0x5F4D1234L+source*7919L).nextBytes(bytes);
        return bytes;
    }
    private static LocalReferenceLandmarks makeRows(int first,int count,int initial){
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        map.descriptors.create(count,32,CvType.CV_8UC1);
        byte[] packed=new byte[count*32];
        for(int i=0;i<count;i++){
            int row=first+i;
            map.points.add(point(row));
            System.arraycopy(descriptor(row,initial),0,packed,i*32,32);
            map.support.add(row%100+2);
            map.anchorLevels.add(row/ROWS_PER_CELL);
            map.chainRisks.add(new LocalReferenceChainRisk(row*0.00001,row*0.0000001));
        }
        map.descriptors.put(0,0,packed);
        for(int i=0;i<count;i+=ROWS_PER_CELL){
            Point3 p=point(first+i);
            map.viewpoints.add(new float[]{(float)p.x,(float)p.y,(float)p.z,0,0,0,1});
        }
        if(first==0)map.seedCount=ROWS_PER_CELL;
        return map;
    }
    private static double distance(Point3 p,double[] c){
        double dx=p.x-c[0],dy=p.y-c[1],dz=p.z-c[2];
        return dx*dx+dy*dy+dz*dz;
    }
    private static List<Integer> expectedLocal(int total,double[] center){
        List<Integer> expected=new ArrayList<>();
        int cell=(int)Math.floor(center[0]/4);
        int start=Math.max(0,(cell-2)*ROWS_PER_CELL);
        int end=Math.min(total,(cell+3)*ROWS_PER_CELL);
        for(int i=start;i<end;i++)if(distance(point(i),center)<=16)expected.add(i);
        expected.sort(Comparator.<Integer>comparingDouble(i->distance(point(i),center)).thenComparingInt(i->i));
        if(expected.size()>LOCAL_LIMIT)expected=new ArrayList<>(expected.subList(0,LOCAL_LIMIT));
        Collections.sort(expected);
        return expected;
    }
    private static void assertRow(LocalReferenceLandmarks map,int local,int row,int initial,int updated){
        Point3 p=point(row),actual=map.points.get(local);
        assertEquals(p.x,actual.x,0);assertEquals(p.y,actual.y,0);assertEquals(p.z,actual.z,0);
        assertEquals(row%100+2+(row==updated?1:0),map.support(local));
        assertEquals(row/ROWS_PER_CELL,map.anchorLevel(local));
        assertEquals(row*0.00001,map.chainRisk(local).metres,0);
        byte[] bytes=new byte[32];map.descriptors.get(local,0,bytes);
        assertArrayEquals(descriptor(row,initial),bytes);
    }
    private static void local(LocalReferenceStore store,int total,int initial,int updated,
                              double[] center,String stage) throws Exception {
        long started=now();
        try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadNear(center,4,LOCAL_LIMIT)){
            List<Integer> expected=expectedLocal(total,center);
            assertEquals(total,snapshot.total);
            assertEquals(expected.size(),snapshot.map.points.size());
            assertEquals(expected.size(),snapshot.map.descriptors.rows());
            assertTrue(snapshot.map.points.size()<=LOCAL_LIMIT);
            for(int i=0;i<expected.size();i++)assertRow(snapshot.map,i,expected.get(i),initial,updated);
            report(stage,total,started,expected.size());
        }
    }

    @Test public void scalableMapLifecycle() throws Exception {
        String arg=InstrumentationRegistry.getArguments().getString("landmarks","100000");
        int initial=Integer.parseInt(arg);
        // Resource-bounded test fixture sizes only; not production limits.
        assertTrue(initial>=25000&&initial<=250000&&initial%ROWS_PER_CELL==0);
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="stress-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
        Mat query=new Mat(QUERIES,32,CvType.CV_8UC1);
        try{
            long started=now();
            try(LocalReferenceLandmarks seed=makeRows(0,initial,initial)){
                store.save(seed);
                report("initial_save",initial,started,initial);
            }
            int[] targets=new int[QUERIES];
            targets[0]=0;
            for(int i=1;i<QUERIES;i++)targets[i]=(int)((long)i*(initial-2)/(QUERIES-1));
            for(int i=0;i<QUERIES;i++)query.put(i,0,descriptor(targets[i],initial));
            started=now();
            try(LocalReferenceStore.SpatialSnapshot global=store.loadGlobalCandidates(query)){
                assertEquals(initial,global.total);
                assertEquals(-1,global.globalReverse[0]);
                assertTrue(global.map.points.size()<=QUERIES-1);
                for(int i=1;i<QUERIES;i++){
                    int j=global.globalReverse[i];assertTrue("missing query "+i,j>=0);
                    assertRow(global.map,j,targets[i],initial,-1);
                }
                report("global_search",initial,started,global.map.points.size());
            }
            assertTrue(store.hasCurrentSpatialIndex());
            // Production ORB can yield up to 1800 descriptors per image.
            // Exercise the real query budget, not only the small correctness fixture.
            int cameraRows=1800;
            Mat camera=new Mat(cameraRows,32,CvType.CV_8UC1);
            try{
                byte[] packed=new byte[cameraRows*32];
                int first=initial/2;
                // Simulate 600 known landmarks in one local region and 1200
                // unrelated image features. Also include the known distant duplicate.
                Random noise=new Random(91825);
                noise.nextBytes(packed);
                System.arraycopy(descriptor(0,initial),0,packed,0,32);
                for(int i=1;i<=600;i++){
                    System.arraycopy(descriptor(first+i,initial),0,packed,i*32,32);
                }
                camera.put(0,0,packed);
                // New store instance gives a cold scan of the same generation.
                store=new LocalReferenceStore(context,project);
                started=now();
                try(LocalReferenceStore.SpatialSnapshot global=store.loadGlobalCandidates(camera)){
                    assertEquals(initial,global.total);
                    assertEquals(cameraRows,global.globalReverse.length);
                    assertEquals(-1,global.globalReverse[0]);
                    assertTrue(global.map.points.size()<=cameraRows);
                    for(int i=1;i<=600;i++){
                        int j=global.globalReverse[i];
                        assertTrue("missing camera feature "+i,j>=0);
                        assertRow(global.map,j,first+i,initial,-1);
                    }
                    report("global_camera_1800",initial,started,global.map.points.size());
                    int unrelated=0;
                    for(int i=601;i<cameraRows;i++)if(global.globalReverse[i]>=0)unrelated++;
                    Log.i(TAG,"stage=camera_noise total="+initial+" accepted_noise="+unrelated+" noise_queries="+(cameraRows-601));
                    assertTrue(store.hasGlobalDescriptorCache());
                    started=now();
                    try(LocalReferenceStore.SpatialSnapshot warm=store.loadGlobalCandidates(camera)){
                        report("global_camera_cached",initial,started,warm.map.points.size());
                        assertArrayEquals(global.globalReverse,warm.globalReverse);
                        assertEquals(global.map.points.size(),warm.map.points.size());
                        for(int i=1;i<=600;i++)assertRow(warm.map,warm.globalReverse[i],first+i,initial,-1);
                    }
                }
            }finally{camera.release();}
            Random random=new Random(6409);
            for(int i=0;i<20;i++){
                Point3 p=point(random.nextInt(initial));
                local(store,initial,initial,-1,new double[]{p.x,p.y,p.z},"indexed_local");
            }
            int updated=initial-2;
            // Explicitly benchmark a cold full scan and a subsequent indexed
            // capture of the exact same neighborhood, in the same process.
            LocalReferenceStore coldCaptureStore=new LocalReferenceStore(context,project);
            coldCaptureStore.discardIndexCache(); // benchmark true full scan
            try(LocalReferenceLandmarks probe=makeRows(updated,1,initial)){
                started=now();
                try(LocalReferenceStore.SpatialSnapshot cold=coldCaptureStore.loadCapture(probe)){
                    report("capture_cold",initial,started,cold.map.points.size());
                    assertTrue(coldCaptureStore.hasCurrentSpatialIndex());
                    started=now();
                    try(LocalReferenceStore.SpatialSnapshot warm=coldCaptureStore.loadCapture(probe)){
                        report("capture_indexed",initial,started,warm.map.points.size());
                        assertEquals(cold.original,warm.original);
                    }
                }
            }
            started=now();
            try(LocalReferenceLandmarks probe=makeRows(updated,1,initial);
                LocalReferenceStore.SpatialSnapshot capture=store.loadCapture(probe);
                LocalReferenceLandmarks additions=makeRows(initial,ROWS_PER_CELL,initial)){
                assertTrue(capture.streaming);
                assertEquals(initial,capture.total);
                assertTrue(capture.original.contains(updated));
                assertTrue(capture.map.points.size()<ROWS_PER_CELL);
                report("capture_neighborhood",initial,started,capture.map.points.size());
                LocalReferenceStore.Extension delta=new LocalReferenceStore.Extension(capture.revision,initial,additions);
                delta.confirmed.add(updated);
                started=now();store.append(delta);
                report("streaming_append",initial+ROWS_PER_CELL,started,ROWS_PER_CELL);
            }
            assertTrue(store.hasCurrentSpatialIndex());
            assertFalse(store.hasGlobalDescriptorCache());
            int total=initial+ROWS_PER_CELL;
            // Verify immediate reads of old and new cells using the index
            // published by append, before any full stream or project reopen.
            for(int row:new int[]{0,initial/2,updated,total-1}){
                Point3 p=point(row);
                local(store,total,initial,updated,new double[]{p.x,p.y,p.z},"post_append_indexed");
            }
            // A new instance simulates reopening a saved project.
            store=new LocalReferenceStore(context,project);
            for(int row:new int[]{0,initial/2,updated,total-1}){
                Point3 p=point(row);
                local(store,total,initial,updated,new double[]{p.x,p.y,p.z},"reopened_disk_index");
                assertTrue(store.hasRestoredSpatialIndex());
            }
            started=now();
            try(LocalReferenceStore.SpatialSnapshot metadata=store.loadMetadata()){
                assertEquals(total,metadata.total);
                assertTrue(metadata.map.descriptors.empty());
                assertTrue(metadata.map.points.isEmpty());
                report("metadata",total,started,0);
            }
        }finally{query.release();store.clear();}
    }
    @Test public void spatialCoverageMemorySurvivesReopenAndRemainsIsolated() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File first=new java.io.File(context.getNoBackupFilesDir(),"coverage-test-"+UUID.randomUUID());
        java.io.File second=new java.io.File(context.getNoBackupFilesDir(),"coverage-test-"+UUID.randomUUID());
        double[] a={1000,0,0},b={5000,0,0};
        ArLocalCoverage.Deficit weak=ArLocalCoverage.Deficit.PROVENANCE;
        try{
            assertFalse(ArCoverageMemory.observe(first,a,weak));
            assertTrue(ArCoverageMemory.observe(new java.io.File(first.getAbsolutePath()),a,weak));
            assertFalse(ArCoverageMemory.observe(first,b,weak));
            assertFalse(ArCoverageMemory.observe(second,a,weak));
            assertTrue(ArCoverageMemory.observe(second,a,weak));
            assertFalse(ArCoverageMemory.observe(first,a,ArLocalCoverage.Deficit.NONE));
            assertFalse(new java.io.File(first,ArCoverageMemory.key(a)).exists());
            assertTrue(ArCoverageMemory.observe(first,b,weak));
            assertTrue(ArCoverageMemory.observe(second,a,weak));
            // A damaged record must not become a confirmed historical deficit.
            java.io.File damaged=new java.io.File(first,ArCoverageMemory.key(b));
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(damaged)){out.write(1);}
            assertFalse(ArCoverageMemory.observe(first,b,weak));
            assertTrue(ArCoverageMemory.observe(first,b,weak));
            ArCoverageMemory.clear(first);
            assertFalse(first.exists());assertTrue(ArCoverageMemory.observe(second,a,weak));
        }finally{ArCoverageMemory.clear(first);ArCoverageMemory.clear(second);}
    }
}
