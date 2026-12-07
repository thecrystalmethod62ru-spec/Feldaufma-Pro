package de.feldaufmass.pro;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.widget.*;
import java.util.*;

final class FillEditorDialog {
 interface Save { void save(List<FillLayerOrder.Layer> layers); }
 private FillEditorDialog(){}
 static void showMaterial(Context context,List<FillLayerOrder.Layer> initial,SteppedTrenchGeometry geometry,int soleIndex,double length,String material,Save save){
  SteppedTrenchGeometry.Sole sole=geometry.soles.get(soleIndex);
  List<FillLayerOrder.Layer> rows=new ArrayList<>(initial);
  int found=-1;for(int i=rows.size()-1;i>=0;i--)if(rows.get(i).material.equals(material)){found=i;break;}
  if(found<0){show(context,initial,sole.depth,save);return;}
  final int index=found;FillLayerOrder.Layer original=rows.get(index);
  LinearLayout body=new LinearLayout(context);body.setOrientation(1);body.setBackgroundColor(Color.TRANSPARENT);
  float density=context.getResources().getDisplayMetrics().density;int pad=Math.round(16*density);body.setPadding(pad,pad,pad,pad);
  TextView title=new TextView(context);title.setTextColor(0xff28d5c7);title.setText("Grabensohle "+(soleIndex+1)+" · "+original.material);body.addView(title);
  ArrayList<String> catalog=new ArrayList<>(Arrays.asList("Sand","Sandbettung","Kies","Schotter","Verfüllboden","Flüssigboden","Recyclingmaterial","Frostschutzmaterial"));
  if(!catalog.contains(original.material))catalog.add(0,original.material);
  final String[] chosenMaterial={original.material};
  Button picker=new Button(context);CadPanels.frameless(picker);picker.setText(original.material+"  ›");body.addView(picker);
  final Runnable[] materialChanged={()->{}};
  picker.setOnClickListener(v->CadPanels.choose(picker,"Material auswählen",catalog.toArray(new String[0]),false,true,i->{chosenMaterial[0]=catalog.get(i);picker.setText(chosenMaterial[0]+"  ›");materialChanged[0].run();}));
  TextView label=new TextView(context);label.setTextColor(Color.WHITE);label.setText("Schichtdicke (cm)");body.addView(label);
  LinearLayout controls=new LinearLayout(context);body.addView(controls);
  Button minus=new Button(context),plus=new Button(context);CadPanels.frameless(minus);CadPanels.frameless(plus);minus.setText("−");plus.setText("+");
  EditText input=new EditText(context);input.setSingleLine(true);input.setTextColor(Color.WHITE);input.setInputType(8194);input.setText(String.format(Locale.GERMANY,"%.2f",original.thickness*100));
  controls.addView(minus,new LinearLayout.LayoutParams(Math.round(48*density),-2));controls.addView(input,new LinearLayout.LayoutParams(0,-2,1));controls.addView(plus,new LinearLayout.LayoutParams(Math.round(48*density),-2));
  SeekBar slider=new SeekBar(context);slider.setProgressTintList(android.content.res.ColorStateList.valueOf(CadPanels.ACCENT));slider.setThumbTintList(android.content.res.ColorStateList.valueOf(CadPanels.ACCENT));slider.setMax(Math.max(1,(int)Math.ceil(sole.depth*100)));slider.setProgress((int)Math.round(original.thickness*100));body.addView(slider);
  CheckBox automatic=new CheckBox(context);automatic.setText("Resthöhe automatisch berechnen");automatic.setTextColor(Color.WHITE);automatic.setButtonTintList(android.content.res.ColorStateList.valueOf(CadPanels.ACCENT));automatic.setChecked(original.automatic);body.addView(automatic);
  TextView quantity=new TextView(context);quantity.setTextColor(0xff28d5c7);quantity.setTextSize(20);body.addView(quantity);
  java.util.function.Supplier<List<FillLayerOrder.Layer>> proposed=()->{
   List<FillLayerOrder.Layer> next=new ArrayList<>(rows);
   double h=automatic.isChecked()?0:Double.parseDouble(input.getText().toString().trim().replace(',','.'))/100;
   next.set(index,new FillLayerOrder.Layer(original.id,chosenMaterial[0],h,automatic.isChecked()));
   return FillLayerOrder.resolve(next,sole.depth);
  };
  Runnable update=()->{try{
   List<FillLayerOrder.Layer> resolved=proposed.get();
   // Unique temporary label isolates the selected layer even if materials repeat.
   List<FillLayerOrder.Layer> preview=new ArrayList<>(resolved);FillLayerOrder.Layer l=preview.get(index);
   String key="__selected_layer__";preview.set(index,new FillLayerOrder.Layer(l.id,key,l.thickness,l.automatic));
   FillMaterialQuantities.Result q=FillMaterialQuantities.calculate(geometry,Collections.singletonMap(sole.id,preview),length);
   quantity.setText(String.format(Locale.GERMANY,"Menge (brutto): %.3f m³",q.total.getOrDefault(key,0.0)));
  }catch(Exception ex){quantity.setText("Schichtaufbau prüfen");}};
  Runnable enabled=()->{boolean on=!automatic.isChecked();input.setEnabled(on);slider.setEnabled(on);minus.setEnabled(on);plus.setEnabled(on);update.run();};
  automatic.setOnCheckedChangeListener((b,on)->enabled.run());
  input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){try{slider.setProgress((int)Math.round(Double.parseDouble(s.toString().replace(',','.'))));}catch(Exception ignored){}update.run();}public void afterTextChanged(android.text.Editable e){}});
  slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int v,boolean user){if(user)input.setText(Integer.toString(v));}});
  java.util.function.IntConsumer adjust=delta->{try{double h=Double.parseDouble(input.getText().toString().replace(',','.'));input.setText(String.format(Locale.GERMANY,"%.2f",Math.max(0,Math.min(sole.depth*100,h+delta))));}catch(Exception ignored){}};
  minus.setOnClickListener(v->adjust.accept(-1));plus.setOnClickListener(v->adjust.accept(1));
  materialChanged[0]=update;
  ScrollView scroll=new ScrollView(context);scroll.addView(body);
  AlertDialog dialog=new AlertDialog.Builder(context).setTitle("Material bearbeiten").setView(scroll).setNegativeButton("Abbrechen",null).setNeutralButton("Zurücksetzen",null).setPositiveButton("Übernehmen",null).create();
  dialog.show();CadPanels.styleAlert(dialog);enabled.run();
  dialog.getButton(-3).setOnClickListener(v->{chosenMaterial[0]=original.material;picker.setText(original.material+"  ›");input.setText(String.format(Locale.GERMANY,"%.2f",original.thickness*100));automatic.setChecked(original.automatic);enabled.run();});
  dialog.getButton(-1).setOnClickListener(v->{try{save.save(proposed.get());dialog.dismiss();}catch(Exception ex){quantity.setText("Schichtaufbau prüfen: "+ex.getMessage());}});
 }

 static void show(Context context,List<FillLayerOrder.Layer> initial,double depth,Save save){show(context,initial,depth,null,save);}
 static void show(Context context,List<FillLayerOrder.Layer> initial,double depth,String preferredMaterial,Save save){
  new StackEditor(context,initial,depth,preferredMaterial,save).show();
 }
 static void showEmbedded(Context context,ProfilePageLayout layout,List<FillLayerOrder.Layer> initial,double depth,Save save){
  showEmbedded(context,layout,initial,depth,save,null);
 }
 static void showEmbedded(Context context,ProfilePageLayout layout,List<FillLayerOrder.Layer> initial,double depth,Save save,Runnable surface){
  StackEditor editor=new StackEditor(context,initial,depth,null,save);
  if(surface!=null){Button settings=new Button(context);CadPanels.frameless(settings);settings.setText("Oberbau · Belagsdetails");settings.setAllCaps(false);settings.setOnClickListener(v->{new AlertDialog.Builder(context).setTitle("Belagsdetails öffnen?").setMessage("Nicht übernommene Schichtänderungen werden verworfen.").setNegativeButton("Abbrechen",null).setPositiveButton("Öffnen",(d,i)->{if(layout!=null)layout.closeContextEditor();if(editor.dialog!=null)editor.dialog.dismiss();surface.run();}).show();});editor.body.addView(settings,1);}
  editor.rebuild();
  if(layout==null||!layout.showFillEditor(editor.body,()->save.save(FillLayerOrder.resolve(editor.read(),depth)))){
   editor.show();
  }
 }
 private static final class StackEditor {
  final Context context;final double depth;final Save save;final String preferred;
  final List<FillLayerOrder.Layer> rows=new ArrayList<>();
  final ArrayDeque<List<FillLayerOrder.Layer>> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
  final Button back,forward;
  final Map<String,EditText> inputs=new LinkedHashMap<>();
  final Map<String,TextView> autoValues=new LinkedHashMap<>();
  final LinearLayout body,list;final TextView summary;final ScrollView scroll;
  AlertDialog dialog;
  String editingLayer;
  StackEditor(Context c,List<FillLayerOrder.Layer> initial,double d,String preferred,Save save){
   context=c;depth=d;this.save=save;this.preferred=preferred;rows.addAll(initial);
   body=new LinearLayout(c);body.setOrientation(1);body.setBackgroundColor(Color.BLACK);body.setPadding(dp(16),dp(10),dp(16),dp(10));
   summary=text("",13,0xff28d5c7);body.addView(summary);
   LinearLayout history=new LinearLayout(c);body.addView(history);
   back=new Button(c);forward=new Button(c);CadPanels.frameless(back);CadPanels.frameless(forward);
   back.setText("↶");forward.setText("↷");back.setContentDescription("Schichtänderung rückgängig");forward.setContentDescription("Schichtänderung wiederholen");
   history.addView(back,new LinearLayout.LayoutParams(0,-2,1));history.addView(forward,new LinearLayout.LayoutParams(0,-2,1));
   back.setOnClickListener(v->restore(undo,redo));forward.setOnClickListener(v->restore(redo,undo));updateHistory();
   list=new LinearLayout(c);list.setOrientation(1);body.addView(list);
   Button add=new Button(c);add.setAllCaps(false);add.setText("+ Schicht hinzufügen");CadPanels.frameless(add);add.setTextColor(0xff28d5c7);add.setOnClickListener(v->addMaterial());body.addView(add);
   scroll=new ScrollView(c);
  }
  int dp(int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
  TextView text(String value,int size,int color){TextView t=new TextView(context);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;}
  String cm(double m){return String.format(Locale.GERMANY,"%.2f",m*100);}
  List<FillLayerOrder.Layer> read(){
   List<FillLayerOrder.Layer> next=new ArrayList<>();
   for(FillLayerOrder.Layer l:rows){
    EditText input=inputs.get(l.id);
    double h=l.automatic?0:input==null?l.thickness:Double.parseDouble(input.getText().toString().trim().replace(',','.'))/100;
    next.add(new FillLayerOrder.Layer(l.id,l.material,h,l.automatic));
   }
   return next;
  }
  boolean capture(){
   try{List<FillLayerOrder.Layer> next=read();rows.clear();rows.addAll(next);return true;}
   catch(IllegalArgumentException ex){summary.setText("Bitte gültige Schichtdicken eingeben.");return false;}
  }
  void preview(){
   try{
    List<FillLayerOrder.Layer> resolved=FillLayerOrder.resolve(read(),depth);double used=0;
    for(FillLayerOrder.Layer l:resolved){used+=l.thickness;TextView v=autoValues.get(l.id);if(v!=null)v.setText(cm(l.thickness)+" cm");}
    summary.setTextColor(0xff28d5c7);summary.setText("Grabentiefe: "+cm(depth)+" cm  ·  Rest: "+cm(Math.max(0,depth-used))+" cm");
   }catch(IllegalArgumentException ex){summary.setTextColor(0xffff8a80);summary.setText("Schichtdicken prüfen · Grabentiefe "+cm(depth)+" cm");}
  }
  void recordThickness(String id){
   try{
    List<FillLayerOrder.Layer> next=read();
    boolean changed=false;
    for(int i=0;i<rows.size();i++)if(Math.abs(rows.get(i).thickness-next.get(i).thickness)>1e-9&&!rows.get(i).automatic){changed=true;break;}
    if(!changed)return;
    if(!id.equals(editingLayer)){checkpoint();editingLayer=id;}
    rows.clear();rows.addAll(next);updateHistory();
   }catch(IllegalArgumentException ignored){/* Incomplete input remains editable. */}
  }
  void updateHistory(){back.setEnabled(!undo.isEmpty());forward.setEnabled(!redo.isEmpty());}
  void checkpoint(){editingLayer=null;undo.push(new ArrayList<>(rows));if(undo.size()>50)undo.removeLast();redo.clear();updateHistory();}
  void restore(ArrayDeque<List<FillLayerOrder.Layer>> source,ArrayDeque<List<FillLayerOrder.Layer>> target){
   if(source.isEmpty())return;
   capture();editingLayer=null;
   target.push(new ArrayList<>(rows));rows.clear();rows.addAll(source.pop());rebuild();updateHistory();
  }
  void rebuild(){
   editingLayer=null;list.removeAllViews();inputs.clear();autoValues.clear();
   for(int i=rows.size()-1;i>=0;i--){
    final int index=i;FillLayerOrder.Layer layer=rows.get(i);
    LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(0,dp(5),0,dp(5));
    ProfileHatchView hatch=new ProfileHatchView(context,ProfileMaterialRenderer.patternForMaterial(layer.material).ordinal());LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(26),dp(13));hp.rightMargin=dp(8);row.addView(hatch,hp);
    LinearLayout labels=new LinearLayout(context);labels.setOrientation(1);
    TextView title=text(layer.material,13,0xff28d5c7);labels.addView(title);
    labels.addView(text(layer.automatic?"Automatisch":"sandCoverAuto".equals(layer.id)?"Automatisch · min. 30 cm":"Schichtdicke · cm",11,0xffaebfbe));row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
    if(layer.automatic||"sandCoverAuto".equals(layer.id)){TextView value=text(cm(layer.thickness)+" cm",13,Color.WHITE);autoValues.put(layer.id,value);row.addView(value,new LinearLayout.LayoutParams(dp(82),-2));}
    else{
     EditText input=new EditText(context);input.setSingleLine(true);input.setTextSize(13);input.setTextColor(Color.WHITE);input.setInputType(8194);input.setText(cm(layer.thickness));input.setSelectAllOnFocus(true);
     row.addView(input,new LinearLayout.LayoutParams(dp(82),-2));inputs.put(layer.id,input);
     input.setOnFocusChangeListener((v,focused)->{if(!focused&&layer.id.equals(editingLayer))editingLayer=null;});
     input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){recordThickness(layer.id);preview();}public void afterTextChanged(android.text.Editable e){}});
    }
    Button more=new Button(context);CadPanels.frameless(more);more.setText("⋮");more.setTextColor(0xff28d5c7);more.setContentDescription(layer.material+" bearbeiten");more.setMinWidth(0);more.setMinimumWidth(0);more.setPadding(0,0,0,0);more.setOnClickListener(v->options(index));row.addView(more,new LinearLayout.LayoutParams(dp(40),dp(40)));
    list.addView(row);ViewRule(list);
   }
   preview();
  }
  void ViewRule(LinearLayout parent){android.view.View rule=new android.view.View(context);rule.setBackgroundColor(0xff263b3d);parent.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));}
  void options(int index){
   if(!capture())return;
   FillLayerOrder.Layer l=rows.get(index);List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
   if(index+1<rows.size()){labels.add("Nach oben verschieben");actions.add(()->move(index,index+1));}
   if(index>0){labels.add("Nach unten verschieben");actions.add(()->move(index,index-1));}
   labels.add("Material ändern");actions.add(()->chooseMaterial(name->{checkpoint();rows.set(index,new FillLayerOrder.Layer("sandCoverAuto".equals(l.id)&&!name.equals(l.material)?java.util.UUID.randomUUID().toString():l.id,name,l.thickness,l.automatic));rebuild();}));
   if(l.automatic){labels.add("Feste Schichtdicke");actions.add(()->{try{double h=FillLayerOrder.resolve(rows,depth).get(index).thickness;checkpoint();rows.set(index,new FillLayerOrder.Layer(l.id,l.material,h,false));rebuild();}catch(IllegalArgumentException ex){preview();}});}
   else if(!"sandCoverAuto".equals(l.id)&&rows.stream().noneMatch(x->x.automatic)){labels.add("Resthöhe automatisch");actions.add(()->{checkpoint();rows.set(index,new FillLayerOrder.Layer(l.id,l.material,0,true));rebuild();});}
   labels.add("Schicht entfernen");actions.add(()->{checkpoint();rows.remove(index);rebuild();});
   CadPanels.choose(body,l.material,labels.toArray(new String[0]),false,false,n->actions.get(n).run());
  }
  void move(int from,int to){checkpoint();List<FillLayerOrder.Layer> next=FillLayerOrder.move(rows,from,to);rows.clear();rows.addAll(next);rebuild();}
  void chooseMaterial(java.util.function.Consumer<String> accept){
   String[] names={"Sand","Sandbettung","Sandabdeckung","Kies","Schotter","Verfüllboden","Flüssigboden","Recyclingmaterial","Frostschutzmaterial","Asphalt","Pflaster","Mutterboden","Frostschutzschicht (FSS)","Schottertragschicht (STS)","Eigenes Material"};
   CadPanels.choose(body,"Material auswählen",names,false,true,i->{
    if(i<names.length-1){accept.accept(names[i]);return;}
    EditText field=new EditText(context);field.setSingleLine(true);field.setHint("Materialbezeichnung");
    AlertDialog custom=new AlertDialog.Builder(context).setTitle("Eigenes Material").setView(field).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
    custom.show();CadPanels.styleAlert(custom);custom.getButton(-1).setOnClickListener(v->{String name=field.getText().toString().trim();if(name.isEmpty()){field.setError("Material eingeben");return;}accept.accept(name);custom.dismiss();});
   });
  }
  void addMaterial(){
   if(!capture())return;
   chooseMaterial(name->{
    EditText field=new EditText(context);field.setSingleLine(true);field.setInputType(8194);field.setText("10");
    AlertDialog add=new AlertDialog.Builder(context).setTitle(name+" · Schichtdicke (cm)").setView(field).setNegativeButton("Abbrechen",null).setPositiveButton("Hinzufügen",null).create();
    add.show();CadPanels.styleAlert(add);add.getButton(-1).setOnClickListener(v->{try{
     double h=Double.parseDouble(field.getText().toString().trim().replace(',','.'))/100;
     if(!Double.isFinite(h)||h<=0)throw new IllegalArgumentException();
     FillLayerOrder.Layer layer=new FillLayerOrder.Layer(java.util.UUID.randomUUID().toString(),name,h,false);
     int at=rows.size();for(int i=rows.size()-1;i>=0;i--)if(rows.get(i).automatic){at=i;break;}
     checkpoint();rows.add(at,layer);rebuild();add.dismiss();
    }catch(IllegalArgumentException ex){field.setError("Gültige Schichtdicke eingeben");}});
   });
  }
  void show(){
   rebuild();if(body.getParent()==null)scroll.addView(body);dialog=new AlertDialog.Builder(context).setTitle("Grabenverfüllung").setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Weiter",null).create();
   dialog.show();CadPanels.styleAlert(dialog);dialog.getButton(-1).setOnClickListener(v->{try{save.save(FillLayerOrder.resolve(read(),depth));dialog.dismiss();}catch(IllegalArgumentException|IllegalStateException ex){CadPanels.showAlert(new AlertDialog.Builder(context).setTitle("Schichtaufbau prüfen").setMessage(ex.getMessage()).setPositiveButton("OK",null));}});
   if(preferred!=null)for(FillLayerOrder.Layer l:rows)if(preferred.equals(l.material)&&inputs.containsKey(l.id)){EditText field=inputs.get(l.id);field.requestFocus();field.selectAll();break;}
  }
 }
}
