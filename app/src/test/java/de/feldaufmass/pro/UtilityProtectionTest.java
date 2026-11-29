package de.feldaufmass.pro;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class UtilityProtectionTest {
 @Test public void defaultsDependOnVoltageAndStatus(){
  assertEquals(1,UtilityProtection.defaults(false,"Rohr",true).bands);
  assertEquals(0,UtilityProtection.defaults(true,"1 kV",true).plateRows);
  for(String group:Arrays.asList("10 kV","20 kV","30 kV","110 kV")){
   assertEquals(1,UtilityProtection.defaults(true,group,true).plateRows);
   assertEquals(0,UtilityProtection.defaults(true,group,false).plateRows);
   assertEquals(0,UtilityProtection.defaults(true,group,false).bands);
  }
 }
 @Test public void interruptionRetainsProtectionAndExcludesGap(){
  StationedUtility u=new StationedUtility("c1","Kabel",true,"20 kV",Collections.singletonList(new StationedUtility.Span(0,20)),Collections.emptyList());
  u=u.withProtection(u.protection.withCounts(2,3)).interrupt(8,12);
  assertEquals(16,u.length(),1e-9);
  assertEquals(32,u.protection.bandMetres(u.length()),1e-9);
  assertEquals(48,u.protection.plateMetres(u.length()),1e-9);
  assertEquals(96,u.protection.platePieces(u.spans));
  assertEquals(12,u.protection.plateArea(u.length()),1e-9);
 }
 @Test public void existingCableNotCountedAsNew(){
  StationedUtility u=new StationedUtility("c1","Kabel",true,"20 kV",Collections.singletonList(new StationedUtility.Span(0,20)),Collections.emptyList()).withStatus(StationedUtility.Status.BESTAND);
  assertEquals(0,u.newInstallationLength(),1e-9);
  assertEquals(0,u.protection.bands);
  assertEquals(0,u.protection.plateRows);
 }
}
