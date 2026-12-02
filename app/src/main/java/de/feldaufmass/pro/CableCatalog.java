package de.feldaufmass.pro;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Cable designations only; actual outside diameter depends on manufacturer. */
final class CableCatalog {
 static final class Entry {
  final String medium, designation, group;
  final double outerDiameterMm;
  final String manufacturer;
  Entry(String medium,String designation){this(medium,designation,"Glasfaser".equals(medium)?"LWL":"1 kV");}
  Entry(String medium,String designation,String group){this(medium,designation,group,"",Double.NaN);}
  Entry(String medium,String designation,String group,String manufacturer,double outerDiameterMm){this.medium=medium;this.designation=designation;this.group=group;this.manufacturer=manufacturer;this.outerDiameterMm=outerDiameterMm;}
  boolean hasCatalogDiameter(){return Double.isFinite(outerDiameterMm)&&outerDiameterMm>0;}
  String key(){return medium+"|"+designation+(manufacturer.isEmpty()?"":"|"+manufacturer); }
  String label(){return medium+" · "+group+" · "+designation+(hasCatalogDiameter()?" · Ø "+outerDiameterMm+" mm":"");}
 }
 private static final List<Entry> ENTRIES=build();
 private static List<Entry> build(){
  List<Entry> result=new ArrayList<>();
  for(String size:new String[]{"4x16","4x25","4x35","4x50","4x70","4x95","4x120","4x150","4x185","4x240"})
   result.add(new Entry("Stromkabel","NAYY "+size+" mm²"));
  // ELMAT NAYY-J series; manufacturer-specific nominal outside diameters.
  String[] elmatSizes={"4x16","4x25","4x35","4x50","4x70","4x95","4x120","4x150","4x185","4x240"};
  double[] elmatDiameters={24,25,28.1,29.5,35,39,43,46,51,56};
  for(int i=0;i<elmatSizes.length;i++)
   result.add(new Entry("Stromkabel","NAYY-J "+elmatSizes[i]+" mm²","1 kV","ELMAT",elmatDiameters[i]));
  // Nominal approximate outside diameters: Norbert Kordes NYY product table.
  // https://www.norbertkordes.de/de/produkte/starkstromkabel/1kv-kabel/nyy/
  String[] nyySizes={"3x1,5","3x2,5","5x2,5","5x4","5x6","5x10","5x16"};
  double[] nyyDiameters={11.7,12.5,14.3,16.9,18.2,20.7,23.0};
  for(int i=0;i<nyySizes.length;i++)
   result.add(new Entry("Stromkabel","NYY-J "+nyySizes[i]+" mm²","1 kV","",nyyDiameters[i]));
  for(String size:new String[]{"12","24","48","96","144"})
   result.add(new Entry("Glasfaser",size+" Fasern"));
  // Nominal outer diameters, LAPP NA2XS2Y product table and Bayka 4750200.
  result.add(new Entry("Stromkabel","NA2XS2Y 1x150 RM/16 · 6/10 kV","10 kV","Bayka",32));
  result.add(new Entry("Stromkabel","NA2XS2Y 1x240 RM/25 · 6/10 kV","10 kV","LAPP",35));
  result.add(new Entry("Stromkabel","NA2XS2Y 1x300 RM/25 · 6/10 kV","10 kV","Bayka",39));
  result.add(new Entry("Stromkabel","NA2XS2Y 1x150 RM/25 · 12/20 kV","20 kV","LAPP",40));
  result.add(new Entry("Stromkabel","NA2XS2Y 1x150 RM/16 · 12/20 kV","20 kV","Meusel",39));
  result.add(new Entry("Stromkabel","NA2XS2Y 1x240 RM/16 · 12/20 kV","20 kV","Meusel",44));
  // gabocom ground microduct: outer diameter x wall thickness in mm.
  for(int size:new int[]{7,10,12,14,16,20})
   result.add(new Entry("Mikrorohr","Speedpipe Ø "+size+" mm","Speedpipe","",size));
  for(String voltage:new String[]{"10 kV","20 kV","30 kV","110 kV"})
   result.add(new Entry("Stromkabel","Benutzerdefinierter Kabeltyp ("+voltage+")",voltage));
  result.add(new Entry("Telekommunikation","Kupfer-Fernmeldekabel","TK"));
  result.add(new Entry("Mikrorohr","Mikrorohr / Speedpipe","Speedpipe"));
  return Collections.unmodifiableList(result);
 }
 static java.util.List<String> groups(){return java.util.Arrays.asList("1 kV","10 kV","20 kV","30 kV","110 kV","LWL","TK","Speedpipe");}
 List<Entry> search(String group,String query,boolean favoriteOnly){
  String q=query==null?"":query.trim().toLowerCase(java.util.Locale.ROOT);
  List<Entry> out=new ArrayList<>();
  for(Entry e:selectableEntries())if((group==null||group.equals(e.group))&&e.label().toLowerCase(java.util.Locale.ROOT).contains(q)&&(!favoriteOnly||isFavorite(e)))out.add(e);
  return Collections.unmodifiableList(out);
 }
 static List<Entry> entries(){return ENTRIES;}
 // Keep legacy keys readable, but do not offer duplicate unsized NAYY entries.
 static List<Entry> selectableEntries(){
  List<Entry> result=new ArrayList<>();
  for(Entry e:ENTRIES)if(e.hasCatalogDiameter()||!e.designation.startsWith("NAYY "))result.add(e);
  return Collections.unmodifiableList(result);
 }
 private final SharedPreferences preferences;
 CableCatalog(Context context){preferences=context.getSharedPreferences("cable_catalog",Context.MODE_PRIVATE);}
 boolean isFavorite(Entry entry){return preferences.getBoolean(entry.key(),false);}
 void toggleFavorite(Entry entry){preferences.edit().putBoolean(entry.key(),!isFavorite(entry)).apply();}
 List<Entry> favorites(){
  List<Entry> result=new ArrayList<>();
  for(Entry entry:selectableEntries())if(isFavorite(entry))result.add(entry);
  return result;
 }
}
