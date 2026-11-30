package de.feldaufmass.pro;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.*;
import org.json.*;
import java.util.*;

final class FillFavoritesDialog {
 private static final String KEY="favorites";
 private static final String[] GROUPS={"Asphalt","Pflaster","Grünfläche","Sonstige"};
 static void show(Context c,SharedPreferences prefs,RouteSketch route,double[] range,Runnable refresh,Runnable edit,PipeLayoutStore store){
  try{
   JSONArray rows=store.sections();int found=-1;
   for(int i=0;i<rows.length();i++){JSONObject p=rows.getJSONObject(i);if(Math.abs(p.getDouble("from")-range[0])<.001&&Math.abs(p.getDouble("to")-range[1])<.001){found=i;break;}}
   if(found<0){new AlertDialog.Builder(c).setTitle("Favoriten").setMessage("Zuerst Grabenverfüllung einstellen.").setPositiveButton("Grabenverfüllung",(d,w)->edit.run()).setNegativeButton("Abbrechen",null).show();return;}
   final int index=found;JSONObject row=rows.getJSONObject(index);SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
   String[] names=new String[g.soles.size()];for(int i=0;i<names.length;i++)names[i]="Grabensohle "+(i+1);
   if(names.length==1)groups(c,prefs,route,range,refresh,edit,store,0);
   else new AlertDialog.Builder(c).setTitle("Favoriten · Grabensohle").setItems(names,(d,w)->groups(c,prefs,route,range,refresh,edit,store,w)).show();
  }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 private static void groups(Context c,SharedPreferences p,RouteSketch route,double[] range,Runnable refresh,Runnable edit,PipeLayoutStore store,int sole){
  new AlertDialog.Builder(c).setTitle("Favoriten · Verfüllung").setItems(GROUPS,(d,w)->group(c,p,route,range,refresh,edit,store,sole,GROUPS[w])).setNegativeButton("Schließen",null).show();
 }
 private static void group(Context c,SharedPreferences p,RouteSketch route,double[] range,Runnable refresh,Runnable edit,PipeLayoutStore store,int sole,String group){
  try{
   JSONArray all=new JSONArray(p.getString(KEY,"[]"));List<Integer> ids=new ArrayList<>();List<String> labels=new ArrayList<>();
   for(int i=0;i<all.length();i++){JSONObject f=all.getJSONObject(i);if(group.equals(f.optString("group"))){ids.add(i);labels.add(f.getString("name"));}}
   labels.add("+ Aktuellen Aufbau speichern");
   new AlertDialog.Builder(c).setTitle(group+" · Favoriten").setItems(labels.toArray(new String[0]),(d,w)->{
    if(w==ids.size()){EditText name=new EditText(c);name.setSingleLine(true);name.setHint("Name");
     new AlertDialog.Builder(c).setTitle("Favorit speichern").setView(name).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(a,b)->{
      try{JSONArray rows=store.sections();int i=locate(rows,range);JSONObject row=rows.getJSONObject(i);SteppedTrenchGeometry g=SteppedProfileCodec.read(row);List<FillLayerOrder.Layer> layers=FillSectionCodec.readSole(row,g.soles.get(sole).id);if(layers.isEmpty())throw new IllegalArgumentException("Grabenverfüllung zuerst einstellen.");
       String n=name.getText().toString().trim();if(n.isEmpty())throw new IllegalArgumentException("Name fehlt");
       JSONArray next=new JSONArray(p.getString(KEY,"[]"));next.put(new JSONObject().put("name",n).put("group",group).put(FillSectionCodec.KEY,FillSectionCodec.encode(layers)));if(!p.edit().putString(KEY,next.toString()).commit())throw new IllegalStateException("Speichern fehlgeschlagen");group(c,p,route,range,refresh,edit,store,sole,group);
      }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
     }).show();return;}
    int id=ids.get(w);try{JSONObject f=all.getJSONObject(id);
     new AlertDialog.Builder(c).setTitle(f.getString("name")).setItems(new String[]{"Übernehmen","Umbenennen","Kopieren","Löschen"},(a,b)->{
      try{if(b==0){JSONArray rows=store.sections();int i=locate(rows,range);JSONObject row=rows.getJSONObject(i);SteppedTrenchGeometry g=SteppedProfileCodec.read(row);List<FillLayerOrder.Layer> layers=FillSectionCodec.read(f);List<FillLayerOrder.Layer> adjusted=new ArrayList<>();for(FillLayerOrder.Layer l:layers)adjusted.add(new FillLayerOrder.Layer(l.id,l.material,l.thickness,"fill".equals(l.id)||l.automatic));store.saveSoleFillLayers(Collections.singletonMap(i,Collections.singletonMap(g.soles.get(sole).id,adjusted)),rows.toString());refresh.run();}
       else if(b==3){new AlertDialog.Builder(c).setTitle("Favorit löschen?").setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(x,y)->{all.remove(id);p.edit().putString(KEY,all.toString()).apply();group(c,p,route,range,refresh,edit,store,sole,group);}).show();}
       else {EditText n=new EditText(c);n.setText(f.getString("name")+(b==2?" – Kopie":""));new AlertDialog.Builder(c).setTitle("Name").setView(n).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(x,y)->{try{String value=n.getText().toString().trim();if(value.isEmpty())return;if(b==2)all.put(new JSONObject(f.toString()).put("name",value));else f.put("name",value);p.edit().putString(KEY,all.toString()).apply();group(c,p,route,range,refresh,edit,store,sole,group);}catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}}).show();}
      }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
     }).show();
    }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
   }).setNegativeButton("Zurück",(d,w)->groups(c,p,route,range,refresh,edit,store,sole)).show();
  }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 private static int locate(JSONArray rows,double[] range)throws JSONException{
  for(int i=0;i<rows.length();i++){JSONObject r=rows.getJSONObject(i);if(Math.abs(r.getDouble("from")-range[0])<.001&&Math.abs(r.getDouble("to")-range[1])<.001)return i;}throw new IllegalArgumentException("Abschnitt fehlt");
 }
}
