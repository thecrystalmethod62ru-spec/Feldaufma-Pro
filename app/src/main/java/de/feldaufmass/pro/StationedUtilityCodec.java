package de.feldaufmass.pro;

import org.json.*;
import java.util.*;

/** Route-local serialization; missing data in legacy projects means no explicit stationing. */
final class StationedUtilityCodec {
 static final String KEY="stationedUtilitiesV1";
 private StationedUtilityCodec(){}
 static void write(JSONObject route,List<StationedUtility> utilities,double routeLength)throws JSONException{
  validate(utilities,routeLength);
  JSONArray data=new JSONArray();
  for(StationedUtility u:utilities){
   JSONArray spans=new JSONArray(),parts=new JSONArray();
   for(StationedUtility.Span s:u.spans)spans.put(new JSONObject().put("from",s.from).put("to",s.to));
   for(StationedUtility.Connection c:u.connections)parts.put(new JSONObject().put("id",c.id).put("catalogId",c.catalogId).put("name",c.name).put("station",c.station));
   data.put(new JSONObject().put("id",u.id).put("name",u.name).put("group",u.group).put("cable",u.cable).put("spans",spans).put("connections",parts));
  }
  route.put(KEY,data);
 }
 static List<StationedUtility> read(JSONObject route,double routeLength)throws JSONException{
  List<StationedUtility> out=new ArrayList<>();
  if(route.has(KEY)){
   JSONArray data=route.getJSONArray(KEY);
   for(int i=0;i<data.length();i++){
    JSONObject u=data.getJSONObject(i);
    List<StationedUtility.Span> spans=new ArrayList<>();
    List<StationedUtility.Connection> parts=new ArrayList<>();
    JSONArray ss=u.getJSONArray("spans"),cs=u.getJSONArray("connections");
    for(int j=0;j<ss.length();j++){JSONObject s=ss.getJSONObject(j);spans.add(new StationedUtility.Span(s.getDouble("from"),s.getDouble("to")));}
    for(int j=0;j<cs.length();j++){JSONObject c=cs.getJSONObject(j);parts.add(new StationedUtility.Connection(c.getString("id"),c.getString("catalogId"),c.getString("name"),c.getDouble("station")));}
    out.add(new StationedUtility(u.getString("id"),u.getString("name"),u.getBoolean("cable"),u.getString("group"),spans,parts));
   }
  }
  validate(out,routeLength);
  return Collections.unmodifiableList(out);
 }
 static void validate(List<StationedUtility> utilities,double routeLength){
  if(!Double.isFinite(routeLength)||routeLength<0)throw new IllegalArgumentException("Ungültige Trassenlänge");
  Set<String> ids=new HashSet<>();
  for(StationedUtility u:utilities){
   if(!ids.add(u.id))throw new IllegalArgumentException("Doppelte Leitungs-ID");
   for(StationedUtility.Span s:u.spans)if(s.to>routeLength+1e-8)throw new IllegalArgumentException(u.name+": Station außerhalb der Trasse");
  }
 }
}
