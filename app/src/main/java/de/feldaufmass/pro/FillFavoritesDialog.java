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
   if(found<0){CadPanels.showAlert(new AlertDialog.Builder(c).setTitle("Favoriten").setMessage("Zuerst Grabenverfüllung einstellen.").setPositiveButton("Grabenverfüllung",(d,w)->edit.run()).setNegativeButton("Abbrechen",null));return;}
   final int index=found;JSONObject row=rows.getJSONObject(index);SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
   String[] names=new String[g.soles.size()];for(int i=0;i<names.length;i++)names[i]="Grabensohle "+(i+1);
   if(names.length==1)groups(c,prefs,route,range,refresh,edit,store,0,g.soles.get(0).id);
   else CadPanels.showAlert(new AlertDialog.Builder(c).setTitle("Favoriten · Grabensohle").setItems(names,(d,w)->groups(c,prefs,route,range,refresh,edit,store,w,g.soles.get(w).id)));
  }catch(Exception e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 private static void groups(Context c,SharedPreferences p,RouteSketch route,double[] range,Runnable refresh,Runnable edit,PipeLayoutStore store,int sole,String soleId){
  LinearLayout body=new LinearLayout(c);body.setOrientation(1);body.setBackgroundColor(android.graphics.Color.TRANSPARENT);
  int pad=Math.round(12*c.getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
  ScrollView scroll=new ScrollView(c);scroll.addView(body);
  Set<String> expanded=new LinkedHashSet<>();boolean[] rootOpen={true};
  AlertDialog dialog=new AlertDialog.Builder(c).setTitle("Favoriten · Grabensohle "+(sole+1)).setView(scroll).setNegativeButton("Schließen",null).create();
  Runnable[] render=new Runnable[1];
  render[0]=()->{
   body.removeAllViews();
   try{
    JSONArray all=new JSONArray(p.getString(KEY,"[]"));
    Button root=button(c,(rootOpen[0]?"⌄  ":"›  ")+"Verfüllung  ("+all.length()+")");body.addView(root);root.setOnClickListener(v->{rootOpen[0]=!rootOpen[0];render[0].run();});
    if(!rootOpen[0])return;
    for(String group:GROUPS){
     List<Integer> ids=new ArrayList<>();for(int i=0;i<all.length();i++)if(group.equals(all.getJSONObject(i).optString("group")))ids.add(i);
     Button heading=button(c,(expanded.contains(group)?"⌄  ":"›  ")+group+"  ("+ids.size()+")");heading.setPadding(pad*2,0,pad,0);body.addView(heading);CadPanels.divider(body);
     heading.setOnClickListener(v->{if(!expanded.add(group))expanded.remove(group);render[0].run();});
     if(!expanded.contains(group))continue;
     for(int id:ids){
      JSONObject f=all.getJSONObject(id);
      LinearLayout line=new LinearLayout(c);line.setGravity(android.view.Gravity.CENTER_VERTICAL);line.setPadding(pad*2,0,0,0);
      Button item=button(c,"☆  "+f.getString("name"));line.addView(item,new LinearLayout.LayoutParams(0,-2,1));
      Button menu=button(c,"⋮");menu.setContentDescription("Favorit verwalten");line.addView(menu,new LinearLayout.LayoutParams(pad*4,-2));body.addView(line);CadPanels.divider(body);
      item.setOnClickListener(v->CadPanels.showAlert(new AlertDialog.Builder(c).setTitle(item.getText()).setMessage("Schichtaufbau für die ausgewählte Grabensohle übernehmen?").setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(d,w)->{
       try{JSONArray rows=store.sections();int i=locate(rows,range);List<FillLayerOrder.Layer> adjusted=new ArrayList<>();for(FillLayerOrder.Layer l:FillSectionCodec.read(f))adjusted.add(new FillLayerOrder.Layer(l.id,l.material,l.thickness,"fill".equals(l.id)||l.automatic));store.saveSoleFillLayers(Collections.singletonMap(i,Collections.singletonMap(soleId,adjusted)),rows.toString());refresh.run();dialog.dismiss();}catch(Exception e){error(c,e);}
      })));
      menu.setOnClickListener(v->CadPanels.choose(menu,item.getText().toString(),new String[]{"Umbenennen","Kopieren","Nach oben","Nach unten","Löschen"},false,false,w->{
       try{
        if(w==0||w==1){EditText n=new EditText(c);n.setText(f.getString("name")+(w==1?" – Kopie":""));CadPanels.showAlert(new AlertDialog.Builder(c).setTitle("Name").setView(n).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(x,y)->{try{String value=n.getText().toString().trim();if(value.isEmpty())return;if(w==1)all.put(new JSONObject(f.toString()).put("name",value));else f.put("name",value);persist(p,all);render[0].run();}catch(Exception e){error(c,e);}}));}
        else if(w==4)CadPanels.showAlert(new AlertDialog.Builder(c).setTitle("Favorit löschen?").setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(x,y)->{try{all.remove(id);persist(p,all);render[0].run();}catch(Exception e){error(c,e);}}));
        else {int pos=ids.indexOf(id),target=pos+(w==2?-1:1);if(target>=0&&target<ids.size()){int other=ids.get(target);Object tmp=all.get(other);all.put(other,f);all.put(id,tmp);persist(p,all);render[0].run();}}
       }catch(Exception e){error(c,e);}
      }));
     }
     Button add=button(c,"+  Aktuellen Aufbau speichern");add.setPadding(pad*3,0,pad,0);body.addView(add);
     add.setOnClickListener(v->{EditText name=new EditText(c);name.setSingleLine(true);name.setHint("Name");CadPanels.showAlert(new AlertDialog.Builder(c).setTitle(group+" · Favorit speichern").setView(name).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(d,w)->{
      try{JSONArray rows=store.sections();JSONObject row=rows.getJSONObject(locate(rows,range));List<FillLayerOrder.Layer> layers=FillSectionCodec.readSole(row,soleId);if(layers.isEmpty())throw new IllegalArgumentException("Grabenverfüllung zuerst einstellen.");String n=name.getText().toString().trim();if(n.isEmpty())throw new IllegalArgumentException("Name fehlt");all.put(new JSONObject().put("name",n).put("group",group).put(FillSectionCodec.KEY,FillSectionCodec.encode(layers)));persist(p,all);render[0].run();}catch(Exception e){error(c,e);}
     }));});
    }
   }catch(Exception e){error(c,e);}
  };
  render[0].run();dialog.show();CadPanels.styleAlert(dialog);android.view.Window window=dialog.getWindow();if(window!=null){window.setGravity(android.view.Gravity.RIGHT|android.view.Gravity.CENTER_VERTICAL);window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setLayout(Math.min(CadPanels.dp(c,320),Math.round(c.getResources().getDisplayMetrics().widthPixels*.68f)),Math.round(c.getResources().getDisplayMetrics().heightPixels*.72f));}
 }
 private static Button button(Context c,String label){Button b=new Button(c);b.setText(label);CadPanels.frameless(b);b.setTextColor(0xff28d5c7);b.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.LEFT);return b;}
 private static void persist(SharedPreferences p,JSONArray all){if(!p.edit().putString(KEY,all.toString()).commit())throw new IllegalStateException("Speichern fehlgeschlagen");}
 private static void error(Context c,Exception e){Toast.makeText(c,String.valueOf(e.getMessage()),Toast.LENGTH_LONG).show();}
 private static int locate(JSONArray rows,double[] range)throws JSONException{
  for(int i=0;i<rows.length();i++){JSONObject r=rows.getJSONObject(i);if(Math.abs(r.getDouble("from")-range[0])<.001&&Math.abs(r.getDouble("to")-range[1])<.001)return i;}throw new IllegalArgumentException("Abschnitt fehlt");
 }
}
