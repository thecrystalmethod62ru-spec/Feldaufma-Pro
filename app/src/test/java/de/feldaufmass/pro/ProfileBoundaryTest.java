package de.feldaufmass.pro;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProfileBoundaryTest {
 @Test public void splitFiveMetreProfilePreservesBothSections() throws Exception {
  JSONObject profile=new JSONObject().put("from",0).put("to",5).put("width",.4).put("depth",1).put("slopeAngle",75)
   .put("pipes",new JSONArray().put(new JSONObject().put("name","DN100").put("utilityId","pipe-1")))
   .put(FillSectionCodec.KEY,new JSONArray().put(new JSONObject().put("id","fill-1").put("material","Sand")));
  JSONArray original=new JSONArray().put(profile);
  JSONArray result=PipeLayoutStore.splitAtStations(original,new double[]{2,5});
  assertEquals(2,result.length());
  for(int i=0;i<2;i++){
   JSONObject row=result.getJSONObject(i);
   assertEquals(i==0?0:2,row.getDouble("from"),1e-9);
   assertEquals(i==0?2:5,row.getDouble("to"),1e-9);
   assertEquals(.4,row.getDouble("width"),1e-9);
   assertEquals(75,row.getDouble("slopeAngle"),1e-9);
   assertEquals(profile.getJSONArray("pipes").toString(),row.getJSONArray("pipes").toString());
   assertEquals(profile.getJSONArray(FillSectionCodec.KEY).toString(),row.getJSONArray(FillSectionCodec.KEY).toString());
  }
  assertEquals(5,original.getJSONObject(0).getDouble("to"),1e-9);
  assertEquals(result.toString(),PipeLayoutStore.splitAtStations(result,new double[]{2,5}).toString());
 }
 @Test public void remapChangedMeasuredLengthPreservesProfile() throws Exception {
  JSONArray rows=new JSONArray().put(new JSONObject().put("from",0).put("to",2).put("width",.4))
   .put(new JSONObject().put("from",2).put("to",5).put("width",.8));
  JSONArray moved=PipeLayoutStore.remapSections(rows,new double[]{0,2,5},new double[]{0,3,6});
  assertEquals(3,moved.getJSONObject(0).getDouble("to"),1e-9);
  assertEquals(3,moved.getJSONObject(1).getDouble("from"),1e-9);
  assertEquals(6,moved.getJSONObject(1).getDouble("to"),1e-9);
  assertEquals(.8,moved.getJSONObject(1).getDouble("width"),1e-9);
 }
}
