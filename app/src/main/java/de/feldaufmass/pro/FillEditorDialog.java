package de.feldaufmass.pro;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.widget.*;
import java.util.*;

final class FillEditorDialog {
 interface Save { void save(List<FillLayerOrder.Layer> layers); }
 private FillEditorDialog(){}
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
