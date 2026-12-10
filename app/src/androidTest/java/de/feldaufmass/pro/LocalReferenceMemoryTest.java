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
    @Test public void sparseAppendPreservesDistantRowsAndMetadata() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"append-test-"+UUID.randomUUID());
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks();
            LocalReferenceLandmarks capture=new LocalReferenceLandmarks();
            LocalReferenceLandmarks additions=new LocalReferenceLandmarks()){
            for(int i=0;i<200;i++)add(map,new Point3(i*4,0,1));
            map.seedCount=12;
            for(int i=0;i<200;i++)map.anchorLevels.add(i<12?0:i);
            List<float[]> route=Arrays.asList(new float[]{0,0,1},new float[]{800,0,1});
            store.save(map,route);
            add(capture,new Point3(796.02,0,1));
            add(additions,new Point3(797,0,1));
            additions.anchorLevels.add(200);
            additions.chainRisks.add(new LocalReferenceChainRisk(0.03,0.001));
            try(LocalReferenceStore.SpatialSnapshot local=store.loadCapture(capture)){
                assertTrue(local.streaming);
                assertEquals(200,local.total);
                assertEquals(Arrays.asList(199),local.original);
                LocalReferenceStore.Extension delta=new LocalReferenceStore.Extension(local.revision,local.total,additions);
                delta.confirmed.add(199);
                delta.levels.put(199,198);
                delta.risks.put(199,new LocalReferenceChainRisk(0.02,0.001));
                store.append(delta);
                try{store.append(delta);fail("Stale generation accepted");}
                catch(java.io.IOException expected){}
            }
            assertTrue(store.hasCurrentSpatialIndex());
            long committed=store.revision();
            // The new row and updated metadata must be visible immediately.
            try(LocalReferenceStore.SpatialSnapshot actual=store.loadNear(new double[]{796,0,1},2,20)){
                assertEquals(201,actual.total);
                assertEquals(2,actual.map.points.size());
                assertEquals(796,actual.map.points.get(0).x,0);
                assertEquals(797,actual.map.points.get(1).x,0);
                assertEquals(2,actual.map.support(0));
                assertEquals(198,actual.map.anchorLevel(0));
                assertEquals(0.02,actual.map.chainRisk(0).metres,0);
                assertEquals(200,actual.map.anchorLevel(1));
                assertEquals(0.03,actual.map.chainRisk(1).metres,0);
                assertArrayEquals(route.get(1),actual.route.get(1),0);
            }
            // Invalid metadata update fails before publishing the replacement.
            try(LocalReferenceLandmarks empty=new LocalReferenceLandmarks()){
                LocalReferenceStore.Extension invalid=new LocalReferenceStore.Extension(committed,201,empty);
                invalid.levels.put(199,0);
                try{store.append(invalid);fail("Invalid level committed");}
                catch(java.io.IOException expected){}
            }
            assertEquals(committed,store.revision());
            assertTrue(store.hasCurrentSpatialIndex());
            try(LocalReferenceLandmarks saved=store.load()){
                assertEquals(201,saved.points.size());
                assertEquals(0,saved.points.get(0).x,0);
                assertEquals(796,saved.points.get(199).x,0);
                assertEquals(797,saved.points.get(200).x,0);
                assertEquals(2,saved.support(199));
                assertEquals(198,saved.anchorLevel(199));
                assertEquals(0.02,saved.chainRisk(199).metres,0);
                assertEquals(200,saved.anchorLevel(200));
                assertEquals(0.03,saved.chainRisk(200).metres,0);
                byte[] original=new byte[32],retained=new byte[32];
                map.descriptors.get(50,0,original);saved.descriptors.get(50,0,retained);
                assertArrayEquals(original,retained);
            }
            assertArrayEquals(route.get(1),store.readRoute().get(1),0);
        }finally{store.clear();}
    }

    @Test public void repeatedAppendPreservesViewOffsetsAndInvalidatesGlobalCache() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"append-views-"+UUID.randomUUID());
        Mat query=new Mat(1,32,CvType.CV_8UC1);
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            Random random=new Random(731);
            byte[] descriptor=new byte[32];
            for(int i=0;i<24;i++){
                add(map,new Point3(-1200+i*4,0,1));
                random.nextBytes(descriptor);map.descriptors.put(i,0,descriptor);
            }
            map.seedCount=24;
            map.viewpoints.add(new float[]{-1200,0,1,0,0,0,1});
            store.save(map,Arrays.asList(new float[]{-1200,0,1},new float[]{1200,0,1}));
            map.descriptors.get(0,0,descriptor);query.put(0,0,descriptor);
            try(LocalReferenceStore.SpatialSnapshot initial=store.loadGlobalCandidates(query)){
                assertEquals(24,initial.total);
                assertTrue(store.hasGlobalDescriptorCache());
            }
            for(int step=0;step<3;step++){
                int oldTotal=24+step;
                float x=1199+step*4;
                try(LocalReferenceLandmarks additions=new LocalReferenceLandmarks()){
                    add(additions,new Point3(x,0,1));
                    random.nextBytes(descriptor);additions.descriptors.put(0,0,descriptor);
                    additions.anchorLevels.add(step+1);
                    additions.viewpoints.add(new float[]{x,0,1,0,0,0,1});
                    store.append(new LocalReferenceStore.Extension(store.revision(),oldTotal,additions));
                }
                assertTrue(store.hasCurrentSpatialIndex());
                assertFalse(store.hasGlobalDescriptorCache());
                try(LocalReferenceStore.SpatialSnapshot local=store.loadNear(new double[]{x,0,1},0.1,10)){
                    assertEquals(oldTotal+1,local.total);
                    assertEquals(1,local.map.points.size());
                    assertEquals(x,local.map.points.get(0).x,0);
                    assertEquals(step+1,local.map.anchorLevel(0));
                    assertEquals(1,local.map.viewpoints.size());
                    assertEquals(x,local.map.viewpoints.get(0)[0],0);
                    assertEquals(2,local.route.size());
                }
                query.put(0,0,descriptor);
                try(LocalReferenceStore.SpatialSnapshot global=store.loadGlobalCandidates(query)){
                    assertEquals(oldTotal+1,global.total);
                    assertTrue(global.globalReverse[0]>=0);
                    assertEquals(x,global.map.points.get(global.globalReverse[0]).x,0);
                    assertTrue(store.hasGlobalDescriptorCache());
                }
            }
            try(LocalReferenceStore.SpatialSnapshot original=store.loadNear(new double[]{-1200,0,1},0.1,10)){
                assertEquals(27,original.total);
                assertEquals(1,original.map.points.size());
                assertEquals(1,original.map.viewpoints.size());
                assertEquals(-1200,original.map.viewpoints.get(0)[0],0);
                assertEquals(0,original.map.anchorLevel(0));
            }
        }finally{query.release();store.clear();}
    }

    @Test public void indexedLocalReadMatchesVerifiedStreamAcrossDistantCells() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"index-test-"+UUID.randomUUID());
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            for(int i=0;i<1200;i++)add(map,new Point3((i-600)*4,0,1));
            map.seedCount=12;
            for(int i=0;i<1200;i++){
                map.anchorLevels.add(i<12?0:i);
                map.support.add(i%250+1);
                map.chainRisks.add(new LocalReferenceChainRisk(i*0.001,i*0.00001));
                map.viewpoints.add(new float[]{(i-600)*4,0,1,0,0,0,1});
            }
            store.save(map,Arrays.asList(new float[]{0,0,1},new float[]{2000,0,1}));
            // First read verifies the generation and builds the offset index.
            try(LocalReferenceStore.SpatialSnapshot initial=store.loadNear(new double[]{0,0,1},8,20)){
                assertEquals(5,initial.map.points.size());
                assertEquals(5,initial.map.viewpoints.size());
                for(int i=0;i<5;i++){
                    int original=598+i;
                    assertArrayEquals(map.viewpoints.get(original),initial.map.viewpoints.get(i),0);
                    assertEquals(map.chainRisk(original).metres,initial.map.chainRisk(i).metres,0);
                    assertEquals(map.chainRisk(original).radians,initial.map.chainRisk(i).radians,0);
                }
            }
            assertTrue(store.hasCurrentSpatialIndex());
            for(double x:new double[]{-2396,-1200,-4,0,4,1200,2396}){
                try(LocalReferenceStore.SpatialSnapshot actual=store.loadNear(new double[]{x,0,1},8,20)){
                    int count=0;
                    for(int i=0;i<map.points.size();i++){
                        Point3 p=map.points.get(i);
                        if(Math.abs(p.x-x)>8)continue;
                        assertEquals(p.x,actual.map.points.get(count).x,0);
                        assertEquals(map.support(i),actual.map.support(count));
                        assertEquals(map.anchorLevel(i),actual.map.anchorLevel(count));
                        assertEquals(map.chainRisk(i).metres,actual.map.chainRisk(count).metres,0);
                        byte[] expected=new byte[32],observed=new byte[32];
                        map.descriptors.get(i,0,expected);actual.map.descriptors.get(count,0,observed);
                        assertArrayEquals(expected,observed);
                        assertEquals((float)p.x,actual.map.viewpoints.get(count)[0],0);
                        count++;
                    }
                    assertEquals(count,actual.map.points.size());
                    assertEquals(2,actual.route.size());
                }
            }
            // A full heap must reject farther rows without overwriting retained
            // descriptors; equal distances retain the lower persistent row ID.
            for(int attempt=0;attempt<3;attempt++){
                try(LocalReferenceStore.SpatialSnapshot bounded=store.loadNear(new double[]{0,0,1},32,2)){
                    assertEquals(2,bounded.map.points.size());
                    for(int i=0;i<2;i++){
                        int original=599+i;
                        assertEquals(map.points.get(original).x,bounded.map.points.get(i).x,0);
                        byte[] expected=new byte[32],observed=new byte[32];
                        map.descriptors.get(original,0,expected);bounded.map.descriptors.get(i,0,observed);
                        assertArrayEquals(expected,observed);
                        assertEquals(map.support(original),bounded.map.support(i));
                    }
                }
            }
            // New generation must not read stale offsets.
            try(LocalReferenceLandmarks replacement=new LocalReferenceLandmarks()){
                for(int i=0;i<12;i++)add(replacement,new Point3(4+i*0.01,0,1));
                store.save(replacement);
            }
            assertFalse(store.hasCurrentSpatialIndex());
            try(LocalReferenceStore.SpatialSnapshot actual=store.loadNear(new double[]{4,0,1},1,20)){
                assertEquals(12,actual.total);
                assertEquals(12,actual.map.points.size());
            }
        }finally{store.clear();}
    }

    @Test public void globalBatchRankingAgreesWithFullNativeMatcher() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="global-test-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
        Mat query=new Mat(4,32,CvType.CV_8UC1);
        org.opencv.features2d.DescriptorMatcher matcher=org.opencv.features2d.DescriptorMatcher.create(
            org.opencv.features2d.DescriptorMatcher.BRUTEFORCE_HAMMING);
        List<MatOfDMatch> pairs=new ArrayList<>();
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            int n=5000;
            map.descriptors.create(n,32,CvType.CV_8UC1);
            Random random=new Random(91);
            byte[] data=new byte[n*32];random.nextBytes(data);
            System.arraycopy(data,0,data,4999*32,32); // distant ambiguity
            map.descriptors.put(0,0,data);
            for(int i=0;i<n;i++)map.points.add(new Point3(i*0.01,0,1));
            int[] targets={0,42,4095,4998};
            for(int i=0;i<targets.length;i++)query.put(i,0,Arrays.copyOfRange(data,targets[i]*32,(targets[i]+1)*32));
            store.save(map);
            matcher.knnMatch(query,map.descriptors,pairs,2);
            try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadGlobalCandidates(query)){
                assertTrue(store.hasCurrentSpatialIndex());
                assertEquals(4,snapshot.globalReverse.length);
                assertEquals(-1,snapshot.globalReverse[0]);
                assertTrue(snapshot.map.points.size()<=4);
                for(MatOfDMatch pair:pairs){
                    DMatch[] matches=pair.toArray();
                    int local=snapshot.globalReverse[matches[0].queryIdx];
                    if(matches[0].distance<0.75*matches[1].distance){
                        assertTrue(local>=0);
                        assertEquals(map.points.get(matches[0].trainIdx).x,snapshot.map.points.get(local).x,0);
                    }else assertEquals(-1,local);
                }
                assertTrue(store.hasGlobalDescriptorCache());
                LocalReferenceStore reopened=new LocalReferenceStore(context,project);
                try(LocalReferenceStore.SpatialSnapshot restored=reopened.loadGlobalCandidates(query)){
                    assertTrue(reopened.hasRestoredSpatialIndex());
                    assertTrue(reopened.hasGlobalDescriptorCache());
                    assertEquals(snapshot.total,restored.total);
                    assertArrayEquals(snapshot.globalReverse,restored.globalReverse);
                    assertEquals(-1,restored.globalReverse[0]);
                    assertEquals(snapshot.map.points.size(),restored.map.points.size());
                    for(int i=0;i<snapshot.map.points.size();i++){
                        assertEquals(snapshot.map.points.get(i).x,restored.map.points.get(i).x,0);
                        byte[] expected=new byte[32],observed=new byte[32];
                        snapshot.map.descriptors.get(i,0,expected);restored.map.descriptors.get(i,0,observed);
                        assertArrayEquals(expected,observed);
                    }
                }
                try(LocalReferenceStore.SpatialSnapshot warm=store.loadGlobalCandidates(query)){
                    assertEquals(snapshot.total,warm.total);
                    assertArrayEquals(snapshot.globalReverse,warm.globalReverse);
                    assertEquals(snapshot.map.points.size(),warm.map.points.size());
                    for(int i=0;i<snapshot.map.points.size();i++){
                        Point3 p=snapshot.map.points.get(i),q=warm.map.points.get(i);
                        assertEquals(p.x,q.x,0);assertEquals(p.y,q.y,0);assertEquals(p.z,q.z,0);
                        byte[] a=new byte[32],b=new byte[32];
                        snapshot.map.descriptors.get(i,0,a);warm.map.descriptors.get(i,0,b);
                        assertArrayEquals(a,b);
                    }
                }
            }
            long revision=store.revision();
            java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
            try(LocalReferenceStore.SpatialSnapshot ignored=store.loadGlobalCandidates(query,()->checks.incrementAndGet()>2)){
                fail("Cancelled cached search returned candidates");
            }catch(LocalReferenceStore.SearchCancelled expected){}
            assertEquals(revision,store.revision());
            assertTrue(store.hasGlobalDescriptorCache());
            store.save(map);
            assertFalse(store.hasGlobalDescriptorCache());
        }finally{
            for(MatOfDMatch pair:pairs)pair.release();
            matcher.clear();query.release();store.clear();
        }
    }

    @Test public void cancelledGlobalScanDoesNotRollBackOrChangeMap() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"cancel-test-"+UUID.randomUUID());
        Mat query=new Mat(2,32,CvType.CV_8UC1);
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            for(int i=0;i<200;i++)add(map,new Point3(i*4,0,1));
            store.save(map);
            for(int i=200;i<240;i++)add(map,new Point3(i*4,0,1));
            store.save(map);
            byte[] descriptor=new byte[32];map.descriptors.get(0,0,descriptor);query.put(0,0,descriptor);
            map.descriptors.get(1,0,descriptor);query.put(1,0,descriptor);
            long revision=store.revision();
            java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
            try(LocalReferenceStore.SpatialSnapshot ignored=store.loadGlobalCandidates(query,()->checks.incrementAndGet()>10)){
                fail("Cancelled scan returned a result");
            }catch(LocalReferenceStore.SearchCancelled expected){}
            assertEquals(revision,store.revision());
            assertFalse(store.hasCurrentSpatialIndex());
            try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadMetadata()){
                assertEquals(240,snapshot.total);
            }
            try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadGlobalCandidates(query)){
                assertEquals(240,snapshot.total);
            }
        }finally{query.release();store.clear();}
    }

    @Test public void staleWorkerResultCannotPassGenerationGate(){
        assertTrue(LocalReferenceAsyncRecovery.current(4,4,10,10));
        assertFalse(LocalReferenceAsyncRecovery.current(4,5,10,10));
        assertFalse(LocalReferenceAsyncRecovery.current(4,4,10,11));
    }

    @Test public void delayedCheckpointCannotRecreateDeletedMap() throws Exception {
        LocalReferenceStore store=new LocalReferenceStore(
            InstrumentationRegistry.getInstrumentation().getTargetContext(),"deferred-test-"+UUID.randomUUID());
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks()){
            for(int i=0;i<36;i++)add(map,new Point3(i*4,0,1));
            store.save(map);
            long captured=store.revision();
            store.clear();
            try{store.saveIfRevision(map,null,captured);fail("Stale checkpoint recreated a deleted map");}
            catch(java.io.IOException expected){}
            assertFalse(store.exists());
            long current=store.revision();
            store.saveIfRevision(map,null,current);
            assertTrue(store.exists());
            try(LocalReferenceStore.SpatialSnapshot ignored=store.loadCapture(map,captured)){
                fail("Stale capture snapshot accepted");
            }catch(java.io.IOException expected){}
            try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadMetadata()){
                assertEquals(36,snapshot.total);
            }
        }finally{store.clear();}
    }

    @Test public void detachedCloudPreservesMetricCoordinatesAndRejectsStaleData(){
        Mat descriptors=new Mat(3,32,CvType.CV_8UC1),intrinsics=Mat.eye(3,3,CvType.CV_64F);
        byte[] descriptor=new byte[32];Arrays.fill(descriptor,(byte)23);
        descriptors.put(0,0,descriptor);
        intrinsics.put(0,0,100.0);intrinsics.put(1,1,100.0);
        intrinsics.put(0,2,100.0);intrinsics.put(1,2,100.0);
        List<Point> pixels=Arrays.asList(new Point(100,100),new Point(150,100),new Point(100,50));
        com.google.ar.core.Pose camera=new com.google.ar.core.Pose(
            new float[]{20,0,0},new float[]{0,0,0,1});
        float[] points={20,0,-2,0.9f,21,0,-2,0.2f,20,1,-2,0.9f,20,0,2,0.9f};
        try(LocalReferenceFeatures.Sample sample=new LocalReferenceFeatures.Sample(descriptors,intrinsics,pixels,1000000000L);
            LocalReferenceLandmarks fresh=LocalReferenceLandmarks.captureCloud(
                new LocalReferenceLandmarks.CloudData(points,100000000L,camera),sample,200,200);
            LocalReferenceLandmarks stale=LocalReferenceLandmarks.captureCloud(
                new LocalReferenceLandmarks.CloudData(points,201000000L,camera),sample,200,200)){
            assertEquals(2,fresh.points.size());
            assertEquals(20,fresh.points.get(0).x,0);
            assertEquals(-2,fresh.points.get(0).z,0);
            assertEquals(1,fresh.points.get(1).y,0);
            byte[] actual=new byte[32];fresh.descriptors.get(0,0,actual);
            assertArrayEquals(descriptor,actual);
            assertTrue(stale.points.isEmpty());
        }
    }

    @Test public void indexedCaptureMatchesFullScanAcrossSignedCellBorders() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="capture-index-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks();
            LocalReferenceLandmarks probe=new LocalReferenceLandmarks()){
            // Dense multi-page cells, negative coordinates and fine-grid borders.
            for(int i=0;i<1400;i++){
                double x=(i/350-2)*4+(i%350)*0.01;
                Point3 p=new Point3(x,-0.01,1);
                add(map,p);
                map.anchorLevels.add(i<350?0:i);
                map.support.add(i%200+1);
                map.chainRisks.add(new LocalReferenceChainRisk(i*0.00001,i*0.0000001));
                if(i%7==0)map.viewpoints.add(new float[]{(float)x,-0.01f,1,0,0,0,1});
            }
            map.seedCount=350;
            store.save(map,Arrays.asList(new float[]{-8,0,1},new float[]{8,0,1}));
            for(double x:new double[]{-4.01,-4,-0.01,0,4,7.2}){
                add(probe,new Point3(x,-0.01,1));
                probe.viewpoints.add(new float[]{(float)x,-0.01f,1,0,0,0,1});
            }
            LocalReferenceStore reopened=new LocalReferenceStore(context,project);
            assertFalse(reopened.hasCurrentSpatialIndex());
            try(LocalReferenceStore.SpatialSnapshot cold=reopened.loadCapture(probe)){
                assertTrue(reopened.hasCurrentSpatialIndex());
                try(LocalReferenceStore.SpatialSnapshot warm=reopened.loadCapture(probe)){
                    assertTrue(cold.streaming);assertTrue(warm.streaming);
                    assertEquals(cold.revision,warm.revision);
                    assertEquals(cold.total,warm.total);
                    assertEquals(cold.original,warm.original);
                    assertEquals(cold.map.seedCount,warm.map.seedCount);
                    assertEquals(cold.map.viewpoints.size(),warm.map.viewpoints.size());
                    assertEquals(cold.route.size(),warm.route.size());
                    assertFalse(cold.original.isEmpty());
                    assertTrue(cold.original.size()<map.points.size());
                    for(int i=0;i<cold.original.size();i++){
                        Point3 p=cold.map.points.get(i),q=warm.map.points.get(i);
                        assertEquals(p.x,q.x,0);assertEquals(p.y,q.y,0);assertEquals(p.z,q.z,0);
                        assertEquals(cold.map.support(i),warm.map.support(i));
                        assertEquals(cold.map.anchorLevel(i),warm.map.anchorLevel(i));
                        assertEquals(cold.map.chainRisk(i).metres,warm.map.chainRisk(i).metres,0);
                        assertEquals(cold.map.chainRisk(i).radians,warm.map.chainRisk(i).radians,0);
                        byte[] a=new byte[32],b=new byte[32];
                        cold.map.descriptors.get(i,0,a);warm.map.descriptors.get(i,0,b);
                        assertArrayEquals(a,b);
                    }
                    for(int i=0;i<cold.map.viewpoints.size();i++)
                        assertArrayEquals(cold.map.viewpoints.get(i),warm.map.viewpoints.get(i),0);
                    for(int i=0;i<cold.route.size();i++)assertArrayEquals(cold.route.get(i),warm.route.get(i),0);
                }
            }
        }finally{store.clear();}
    }

    @Test public void primitiveViewOffsetsPreserveLongOffsetsThroughGrowth() throws Exception {
        LocalReferenceStore.ViewOffsets offsets=new LocalReferenceStore.ViewOffsets();
        assertTrue(offsets.isEmpty());
        long start=(long)Integer.MAX_VALUE+4096;
        for(int i=0;i<100000;i++)offsets.add(start+28L*i);
        assertFalse(offsets.isEmpty());
        assertEquals(100000,offsets.size());
        for(int i=0;i<offsets.size();i++)assertEquals(start+28L*i,offsets.get(i));
        try{offsets.get(-1);fail("Negative offset index accepted");}
        catch(IndexOutOfBoundsException expected){}
        try{offsets.get(offsets.size());fail("Unused capacity exposed");}
        catch(IndexOutOfBoundsException expected){}
        LocalReferenceStore.ViewOffsets restored=new LocalReferenceStore.ViewOffsets(1024);
        for(int i=0;i<offsets.size();i++)restored.add(offsets.get(i));
        for(int i=0;i<offsets.size();i++)assertEquals(offsets.get(i),restored.get(i));
    }

    @Test public void indexedViewpointMergePreservesPhysicalOrderAndLocalLimit() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="view-merge-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks();
            LocalReferenceLandmarks probe=new LocalReferenceLandmarks()){
            for(int i=0;i<24;i++)add(map,new Point3(i*0.1,0,1));
            // Alternate between positive and negative storage cells, plus
            // out-of-range views INSIDE the positive candidate storage cell.
            // These must be decoded but must not consume the local result limit
            // or overwrite previously retained poses in the reusable buffer.
            for(int i=0;i<3600;i++){
                float x=i%3==0?3.5f:i%3==1?-0.1f:0.1f;
                map.viewpoints.add(new float[]{x,0,1,0,0,i,1});
            }
            probe.viewpoints.add(new float[]{-0.1f,0,1,0,0,0,1});
            probe.viewpoints.add(new float[]{0.1f,0,1,0,0,0,1});
            store.save(map);
            try(LocalReferenceStore.SpatialSnapshot cold=store.loadNear(new double[]{0,0,1},1,20)){
                assertEquals(1024,cold.map.viewpoints.size());
                for(int i=0;i<1024;i++){
                    int original=(i/2)*3+1+i%2;
                    assertArrayEquals(map.viewpoints.get(original),cold.map.viewpoints.get(i),0);
                }
                LocalReferenceStore reopened=new LocalReferenceStore(context,project);
                try(LocalReferenceStore.SpatialSnapshot warm=reopened.loadNear(new double[]{0,0,1},1,20)){
                    assertTrue(reopened.hasRestoredSpatialIndex());
                    assertEquals(1024,warm.map.viewpoints.size());
                    for(int i=0;i<1024;i++)assertArrayEquals(cold.map.viewpoints.get(i),warm.map.viewpoints.get(i),0);
                }
                try(LocalReferenceStore.SpatialSnapshot capture=reopened.loadCapture(probe)){
                    assertEquals(2400,capture.map.viewpoints.size());
                    for(int i=0;i<2400;i++){
                        int original=(i/2)*3+1+i%2;
                        assertArrayEquals(map.viewpoints.get(original),capture.map.viewpoints.get(i),0);
                    }
                }
            }
        }finally{store.clear();}
    }

    @Test public void persistedIndexIsDisposableAndBoundToExactGeneration() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="disk-index-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
        String hash=LocalReferenceChunks.key(LocalReferenceChunks.digest(
            project.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        java.io.File sidecar=new java.io.File(context.getFilesDir(),"opencv_project_"+hash+".bin.index");
        try(LocalReferenceLandmarks map=new LocalReferenceLandmarks();
            LocalReferenceLandmarks additions=new LocalReferenceLandmarks()){
            for(int i=0;i<80;i++){
                add(map,new Point3(i*4-160,0,1));
                map.viewpoints.add(new float[]{i*4-160,0,1,0,0,0,1});
                map.anchorLevels.add(i<12?0:i);
            }
            map.seedCount=12;
            store.save(map,Arrays.asList(new float[]{-160,0,1},new float[]{156,0,1}));
            try(LocalReferenceStore.SpatialSnapshot first=store.loadNear(new double[]{-160,0,1},1,20)){
                assertEquals(80,first.total);
            }
            assertTrue(sidecar.exists());
            byte[] old=java.nio.file.Files.readAllBytes(sidecar.toPath());
            LocalReferenceStore reopened=new LocalReferenceStore(context,project);
            try(LocalReferenceStore.SpatialSnapshot restored=reopened.loadNear(new double[]{156,0,1},1,20)){
                assertEquals(80,restored.total);
                assertEquals(156,restored.map.points.get(0).x,0);
                assertEquals(1,restored.map.viewpoints.size());
                assertTrue(reopened.hasRestoredSpatialIndex());
            }
            add(additions,new Point3(160,0,1));
            additions.anchorLevels.add(80);
            additions.viewpoints.add(new float[]{160,0,1,0,0,0,1});
            store.append(new LocalReferenceStore.Extension(store.revision(),80,additions));
            // An intact but stale index must not hide newly appended rows.
            java.nio.file.Files.write(sidecar.toPath(),old);
            reopened=new LocalReferenceStore(context,project);
            try(LocalReferenceStore.SpatialSnapshot restored=reopened.loadNear(new double[]{160,0,1},1,20)){
                assertEquals(81,restored.total);
                assertEquals(160,restored.map.points.get(0).x,0);
                assertFalse(reopened.hasRestoredSpatialIndex());
            }
            // Same-length corruption must fall back to a verified scan.
            try(java.io.RandomAccessFile damaged=new java.io.RandomAccessFile(sidecar,"rw")){
                damaged.seek(damaged.length()-1);int b=damaged.read();
                damaged.seek(damaged.length()-1);damaged.write(b^1);
            }
            reopened=new LocalReferenceStore(context,project);
            try(LocalReferenceStore.SpatialSnapshot restored=reopened.loadNear(new double[]{160,0,1},1,20)){
                assertEquals(81,restored.total);
                assertFalse(reopened.hasRestoredSpatialIndex());
            }
            reopened=new LocalReferenceStore(context,project);
            try(LocalReferenceStore.SpatialSnapshot restored=reopened.loadNear(new double[]{160,0,1},1,20)){
                assertEquals(81,restored.total);
                assertTrue(reopened.hasRestoredSpatialIndex());
            }
        }finally{store.clear();}
        assertFalse(sidecar.exists());
    }

    @Test public void reusableRandomReadCrossesVerifiedBlockBoundaries() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File root=new java.io.File(context.getCacheDir(),"random-buffer-"+UUID.randomUUID());
        assertTrue(root.mkdirs());
        java.io.File blocks=new java.io.File(root,"blocks");
        android.util.AtomicFile manifest=new android.util.AtomicFile(new java.io.File(root,"map"));
        LocalReferenceChunks chunks=new LocalReferenceChunks(blocks);
        int boundary=LocalReferenceChunks.BLOCK_BYTES;
        byte[] source=new byte[5*boundary+32];
        new Random(91).nextBytes(source);
        try{
            try(LocalReferenceChunks.Writer writer=chunks.writer()){
                writer.write(source);writer.commit(manifest);
            }
            LocalReferenceChunks.RandomReader reader=chunks.openRandom(manifest);
            assertNotNull(reader);
            byte[] target=new byte[24];Arrays.fill(target,(byte)99);
            reader.readInto(boundary-8,target,4,16);
            assertArrayEquals(Arrays.copyOfRange(source,boundary-8,boundary+8),Arrays.copyOfRange(target,4,20));
            for(int i=0;i<4;i++){assertEquals(99,target[i]);assertEquals(99,target[20+i]);}
            assertEquals(2,reader.cachedBlockCount());
            reader.readInto(0,target,0,16);
            assertArrayEquals(Arrays.copyOfRange(source,0,16),Arrays.copyOfRange(target,0,16));
            // Touching block zero makes block one the oldest LRU entry.
            for(int block=2;block<=4;block++){
                int offset=block*boundary;
                reader.readInto(offset,target,0,16);
                assertArrayEquals(Arrays.copyOfRange(source,offset,offset+16),Arrays.copyOfRange(target,0,16));
                assertTrue(reader.cachedBlockCount()<=LocalReferenceChunks.RandomReader.CACHE_BLOCKS);
            }
            assertEquals(LocalReferenceChunks.RandomReader.CACHE_BLOCKS,reader.cachedBlockCount());
            reader.readInto(source.length,target,24,0);
            try{reader.readInto(source.length-1,target,0,2);fail("Out-of-range read");}
            catch(java.io.EOFException expected){}
            try{reader.readInto(0,target,23,2);fail("Out-of-range destination");}
            catch(IndexOutOfBoundsException expected){}
            byte[] tail=Arrays.copyOfRange(source,boundary,2*boundary);
            java.io.File damaged=new java.io.File(blocks,LocalReferenceChunks.key(LocalReferenceChunks.digest(tail))+".block");
            try(java.io.RandomAccessFile raw=new java.io.RandomAccessFile(damaged,"rw")){
                int value=raw.read();raw.seek(0);raw.write(value^1);
            }
            // The evicted block must be verified again, even before clearing.
            try{reader.readInto(boundary,target,0,16);fail("Evicted corrupt block accepted");}
            catch(java.io.IOException expected){}
            reader.clearCache();
            assertEquals(0,reader.cachedBlockCount());
            try{reader.readInto(boundary-8,target,4,16);fail("Corrupt block accepted");}
            catch(java.io.IOException expected){}
        }finally{
            manifest.delete();
            chunks.prune(manifest,new android.util.AtomicFile(new java.io.File(root,"previous")));
            root.delete();
        }
    }

    @Test public void readingMetadataDoesNotAllocateLandmarkMatrix() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String project="metadata-test-"+UUID.randomUUID();
        LocalReferenceStore store=new LocalReferenceStore(context,project);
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
            assertTrue(store.hasCurrentSpatialIndex());
            assertArrayEquals(route.get(1),store.readRoute().get(1),0);
            LocalReferenceStore reopened=new LocalReferenceStore(context,project);
            try(LocalReferenceStore.SpatialSnapshot metadata=reopened.loadMetadata()){
                assertTrue(reopened.hasRestoredSpatialIndex());
                assertEquals(200,metadata.total);
                assertTrue(metadata.map.descriptors.empty());
                metadata.route.get(1)[0]=-1; // returned route must not mutate the index
            }
            try(LocalReferenceStore.SpatialSnapshot near=reopened.loadNear(new double[]{400,0,1},1,20)){
                assertTrue(reopened.hasRestoredSpatialIndex());
                assertEquals(1,near.map.points.size());
                assertEquals(400,near.map.points.get(0).x,0);
                assertArrayEquals(route.get(1),near.route.get(1),0);
            }
        }finally{store.clear();}
    }
    @Test public void reusedNativeScratchDoesNotMutateRetainedSamples(){
        LocalReferenceFeatures engine=new LocalReferenceFeatures();
        Random random=new Random(731);
        byte[] initial=new byte[320*240];random.nextBytes(initial);
        LocalReferenceFeatures.ImageData first=new LocalReferenceFeatures.ImageData(initial,320,240,240,240,160,120,1);
        try(LocalReferenceFeatures.Sample retained=engine.extract(first)){
            assertTrue(retained.descriptors.rows()>0);
            byte[] expected=new byte[retained.descriptors.rows()*32];
            retained.descriptors.get(0,0,expected);
            for(int i=0;i<100;i++){
                int width=i%2==0?320:640,height=i%2==0?240:480;
                byte[] pixels=new byte[width*height];random.nextBytes(pixels);
                LocalReferenceFeatures.ImageData image=new LocalReferenceFeatures.ImageData(pixels,width,height,240,240,width/2f,height/2f,i+2);
                try(LocalReferenceFeatures.Sample sample=engine.extract(image)){
                    assertEquals(sample.descriptors.rows(),sample.pixels.size());
                    assertEquals(width/2.0,sample.intrinsics.get(0,2)[0],0);
                }
            }
            engine.close();
            byte[] actual=new byte[expected.length];retained.descriptors.get(0,0,actual);
            assertArrayEquals(expected,actual);
            assertEquals(160,retained.intrinsics.get(0,2)[0],0);
            try{engine.extract(first);fail("Closed engine accepted extraction");}
            catch(IllegalStateException expectedFailure){}
        }finally{engine.close();}
    }
}
