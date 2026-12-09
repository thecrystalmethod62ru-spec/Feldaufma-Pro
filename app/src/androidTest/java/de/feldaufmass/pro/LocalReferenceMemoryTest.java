package de.feldaufmass.pro;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;
import org.opencv.core.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LocalReferenceMemoryTest {
    @Before public void init(){assertTrue(OpenCVLoader.initLocal());}
    private static void add(LocalReferenceLandmarks map,Point3 p){
        byte[] descriptor=new byte[32];
        Arrays.fill(descriptor,(byte)map.points.size());
        Mat row=new Mat(1,32,CvType.CV_8UC1);
        try{row.put(0,0,descriptor);map.descriptors.push_back(row);}
        finally{row.release();}
        map.points.add(p);
    }
    @Test public void localOverlapRetainsOriginalPersistentIndices(){
        try(LocalReferenceLandmarks saved=new LocalReferenceLandmarks();
            LocalReferenceLandmarks fresh=new LocalReferenceLandmarks()){
            for(int i=0;i<100;i++)add(saved,new Point3(i*4,0,1));
            for(int i=0;i<12;i++){
                Point3 p=new Point3(40000.4+(i%4)*0.4,0.4+(i/4)*0.4,1);
                add(saved,p);add(fresh,p);
                byte[] row=new byte[32];saved.descriptors.get(100+i,0,row);
                fresh.descriptors.put(i,0,row);
            }
            saved.seedCount=saved.points.size();
            add(fresh,new Point3(40004.5,0.8,1));
            LocalReferenceSelection.Evidence evidence=LocalReferenceSelection.overlapAgreement(saved,fresh,Arrays.asList(13));
            assertTrue(evidence.points.get(12));
            assertEquals(12,evidence.confirmed.size());
            for(int i=100;i<112;i++)assertTrue(evidence.confirmed.contains(i));
            assertFalse(evidence.confirmed.contains(0));
        }
    }
    @Test public void readingMetadataDoesNotAllocateLandmarkMatrix() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"metadata-test-"+UUID.randomUUID());
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            for(int i=0;i<200;i++)add(map,new Point3(i*4,0,1));
            List<float[]> route=Arrays.asList(new float[]{0,0,1},new float[]{800,0,1});
            store.save(map,route);
            try(LocalReferenceStore.SpatialSnapshot metadata=store.loadMetadata()){
                assertEquals(200,metadata.total);
                assertTrue(metadata.map.points.isEmpty());
                assertTrue(metadata.map.descriptors.empty());
                assertEquals(2,metadata.route.size());
                assertArrayEquals(route.get(1),metadata.route.get(1),0);
            }
            assertArrayEquals(route.get(1),store.readRoute().get(1),0);
        }finally{store.clear();}
    }
}
