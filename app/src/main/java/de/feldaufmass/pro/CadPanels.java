package de.feldaufmass.pro;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** Common CAD Minimal + Glass controls; preserve readable text over drawing. */
final class CadPanels {
 static final int ACCENT=0xff28d5c7;
 static final int TEXT=0xffedf4f3;
 private CadPanels(){}
 static int dp(Context c,int n){return WorkspaceStyle.dp(c,n);}
 static GradientDrawable background(Context c,int color,int radius,boolean border){
  GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));if(border)d.setStroke(dp(c,1),0x9935b8b0);return d;
 }
 static void frameless(TextView v){
  Context c=v.getContext();v.setTextColor(TEXT);v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3028d5c7),null,new android.graphics.drawable.ColorDrawable(Color.WHITE)));
  v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(dp(c,12),0,dp(c,12),0);
  if(v instanceof Button){Button b=(Button)v;b.setAllCaps(false);b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);}
 }
 static void divider(LinearLayout parent){View line=new View(parent.getContext());line.setBackgroundColor(0x77395051);parent.addView(line,new LinearLayout.LayoutParams(-1,dp(parent.getContext(),1)));}
 static void choose(View anchor,String title,String[] names,boolean side,boolean material,IntConsumer select){
  Context c=anchor.getContext();
  Dialog dialog=new Dialog(c);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout panel=new LinearLayout(c);panel.setOrientation(1);panel.setBackground(background(c,0xe6081415,12,true));panel.setPadding(dp(c,12),dp(c,8),dp(c,12),dp(c,8));
  if(!side){View grip=new View(c);grip.setBackground(background(c,0xffa4c6c3,3,false));LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(dp(c,40),dp(c,4));gp.gravity=Gravity.CENTER_HORIZONTAL;gp.bottomMargin=dp(c,6);panel.addView(grip,gp);}
  LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);
  TextView heading=new TextView(c);heading.setText(title);heading.setTextSize(17);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);heading.setTextColor(TEXT);
  header.addView(heading,new LinearLayout.LayoutParams(0,dp(c,44),1));
  Button close=new Button(c);frameless(close);close.setText("×");close.setTextSize(22);close.setGravity(Gravity.CENTER);close.setContentDescription("Schließen");close.setOnClickListener(v->dialog.dismiss());header.addView(close,new LinearLayout.LayoutParams(dp(c,44),dp(c,44)));panel.addView(header);divider(panel);
  ScrollView scroll=WorkspaceStyle.scroll(c);LinearLayout rows=new LinearLayout(c);rows.setOrientation(1);scroll.addView(rows);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  for(int i=0;i<names.length;i++){
   final int index=i;
   LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(c,8),0,dp(c,8),0);row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3028d5c7),null,new android.graphics.drawable.ColorDrawable(Color.WHITE)));
   if(material&&!names[i].equals("Eigenes Material")){row.addView(new ProfileHatchView(c,ProfileMaterialRenderer.patternForMaterial(names[i]).ordinal()),new LinearLayout.LayoutParams(dp(c,32),dp(c,15)));}
   else{TextView icon=new TextView(c);icon.setText(material?"+":i==0?"▱":i==1?"◎":i==2?"≋":"▥");icon.setTextSize(19);icon.setTextColor(ACCENT);row.addView(icon,new LinearLayout.LayoutParams(dp(c,32),-2));}
   TextView label=new TextView(c);label.setText(names[i]);label.setTextColor(TEXT);label.setTextSize(14);label.setPadding(dp(c,8),0,0,0);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
   TextView arrow=new TextView(c);arrow.setText("›");arrow.setTextColor(ACCENT);arrow.setTextSize(20);row.addView(arrow);
   row.setOnClickListener(v->{dialog.dismiss();select.accept(index);});rows.addView(row,new LinearLayout.LayoutParams(-1,dp(c,46)));divider(rows);
  }
  dialog.setContentView(panel);dialog.setCanceledOnTouchOutside(true);dialog.show();
  Window w=dialog.getWindow();if(w==null)return;w.setBackgroundDrawableResource(android.R.color.transparent);w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setGravity(side?Gravity.RIGHT|Gravity.CENTER_VERTICAL:Gravity.BOTTOM);
  android.graphics.Rect visible=new android.graphics.Rect();anchor.getWindowVisibleDisplayFrame(visible);
  int availableW=visible.width()>0?visible.width():c.getResources().getDisplayMetrics().widthPixels;
  int availableH=visible.height()>0?visible.height():c.getResources().getDisplayMetrics().heightPixels;
  w.setLayout(side?Math.min(dp(c,300),Math.round(availableW*.58f)):availableW,Math.min(Math.round(availableH*(side?.83f:.65f)),dp(c,70+46*names.length)));
 }
 static android.app.AlertDialog showAlert(android.app.AlertDialog.Builder builder){
  android.app.AlertDialog dialog=builder.create();dialog.show();styleAlert(dialog);return dialog;
 }
 static void styleAlert(android.app.AlertDialog d){
  Window w=d.getWindow();if(w!=null){w.setBackgroundDrawable(background(d.getContext(),0xe6081415,12,true));w.setDimAmount(.12f);}
  for(int id:new int[]{-1,-2,-3}){Button b=d.getButton(id);if(b!=null){frameless(b);b.setTextColor(ACCENT);}}
 }
}
