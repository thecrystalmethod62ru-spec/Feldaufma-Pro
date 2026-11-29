package de.feldaufmass.pro;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import java.util.*;

final class CableConnectionDialog {
 interface Selection { void selected(CableConnectionCatalog.Entry entry); }
 private static final int BG=0xff000000,FG=0xffe6f0f1,ACCENT=0xff28d5c7;
 private final Context context;
 private final CableConnectionCatalog catalog;
 private final Selection selection;
 CableConnectionDialog(Context context,Selection selection){
  this.context=context;this.selection=selection;catalog=new CableConnectionCatalog(context);
 }
 private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
 private LinearLayout panel(){LinearLayout l=new LinearLayout(context);l.setOrientation(1);l.setBackgroundColor(BG);l.setPadding(dp(12),dp(8),dp(12),dp(8));return l;}
 private TextView label(String name,int color){TextView t=new TextView(context);t.setText(name);t.setTextColor(color);t.setTextSize(15);t.setPadding(dp(8),dp(12),dp(8),dp(12));return t;}
 private EditText field(String hint){EditText e=new EditText(context);e.setSingleLine(true);e.setTextColor(FG);e.setHintTextColor(0xff829695);e.setHint(hint);return e;}
 private void show(AlertDialog d){d.show();if(d.getWindow()!=null)d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));for(int button:new int[]{-1,-2,-3})if(d.getButton(button)!=null)d.getButton(button).setTextColor(ACCENT);}
 private void error(Exception e){new AlertDialog.Builder(context).setTitle("Kabelverbindungen").setMessage(e.getMessage()==null?"Katalog konnte nicht geladen werden.":e.getMessage()).setPositiveButton("OK",null).show();}
 void open(String preferredGroup){
  try{
   if(preferredGroup!=null&&catalog.groups().contains(preferredGroup)){entries(preferredGroup);return;}
   LinearLayout body=panel();body.addView(label("Kabelverbindungen · Kategorie",ACCENT));
   ScrollView scroll=new ScrollView(context);LinearLayout rows=panel();scroll.addView(rows);body.addView(scroll,new LinearLayout.LayoutParams(-1,dp(360)));
   AlertDialog d=new AlertDialog.Builder(context).setView(body).setNegativeButton("Schließen",null).create();
   for(String group:catalog.groups()){TextView row=label(group+"  ›",FG);rows.addView(row);row.setOnClickListener(v->{d.dismiss();entries(group);});}
   TextView add=label("+ Eigene Kategorie / Verbindung",ACCENT);rows.addView(add);add.setOnClickListener(v->custom(null,()->{d.dismiss();open(null);}));
   show(d);
  }catch(Exception e){error(e);}
 }
 private void entries(String group){
  LinearLayout body=panel();body.addView(label(group+" · Muffen / Verbindungen",ACCENT));
  EditText search=field("Verbindung suchen…");body.addView(search);
  CheckBox favorites=new CheckBox(context);favorites.setText("Nur Favoriten");favorites.setTextColor(FG);body.addView(favorites);
  ScrollView scroll=new ScrollView(context);LinearLayout rows=panel();scroll.addView(rows);body.addView(scroll,new LinearLayout.LayoutParams(-1,dp(300)));
  TextView info=label("Bauart und Herstellerfreigabe separat prüfen.",0xff829695);body.addView(info);
  AlertDialog d=new AlertDialog.Builder(context).setView(body).setNegativeButton("Zurück",null).setNeutralButton("Eigene Verbindung",null).create();
  Runnable refresh=()->{
   try{
    rows.removeAllViews();
    List<CableConnectionCatalog.Entry> list=catalog.search(group,search.getText().toString(),favorites.isChecked());
    if(list.isEmpty())rows.addView(label("Keine passenden Verbindungen",FG));
    for(CableConnectionCatalog.Entry e:list){
     LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
     TextView title=label(e.name,FG);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
     title.setOnClickListener(v->{selection.selected(e);d.dismiss();});
     TextView star=label(catalog.isFavorite(e)?"★":"☆",ACCENT);star.setContentDescription("Favorit: "+e.name);row.addView(star);star.setOnClickListener(v->{catalog.toggleFavorite(e);refreshRows(rows,star,e,favorites.isChecked());});
     rows.addView(row);
     android.view.View line=new android.view.View(context);line.setBackgroundColor(0xff294342);rows.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));
    }
   }catch(Exception e){error(e);}
  };
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){refresh.run();}public void afterTextChanged(Editable e){}});
  favorites.setOnCheckedChangeListener((b,checked)->refresh.run());
  show(d);refresh.run();
  d.getButton(-2).setOnClickListener(v->{d.dismiss();open(null);});
  d.getButton(-3).setOnClickListener(v->custom(group,refresh));
 }
 private void refreshRows(LinearLayout rows,TextView star,CableConnectionCatalog.Entry e,boolean filtered){
  star.setText(catalog.isFavorite(e)?"★":"☆");
  if(filtered&&!catalog.isFavorite(e)){android.view.View row=(android.view.View)star.getParent();int index=rows.indexOfChild(row);if(index>=0){rows.removeViewAt(index);if(index<rows.getChildCount())rows.removeViewAt(index);}}
 }
 private void custom(String group,Runnable done){
  LinearLayout body=panel();EditText category=field("Kategorie / Spannungsebene"),name=field("Bezeichnung");
  if(group!=null){category.setText(group);category.setEnabled(false);}body.addView(category);body.addView(name);
  AlertDialog d=new AlertDialog.Builder(context).setTitle("Eigene Verbindung").setView(body).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
  show(d);d.getButton(-1).setOnClickListener(v->{try{catalog.addCustom(category.getText().toString(),name.getText().toString());d.dismiss();done.run();}catch(Exception e){name.setError(e.getMessage());}});
 }
}
