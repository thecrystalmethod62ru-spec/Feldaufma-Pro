package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArRouteAlignmentTest {
 private static final double EPS=1e-9;
 @Test public void continuationRequiresAllExistingIdsInOrderAndOnlyNewSuffix(){
  java.util.List<String> existing=java.util.Arrays.asList("p1","p2");
  assertTrue(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p1","p2","p3","p4")));
  assertFalse(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p1","p2")));
  assertFalse(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p2","p1","p3")));
  assertFalse(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p1","p2","p1")));
  assertFalse(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p1","p9","p3")));
  assertFalse(ArRouteAlignment.isStrictExtension(existing,java.util.Arrays.asList("p1","p2","")));
 }
 @Test public void continuationAnchorsToLastExistingPointWithoutDuplicatingPrefix(){
  ArRouteAlignment a=new ArRouteAlignment(1,0,.4,.6,1,10,Math.PI/2);
  assertArrayEquals(new double[]{.4,.6},a.mapUnbounded(1,0),EPS);
  assertArrayEquals(new double[]{.4,.8},a.mapUnbounded(3,0),EPS);
 }
 @Test public void anchorRemainsFixed(){
  ArRouteAlignment a=new ArRouteAlignment(12,-7,.4,.6,1,20,Math.PI/3);
  assertArrayEquals(new double[]{.4,.6},a.map(12,-7),EPS);
 }
 @Test public void rotationPreservesMetricLength(){
  for(int angle=-180;angle<=180;angle+=15){
   ArRouteAlignment a=new ArRouteAlignment(10,20,.5,.5,1.2,100,Math.toRadians(angle));
   double[] p=a.map(11,22),q=a.map(14,26);
   assertEquals(6,Math.hypot(q[0]-p[0],q[1]-p[1])*100,EPS);
  }
 }
 @Test public void quarterTurn(){
  ArRouteAlignment a=new ArRouteAlignment(0,0,.5,.5,1,10,Math.PI/2);
  assertArrayEquals(new double[]{.5,.7},a.map(2,0),EPS);
 }
 @Test(expected=IllegalArgumentException.class) public void rejectsOutsideDrawing(){
  new ArRouteAlignment(0,0,.9,.5,1,10,0).map(2,0);
 }
 @Test(expected=IllegalArgumentException.class) public void rejectsMissingScale(){
  new ArRouteAlignment(0,0,.5,.5,1,Double.NaN,0);
 }
 @Test(expected=IllegalArgumentException.class) public void rejectsInvalidPoint(){
  new ArRouteAlignment(0,0,.5,.5,1,10,0).map(Double.NaN,0);
 }
}
