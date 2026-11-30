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
  LinearLayout body=new LinearLayout(context);body.setOrientation(1);body.setBackgroundColor(Color.BLACK);
  float density=context.getResources().getDisplayMetrics().density;int pad=Math.round(16*density);body.setPadding(pad,pad,pad,pad);
  TextView title=new TextView(context);title.setTextColor(0xff28d5c7);title.setText("Grabensohle "+(soleIndex+1)+" · "+original.material);body.addView(title);
  ArrayList<String> catalog=new ArrayList<>(Arrays.asList("Sand","Sandbettung","Kies","Schotter","Verfüllboden","Flüssigboden","Recyclingmaterial","Frostschutzmaterial"));
  if(!catalog.contains(original.material))catalog.add(0,original.material);
  Spinner picker=new Spinner(context);picker.setAdapter(new ArrayAdapter<String>(context,android.R.layout.simple_spinner_dropdown_item,catalog));picker.setSelection(catalog.indexOf(original.material));body.addView(picker);
  TextView label=new TextView(context);label.setTextColor(Color.WHITE);label.setText("Schichtdicke (cm)");body.addView(label);
  LinearLayout controls=new LinearLayout(context);body.addView(controls);
  Button minus=new Button(context),plus=new Button(context);minus.setText("−");plus.setText("+");
  EditText input=new EditText(context);input.setSingleLine(true);input.setTextColor(Color.WHITE);input.setInputType(8194);input.setText(String.format(Locale.GERMANY,"%.2f",original.thickness*100));
  controls.addView(minus,new LinearLayout.LayoutParams(Math.round(48*density),-2));controls.addView(input,new LinearLayout.LayoutParams(0,-2,1));controls.addView(plus,new LinearLayout.LayoutParams(Math.round(48*density),-2));
  SeekBar slider=new SeekBar(context);slider.setMax(Math.max(1,(int)Math.ceil(sole.depth*100)));slider.setProgress((int)Math.round(original.thickness*100));body.addView(slider);
  CheckBox automatic=new CheckBox(context);automatic.setText("Resthöhe automatisch berechnen");automatic.setTextColor(Color.WHITE);automatic.setChecked(original.automatic);body.addView(automatic);
  TextView quantity=new TextView(context);quantity.setTextColor(0xff28d5c7);quantity.setTextSize(20);body.addView(quantity);
  java.util.function.Supplier<List<FillLayerOrder.Layer>> proposed=()->{
   List<FillLayerOrder.Layer> next=new ArrayList<>(rows);
   double h=automatic.isChecked()?0:Double.parseDouble(input.getText().toString().trim().replace(',','.'))/100;
   next.set(index,new FillLayerOrder.Layer(original.id,String.valueOf(picker.getSelectedItem()),h,automatic.isChecked()));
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
  picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int pos,long id){update.run();}public void onNothingSelected(android.widget.AdapterView<?> a){}});
  ScrollView scroll=new ScrollView(context);scroll.addView(body);
  AlertDialog dialog=new AlertDialog.Builder(context).setTitle("Material bearbeiten").setView(scroll).setNegativeButton("Abbrechen",null).setNeutralButton("Zurücksetzen",null).setPositiveButton("Übernehmen",null).create();
  dialog.show();enabled.run();
  dialog.getButton(-3).setOnClickListener(v->{picker.setSelection(catalog.indexOf(original.material));input.setText(String.format(Locale.GERMANY,"%.2f",original.thickness*100));automatic.setChecked(original.automatic);enabled.run();});
  dialog.getButton(-1).setOnClickListener(v->{try{save.save(proposed.get());dialog.dismiss();}catch(Exception ex){quantity.setText("Schichtaufbau prüfen: "+ex.getMessage());}});
 }

 static void show(Context context,List<FillLayerOrder.Layer> initial,double depth,Save save){show(context,initial,depth,null,save);}
 static void show(Context context,List<FillLayerOrder.Layer> initial,double depth,String preferredMaterial,Save save){
  List<FillLayerOrder.Layer> rows=new ArrayList<>(initial);
  LinearLayout body=new LinearLayout(context);body.setOrientation(1);body.setBackgroundColor(Color.BLACK);
  int pad=(int)(16*context.getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
  List<EditText> inputs=new ArrayList<>();
  EditText preferredInput=null;TextView preferredLabel=null;
  for(int i=rows.size()-1;i>=0;i--){
   FillLayerOrder.Layer layer=rows.get(i);
   TextView label=new TextView(context);label.setTextColor(0xff28d5c7);label.setText(layer.material+(layer.automatic?" (automatisch)":" · cm"));body.addView(label);
   EditText input=new EditText(context);input.setTextColor(Color.WHITE);input.setInputType(8194);input.setSingleLine(true);
   input.setText(String.format(Locale.GERMANY,"%.2f",layer.thickness*100));input.setEnabled(!layer.automatic);body.addView(input);inputs.add(0,input);
   if(preferredMaterial!=null&&preferredMaterial.equals(layer.material)){preferredInput=input;preferredLabel=label;label.setTextColor(0xff00e5ee);label.setText("▸ "+label.getText());}
  }
  ScrollView scroll=new ScrollView(context);scroll.addView(body);
  final EditText focusInput=preferredInput;final TextView focusLabel=preferredLabel;
  AlertDialog dialog=new AlertDialog.Builder(context).setTitle(preferredMaterial==null?"Grabenverfüllung":preferredMaterial+" · Schicht einstellen").setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Weiter",null).create();
  dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(button->{
   try{
    List<FillLayerOrder.Layer> next=new ArrayList<>();
    for(int i=0;i<rows.size();i++){FillLayerOrder.Layer layer=rows.get(i);double h=layer.automatic?0:Double.parseDouble(inputs.get(i).getText().toString().trim().replace(',','.'))/100;
     next.add(new FillLayerOrder.Layer(layer.id,layer.material,h,layer.automatic));}
    save.save(FillLayerOrder.resolve(next,depth));dialog.dismiss();
   }catch(IllegalArgumentException|IllegalStateException ex){new AlertDialog.Builder(context).setTitle("Schichtaufbau prüfen").setMessage(ex.getMessage()).setPositiveButton("OK",null).show();}
  }));
  dialog.show();
  if(focusLabel!=null)scroll.post(()->{scroll.smoothScrollTo(0,focusLabel.getTop());if(focusInput.isEnabled()){focusInput.requestFocus();focusInput.selectAll();}});
 }
}
