package de.feldaufmass.pro;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** Generic accessory categories, not a manufacturer's compatibility approval. */
final class CableConnectionCatalog {
 static final class Entry {
  final String group,name,id;
  final boolean custom;
  Entry(String group,String name,String id,boolean custom){this.group=group;this.name=name;this.id=id;this.custom=custom;}
 }
 private static final Map<String,List<String>> BUILTIN;
 static {
  Map<String,List<String>> m=new LinkedHashMap<>();
  m.put("1 kV",Arrays.asList("Verbindungsmuffe","Abzweigmuffe","Übergangsmuffe","Reparaturmuffe","Endkappe"));
  for(String voltage:Arrays.asList("10 kV","20 kV","30 kV"))
   m.put(voltage,Arrays.asList("Verbindungsmuffe","Übergangsmuffe","Reparaturmuffe","Innenraum-Endverschluss","Freiluft-Endverschluss","Steckanschluss"));
  m.put("110 kV",Arrays.asList("Verbindungsmuffe","Crossbonding-Muffe","Endverschluss"));
  m.put("LWL",Arrays.asList("Durchgangsmuffe","Haubenmuffe","Abzweigmuffe","Spleißkassette"));
  m.put("TK",Arrays.asList("Verbindungsmuffe","Abzweigmuffe","Kabelabschluss"));
  m.put("Speedpipe",Arrays.asList("Doppelsteckmuffe","Endstopfen","Reduzierverbinder","Abzweigverbinder"));
  BUILTIN=Collections.unmodifiableMap(m);
 }
 private final SharedPreferences prefs;
 CableConnectionCatalog(Context context){prefs=context.getSharedPreferences("cable_connection_catalog_v1",Context.MODE_PRIVATE);}
 List<Entry> entries() throws JSONException {
  List<Entry> out=new ArrayList<>();
  for(Map.Entry<String,List<String>> group:BUILTIN.entrySet())
   for(String name:group.getValue())out.add(new Entry(group.getKey(),name,"builtin:"+group.getKey()+"|"+name,false));
  JSONArray custom=new JSONArray(prefs.getString("custom","[]"));
  for(int i=0;i<custom.length();i++){
   JSONObject row=custom.getJSONObject(i);
   out.add(new Entry(row.getString("group"),row.getString("name"),row.getString("id"),true));
  }
  return Collections.unmodifiableList(out);
 }
 Set<String> groups() throws JSONException {
  Set<String> groups=new LinkedHashSet<>(BUILTIN.keySet());
  for(Entry entry:entries())groups.add(entry.group);
  return Collections.unmodifiableSet(groups);
 }
 boolean isFavorite(Entry entry){return prefs.getBoolean("favorite:"+entry.id,false);}
 void toggleFavorite(Entry entry){prefs.edit().putBoolean("favorite:"+entry.id,!isFavorite(entry)).apply();}
 List<Entry> search(String group,String query,boolean favoritesOnly)throws JSONException{
  String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);
  List<Entry> out=new ArrayList<>();
  for(Entry entry:entries())if((group==null||group.equals(entry.group))&&entry.name.toLowerCase(Locale.ROOT).contains(q)&&(!favoritesOnly||isFavorite(entry)))out.add(entry);
  return Collections.unmodifiableList(out);
 }
 Entry addCustom(String group,String name)throws JSONException{
  if(group==null||name==null||group.trim().isEmpty()||name.trim().isEmpty())throw new IllegalArgumentException("Kategorie und Bezeichnung erforderlich");
  group=group.trim();name=name.trim();
  for(Entry e:entries())if(e.group.equalsIgnoreCase(group)&&e.name.equalsIgnoreCase(name))throw new IllegalArgumentException("Verbindung bereits vorhanden");
  String id="custom:"+UUID.randomUUID();
  JSONArray rows=new JSONArray(prefs.getString("custom","[]"));
  rows.put(new JSONObject().put("group",group).put("name",name).put("id",id));
  if(!prefs.edit().putString("custom",rows.toString()).commit())throw new IllegalStateException("Speichern fehlgeschlagen");
  return new Entry(group,name,id,true);
 }
}
