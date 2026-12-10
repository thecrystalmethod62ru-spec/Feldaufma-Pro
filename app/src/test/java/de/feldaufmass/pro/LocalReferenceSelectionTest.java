package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.opencv.core.Point3;
import static org.junit.Assert.*;

public class LocalReferenceSelectionTest {
    @Test public void onlyCorroboratedViewCanExtendMap(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        int[] matches={0,1,2,3,4,5,6,7,-1,0,0,0,0,0,0,0,0};
        LocalReferenceSelection.Evidence evidence=verify(points,matches,Arrays.asList(9,17),0,1);
        assertEquals(8,evidence.confirmed.size());
        assertEquals(9,evidence.points.cardinality());
        assertTrue(evidence.views.get(0));
        assertFalse(evidence.views.get(1));
    }

    @Test public void overlapDiagnosticsSeparateCountCoverageAndHistory(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        LocalReferenceSelection.Evidence few=verify(points,new int[]{0,1,2},Arrays.asList(3),0,1);
        assertTrue(few.points.isEmpty());assertEquals(3,few.diagnostic.maxUnique);
        assertTrue(few.diagnostic.tooFew>0);
        LocalReferenceSelection.Evidence history=verify(points,new int[]{0,1,2,3,4,5,6,7},Arrays.asList(8),
                LocalReferenceSelection.UNKNOWN_LEVEL,9);
        assertTrue(history.points.isEmpty());assertTrue(history.diagnostic.unknownHistory>0);
        assertTrue(history.diagnostic.noEligible>0);
        LocalReferenceSelection.Evidence missing=verify(points,new int[]{-1},Arrays.asList(1),0,1);
        assertTrue(missing.diagnostic.noMatches>0);
        List<Point3> clustered=new ArrayList<>();
        for(int i=0;i<8;i++)clustered.add(new Point3(0.03*i,0,1));
        LocalReferenceSelection.Evidence coverage=verify(clustered,new int[]{0,1,2,3,4,5,6,7},Arrays.asList(8),0,1);
        assertTrue(coverage.points.isEmpty());assertTrue(coverage.diagnostic.coverage>0);
    }
    @Test public void overlapDiagnosticMeasuresResidualWithoutChangingAcceptance(){
        List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
        int[] matches=new int[12],levels=new int[12],support=new int[12];
        Arrays.fill(levels,1);Arrays.fill(support,2);
        for(int i=0;i<12;i++){
            Point3 point=new Point3((i%4)*0.4,(i/4)*0.4,1);
            saved.add(point);fresh.add(shifted(point,2,0.015));matches[i]=i;
        }
        LocalReferenceSelection.Evidence e=LocalReferenceSelection.verifyViews(saved,fresh,matches,Arrays.asList(12),levels,support);
        assertTrue(e.points.isEmpty());assertTrue(e.diagnostic.residual>0);
        assertEquals(.015,e.diagnostic.maxBias,1e-8);
        assertEquals(.015,e.diagnostic.maxRms,1e-8);
        for(int i=0;i<12;i++)fresh.set(i,saved.get(i));
        e=LocalReferenceSelection.verifyViews(saved,fresh,matches,Arrays.asList(12),levels,support);
        assertEquals(12,e.points.cardinality());assertEquals(0,e.diagnostic.maxAngle,1e-8);
    }
    @Test public void eightClusteredMatchesCannotAuthorizeExtension(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3(i*0.01,0,1));
        assertTrue(verify(points,new int[]{0,1,2,3,4,5,6,7},Arrays.asList(8),0,1).confirmed.isEmpty());
    }

    private LocalReferenceSelection.Evidence verify(List<Point3> saved,int[] matches,List<Integer> ends,int level,int votes){
        List<Point3> fresh=new ArrayList<>();
        for(int j:matches)fresh.add(j<0?new Point3(4.5,0,1):saved.get(j));
        int[] levels=new int[saved.size()],support=new int[saved.size()];
        Arrays.fill(levels,level);Arrays.fill(support,votes);
        return LocalReferenceSelection.verifyViews(saved,fresh,matches,ends,levels,support);
    }

    @Test public void secondZoneRequiresRepeatedAndDistributedLandmarks(){
        List<Point3> saved=new ArrayList<>();
        for(int i=0;i<12;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        int[] matches={0,1,2,3,4,5,6,7,8,9,10,11,-1};
        assertTrue(verify(saved,matches,Arrays.asList(13),1,1).points.isEmpty());
        LocalReferenceSelection.Evidence accepted=verify(saved,matches,Arrays.asList(13),1,2);
        assertTrue(accepted.points.get(12));
        assertEquals(2,accepted.levels[12]);
        assertTrue(verify(saved,matches,Arrays.asList(13),LocalReferenceSelection.UNKNOWN_LEVEL,9).points.isEmpty());
    }

    @Test public void revisitingSeedShortensPathButCannotAuthorizeDistantZone(){
        List<Point3> saved=new ArrayList<>();
        for(int i=0;i<12;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        List<Point3> fresh=new ArrayList<>(saved);
        fresh.add(new Point3(13,0,1));
        int[] matches={0,1,2,3,4,5,6,7,8,9,10,11,-1};
        int[] levels=new int[12],support=new int[12];
        levels[11]=3;
        LocalReferenceSelection.Evidence result=LocalReferenceSelection.verifyViews(saved,fresh,matches,Arrays.asList(13),levels,support);
        assertEquals(Integer.valueOf(1),result.shorterPaths.get(11));
        assertFalse(result.points.get(12));
    }

    @Test public void singleStraightEdgeCannotLinkTwoZones(){
        List<Point3> saved=new ArrayList<>();
        int[] matches=new int[12];
        for(int i=0;i<12;i++){saved.add(new Point3(i*0.3,1,1));matches[i]=i;}
        assertTrue(verify(saved,matches,Arrays.asList(12),1,3).points.isEmpty());
    }

    @Test public void extendsThroughSeventyFiveOverlapsWithoutSeeingStart(){
        verifyContinuousRoute(75);
    }

    @Test public void extendsThroughOneKilometreWithoutSeeingStart(){
        verifyContinuousRoute(250);
    }

    @Test public void localConfirmationCanSelectFarEndOfKilometreRoute(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<=1000;i++)points.add(new Point3(i,0,1));
        List<Integer> selected=LocalReferenceRecovery.nearbyIndices(points,new double[]{996,0,1});
        assertEquals(13,selected.size());
        assertTrue(selected.contains(1000));
        assertTrue(selected.contains(988));
        assertFalse(selected.contains(987));
        assertFalse(selected.contains(0));
    }

    @Test public void denseLocalConfirmationIsBoundedAndUsesNearestPoints(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<5000;i++)points.add(new Point3((5000-i)*0.001,0,0));
        List<Integer> selected=LocalReferenceRecovery.nearbyIndices(points,new double[]{0,0,0});
        assertEquals(3000,selected.size());
        assertEquals(Integer.valueOf(4999),selected.get(0));
        assertTrue(selected.contains(2000));
        assertFalse(selected.contains(1999));
    }

    @Test public void spatialPagesPreserveAllRowsIncludingRevisitedAndNegativeCells(){
        List<Point3> points=new ArrayList<>();
        points.add(new Point3(-0.1,0,0));
        points.add(new Point3(4,0,0));
        for(int i=0;i<300;i++)points.add(new Point3(0.01*i,0,0));
        points.add(new Point3(-3.9,0,0));
        List<List<Integer>> pages=LocalReferenceSelection.spatialPages(points);
        java.util.BitSet seen=new java.util.BitSet();
        for(List<Integer> page:pages){
            assertFalse(page.isEmpty());
            assertTrue(page.size()<=LocalReferenceSelection.PAGE_ROWS);
            String key=LocalReferenceSelection.cell(points.get(page.get(0)),4);
            for(int index:page){
                assertFalse(seen.get(index));
                seen.set(index);
                assertEquals(key,LocalReferenceSelection.cell(points.get(index),4));
            }
        }
        assertEquals(points.size(),seen.cardinality());
        assertEquals(Arrays.asList(0,302),pages.get(0));
        assertEquals(Arrays.asList(1),pages.get(1));
        assertEquals(5,pages.size());
    }

    @Test public void spatialPartitionHasNoFourCellOrTwentyThousandRowLimit(){
        List<Point3> points=new ArrayList<>();
        for(int zone=0;zone<250;zone++)
            for(int i=0;i<100;i++)
                points.add(new Point3(zone*4+i*0.01,0,0));
        List<List<Integer>> pages=LocalReferenceSelection.spatialPages(points);
        assertEquals(250,pages.size());
        assertEquals(Integer.valueOf(24999),pages.get(249).get(99));
    }

    @Test public void sparseLocalAreaNeedsWiderSearch(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<36;i++)points.add(new Point3(5+(i%6)*0.4,(i/6)*0.4,0));
        double[] center={0,0,0};
        assertFalse(LocalReferenceRecovery.usableLocalCoverage(points,
                LocalReferenceRecovery.nearbyIndices(points,center,4),i->true));
        assertTrue(LocalReferenceRecovery.usableLocalCoverage(points,
                LocalReferenceRecovery.nearbyIndices(points,center,8),i->true));
        assertFalse(LocalReferenceRecovery.usableLocalCoverage(points,
                LocalReferenceRecovery.nearbyIndices(points,center,8),i->i<35));
    }

    @Test public void repeatedClusterCannotPassSpatialCoverageGate(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<120;i++)points.add(new Point3(i*0.0001,0,0));
        assertFalse(LocalReferenceRecovery.usableLocalCoverage(points,
                LocalReferenceRecovery.nearbyIndices(points,new double[]{0,0,0},4),i->true));
    }

    @Test public void extendedMapCountIsBoundedByFileLengthNotTwentyThousand(){
        assertTrue(LocalReferenceStore.validStoredCount(25000,12,25000L*60,56));
        assertTrue(LocalReferenceStore.validStoredCount(100000,12,100000L*60,56));
        assertFalse(LocalReferenceStore.validStoredCount(25000,12,1000,56));
        assertFalse(LocalReferenceStore.validStoredCount(Integer.MAX_VALUE,12,2000000,56));
        assertFalse(LocalReferenceStore.validStoredCount(-1,0,2000000,56));
    }

    @Test public void oldUnsignedShortBoundaryIsNoLongerAnUnknownChainLevel(){
        List<Point3> saved=new ArrayList<>();
        for(int i=0;i<12;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        int[] matches={0,1,2,3,4,5,6,7,8,9,10,11,-1};
        LocalReferenceSelection.Evidence evidence=verify(saved,matches,Arrays.asList(13),65535,2);
        assertTrue(evidence.points.get(12));
        assertEquals(65536,evidence.levels[12]);
    }

    @Test public void spatialPageIntersectionWorksAtKilometreAndNegativeBoundaries() throws Exception {
        assertTrue(LocalReferenceStore.pageIntersects("249:0:0",new double[]{1000,0,0},4));
        assertTrue(LocalReferenceStore.pageIntersects("250:0:0",new double[]{1000,0,0},4));
        assertFalse(LocalReferenceStore.pageIntersects("247:0:0",new double[]{1000,0,0},4));
        assertTrue(LocalReferenceStore.pageIntersects("-2:0:0",new double[]{0,0,0},4));
        assertFalse(LocalReferenceStore.pageIntersects("-2:-2:0",new double[]{0,0,0},4));
    }

    @Test(expected=java.io.IOException.class)
    public void invalidSpatialPageKeyIsRejected() throws Exception {
        LocalReferenceStore.pageIntersects("broken:0:0",new double[]{0,0,0},4);
    }

    @Test public void globalRankingPreservesCompetitorsFromDistantBlocks(){
        LocalReferenceStore.GlobalRank rank=new LocalReferenceStore.GlobalRank(2);
        rank.offer(0,0,45);
        rank.offer(0,20,60);
        rank.offer(1,20,12);
        rank.offer(0,25000,30);
        rank.offer(0,25001,30);
        rank.offer(0,25002,31);
        assertEquals(25000,rank.first[0]);
        assertEquals(25001,rank.second[0]);
        assertEquals(rank.firstDistance[0],rank.secondDistance[0]);
        assertEquals(20,rank.first[1]);
        assertEquals(-1,rank.second[1]);
    }

    @Test public void globalRankingPromotesNewBestAndKeepsPreviousBest(){
        LocalReferenceStore.GlobalRank rank=new LocalReferenceStore.GlobalRank(1);
        rank.offer(0,100,50);
        rank.offer(0,101,70);
        rank.offer(0,99999,20);
        assertEquals(99999,rank.first[0]);
        assertEquals(100,rank.second[0]);
        rank.offer(0,50,20);
        assertEquals(50,rank.first[0]);
        assertEquals(99999,rank.second[0]);
        rank.offer(0,50,20);
        assertEquals(99999,rank.second[0]);
    }

    @Test public void systematicShiftGateIsIndependentOfRouteLength(){
        for(int transitions:new int[]{1,4,25,75,250,1250,2500,10000})
            verifyShiftGate(transitions,transitions*4.0,0);
        java.util.Random random=new java.util.Random(43);
        for(int i=0;i<100;i++){
            int transitions=1+random.nextInt(25000);
            double origin=(random.nextBoolean()?1:-1)*transitions*4.0;
            verifyShiftGate(transitions,origin,random.nextInt(3));
        }
    }

    private void verifyShiftGate(int transitions,double origin,int axis){
        List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
        int[] matched=new int[13],levels=new int[12],support=new int[12];
        Arrays.fill(levels,transitions);Arrays.fill(support,3);
        for(int i=0;i<12;i++){
            Point3 point=new Point3(origin+(i%4)*0.4,(i/4)*0.4,1);
            saved.add(point);fresh.add(shifted(point,axis,0.015));matched[i]=i;
        }
        fresh.add(new Point3(origin+4.5,0,1));matched[12]=-1;
        String context="transitions="+transitions+", origin="+origin+", axis="+axis;
        assertTrue(context,LocalReferenceSelection.verifyViews(saved,fresh,matched,Arrays.asList(13),levels,support).points.isEmpty());
        for(int i=0;i<12;i++)fresh.set(i,shifted(saved.get(i),axis,0.005));
        assertTrue(context,LocalReferenceSelection.verifyViews(saved,fresh,matched,Arrays.asList(13),levels,support).points.get(12));
    }

    private static Point3 shifted(Point3 p,int axis,double delta){
        return new Point3(p.x+(axis==0?delta:0),p.y+(axis==1?delta:0),p.z+(axis==2?delta:0));
    }

    @Test public void extendsThroughTenKilometresWithoutSeeingStart(){
        verifyContinuousRoute(2500);
    }

    @Test public void correctionRequiresConsistentIndependentViewsAtAnyDistance(){
        java.util.Random random=new java.util.Random(47);
        for(int iteration=0;iteration<100;iteration++){
            int level=1+random.nextInt(25000);
            double origin=(random.nextBoolean()?1:-1)*level*4.0;
            List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
            int[] matched=new int[24],levels=new int[12],support=new int[12];
            Arrays.fill(levels,level);Arrays.fill(support,3);
            for(int i=0;i<12;i++)
                saved.add(new Point3(origin+(i%4)*0.4,(i/4)*0.4,1));
            for(int i=0;i<24;i++){
                matched[i]=i%12;
                fresh.add(shifted(saved.get(i%12),2,0.006));
            }
            List<Integer> ends=Arrays.asList(12,24);
            LocalReferenceSelection.Evidence raw=LocalReferenceSelection.verifyViews(saved,fresh,matched,ends,levels,support);
            assertEquals(24,raw.points.cardinality());
            double[] correction=LocalReferenceSelection.consistentTranslation(saved,fresh,matched,ends,levels,support,raw);
            assertNotNull(correction);
            assertArrayEquals(new double[]{0,0,-0.006},correction,1e-8);
            for(int i=12;i<24;i++)fresh.set(i,shifted(saved.get(i%12),2,-0.006));
            raw=LocalReferenceSelection.verifyViews(saved,fresh,matched,ends,levels,support);
            assertEquals(24,raw.points.cardinality());
            assertNull(LocalReferenceSelection.consistentTranslation(saved,fresh,matched,ends,levels,support,raw));
            for(int i=0;i<24;i++)fresh.set(i,shifted(saved.get(i%12),2,0.015));
            raw=LocalReferenceSelection.verifyViews(saved,fresh,matched,ends,levels,support);
            assertTrue(raw.points.isEmpty());
            assertNull(LocalReferenceSelection.consistentTranslation(saved,fresh,matched,ends,levels,support,raw));
        }
    }

    @Test public void jointTranslationWeightsNeighbouringCellsEquallyAndRejectsOpposingBias(){
        List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
        int[] matched=new int[32],levels=new int[16],support=new int[16];
        Arrays.fill(support,3);
        for(int i=0;i<16;i++)saved.add(new Point3(2.5+.4*(i%4)+(i>=12?4:0),.4*(i/4),1));
        LocalReferenceSelection.Evidence evidence=new LocalReferenceSelection.Evidence(32);
        evidence.views.set(0,2);evidence.points.set(0,32);
        for(int i=0;i<32;i++){
            int id=i%16;matched[i]=id;evidence.confirmed.add(id);
            fresh.add(shifted(saved.get(id),2,id<12?.004:.008));
        }
        List<Integer> ends=Arrays.asList(16,32);
        assertArrayEquals(new double[]{0,0,-.006},
                LocalReferenceSelection.consistentTranslation(saved,fresh,matched,ends,levels,support,evidence),1e-8);
        for(int i=0;i<32;i++)if(matched[i]>=12)fresh.set(i,shifted(saved.get(matched[i]),2,-.008));
        assertNull(LocalReferenceSelection.consistentTranslation(saved,fresh,matched,ends,levels,support,evidence));
    }

    @Test public void correctionDoesNotMoveSavedCoordinates(){
        Point3 original=new Point3(12345.6,-2,1);
        Point3 corrected=LocalReferenceSelection.translated(original,new double[]{0.004,0,-0.003});
        assertEquals(12345.6,original.x,0);
        assertEquals(1,original.z,0);
        assertEquals(12345.604,corrected.x,1e-8);
        assertEquals(0.997,corrected.z,1e-8);
    }

    @Test public void angularDriftCannotHideBehindSmallLinearResiduals(){
        java.util.Random random=new java.util.Random(51);
        for(int iteration=0;iteration<100;iteration++){
            int level=1+random.nextInt(25000);
            double origin=(random.nextBoolean()?1:-1)*level*4.0;
            List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
            int[] matched=new int[13],levels=new int[12],support=new int[12];
            Arrays.fill(levels,level);Arrays.fill(support,3);
            java.util.Map<Integer,Integer> pairs=new java.util.HashMap<>();
            List<Integer> witnesses=new ArrayList<>();
            for(int i=0;i<12;i++){
                saved.add(new Point3(origin+0.4+(i%4)*0.4,0.4+(i/4)*0.4,1));
                matched[i]=i;pairs.put(i,i);witnesses.add(i);
            }
            int axis=random.nextInt(3);
            for(Point3 p:saved)fresh.add(rotateOverlap(p,origin+1,0.8,axis,0.6));
            fresh.add(new Point3(origin+4.5,0.8,1));matched[12]=-1;
            assertTrue(LocalReferenceSelection.overlapResidualAcceptable(saved,fresh,pairs,witnesses,false));
            assertEquals(Math.sin(Math.toRadians(0.6)),
                LocalReferenceSelection.overlapRotationRadians(saved,fresh,pairs,witnesses),1e-8);
            assertTrue(LocalReferenceSelection.verifyViews(saved,fresh,matched,Arrays.asList(13),levels,support).points.isEmpty());
            for(int i=0;i<12;i++)fresh.set(i,rotateOverlap(saved.get(i),origin+1,0.8,axis,0.15));
            assertTrue(LocalReferenceSelection.verifyViews(saved,fresh,matched,Arrays.asList(13),levels,support).points.get(12));
        }
    }

    private static Point3 rotateOverlap(Point3 p,double x,double y,int axis,double degrees){
        double[] pivot={x,y,1},v={p.x-x,p.y-y,p.z-1};
        int a=(axis+1)%3,b=(axis+2)%3;
        double rad=Math.toRadians(degrees),c=Math.cos(rad),s=Math.sin(rad);
        double first=v[a]*c-v[b]*s,second=v[a]*s+v[b]*c;
        v[a]=first;v[b]=second;
        return new Point3(v[0]+pivot[0],v[1]+pivot[1],v[2]+pivot[2]);
    }

    @Test public void angularFitDoesNotConfuseTranslationWithRotation(){
        List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
        java.util.Map<Integer,Integer> pairs=new java.util.HashMap<>();
        List<Integer> witnesses=new ArrayList<>();
        for(int i=0;i<12;i++){
            Point3 p=new Point3(-54321+(i%4)*0.4,(i/4)*0.4,1);
            saved.add(p);fresh.add(new Point3(p.x+0.006,p.y-0.004,p.z+0.003));
            pairs.put(i,i);witnesses.add(i);
        }
        assertEquals(0,LocalReferenceSelection.overlapRotationRadians(saved,fresh,pairs,witnesses),1e-8);
    }

    @Test public void rigidCorrectionImprovesAgreeingViewsAcrossArbitraryDistances(){
        java.util.Random random=new java.util.Random(71);
        for(int iteration=0;iteration<100;iteration++){
            int level=1+random.nextInt(25000),axis=random.nextInt(3);
            double origin=(random.nextBoolean()?1:-1)*level*4.0;
            List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
            int[] matched=new int[26],levels=new int[12],support=new int[12];
            Arrays.fill(levels,level);Arrays.fill(support,3);
            for(int i=0;i<12;i++)
                saved.add(new Point3(origin+0.4+(i%4)*0.4,0.4+(i/4)*0.4,1));
            for(int view=0;view<2;view++){
                for(int i=0;i<12;i++){
                    matched[view*13+i]=i;
                    fresh.add(rotateOverlap(saved.get(i),origin+1,0.8,axis,0.15));
                }
                matched[view*13+12]=-1;
                fresh.add(rotateOverlap(new Point3(origin+4.5,0.8,1),origin+1,0.8,axis,0.15));
            }
            List<Integer> ends=Arrays.asList(13,26);
            LocalReferenceSelection.Evidence raw=LocalReferenceSelection.verifyViews(saved,fresh,matched,ends,levels,support);
            assertEquals(26,raw.points.cardinality());
            LocalReferenceSelection.RigidCorrection fit=LocalReferenceSelection.consistentRotation(saved,fresh,matched,ends,levels,support,raw);
            assertNotNull(fit);
            Point3 expected=new Point3(origin+4.5,0.8,1);
            Point3 corrected=fit.apply(fresh.get(12));
            assertEquals(expected.x,corrected.x,1e-6);
            assertEquals(expected.y,corrected.y,1e-6);
            assertEquals(expected.z,corrected.z,1e-6);
            assertFalse(fit.bounded(new Point3(origin+100,100,100)));
            for(int i=0;i<12;i++)
                fresh.set(13+i,rotateOverlap(saved.get(i),origin+1,0.8,axis,-0.15));
            raw=LocalReferenceSelection.verifyViews(saved,fresh,matched,ends,levels,support);
            assertEquals(26,raw.points.cardinality());
            assertNull(LocalReferenceSelection.consistentRotation(saved,fresh,matched,ends,levels,support,raw));
        }
    }

    @Test public void rigidCorrectionRotatesCameraOrientationAsWellAsPosition(){
        LocalReferenceSelection.RigidCorrection fit=new LocalReferenceSelection.RigidCorrection(
            new Point3(0,0,0),new double[]{0,0,0},new double[]{0,0,Math.PI/2});
        float[] result=fit.applyView(new float[]{1,0,0,0,0,0,1});
        assertArrayEquals(new float[]{0,1,0,0,0,(float)Math.sqrt(0.5),(float)Math.sqrt(0.5)},result,1e-6f);
    }

    @Test public void lowerRiskRequiresTwoViewsWithAnIndependentEarlierPath(){
        for(int level:new int[]{2,75,250,2500,10000,100000}){
            double origin=4.0*level;
            List<Point3> saved=new ArrayList<>(),fresh=new ArrayList<>();
            int[] matched=new int[26],levels=new int[13],support=new int[13];
            LocalReferenceChainRisk[] risks=new LocalReferenceChainRisk[13];
            Arrays.fill(support,3);Arrays.fill(risks,LocalReferenceChainRisk.SEED);
            for(int i=0;i<12;i++)
                saved.add(new Point3(origin+0.4+(i%4)*0.4,0.4+(i/4)*0.4,1));
            saved.add(new Point3(origin+1.6,1.8,1));
            levels[12]=level;
            risks[12]=new LocalReferenceChainRisk(0.5,0.1);
            for(int i=0;i<26;i++){matched[i]=i%13;fresh.add(saved.get(i%13));}
            LocalReferenceSelection.Evidence one=LocalReferenceSelection.verifyViews(
                saved,fresh.subList(0,13),Arrays.copyOf(matched,13),Arrays.asList(13),levels,support,risks);
            assertFalse(one.riskImprovements.containsKey(12));
            LocalReferenceSelection.Evidence two=LocalReferenceSelection.verifyViews(
                saved,fresh,matched,Arrays.asList(13,26),levels,support,risks);
            assertTrue(two.riskImprovements.containsKey(12));
            assertTrue(two.riskImprovements.get(12).betterThan(risks[12]));
            assertFalse(two.riskImprovements.containsKey(0));
            assertEquals(0.5,risks[12].metres,0);
            Arrays.fill(levels,level);
            Arrays.fill(risks,new LocalReferenceChainRisk(0.5,0.1));
            LocalReferenceSelection.Evidence same=LocalReferenceSelection.verifyViews(
                saved,fresh,matched,Arrays.asList(13,26),levels,support,risks);
            assertTrue(same.riskImprovements.isEmpty());
            Arrays.fill(levels,0);levels[12]=level;
            Arrays.fill(risks,LocalReferenceChainRisk.UNKNOWN);
            assertTrue(LocalReferenceSelection.verifyViews(saved,fresh,matched,Arrays.asList(13,26),
                levels,support,risks).riskImprovements.isEmpty());
        }
    }

    @Test public void captureNeighborhoodDoesNotGrowWithSavedRouteLength(){
        List<Point3> fresh=Arrays.asList(new Point3(-0.001,0,0),new Point3(40000.001,0,0));
        for(double size:new double[]{0.02,0.05,0.12}){
            java.util.Set<String> cells=LocalReferenceSelection.neighborCells(fresh,size);
            assertEquals(54,cells.size());
            assertTrue(cells.contains(LocalReferenceSelection.cell(new Point3(0.001,0,0),size)));
            assertTrue(cells.contains(LocalReferenceSelection.cell(new Point3(39999.999,0,0),size)));
            assertFalse(cells.contains(LocalReferenceSelection.cell(new Point3(20000,0,0),size)));
        }
    }

    private void verifyContinuousRoute(int transitions){
        List<Point3> saved=new ArrayList<>();
        int count=12,zoneCount=transitions+1;
        int[] levels=new int[count*zoneCount],support=new int[count*zoneCount];
        for(int i=0;i<count;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        for(int zone=1;zone<zoneCount;zone++){
            int parent=(zone-1)*count;
            List<Point3> frame=new ArrayList<>(saved.subList(parent,parent+count));
            int[] matches=new int[2*count];
            for(int i=0;i<count;i++){
                matches[i]=parent+i;matches[count+i]=-1;
                frame.add(new Point3(zone*4+(i%4)*0.4,(i/4)*0.4,1));
            }
            List<Integer> ends=Arrays.asList(frame.size());
            LocalReferenceSelection.Evidence first=LocalReferenceSelection.verifyViews(saved,frame,matches,ends,levels,support);
            assertEquals(2*count,first.points.cardinality());
            for(int i=count;i<2*count;i++){
                int index=saved.size();
                saved.add(frame.get(i));
                levels[index]=first.levels[i];support[index]=1;matches[i]=index;
                assertEquals(zone,levels[index]);
            }
            // Another checkpoint sees the overlap before the operator walks on.
            LocalReferenceSelection.Evidence repeat=LocalReferenceSelection.verifyViews(saved,frame,matches,ends,levels,support);
            for(int index:repeat.confirmed)support[index]++;
        }
        assertEquals(transitions*4,saved.get(transitions*count).x,0);
        assertEquals(transitions,levels[transitions*count]);
        // A missing overlap at the far end must still stop new geometry.
        List<Point3> disconnected=Arrays.asList(new Point3((transitions+2)*4,0,1));
        assertTrue(LocalReferenceSelection.verifyViews(saved,disconnected,new int[]{-1},
                Arrays.asList(1),levels,support).points.isEmpty());
    }
}
