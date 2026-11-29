package de.feldaufmass.pro;

import org.json.*;
import java.util.*;

/** Stores the editable layer template with the section, not a global preference. */
final class FillSectionCodec {
 static final String KEY="fillLayersV1";
 private FillSectionCodec(){}
 static JSONArray encode(List<FillLayerOrder.Layer> layers)throws JSONException{
  JSONArray out=new JSONArray();
  for(FillLayerOrder.Layer l:layers)out.put(new JSONObject().put("id",l.id).put("material",l.material).put("thickness",l.thickness).put("automatic",l.automatic));
  return out;
 }
 static List<FillLayerOrder.Layer> read(JSONObject row)throws JSONException{
  JSONArray a=row.optJSONArray(KEY);
  List<FillLayerOrder.Layer> out=new ArrayList<>();
  if(a!=null)for(int i=0;i<a.length();i++){
   JSONObject l=a.getJSONObject(i);
   out.add(new FillLayerOrder.Layer(l.getString("id"),l.getString("material"),l.getDouble("thickness"),l.getBoolean("automatic")));
  }
  return Collections.unmodifiableList(out);
 }
 /** Validate all target rows before returning a new array; never mutate the original. */
 static JSONArray apply(JSONArray rows,Map<Integer,List<FillLayerOrder.Layer>> templates)throws JSONException{
  if(templates.isEmpty())throw new IllegalArgumentException("Keine Abschnitte ausgewählt");
  JSONArray next=new JSONArray(rows.toString());
  for(Map.Entry<Integer,List<FillLayerOrder.Layer>> e:templates.entrySet()){
   int i=e.getKey();
   if(i<0||i>=next.length())throw new IllegalArgumentException("Abschnitt fehlt");
   JSONObject row=next.getJSONObject(i);
   if(row.has(SteppedProfileCodec.KEY)&&SteppedProfileCodec.read(row).soles.size()>1)
    throw new IllegalArgumentException("Mehrere Grabensohlen: Schichtaufbau je Sohle erforderlich");
   List<FillLayerOrder.Layer> resolved=FillLayerOrder.resolve(e.getValue(),row.getDouble("depth"));
   row.put(KEY,encode(resolved));
  }
  return next;
 }
}
