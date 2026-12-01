package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrenchGeometryTest {
 @Test public void verticalWallsPreserveLegacyQuantities(){
  assertEquals(0,TrenchGeometry.sideRun(1.48,90),0);
  assertEquals(.92,TrenchGeometry.topWidth(.92,1.48,90),1e-12);
  assertEquals(136.16,TrenchGeometry.volume(100,.92,1.48,90),1e-9);
 }
 @Test public void fortyFiveDegreeWalls(){
  assertEquals(2.4,TrenchGeometry.topWidth(.4,1,45),1e-12);
  assertEquals(1.4,TrenchGeometry.area(.4,1,45),1e-12);
  assertEquals(14,TrenchGeometry.volume(10,.4,1,45),1e-12);
 }
 @Test public void sixtyDegreeWalls(){
  assertEquals(.4+2/Math.sqrt(3),TrenchGeometry.topWidth(.4,1,60),1e-12);
  assertEquals(.4+1/Math.sqrt(3),TrenchGeometry.area(.4,1,60),1e-12);
 }
 @Test public void slopeContributionScalesWithSquaredDepth(){
  assertEquals(4,TrenchGeometry.area(.4,2,45)-.8,1e-12);
 }
 @Test public void asymmetricWalls(){
  assertEquals(.6+1/Math.sqrt(3),TrenchGeometry.topWidth(.6,1,60,90),1e-12);
  assertEquals(.6+.5/Math.sqrt(3),TrenchGeometry.area(.6,1,60,90),1e-12);
  assertEquals(6+5/Math.sqrt(3),TrenchGeometry.volume(10,.6,1,60,90),1e-12);
  assertEquals(TrenchGeometry.area(.6,1,60,90),TrenchGeometry.area(.6,1,90,60),1e-12);
 }
 @Test public void symmetricApiMatchesIndependentAngles(){
  for(int a=45;a<=90;a++)assertEquals(TrenchGeometry.volume(12,.6,1.2,a),TrenchGeometry.volume(12,.6,1.2,a,a),1e-12);
 }
 @Test public void invalidIndependentAnglesRejected(){
  for(double a:new double[]{44,91,Double.NaN,Double.POSITIVE_INFINITY}){
   try{TrenchGeometry.area(.6,1,a,90);fail("Invalid left angle");}catch(IllegalArgumentException expected){}
   try{TrenchGeometry.area(.6,1,90,a);fail("Invalid right angle");}catch(IllegalArgumentException expected){}
  }
 }
 @Test public void zeroLengthHasZeroVolume(){
  assertEquals(0,TrenchGeometry.volume(0,.4,1,60),0);
 }
 @Test public void wideningIsMonotonic(){
  double previous=TrenchGeometry.area(.4,1,45);
  for(int angle=46;angle<=90;angle++){
   double area=TrenchGeometry.area(.4,1,angle);
   assertTrue(area<previous);previous=area;
  }
 }
 @Test public void invalidGeometryRejected(){
  for(double angle:new double[]{44,91,Double.NaN,Double.POSITIVE_INFINITY}){
   try{TrenchGeometry.area(.4,1,angle);fail("Invalid angle accepted");}catch(IllegalArgumentException expected){}
  }
  for(double depth:new double[]{-1,Double.NaN,Double.POSITIVE_INFINITY}){
   try{TrenchGeometry.area(.4,depth,60);fail("Invalid depth accepted");}catch(IllegalArgumentException expected){}
  }
  for(double width:new double[]{0,-1,Double.NaN,Double.POSITIVE_INFINITY}){
   try{TrenchGeometry.area(width,1,60);fail("Invalid width accepted");}catch(IllegalArgumentException expected){}
  }
  try{TrenchGeometry.volume(-1,.4,1,60);fail("Negative length accepted");}catch(IllegalArgumentException expected){}
 }
}
