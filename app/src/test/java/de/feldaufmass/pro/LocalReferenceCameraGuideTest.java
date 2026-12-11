package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceCameraGuideTest {
    private static final float[] ORIGIN={0,0,0};
    private static float[] yaw(double degrees){
        double half=Math.toRadians(degrees)/2;
        return new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)};
    }
    @Test public void relativeDirectionRequiresImprovementAndComparableMotion(){
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        assertFalse(guide.observe(1_000_000_000L,ORIGIN,yaw(0),200,4,false,false).startsWith("Vorsichtig"));
        assertTrue(guide.observe(2_000_000_000L,ORIGIN,yaw(-12),200,9,false,false).contains("rechts"));
        assertFalse(guide.observe(3_000_000_000L,ORIGIN,yaw(-22),200,8,false,false).startsWith("Vorsichtig"));
        assertTrue(guide.observe(4_000_000_000L,ORIGIN,yaw(-10),200,14,false,false).contains("links"));
        assertFalse(guide.observe(5_000_000_000L,new float[]{1,0,0},yaw(0),200,30,false,false).startsWith("Vorsichtig"));
        guide.reset();
        assertFalse(guide.observe(6_000_000_000L,ORIGIN,yaw(20),200,40,false,false).startsWith("Vorsichtig"));
    }
    @Test public void candidateAndWeakEvidenceTakePriority(){
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        assertTrue(guide.observe(1,ORIGIN,yaw(0),40,2,false,false).contains("Strukturierte"));
        assertTrue(guide.observe(2,ORIGIN,yaw(0),200,15,false,true).contains("breiter"));
        assertTrue(guide.observe(3,ORIGIN,yaw(0),200,20,true,false).contains("ruhig"));
    }
    @Test public void overlayCuesExpireWhenCameraTurnsOrFrameBecomesOld(){
        assertEquals(LocalReferenceCameraGuide.Cue.LEFT,LocalReferenceCameraGuide.cue("Vorsichtig weiter nach links schwenken",false));
        assertEquals(LocalReferenceCameraGuide.Cue.RIGHT,LocalReferenceCameraGuide.cue("Vorsichtig weiter nach rechts schwenken",false));
        assertEquals(LocalReferenceCameraGuide.Cue.SLOW,LocalReferenceCameraGuide.cue("Kamera ruhig halten",true));
        assertEquals(LocalReferenceCameraGuide.Cue.HOLD,LocalReferenceCameraGuide.cue("Kamera ruhig halten – Position wird bestätigt",false));
        assertEquals(LocalReferenceCameraGuide.Cue.NONE,LocalReferenceCameraGuide.cue("",false));
        assertTrue(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,Math.toRadians(179),Math.toRadians(-179)));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,4_000_000_000L,0,0));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,0,Math.toRadians(12)));
        assertFalse(LocalReferenceCameraGuide.directionalFresh(1_000_000_000L,2_000_000_000L,0,Double.NaN));
    }
    @Test public void savedOrientationIsLocalAndReacquisitionExpires(){
        float[] q=yaw(-20);
        float[] nearby={0.2f,0,0,q[0],q[1],q[2],q[3]};
        float[] distant={2,0,0,0,0,0,1};
        double target=LocalReferenceCameraGuide.savedHeading(java.util.Arrays.asList(distant,nearby),new double[3],0);
        assertEquals(Math.toRadians(20),target,1e-6);
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.savedHeading(java.util.Collections.singletonList(distant),new double[3],0)));
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        guide.rememberAnchor(1_000_000_000L,ORIGIN,target);
        assertTrue(guide.anchorHint(2_000_000_000L,ORIGIN,0).contains("rechts"));
        assertTrue(guide.anchorHint(2_000_000_000L,ORIGIN,target).contains("halten"));
        assertTrue(guide.anchorHint(2_000_000_000L,ORIGIN,Math.toRadians(40)).contains("links"));
        assertEquals("",guide.anchorHint(2_000_000_000L,new float[]{0.4f,0,0},0));
        assertEquals("",guide.anchorHint(6_000_000_000L,ORIGIN,0));
        guide.reset();
        assertEquals("",guide.anchorHint(2_000_000_000L,ORIGIN,0));
    }
    @Test public void savedOrientationHoldHasHysteresisAndCannotReviveAfterExpiry(){
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        long t=1_000_000_000L;
        guide.rememberAnchor(t,ORIGIN,0);
        assertTrue(guide.anchorHint(t,ORIGIN,Math.toRadians(9)).contains("links"));
        assertTrue(guide.anchorHint(t+1,ORIGIN,Math.toRadians(7)).contains("halten"));
        assertTrue(guide.anchorHint(t+2,ORIGIN,Math.toRadians(10)).contains("halten"));
        assertTrue(guide.anchorHint(t+3,ORIGIN,Math.toRadians(13)).contains("links"));
        assertTrue(guide.anchorHint(t+4,ORIGIN,Math.toRadians(9)).contains("links"));
        assertEquals("",guide.anchorHint(t+5,new float[]{0.4f,0,0},0));
        assertEquals("",guide.anchorHint(t+6,ORIGIN,0));
        guide.rememberAnchor(t,ORIGIN,0);
        assertEquals("",guide.anchorHint(t+5_000_000_000L,ORIGIN,0));
        assertEquals("",guide.anchorHint(t+1,ORIGIN,0));
    }
    @Test public void captureHintsDistinguishSparseFeaturesAndIntentionalSkipping(){
        assertTrue(LocalReferenceCameraGuide.captureHint("Anderen Blickwinkel aufnehmen – seitlich bewegen",false).contains("seitlich"));
        assertEquals("",LocalReferenceCameraGuide.captureHint("Anderen Blickwinkel aufnehmen – seitlich bewegen",true));
        assertTrue(LocalReferenceCameraGuide.captureHint("Nur 4/12 3D-Merkmale · ORB 6 – strukturierte Fläche anvisieren",false).contains("Strukturierte"));
        assertTrue(LocalReferenceCameraGuide.captureHint("Nur 4/12 3D-Merkmale · ORB 90 – langsam bewegen, Oberfläche erfassen",false).contains("Oberfläche"));
        assertTrue(LocalReferenceCameraGuide.captureHint("Erweiterung verworfen · zuletzt bestätigten Bereich erneut anvisieren",true).contains("bestätigten"));
        assertEquals("",LocalReferenceCameraGuide.captureHint("Kamera bereit",false));
        assertEquals("",LocalReferenceCameraGuide.captureHint("Blickwinkel akzeptiert · 80 3D-Merkmale",false));
        assertEquals("",LocalReferenceCameraGuide.captureHint(null,false));
    }
    @Test public void provisionalHoldExpiresAfterTranslationOrRotation(){
        long start=1_000_000_000L,live=2_000_000_000L;
        assertTrue(LocalReferenceCameraGuide.holdFresh(start,live,0,0,ORIGIN,new float[]{0.2f,0,0}));
        assertFalse(LocalReferenceCameraGuide.holdFresh(start,live,0,0,ORIGIN,new float[]{0.4f,0,0}));
        assertFalse(LocalReferenceCameraGuide.holdFresh(start,live,0,Math.toRadians(15),ORIGIN,ORIGIN));
        assertFalse(LocalReferenceCameraGuide.holdFresh(start,4_000_000_000L,0,0,ORIGIN,ORIGIN));
        assertFalse(LocalReferenceCameraGuide.holdFresh(start,live,0,0,null,ORIGIN));
    }
    @Test public void angularSpeedUsesFrameTimeAndQuaternionSignInvariant(){
        assertTrue(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,yaw(15)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,yaw(2)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_000_000_000L,yaw(90)));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,yaw(0),1_100_000_000L,new float[]{0,0,0,-1}));
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(new float[]{(float)Math.sqrt(.5),0,0,(float)Math.sqrt(.5)})));
    }

    private static float[] view(float x,double degrees){
        float[] q=yaw(degrees);
        return new float[]{x,0,0,q[0],q[1],q[2],q[3]};
    }
    @Test public void captureGuidePrefersLocallyMissingDirection(){
        assertTrue(LocalReferenceCameraGuide.missingViewHint(
            java.util.Arrays.asList(view(0,0),view(.1f,25)),ORIGIN,yaw(0)).contains("rechts"));
        assertTrue(LocalReferenceCameraGuide.missingViewHint(
            java.util.Arrays.asList(view(0,0),view(.1f,-25)),ORIGIN,yaw(0)).contains("links"));
    }
    @Test public void captureGuideDoesNotGuessWhenEvidenceIsAmbiguous(){
        assertEquals("",LocalReferenceCameraGuide.missingViewHint(
            java.util.Arrays.asList(view(0,25),view(0,-25)),ORIGIN,yaw(0)));
        assertEquals("",LocalReferenceCameraGuide.missingViewHint(
            java.util.Arrays.asList(view(0,0),view(3,25)),ORIGIN,yaw(0)));
        float[] down={(float)Math.sqrt(.5),0,0,(float)Math.sqrt(.5)};
        assertEquals("",LocalReferenceCameraGuide.missingViewHint(
            java.util.Arrays.asList(view(0,0),view(0,25)),ORIGIN,down));
        String hint="Vorsichtig nach rechts schwenken – weiterer Blickwinkel";
        assertEquals(hint,LocalReferenceCameraGuide.captureHint(hint,false));
        assertEquals("",LocalReferenceCameraGuide.captureHint(hint,true));
    }

    @Test public void qualityRefreshTracksDistanceNotJustGridCell(){
        assertFalse(LocalReferenceCameraGuide.qualityRefreshNeeded(ORIGIN,new float[]{1.49f,0,0}));
        assertTrue(LocalReferenceCameraGuide.qualityRefreshNeeded(ORIGIN,new float[]{1.5f,0,0}));
        assertTrue(LocalReferenceCameraGuide.qualityRefreshNeeded(ORIGIN,new float[]{1,0,1.2f}));
        assertTrue(LocalReferenceCameraGuide.qualityRefreshNeeded(null,ORIGIN));
        assertTrue(LocalReferenceCameraGuide.qualityRefreshNeeded(ORIGIN,new float[]{Float.NaN,0,0}));
    }

    @Test public void recoveryImageAdviceRequiresCurrentViewAndNoCandidate(){
        String normal="Kamera langsam schwenken",hint="Mehr Licht oder hellere Struktur anvisieren";
        long start=1_000_000_000L,live=2_000_000_000L;
        assertEquals(hint,LocalReferenceCameraGuide.recoveryImageHint(normal,hint,false,start,live,0,0,ORIGIN,ORIGIN));
        assertEquals(normal,LocalReferenceCameraGuide.recoveryImageHint(normal,hint,true,start,live,0,0,ORIGIN,ORIGIN));
        assertEquals(normal,LocalReferenceCameraGuide.recoveryImageHint(normal,hint,false,start,live,0,0,ORIGIN,new float[]{.4f,0,0}));
        assertEquals(normal,LocalReferenceCameraGuide.recoveryImageHint(normal,hint,false,start,live,0,Math.toRadians(15),ORIGIN,ORIGIN));
        assertEquals(normal,LocalReferenceCameraGuide.recoveryImageHint(normal,hint,false,start,4_000_000_000L,0,0,ORIGIN,ORIGIN));
        assertEquals(normal,LocalReferenceCameraGuide.recoveryImageHint(normal,"",false,start,live,0,0,ORIGIN,ORIGIN));
    }

    @Test public void sparseLocalCoverageCacheIsSpatiallyBounded(){
        double[] a={0,0,0};
        assertTrue(LocalReferenceRecovery.sameInsufficientCoverageLocation(a,new double[]{.24,0,0}));
        assertFalse(LocalReferenceRecovery.sameInsufficientCoverageLocation(a,new double[]{.25,0,0}));
        assertFalse(LocalReferenceRecovery.sameInsufficientCoverageLocation(a,new double[]{.2,0,.2}));
        assertFalse(LocalReferenceRecovery.sameInsufficientCoverageLocation(null,a));
        assertFalse(LocalReferenceRecovery.sameInsufficientCoverageLocation(a,new double[]{Double.NaN,0,0}));
    }

    @Test public void supportedHeadingPrefersDistributedWitnessesOverNearestView(){
        java.util.List<float[]> views=java.util.Arrays.asList(view(0,0),view(.1f,-35));
        java.util.List<org.opencv.core.Point3> points=new java.util.ArrayList<>();
        for(int n=0;n<12;n++){
            double a=Math.toRadians(40),d=2+n*.4;
            points.add(new org.opencv.core.Point3(d*Math.sin(a),0,-d*Math.cos(a)));
        }
        assertEquals(0,LocalReferenceCameraGuide.savedHeading(views,new double[3],0),1e-6);
        assertEquals(Math.toRadians(35),LocalReferenceCameraGuide.supportedHeading(views,new double[3],0,points,n->true),1e-6);
        assertEquals(0,LocalReferenceCameraGuide.supportedHeading(views,new double[3],0,points,n->false),1e-6);
        assertEquals(0,LocalReferenceCameraGuide.supportedHeading(
            java.util.Arrays.asList(view(0,0),view(2,-35)),new double[3],0,points,n->true),1e-6);
    }
    @Test public void planarDensityDoesNotOutrankComparableVolume(){
        java.util.List<float[]> views=java.util.Arrays.asList(view(0,0),view(.1f,-45));
        java.util.List<org.opencv.core.Point3> wall=new java.util.ArrayList<>();
        for(int i=0;i<6;i++)for(int j=0;j<6;j++)
            wall.add(new org.opencv.core.Point3(-.75+.3*i,.3*j,-3));
        java.util.List<org.opencv.core.Point3> volume=new java.util.ArrayList<>();
        for(int angle:new int[]{36,45,54})for(int d=3;d<=6;d++)for(int y=0;y<3;y++){
            double a=Math.toRadians(angle);
            volume.add(new org.opencv.core.Point3(d*Math.sin(a),.6*y,-d*Math.cos(a)));
        }
        assertEquals(0,LocalReferenceCameraGuide.volumeProxy(wall),1e-10);
        assertTrue(LocalReferenceCameraGuide.volumeProxy(volume)>.02);
        java.util.List<org.opencv.core.Point3> points=new java.util.ArrayList<>(wall);
        points.addAll(volume);
        assertEquals(Math.toRadians(45),LocalReferenceCameraGuide.supportedHeading(
            views,new double[3],0,points,n->true),1e-6);
        assertEquals(0,LocalReferenceCameraGuide.supportedHeading(
            views,new double[3],0,points,n->n<wall.size()),1e-6);
    }
    @Test public void manyDuplicatePointsDoNotSteerCamera(){
        java.util.List<org.opencv.core.Point3> points=new java.util.ArrayList<>();
        for(int n=0;n<100;n++)points.add(new org.opencv.core.Point3(2,.001*n,-2));
        assertEquals(0,LocalReferenceCameraGuide.supportedHeading(
            java.util.Arrays.asList(view(0,0),view(.1f,-35)),new double[3],0,points,n->true),1e-6);
    }

    @Test public void invalidPoseDoesNotProduceSavedHeadingOrMotionCue(){
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(null)));
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(new float[]{0,0,0,0})));
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(new float[]{0,Float.NaN,0,1})));
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.heading(new float[]{0,1})));
        float[] scaled=yaw(25);
        for(int i=0;i<scaled.length;i++)scaled[i]*=2;
        assertEquals(LocalReferenceCameraGuide.heading(yaw(25)),LocalReferenceCameraGuide.heading(scaled),1e-8);
        assertTrue(Double.isNaN(LocalReferenceCameraGuide.savedHeading(null,new double[3],0)));
        assertFalse(LocalReferenceCameraGuide.holdFresh(1,2,0,0,new float[]{0},ORIGIN));
        assertFalse(LocalReferenceCameraGuide.movingTooFast(1_000_000_000L,null,1_100_000_000L,yaw(90)));
        LocalReferenceCameraGuide guide=new LocalReferenceCameraGuide();
        guide.rememberAnchor(1,ORIGIN,0);
        assertEquals("",guide.anchorHint(2,null,0));
        assertEquals("",guide.anchorHint(3,ORIGIN,0));
    }
    @Test public void captureViewHintsUseDirectionalArrows(){
        assertEquals(LocalReferenceCameraGuide.Cue.LEFT,LocalReferenceCameraGuide.cue(
            "Vorsichtig nach links schwenken – weiterer Blickwinkel",false));
        assertEquals(LocalReferenceCameraGuide.Cue.RIGHT,LocalReferenceCameraGuide.cue(
            "Vorsichtig nach rechts schwenken – weiterer Blickwinkel",false));
        assertEquals(LocalReferenceCameraGuide.Cue.SLOW,LocalReferenceCameraGuide.cue(
            "Vorsichtig nach rechts schwenken – weiterer Blickwinkel",true));
    }
}
