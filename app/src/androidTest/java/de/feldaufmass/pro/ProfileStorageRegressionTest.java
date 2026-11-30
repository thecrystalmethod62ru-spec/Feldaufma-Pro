package de.feldaufmass.pro;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ProfileStorageRegressionTest {
 @Test public void savesSlopeAndFillOnTwoAndThreeMetreSections() throws Exception {
  Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
  String name="profile-test-"+UUID.randomUUID();
  SharedPreferences prefs=c.getSharedPreferences(name,Context.MODE_PRIVATE);
  try{
   PipeLayoutStore store=new PipeLayoutStore(prefs);
   List<PipeLayout.Pipe> pipes=Collections.singletonList(new PipeLayout.Pipe("DN100",0,.1,.005,.1,0,0,false));
   store.saveSectionWithSlope(0,5,.4,1,pipes,90);
   List<FillLayerOrder.Layer> layers=Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.3,false),new FillLayerOrder.Layer("fill","Verfüllboden",0,true));
   store.saveFillLayers(Collections.singletonMap(0,layers),store.sectionSnapshot());
   store.alignMeasuredBoundaries(new double[]{2,5});
   store.saveSectionWithSlope(0,2,.4,1,pipes,75);
   JSONArray rows=store.sections();
   assertEquals(2,rows.length());
   int second=-1;
   for(int i=0;i<rows.length();i++){
    JSONObject row=rows.getJSONObject(i);
    boolean first=row.getDouble("from")==0;
    assertEquals(first?2:5,row.getDouble("to"),1e-8);
    assertEquals(first?75:90,PipeLayoutStore.slope(row,90),1e-8);
    assertEquals(1,PipeLayoutStore.decode(row.getJSONArray("pipes").toString()).size());
    assertEquals(.3,FillSectionCodec.read(row).get(0).thickness,1e-8);
    if(!first)second=i;
   }
   assertTrue(second>=0);
   String sole=SteppedProfileCodec.read(rows.getJSONObject(second)).soles.get(0).id;
   store.saveSoleFillLayers(Collections.singletonMap(second,Collections.singletonMap(sole,Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.4,false),new FillLayerOrder.Layer("fill","Verfüllboden",0,true)))),rows.toString());
   for(int i=0;i<store.sections().length();i++){
    JSONObject row=store.sections().getJSONObject(i);
    assertEquals(row.getDouble("from")==0?.3:.4,FillSectionCodec.read(row).get(0).thickness,1e-8);
   }
  }finally{c.deleteSharedPreferences(name);}
 }
}
