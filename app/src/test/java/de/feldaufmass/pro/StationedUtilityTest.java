package de.feldaufmass.pro;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class StationedUtilityTest {
 private StationedUtility cable(){
  return new StationedUtility("c1","Kabel",true,"20 kV",Collections.singletonList(new StationedUtility.Span(5,20)),Collections.emptyList());
 }
 @Test public void gapCreatesFourProfiles(){
  StationedUtility c=cable().interrupt(12,15);
  assertEquals(12,c.length(),1e-9);
  StationedUtility p=new StationedUtility("p1","Rohr",false,"Rohr",Collections.singletonList(new StationedUtility.Span(0,20)),Collections.emptyList());
  List<StationedUtility.ProfileInterval> profiles=StationedUtility.profiles(0,20,Arrays.asList(p,c));
  assertEquals(4,profiles.size());
  assertEquals(Arrays.asList("p1"),profiles.get(0).utilityIds);
  assertEquals(Arrays.asList("p1","c1"),profiles.get(1).utilityIds);
  assertEquals(Arrays.asList("p1"),profiles.get(2).utilityIds);
  assertEquals(Arrays.asList("p1","c1"),profiles.get(3).utilityIds);
  assertEquals(12,profiles.get(1).to,1e-9);
 }
 @Test(expected=IllegalArgumentException.class) public void rejectsJointInGap(){
  cable().interrupt(12,15).withConnection(new StationedUtility.Connection("m1","builtin:20 kV|Verbindungsmuffe","Verbindungsmuffe",13));
 }
 @Test(expected=IllegalArgumentException.class) public void cannotRemoveSpanWithExistingJoint(){
  cable().withConnection(new StationedUtility.Connection("m1","m","Muffe",13)).interrupt(12,15);
 }
 @Test public void distinguishesIdenticalCables(){
  StationedUtility c=cable(),other=new StationedUtility("c2",c.name,true,c.group,c.spans,Collections.emptyList());
  assertEquals(Arrays.asList("c1","c2"),StationedUtility.profiles(5,20,Arrays.asList(c,other)).get(0).utilityIds);
 }
 @Test public void profileUtilityUsesExactSectionRange(){
  StationedUtility p=StationedUtility.forProfile("profile-p1","PE DN 110",false,"Rohr",10,24.5);
  assertEquals("profile-p1",p.id);
  assertEquals(14.5,p.newInstallationLength(),1e-9);
  assertFalse(p.contains(9.9));
  assertTrue(p.contains(10));
  assertTrue(p.contains(24.5));
  assertFalse(p.contains(24.6));
  assertTrue(p.connections.isEmpty());
  List<StationedUtility.ProfileInterval> profiles=StationedUtility.profiles(0,30,Collections.singletonList(p));
  assertEquals(3,profiles.size());
  assertTrue(profiles.get(0).utilityIds.isEmpty());
  assertEquals(Collections.singletonList(p.id),profiles.get(1).utilityIds);
  assertTrue(profiles.get(2).utilityIds.isEmpty());
 }
 @Test(expected=IllegalArgumentException.class) public void profileUtilityRejectsUnmeasuredSection(){
  StationedUtility.forProfile("c","Kabel",true,"1 kV",0,Double.NaN);
 }
 @Test(expected=IllegalArgumentException.class) public void profileUtilityRejectsEmptySection(){
  StationedUtility.forProfile("c","Kabel",true,"1 kV",10,10);
 }
}
