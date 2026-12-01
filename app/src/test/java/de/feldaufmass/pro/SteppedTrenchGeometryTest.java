package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;

public class SteppedTrenchGeometryTest {
 private SteppedTrenchGeometry.Sole sole(double w,double d){return new SteppedTrenchGeometry.Sole(w,d);}
 @Test public void twoSoles(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.5,1),sole(.5,1.2)),90,90);
  assertEquals(1,g.bottomWidth(),1e-9);
  assertEquals(1.2,g.maxDepth(),1e-9);
  assertEquals(50,g.quantities(100).get(0).totalVolume,1e-9);
  assertEquals(60,g.quantities(100).get(1).totalVolume,1e-9);
  assertEquals(110,g.volume(100),1e-9);
 }
 @Test public void repeatedDepthsAreGrouped(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.5,1),sole(.5,1.2),sole(.3,1)),90,90);
  assertEquals(2,g.volumeByDepth(100).size());
  assertEquals(80,g.volumeByDepth(100).get(1.0),1e-9);
  assertEquals(60,g.volumeByDepth(100).get(1.2),1e-9);
  assertEquals(140,g.volume(100),1e-9);
 }
 @Test public void slopesAreCountedExactlyOnce(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.5,1),sole(.5,1.2)),45,45);
  assertEquals(100,g.quantities(100).get(0).totalVolume,1e-9);
  assertEquals(132,g.quantities(100).get(1).totalVolume,1e-9);
  assertEquals(232,g.volume(100),1e-9);
  assertEquals(g.volume(100),g.volumeByDepth(100).values().stream().mapToDouble(Double::doubleValue).sum(),1e-9);
 }
 @Test public void singleSoleMatchesExistingGeometry(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.4,1)),60,60);
  assertEquals(TrenchGeometry.area(.4,1,60),g.area(),1e-9);
  assertEquals(TrenchGeometry.topWidth(.4,1,60),g.topWidth(),1e-9);
 }
 @Test public void asymmetricSingleSoleMatchesIndependentGeometry(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(new SteppedTrenchGeometry.Sole("test-sole",.6,1,.1)),60,90);
  assertEquals(TrenchGeometry.topWidth(.6,1,60,90),g.topWidth(),1e-9);
  assertEquals(TrenchGeometry.volume(10,.6,1,60,90),g.volume(10),1e-9);
  assertEquals(g.volume(10),g.quantities(10).get(0).totalVolume,1e-9);
  assertEquals(5/Math.sqrt(3),g.quantities(10).get(0).outerSlopeVolume,1e-9);
  assertEquals(.6,g.quantities(10).get(0).beddingVolume,1e-9);
  assertEquals("test-sole",g.soles.get(0).id);
 }
 @Test public void outlineAreaMatchesQuantity(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.4,1.2),sole(.6,.9),sole(.5,1.4)),60,45);
  java.util.List<double[]> p=g.outline();
  double sum=0;
  for(int i=0;i<p.size();i++){double[] a=p.get(i),b=p.get((i+1)%p.size());sum+=a[0]*b[1]-b[0]*a[1];}
  assertEquals(g.area(),Math.abs(sum)/2,1e-9);
 }
 @Test public void internalSlopeAddsWidthAndVolumeOnce(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.5,1),sole(.5,1.5)),90,90,Arrays.asList(45.0));
  assertEquals(.5,g.transitionRun(0),1e-9);
  assertEquals(1.5,g.bottomWidth(),1e-9);
  assertEquals(1.0,g.soleStart(1),1e-9);
  assertEquals(1.875,g.area(),1e-9);
  assertEquals(62.5,g.quantities(100).get(1).transitionVolume,1e-9);
  assertEquals(g.volume(100),g.volumeByDepth(100).values().stream().mapToDouble(Double::doubleValue).sum(),1e-9);
 }
 @Test public void mixedSlopesMatchPolygon(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.4,1.2),sole(.6,.9),sole(.5,1.4)),60,45,Arrays.asList(45.0,65.0));
  java.util.List<double[]> p=g.outline();
  double sum=0;
  for(int i=0;i<p.size();i++){double[] a=p.get(i),b=p.get((i+1)%p.size());sum+=a[0]*b[1]-b[0]*a[1];}
  assertEquals(g.area(),Math.abs(sum)/2,1e-9);
  assertEquals(g.volume(37),g.quantities(37).stream().mapToDouble(q->q.totalVolume).sum(),1e-9);
 }
 @Test public void equalDepthDoesNotAddTransition(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(sole(.5,1),sole(.5,1)),90,90,Arrays.asList(45.0));
  assertEquals(0,g.transitionRun(0),1e-9);
  assertEquals(1,g.area(),1e-9);
 }
}
