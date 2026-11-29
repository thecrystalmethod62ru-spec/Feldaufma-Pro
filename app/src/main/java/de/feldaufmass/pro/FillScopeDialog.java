package de.feldaufmass.pro;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.content.res.ColorStateList;
import android.widget.*;
import android.view.View;
import java.util.*;

/** Scope selector. The caller must validate and persist the entire batch atomically. */
final class FillScopeDialog {
 interface Apply { void apply(FillApplyScope.Scope scope, Set<String> selected); }
 private FillScopeDialog(){}
 static void show(Context context,String current,Map<String,String> sections,Apply apply){
  if(current==null||!sections.containsKey(current)||apply==null)
   throw new IllegalArgumentException("Aktueller Abschnitt fehlt");
  int pad=(int)(16*context.getResources().getDisplayMetrics().density+.5f);
  LinearLayout body=new LinearLayout(context);body.setOrientation(LinearLayout.VERTICAL);
  body.setPadding(pad,pad,pad,pad);body.setBackgroundColor(Color.BLACK);
  RadioGroup group=new RadioGroup(context);group.setOrientation(RadioGroup.VERTICAL);
  String[] labels={"Nur aktueller Abschnitt ("+sections.get(current)+")","Gesamte Trasse","Ausgewählte Abschnitte"};
  FillApplyScope.Scope[] scopes=FillApplyScope.Scope.values();
  int[] ids=new int[3];
  ColorStateList tint=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xff28d5c7,0xff819493});
  for(int i=0;i<3;i++){
   RadioButton row=new RadioButton(context);ids[i]=View.generateViewId();row.setId(ids[i]);
   row.setText(labels[i]);row.setTextColor(Color.WHITE);row.setButtonTintList(tint);group.addView(row);
  }
  body.addView(group);
  LinearLayout choices=new LinearLayout(context);choices.setOrientation(LinearLayout.VERTICAL);
  Map<String,CheckBox> boxes=new LinkedHashMap<>();
  for(Map.Entry<String,String> entry:sections.entrySet()){
   CheckBox check=new CheckBox(context);check.setText(entry.getValue());check.setTextColor(Color.WHITE);
   check.setButtonTintList(tint);check.setChecked(entry.getKey().equals(current));choices.addView(check);boxes.put(entry.getKey(),check);
  }
  body.addView(choices);choices.setVisibility(View.GONE);group.check(ids[0]);
  group.setOnCheckedChangeListener((g,id)->choices.setVisibility(id==ids[2]?View.VISIBLE:View.GONE));
  ScrollView scroll=new ScrollView(context);scroll.addView(body);
  AlertDialog dialog=new AlertDialog.Builder(context).setTitle("Grabenverfüllung übernehmen")
   .setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
  dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
   int index=group.getCheckedRadioButtonId()==ids[1]?1:group.getCheckedRadioButtonId()==ids[2]?2:0;
   Set<String> selected=new LinkedHashSet<>();
   if(index==0)selected.add(current);else if(index==1)selected.addAll(sections.keySet());
   else for(Map.Entry<String,CheckBox> entry:boxes.entrySet())if(entry.getValue().isChecked())selected.add(entry.getKey());
   if(selected.isEmpty()){Toast.makeText(context,"Bitte Abschnitte auswählen.",Toast.LENGTH_SHORT).show();return;}
   try{apply.apply(scopes[index],Collections.unmodifiableSet(selected));dialog.dismiss();}
   catch(IllegalArgumentException|IllegalStateException ex){new AlertDialog.Builder(context).setTitle("Schichtaufbau prüfen").setMessage(ex.getMessage()).setPositiveButton("OK",null).show();}
  }));
  dialog.show();
 }
}
