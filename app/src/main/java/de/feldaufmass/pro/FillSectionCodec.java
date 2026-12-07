package de.feldaufmass.pro;

import org.json.*;
import java.util.*;

/** Stores the editable layer template with the section, not a global preference. */
final class FillSectionCodec {
 static final String KEY="fillLayersV1";
 static final String SOLE_KEY="fillLayersBySoleV1";
 private FillSectionCodec(){}
 static List<FillLayerOrder.Layer> readSole(JSONObject row,String soleId)throws JSONException{
  SteppedTrenchGeometry geometry=SteppedProfileCodec.read(row);
  SteppedTrenchGeometry.Sole sole=null;
  for(SteppedTrenchGeometry.Sole candidate:geometry.soles)if(candidate.id.equals(soleId)){sole=candidate;break;}
  if(sole==null)throw new IllegalArgumentException("Grabensohle fehlt");
  JSONObject stored=row.optJSONObject(SOLE_KEY);
  if(stored!=null&&stored.has(soleId))return resolveForSole(row,geometry,sole,read(new JSONObject().put(KEY,stored.getJSONArray(soleId))));
  if(geometry.soles.size()==1)return resolveForSole(row,geometry,sole,read(row));
  return Collections.emptyList();
 }
 /** Standard sand cover starts at 30 cm above bedding and grows to retain
  * at least 15 cm above the highest pipe crown in the corresponding sole.
  */
 static List<FillLayerOrder.Layer> resolveForSole(JSONObject row,SteppedTrenchGeometry geometry,SteppedTrenchGeometry.Sole sole,List<FillLayerOrder.Layer> source)throws JSONException{
  int index=geometry.soles.indexOf(sole);
  double left=-geometry.bottomWidth()/2+geometry.soleStart(index),right=left+sole.width;
  double crown=0;
  // Legacy sections without a pipe list still support earthwork-only layers.
  JSONArray pipes=row.has("pipes")&&!row.isNull("pipes")?row.getJSONArray("pipes"):new JSONArray();
  for(PipeLayout.Pipe pipe:PipeLayoutStore.decode(pipes.toString())){
   boolean belongs=pipe.soleId!=null?sole.id.equals(pipe.soleId):pipe.offset>=left&&(index==geometry.soles.size()-1?pipe.offset<=right:pipe.offset<right);
   if(belongs)crown=Math.max(crown,sole.depth-geometry.maxDepth()+pipe.bedding+pipe.diameter);
  }
  List<FillLayerOrder.Layer> updated=new ArrayList<>();
  double below=0;
  for(FillLayerOrder.Layer layer:source){
   if("sandCoverAuto".equals(layer.id)){
    double h=Math.max(.30,crown>0?crown+.15-below:0);
    layer=new FillLayerOrder.Layer(layer.id,layer.material,h,false);
   }
   updated.add(layer);
   if(!layer.automatic)below+=layer.thickness;
  }
  try{return FillLayerOrder.resolve(updated,sole.depth);}
  catch(IllegalArgumentException ex){throw new IllegalArgumentException("Schichtaufbau passt nicht in die Grabentiefe. Sandabdeckung und übrige Schichten prüfen.",ex);}
 }
 static JSONArray applySoles(JSONArray rows,Map<Integer,Map<String,List<FillLayerOrder.Layer>>> templates)throws JSONException{
  if(templates.isEmpty())throw new IllegalArgumentException("Keine Grabensohlen ausgewählt");
  JSONArray next=new JSONArray(rows.toString());
  for(Map.Entry<Integer,Map<String,List<FillLayerOrder.Layer>>> target:templates.entrySet()){
   int index=target.getKey();
   if(index<0||index>=next.length()||target.getValue().isEmpty())throw new IllegalArgumentException("Abschnitt oder Grabensohle fehlt");
   JSONObject row=next.getJSONObject(index);
   SteppedTrenchGeometry geometry=SteppedProfileCodec.read(row);
   JSONObject stored=row.optJSONObject(SOLE_KEY);
   if(stored==null)stored=new JSONObject();
   for(Map.Entry<String,List<FillLayerOrder.Layer>> entry:target.getValue().entrySet()){
    SteppedTrenchGeometry.Sole sole=null;
    for(SteppedTrenchGeometry.Sole candidate:geometry.soles)if(candidate.id.equals(entry.getKey())){sole=candidate;break;}
    if(sole==null)throw new IllegalArgumentException("Grabensohle fehlt: "+entry.getKey());
    List<FillLayerOrder.Layer> resolved=resolveForSole(row,geometry,sole,entry.getValue());
    stored.put(sole.id,encode(resolved));
    if(geometry.soles.size()==1)row.put(KEY,encode(resolved));
   }
   row.put(SOLE_KEY,stored);
  }
  return next;
 }
 /** Re-resolve saved stacks against the new geometry before committing it.
  * Fixed layer thicknesses are never silently reduced.
  */
 static void reconcileGeometry(JSONObject row)throws JSONException{
  SteppedTrenchGeometry geometry=SteppedProfileCodec.read(row);
  JSONObject stored=row.optJSONObject(SOLE_KEY);
  if(stored!=null){
   JSONObject next=new JSONObject();
   for(SteppedTrenchGeometry.Sole sole:geometry.soles){
    // A legacy single-sole stack may coexist with a partially migrated map.
    if(!stored.has(sole.id)&&!(geometry.soles.size()==1&&row.has(KEY)))continue;
    List<FillLayerOrder.Layer> layers=readSole(row,sole.id);
    next.put(sole.id,encode(layers));
   }
   row.put(SOLE_KEY,next);
   if(geometry.soles.size()==1&&next.has(geometry.soles.get(0).id))row.put(KEY,next.getJSONArray(geometry.soles.get(0).id));
   else row.remove(KEY);
  }else if(row.has(KEY)){
   if(geometry.soles.size()!=1)throw new IllegalArgumentException("Schichtaufbau vor Änderung der Sohlenanzahl zuordnen.");
   SteppedTrenchGeometry.Sole sole=geometry.soles.get(0);
   JSONArray encoded=encode(resolveForSole(row,geometry,sole,read(row)));
   row.put(KEY,encoded);
   row.put(SOLE_KEY,new JSONObject().put(sole.id,encoded));
  }
 }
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
   SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
   List<FillLayerOrder.Layer> resolved=resolveForSole(row,g,g.soles.get(0),e.getValue());
   JSONArray encoded=encode(resolved);
   row.put(KEY,encoded);
   JSONObject stored=row.optJSONObject(SOLE_KEY);
   if(stored==null)stored=new JSONObject();
   stored.put(g.soles.get(0).id,encoded);
   row.put(SOLE_KEY,stored);
  }
  return next;
 }
}
