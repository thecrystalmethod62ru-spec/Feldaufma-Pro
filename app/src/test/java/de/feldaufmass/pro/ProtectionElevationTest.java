package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;

public class ProtectionElevationTest {
 @Test public void raisesAboveCrossingPipe(){
  PipeLayout.Pipe owner=new PipeLayout.Pipe("Kabel",0,.05,.005,.1);
  PipeLayout.Pipe obstacle=new PipeLayout.Pipe("Rohr",0,.2,.01,.3);
  assertEquals(.6,ProtectionElevation.raise(0,.25,.35,.05,.1,Arrays.asList(owner,obstacle),owner),1e-9);
 }
 @Test public void clearsStackedObstructions(){
  PipeLayout.Pipe first=new PipeLayout.Pipe("Rohr 1",0,.2,.01,.3);
  PipeLayout.Pipe second=new PipeLayout.Pipe("Rohr 2",0,.2,.01,.55);
  assertEquals(.85,ProtectionElevation.raise(0,.25,.35,.05,.1,Arrays.asList(second,first),null),1e-9);
 }
 @Test public void ignoresLaterallySeparatePipe(){
  PipeLayout.Pipe other=new PipeLayout.Pipe("Rohr",.5,.2,.01,.3);
  assertEquals(.35,ProtectionElevation.raise(0,.25,.35,.05,.1,Collections.singletonList(other),null),1e-9);
 }
 @Test public void unchangedWithoutObstacles(){
  assertEquals(.35,ProtectionElevation.raise(0,.25,.35,0,.1,Collections.emptyList(),null),1e-9);
 }
}
