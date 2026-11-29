package de.feldaufmass.pro;

import android.app.AlertDialog;
import android.graphics.PointF;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.*;

final class CableDuctMenu {
 interface Save { void save(CableDuct next); }
 static void show(View anchor,PointF point,CableDuct duct,List<StationedUtility> utilities,Save save,Runnable edit,Runnable move,Runnable measure,Runnable delete){
  RadialMenu.show(anchor,point,
   new RadialMenu.Action("↔","Bemaßen",measure),
   new RadialMenu.Action("⇥","Kabel\neinziehen",()->chooseCable(anchor,duct,utilities,save)),
   new RadialMenu.Action("◎","Belegung",()->occupancy(anchor,duct,save)),
   new RadialMenu.Action("×","Löschen",delete==null?null:()->new AlertDialog.Builder(anchor.getContext()).setTitle("Schutzrohr löschen?").setMessage("Kabel bleiben als eigenständige Leitungen erhalten.").setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(d,i)->delete.run()).show()),
   new RadialMenu.Action("↔","Verschieben",move),
   new RadialMenu.Action("✎","Bearbeiten",edit));
 }
 private static void chooseCable(View anchor,CableDuct duct,List<StationedUtility> utilities,Save save){
  List<StationedUtility> cables=new ArrayList<>();
  for(StationedUtility u:utilities)if(u.cable&&u.freeGeometry==null)cables.add(u);
  if(cables.isEmpty()){new AlertDialog.Builder(anchor.getContext()).setMessage("Keine stationierten Kabel vorhanden.").setPositiveButton("OK",null).show();return;}
  String[] labels=new String[cables.size()];for(int i=0;i<labels.length;i++)labels[i]=cables.get(i).name+" · "+cables.get(i).group;
  new AlertDialog.Builder(anchor.getContext()).setTitle("Kabel einziehen").setItems(labels,(d,i)->insert(anchor,duct,cables.get(i),save)).setNegativeButton("Abbrechen",null).show();
 }
 private static void insert(View anchor,CableDuct duct,StationedUtility cable,Save save){
  LinearLayout fields=new LinearLayout(anchor.getContext());fields.setOrientation(1);
  String[] labels={"Kabeldurchmesser (mm)","Beginn (m)","Ende (m)"};
  EditText[] inputs=new EditText[3];
  for(int i=0;i<3;i++){TextView label=new TextView(anchor.getContext());label.setText(labels[i]);fields.addView(label);inputs[i]=new EditText(anchor.getContext());inputs[i].setSingleLine(true);inputs[i].setInputType(8194);fields.addView(inputs[i]);}
  outer:for(StationedUtility.Span a:duct.spans)for(StationedUtility.Span b:cable.spans){double from=Math.max(a.from,b.from),to=Math.min(a.to,b.to);if(to>from){inputs[1].setText(Double.toString(from));inputs[2].setText(Double.toString(to));break outer;}}
  AlertDialog dialog=new AlertDialog.Builder(anchor.getContext()).setTitle(cable.name).setView(fields).setNegativeButton("Abbrechen",null).setPositiveButton("Einziehen",null).create();
  dialog.show();dialog.getButton(-1).setOnClickListener(v->{try{double[] values=new double[3];for(int i=0;i<3;i++)values[i]=Double.parseDouble(inputs[i].getText().toString().trim().replace(',','.'));save.save(duct.insert(cable,values[0]/1000,values[1],values[2]));dialog.dismiss();}catch(Exception ex){inputs[0].setError(ex.getMessage()==null?"Eingaben prüfen":ex.getMessage());}});
 }
 private static void occupancy(View anchor,CableDuct duct,Save save){
  String[] rows=new String[duct.occupancy.size()];
  for(int i=0;i<rows.length;i++){CableDuct.Occupancy o=duct.occupancy.get(i);rows[i]=String.format(Locale.GERMANY,"%s · %.2f – %.2f m · Ø %.0f mm",o.cableId,o.from,o.to,o.diameter*1000);}
  AlertDialog.Builder builder=new AlertDialog.Builder(anchor.getContext()).setTitle("Belegung").setNegativeButton("Schließen",null);
  if(rows.length==0)builder.setMessage("Leerrohr");else builder.setItems(rows,(d,i)->new AlertDialog.Builder(anchor.getContext()).setTitle("Kabel aus Schutzrohr entfernen?").setNegativeButton("Abbrechen",null).setPositiveButton("Entfernen",(a,b)->save.save(duct.removeCable(duct.occupancy.get(i).cableId))).show());
  builder.show();
 }
}
