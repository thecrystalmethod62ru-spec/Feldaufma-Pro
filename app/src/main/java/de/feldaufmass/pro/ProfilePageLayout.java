package de.feldaufmass.pro;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;

final class ProfilePageLayout {
 final LinearLayout profilePage,profileWork,profileInfo,profileCatalog,profileCenter;
 final TextView profilePageTitle,profileDimensions,profileMaterial;
 final PipeLayoutView fullCross;
 final RouteOverviewView routeOverview;
 final android.widget.FrameLayout crossFrame;
 final LinearLayout overviewPanel;
 final ScrollView profileInfoScroll;
 Button profileEdit,editSectionProfile,baseSettings,applyProfile,fillButton;
 Button[] fullButtons;
 private Button standardCard,sectionCard,moreActions;
 private Runnable templateMenu;
 private LinearLayout savedProfiles;
 private final Context context;
 private android.widget.SeekBar widthSlider,depthSlider;
 private TextView sliderWidthValue,sliderDepthValue;
 private LinearLayout singleSoleDimensions;
 private java.util.function.BiConsumer<Double,Double> dimensionCommit;
 private boolean syncingSliders;
 private LinearLayout soleControls;
 private LinearLayout dynamicLegend;
 private Button addSole;
 private SteppedTrenchGeometry steppedDraft;
 private String expandedSoleId;
 void selectSoleParameters(String id){if(steppedDraft==null)return;for(SteppedTrenchGeometry.Sole sole:steppedDraft.soles)if(sole.id.equals(id)){expandedSoleId=id;rebuildSoleControls();return;}}
 private java.util.function.Consumer<SteppedTrenchGeometry> steppedCommit;
 void bindSteppedProfile(SteppedTrenchGeometry geometry,java.util.function.Consumer<SteppedTrenchGeometry> commit){
  steppedDraft=geometry;steppedCommit=commit;rebuildSoleControls();syncDimensionSliders();syncSlopeSlider();
 }
 private void rebuildSoleControls(){
  if(soleControls==null)return;
  soleControls.removeAllViews();
  fullCross.selectSole(null);
  addSole.setEnabled(steppedCommit!=null&&steppedDraft!=null);
  if(steppedDraft==null||steppedDraft.soles.size()<2){expandedSoleId=null;return;}
  // Preserve deliberate collapse, but recover selection when its sole was removed.
  if(expandedSoleId!=null&&!expandedSoleId.isEmpty()){
   boolean found=false;
   for(SteppedTrenchGeometry.Sole sole:steppedDraft.soles)if(sole.id.equals(expandedSoleId)){found=true;break;}
   if(!found)expandedSoleId=null;
  }
  for(int i=0;i<steppedDraft.soles.size();i++){
   final int index=i;
   SteppedTrenchGeometry.Sole sole=steppedDraft.soles.get(i);
   LinearLayout header=new LinearLayout(context);header.setGravity(android.view.Gravity.CENTER_VERTICAL);
   TextView name=sheetText("Grabensohle "+(i+1),12,true);name.setTextColor(0xff28d5c7);
   header.addView(name,new LinearLayout.LayoutParams(0,-2,1));
   Button remove=new Button(context);configureAction(remove);remove.setText("−");remove.setContentDescription("Sohle "+(i+1)+" löschen");
   remove.setOnClickListener(v->{String soleId=sole.id;new android.app.AlertDialog.Builder(context).setTitle("Grabensohle entfernen?").setMessage("Grabensohle "+(index+1)+" wird aus dem Profil entfernt.").setNegativeButton("Abbrechen",null).setPositiveButton("Entfernen",(dialog,which)->{if(steppedDraft==null||steppedDraft.soles.size()<2||index>=steppedDraft.soles.size()||!soleId.equals(steppedDraft.soles.get(index).id))return;java.util.List<SteppedTrenchGeometry.Sole> rows=new java.util.ArrayList<>(steppedDraft.soles);rows.remove(index);commitSoles(rows);}).show();});
   header.addView(remove,new LinearLayout.LayoutParams(dp(36),dp(32)));soleControls.addView(header);
   if(expandedSoleId==null)expandedSoleId=steppedDraft.soles.get(0).id;
   boolean expanded=sole.id.equals(expandedSoleId);
   name.setText("Grabensohle "+(i+1)+(expanded?" ▴":" ▾"));
   name.setOnClickListener(v->{expandedSoleId=expanded?"":sole.id;rebuildSoleControls();});
   if(expanded){
    fullCross.selectSole(sole.id);
    soleSlider(index,"Sohlenbreite",sole.width,600,true);
    soleSlider(index,"Grabentiefe",sole.depth,800,false);
    soleBeddingSlider(index,sole);
    if(i+1<steppedDraft.soles.size())transitionSlider(i);
   }
  }
  TextView totals=parameterRow(soleControls,"Aushub pro lfd. m gesamt");
  totals.setText(String.format(java.util.Locale.GERMANY,"%.3f m³",steppedDraft.area()));
 }
 private void soleBeddingSlider(int index,SteppedTrenchGeometry.Sole sole){
  TextView value=parameterRow(soleControls,"Bettung");
  value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",sole.bedding));
  android.widget.SeekBar bar=new android.widget.SeekBar(context);
  bar.setMax((int)Math.floor(sole.depth*100+1e-8));bar.setProgress((int)Math.round(sole.bedding*100));
  bar.setPadding(dp(6),0,dp(6),0);bar.setContentDescription("Sohle "+(index+1)+" Bettung");
  bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  bar.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  soleControls.addView(bar,new LinearLayout.LayoutParams(-1,dp(32)));
  bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(android.widget.SeekBar seek){}
   public void onProgressChanged(android.widget.SeekBar seek,int progress,boolean user){if(user)value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",progress/100.0));}
   public void onStopTrackingTouch(android.widget.SeekBar seek){
    if(steppedDraft==null||index>=steppedDraft.soles.size())return;
    java.util.List<SteppedTrenchGeometry.Sole> rows=new java.util.ArrayList<>(steppedDraft.soles);
    SteppedTrenchGeometry.Sole old=rows.get(index);
    rows.set(index,new SteppedTrenchGeometry.Sole(old.id,old.width,old.depth,Math.min(old.depth,seek.getProgress()/100.0)));commitSoles(rows);
   }
  });
 }
 private void transitionSlider(int index){
  TextView value=parameterRow(soleControls,"Übergang S"+(index+1)+" → S"+(index+2));
  value.setText(String.format(java.util.Locale.GERMANY,"%.0f°",steppedDraft.transitionAngles.get(index)));
  android.widget.SeekBar bar=new android.widget.SeekBar(context);
  bar.setMax(45);bar.setProgress((int)Math.round(steppedDraft.transitionAngles.get(index))-45);
  bar.setContentDescription("Böschungswinkel Übergang "+(index+1));
  bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  bar.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  soleControls.addView(bar,new LinearLayout.LayoutParams(-1,dp(32)));
  bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(android.widget.SeekBar seek){}
   public void onProgressChanged(android.widget.SeekBar seek,int progress,boolean user){if(user)value.setText((progress+45)+"°");}
   public void onStopTrackingTouch(android.widget.SeekBar seek){
    if(steppedDraft==null||steppedCommit==null||index>=steppedDraft.transitionAngles.size())return;
    java.util.List<Double> angles=new java.util.ArrayList<>(steppedDraft.transitionAngles);angles.set(index,(double)(seek.getProgress()+45));
    steppedCommit.accept(new SteppedTrenchGeometry(steppedDraft.soles,steppedDraft.leftAngle,steppedDraft.rightAngle,angles));
   }
  });
 }
 private void commitSoles(java.util.List<SteppedTrenchGeometry.Sole> rows){
  if(steppedCommit==null||rows.isEmpty())return;
  java.util.List<Double> angles=new java.util.ArrayList<>();
  for(int i=0;i+1<rows.size();i++){
   double angle=90;
   for(int j=0;j+1<steppedDraft.soles.size();j++)if(rows.get(i).id.equals(steppedDraft.soles.get(j).id)&&rows.get(i+1).id.equals(steppedDraft.soles.get(j+1).id)){angle=steppedDraft.transitionAngles.get(j);break;}
   angles.add(angle);
  }
  steppedCommit.accept(new SteppedTrenchGeometry(rows,steppedDraft.leftAngle,steppedDraft.rightAngle,angles));
 }
 private void soleSlider(int index,String label,double initial,int maximum,boolean width){
  TextView value=parameterRow(soleControls,label);
  value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",initial));
  android.widget.SeekBar bar=new android.widget.SeekBar(context);
  bar.setMax(Math.max(maximum,(int)Math.ceil(initial*100))-10);bar.setProgress(Math.max(0,(int)Math.round(initial*100)-10));
  bar.setPadding(dp(6),0,dp(6),0);bar.setContentDescription("Sohle "+(index+1)+" "+label);
  bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  bar.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  soleControls.addView(bar,new LinearLayout.LayoutParams(-1,dp(32)));
  bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(android.widget.SeekBar seek){}
   public void onProgressChanged(android.widget.SeekBar seek,int progress,boolean user){if(user)value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",(progress+10)/100.0));}
   public void onStopTrackingTouch(android.widget.SeekBar seek){
    if(steppedDraft==null||index>=steppedDraft.soles.size())return;
    java.util.List<SteppedTrenchGeometry.Sole> rows=new java.util.ArrayList<>(steppedDraft.soles);
    SteppedTrenchGeometry.Sole old=rows.get(index);double next=(seek.getProgress()+10)/100.0;
    if(!width&&next<old.bedding){bar.setProgress((int)Math.round(old.depth*100)-10);value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",old.depth));android.widget.Toast.makeText(context,"Tiefe darf nicht kleiner als Bettung sein.",android.widget.Toast.LENGTH_SHORT).show();return;}
    rows.set(index,new SteppedTrenchGeometry.Sole(old.id,width?next:old.width,width?old.depth:next,old.bedding));commitSoles(rows);
   }
  });
 }
 private android.widget.SeekBar slopeSlider;
 private TextView slopeValue,topWidthValue,excavationValue;
 private java.util.function.DoubleConsumer slopeCommit;
 void bindSlopeSlider(java.util.function.DoubleConsumer commit){slopeCommit=commit;syncSlopeSlider();}
 private void syncSlopeSlider(){
  if(slopeSlider==null)return;
  slopeSlider.setProgress((int)Math.round(fullCross.slopeAngle())-45);
  slopeSlider.setEnabled(slopeCommit!=null);
  refreshSlopeValues();
 }
 private void refreshSlopeValues(){
  if(slopeValue==null)return;
  slopeValue.setText(String.format(java.util.Locale.GERMANY,"%.0f°",fullCross.slopeAngle()));
  topWidthValue.setText(String.format(java.util.Locale.GERMANY,"%.2f m",(fullCross.steppedProfile()==null?TrenchGeometry.topWidth(fullCross.profileWidth(),fullCross.profileDepth(),fullCross.slopeAngle()):fullCross.steppedProfile().topWidth())));
  excavationValue.setText(String.format(java.util.Locale.GERMANY,"%.3f m³",fullCross.excavationArea()));
 }
 private LinearLayout fillEditorPanel;
 private String fillEditorScope;
 void setFillEditorScope(String key){if(!java.util.Objects.equals(fillEditorScope,key)&&fillEditorPanel!=null)closeContextEditor();fillEditorScope=key;}
 private LinearLayout contextEditor;
 private ScrollView contextScroll;
 private LinearLayout portraitPanelHost;
 private Runnable contextCancel;
 private int normalToggleVisibility;
 boolean hasContextEditor(){return contextEditor!=null||fillEditorPanel!=null;}
 boolean showFillEditor(View fields,Runnable apply){
  if(profileCenter.getParent()==null)return false;
  closeContextEditor();
  fillEditorPanel=new LinearLayout(context);fillEditorPanel.setOrientation(1);fillEditorPanel.setPadding(dp(9),dp(4),dp(9),dp(6));fillEditorPanel.setBackground(CadPanels.background(context,0xe6081415,8,true));
  LinearLayout header=new LinearLayout(context);header.setGravity(android.view.Gravity.CENTER_VERTICAL);
  TextView title=sheetText("Verfüllung & Oberbau",14,true);title.setTextColor(Color.WHITE);header.addView(title,new LinearLayout.LayoutParams(0,dp(34),1));title.setGravity(android.view.Gravity.CENTER_VERTICAL);
  Button close=new Button(context);CadPanels.frameless(close);close.setText("×");close.setGravity(android.view.Gravity.CENTER);close.setContentDescription("Abbrechen");header.addView(close,new LinearLayout.LayoutParams(dp(36),dp(34)));close.setOnClickListener(v->closeContextEditor());fillEditorPanel.addView(header);
  ScrollView scroll=WorkspaceStyle.scroll(context);detach(fields);scroll.addView(fields,new ScrollView.LayoutParams(-1,-2));
  int available=profileCenter.getHeight();int height=Math.min(dp(200),Math.max(dp(48),available/3-dp(40)));fillEditorPanel.addView(scroll,new LinearLayout.LayoutParams(-1,height));
  LinearLayout actions=new LinearLayout(context);Button back=new Button(context),ok=new Button(context);CadPanels.frameless(back);CadPanels.frameless(ok);back.setText("Abbrechen");ok.setText("Weiter");ok.setTextColor(0xff28d5c7);actions.addView(back,new LinearLayout.LayoutParams(0,dp(36),1));actions.addView(ok,new LinearLayout.LayoutParams(0,dp(36),1));fillEditorPanel.addView(actions);
  back.setOnClickListener(v->closeContextEditor());ok.setOnClickListener(v->{try{apply.run();closeContextEditor();}catch(IllegalArgumentException|IllegalStateException ex){android.widget.Toast.makeText(context,ex.getMessage(),android.widget.Toast.LENGTH_LONG).show();}});
  profileCenter.addView(fillEditorPanel,new LinearLayout.LayoutParams(-1,-2));return true;
 }
 boolean showContextEditor(String title,View fields,Runnable apply,Runnable cancel){
  if(getResourcesLandscape()||portraitPanelHost==null||portraitPanelHost.getParent()==null)return false;
  if(hasContextEditor())closeContextEditor();
  contextCancel=cancel;
  normalToggleVisibility=panelToggle.getVisibility();
  contextEditor=new LinearLayout(context);contextEditor.setOrientation(LinearLayout.VERTICAL);
  contextEditor.setPadding(dp(12),dp(5),dp(12),dp(8));
  GradientDrawable frame=editorShape(0xff081112,14);frame.setStroke(dp(1),0xff254c4b);contextEditor.setBackground(frame);
  View grip=new View(context);grip.setBackground(editorShape(0xff9cc9c6,3));
  LinearLayout.LayoutParams gripParams=new LinearLayout.LayoutParams(dp(42),dp(4));gripParams.gravity=android.view.Gravity.CENTER_HORIZONTAL;gripParams.bottomMargin=dp(8);contextEditor.addView(grip,gripParams);
  LinearLayout header=new LinearLayout(context);header.setGravity(android.view.Gravity.CENTER_VERTICAL);
  TextView heading=sheetText(title,16,true);heading.setTextColor(0xff28d5c7);
  header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
  Button close=new Button(context);configureAction(close);close.setText("×");close.setTextColor(Color.WHITE);close.setBackgroundColor(Color.TRANSPARENT);close.setContentDescription("Abbrechen");
  close.setOnClickListener(v->closeContextEditor());header.addView(close,new LinearLayout.LayoutParams(dp(40),dp(32)));contextEditor.addView(header);
  contextScroll=new ScrollView(context);contextScroll.setFillViewport(false);WorkspaceStyle.configurePanelScrollbar(contextScroll);
  detach(fields);contextScroll.addView(fields,new ScrollView.LayoutParams(-1,-2));contextEditor.addView(contextScroll,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout actions=new LinearLayout(context);
  Button back=new Button(context),ok=new Button(context);
  configureAction(back);configureAction(ok);back.setText("Abbrechen");ok.setText("Übernehmen");
  GradientDrawable outline=editorShape(0xff081112,5);outline.setStroke(dp(1),0xff28d5c7);back.setBackground(outline);back.setTextColor(0xff28d5c7);
  ok.setBackground(editorShape(0xff28d5c7,5));ok.setTextColor(Color.BLACK);
  LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,dp(38),1);left.rightMargin=dp(8);
  actions.addView(back,left);actions.addView(ok,new LinearLayout.LayoutParams(0,dp(38),1));contextEditor.addView(actions);
  back.setOnClickListener(v->closeContextEditor());
  ok.setOnClickListener(v->{try{apply.run();contextCancel=null;closeContextEditor();}catch(IllegalArgumentException|IllegalStateException ex){android.widget.Toast.makeText(context,ex.getMessage(),android.widget.Toast.LENGTH_LONG).show();}});
  portraitPanelHost.setVisibility(View.INVISIBLE);
  int index=profileWork.indexOfChild(portraitPanelHost);
  profileWork.addView(contextEditor,index+1,new LinearLayout.LayoutParams(-1,portraitPanelHost.getLayoutParams().height));
  portraitPanelHost.setVisibility(View.GONE);
  panelToggle.setVisibility(View.INVISIBLE);
  return true;
 }
 void closeContextEditor(){
  if(fillEditorPanel!=null){detach(fillEditorPanel);fillEditorPanel=null;}
  if(contextEditor==null)return;
  Runnable cancel=contextCancel;contextCancel=null;
  detach(contextEditor);contextEditor=null;contextScroll=null;
  portraitPanelHost.setVisibility(!getResourcesLandscape()&&!panelsCollapsed?View.VISIBLE:View.GONE);
  panelToggle.setVisibility(normalToggleVisibility);
  if(cancel!=null)cancel.run();
 }
 private boolean panelsCollapsed;
 private Button panelToggle;
 private double draftWidth,draftDepth;
 ProfilePageLayout(Context context){
 this.context=context;
 profilePage=new LinearLayout(context);profilePage.setOrientation(1);profilePage.setBackgroundColor(Color.BLACK);profilePage.setVisibility(View.GONE);
  profilePageTitle=sheetText("Regelprofil",16,true);profilePageTitle.setTextColor(Color.WHITE);profilePageTitle.setPadding(dp(6),dp(3),dp(4),dp(3));LinearLayout titleRow=new LinearLayout(context);titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);titleRow.addView(profilePageTitle,new LinearLayout.LayoutParams(0,-2,1));profilePage.addView(titleRow);
  profileWork=new LinearLayout(context);profileWork.setOrientation(0);profilePage.addView(profileWork,new LinearLayout.LayoutParams(-1,0,1));profileWork.setPadding(dp(6),dp(4),dp(6),dp(4));
  profileCatalog=new LinearLayout(context);profileCatalog.setOrientation(LinearLayout.VERTICAL);profileCatalog.setPadding(dp(4),dp(3),dp(4),dp(3));profileCatalog.setBackgroundColor(Color.TRANSPARENT);profileCatalog.setVisibility(View.GONE);profileWork.addView(profileCatalog,new LinearLayout.LayoutParams(dp(140),-1));
  profileCenter=new LinearLayout(context);profileCenter.setOrientation(LinearLayout.VERTICAL);profileWork.addView(profileCenter,new LinearLayout.LayoutParams(-1,0,3));
  fullCross=new PipeLayoutView(context);
  fullCross.enableViewport();
  crossFrame=new android.widget.FrameLayout(context);
  profileCenter.addView(crossFrame,new LinearLayout.LayoutParams(-1,0,1));
  crossFrame.addView(fullCross,new android.widget.FrameLayout.LayoutParams(-1,-1));
  overviewPanel=new LinearLayout(context);overviewPanel.setOrientation(1);overviewPanel.setBackgroundColor(Color.TRANSPARENT);
  LinearLayout overviewHeader=new LinearLayout(context);overviewHeader.setGravity(android.view.Gravity.CENTER_VERTICAL);
  TextView overviewTitle=sheetText("Trassenübersicht",10,true);overviewTitle.setTextColor(Color.WHITE);overviewTitle.setSingleLine(true);overviewTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
  overviewHeader.addView(overviewTitle,new LinearLayout.LayoutParams(0,dp(26),1));
  TextView collapseOverview=sheetText("−",16,true);collapseOverview.setGravity(android.view.Gravity.CENTER);collapseOverview.setContentDescription("Trassenübersicht einklappen");
  overviewHeader.addView(collapseOverview,new LinearLayout.LayoutParams(dp(26),dp(26)));
  overviewPanel.addView(overviewHeader,new LinearLayout.LayoutParams(-1,dp(26)));
  routeOverview=new RouteOverviewView(context);routeOverview.setBackgroundColor(Color.TRANSPARENT);
  overviewPanel.addView(routeOverview,new LinearLayout.LayoutParams(-1,dp(104)));
  android.widget.FrameLayout.LayoutParams overviewParams=new android.widget.FrameLayout.LayoutParams(dp(144),-2,android.view.Gravity.TOP|android.view.Gravity.RIGHT);
  overviewParams.topMargin=dp(4);overviewParams.rightMargin=dp(4);crossFrame.addView(overviewPanel,overviewParams);
  overviewPanel.setVisibility(View.GONE);
  android.content.SharedPreferences overviewPrefs=context.getSharedPreferences("routeOverviewUi",Context.MODE_PRIVATE);
  TextView resizeOverview=sheetText("↗",15,true);resizeOverview.setGravity(android.view.Gravity.CENTER);resizeOverview.setContentDescription("Trassenübersicht Größe ändern");
  overviewHeader.addView(resizeOverview,1,new LinearLayout.LayoutParams(dp(26),dp(26)));
  final String[] orientationKey={""};
  final float[] position={1f,0f};
  final int[] preferredWidth={144};
  final boolean[] collapsed={false};
  Runnable saveOverview=()->{
   if(orientationKey[0].isEmpty())return;
   overviewPrefs.edit().putInt(orientationKey[0]+"width",preferredWidth[0]).putFloat(orientationKey[0]+"x",position[0]).putFloat(orientationKey[0]+"y",position[1]).putBoolean(orientationKey[0]+"collapsed",collapsed[0]).apply();
  };
  Runnable placeOverview=()->{
   if(crossFrame.getWidth()<=0||crossFrame.getHeight()<=0)return;
   int maxW=Math.max(1,crossFrame.getWidth()-dp(8));
   int maxH=Math.max(1,crossFrame.getHeight()-dp(106));
   // Temporarily hide when even the header cannot fit; preserve the saved preferences.
   boolean fits=crossFrame.getWidth()>=dp(96)&&crossFrame.getHeight()>=dp(106);
   float alpha=fits?1f:0f;
   if(overviewPanel.getAlpha()!=alpha)overviewPanel.setAlpha(alpha);
   if(overviewPanel.getVisibility()!=View.GONE){int visibility=fits?View.VISIBLE:View.INVISIBLE;if(overviewPanel.getVisibility()!=visibility)overviewPanel.setVisibility(visibility);}
   overviewTitle.setEnabled(fits);resizeOverview.setEnabled(fits);collapseOverview.setEnabled(fits);routeOverview.setEnabled(fits);
   int width=Math.min(dp(preferredWidth[0]),maxW);
   int height=Math.min(Math.max(dp(60),width-dp(40)),maxH);
   android.view.ViewGroup.LayoutParams panel=overviewPanel.getLayoutParams(),map=routeOverview.getLayoutParams();
   if(panel.width!=width){panel.width=width;overviewPanel.setLayoutParams(panel);}
   if(map.height!=height){map.height=height;routeOverview.setLayoutParams(map);}
   int panelHeight=dp(26)+(collapsed[0]?0:height);
   overviewPanel.setX(dp(4)+position[0]*Math.max(0,crossFrame.getWidth()-width-dp(8)));
   overviewPanel.setY(dp(76)+position[1]*Math.max(0,crossFrame.getHeight()-panelHeight-dp(80)));
  };
  Runnable restoreOverview=()->{
   String key=getResourcesLandscape()?"landscape_":"portrait_";
   if(!key.equals(orientationKey[0])){
    orientationKey[0]=key;preferredWidth[0]=Math.max(112,Math.min(320,overviewPrefs.getInt(key+"width",144)));
    position[0]=Math.max(0,Math.min(1,overviewPrefs.getFloat(key+"x",1f)));
    position[1]=Math.max(0,Math.min(1,overviewPrefs.getFloat(key+"y",0f)));
    collapsed[0]=overviewPrefs.getBoolean(key+"collapsed",false);
    routeOverview.setVisibility(collapsed[0]?View.GONE:View.VISIBLE);
    collapseOverview.setText(collapsed[0]?"+":"−");
    collapseOverview.setContentDescription(collapsed[0]?"Trassenübersicht ausklappen":"Trassenübersicht einklappen");
   }
   placeOverview.run();
  };
  collapseOverview.setOnClickListener(v->{collapsed[0]=!collapsed[0];routeOverview.setVisibility(collapsed[0]?View.GONE:View.VISIBLE);collapseOverview.setText(collapsed[0]?"+":"−");collapseOverview.setContentDescription(collapsed[0]?"Trassenübersicht ausklappen":"Trassenübersicht einklappen");placeOverview.run();saveOverview.run();});
  overviewTitle.setOnTouchListener(new View.OnTouchListener(){float x,y,bx,by;public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){
   case android.view.MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();bx=overviewPanel.getX();by=overviewPanel.getY();return true;
   case android.view.MotionEvent.ACTION_MOVE:
    int mx=Math.max(0,crossFrame.getWidth()-overviewPanel.getWidth()-dp(8)),my=Math.max(0,crossFrame.getHeight()-overviewPanel.getHeight()-dp(80));
    if(mx>0)position[0]=Math.max(0,Math.min(1,(bx-dp(4)+e.getRawX()-x)/mx));
    if(my>0)position[1]=Math.max(0,Math.min(1,(by-dp(76)+e.getRawY()-y)/my));
    placeOverview.run();return true;
   case android.view.MotionEvent.ACTION_UP:case android.view.MotionEvent.ACTION_CANCEL:saveOverview.run();return true;
   default:return true;}}});
  resizeOverview.setOnTouchListener(new View.OnTouchListener(){float x,y;int initial;public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){
   case android.view.MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();initial=preferredWidth[0];return true;
   case android.view.MotionEvent.ACTION_MOVE:
    float delta=(e.getRawX()-x+e.getRawY()-y)/2f;
    preferredWidth[0]=Math.max(112,Math.min(320,initial+Math.round(delta/context.getResources().getDisplayMetrics().density)));placeOverview.run();return true;
   case android.view.MotionEvent.ACTION_UP:case android.view.MotionEvent.ACTION_CANCEL:saveOverview.run();return true;
   default:return true;}}});
  crossFrame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->restoreOverview.run());
  overviewPanel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->placeOverview.run());
  profileWork.setOrientation(LinearLayout.VERTICAL);
  profileInfo=new LinearLayout(context);profileInfo.setOrientation(1);profileInfo.setPadding(dp(4),dp(3),dp(4),dp(3));profileInfo.setBackgroundColor(Color.TRANSPARENT);
  profileInfoScroll=new ScrollView(context);profileInfoScroll.setBackground(WorkspaceStyle.roundedPanelGlow(context));profileInfoScroll.setPadding(dp(2),dp(2),dp(2),dp(2));profileInfoScroll.setClipToPadding(true);profileInfoScroll.addView(profileInfo);profileInfoScroll.setFillViewport(true);WorkspaceStyle.configurePanelScrollbar(profileInfoScroll);profileWork.addView(profileInfoScroll,new LinearLayout.LayoutParams(-1,0,2));
  profileDimensions=sheetText("",11,false);profileDimensions.setTextColor(0xff28d5c7);TextView parameterTitle=panelHeading("Grabenparameter",true);profileInfo.addView(parameterTitle);profileInfo.addView(profileDimensions);profileDimensions.setPadding(dp(4),dp(3),dp(4),dp(3));android.graphics.drawable.GradientDrawable dimensionFrame=editorShape(Color.BLACK,4);dimensionFrame.setStroke(dp(1),0xff008b93);profileDimensions.setBackground(dimensionFrame);profileDimensions.setVisibility(View.GONE);
  profileMaterial=sheetText("",11,false);profileMaterial.setTextColor(0xffcbd6d5);profileInfo.addView(profileMaterial);profileMaterial.setPadding(dp(4),dp(3),dp(4),dp(3));
  LinearLayout parameterRows=new LinearLayout(context);parameterRows.setOrientation(LinearLayout.VERTICAL);
  profileInfo.addView(parameterRows,1,new LinearLayout.LayoutParams(-1,-2));
  sliderWidthValue=sheetText("—",11,true);sliderDepthValue=sheetText("—",11,true);
  singleSoleDimensions=new LinearLayout(context);singleSoleDimensions.setOrientation(LinearLayout.VERTICAL);
  parameterRows.addView(singleSoleDimensions,new LinearLayout.LayoutParams(-1,-2));
  widthSlider=dimensionSlider(singleSoleDimensions,"Sohlenbreite",sliderWidthValue,600);
  depthSlider=dimensionSlider(singleSoleDimensions,"Grabentiefe",sliderDepthValue,800);
  slopeValue=parameterRow(parameterRows,"Böschungswinkel");
  slopeSlider=new android.widget.SeekBar(context);slopeSlider.setMax(45);slopeSlider.setProgress(45);
  slopeSlider.setPadding(dp(6),0,dp(6),0);slopeSlider.setContentDescription("Böschungswinkel in Grad");
  slopeSlider.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  slopeSlider.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  slopeSlider.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff344849));
  slopeSlider.setEnabled(false);parameterRows.addView(slopeSlider,new LinearLayout.LayoutParams(-1,dp(32)));
  topWidthValue=parameterRow(parameterRows,"Obere Grabenbreite");
  excavationValue=parameterRow(parameterRows,"Aushub pro lfd. m");
  slopeSlider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(android.widget.SeekBar seek){}
   public void onProgressChanged(android.widget.SeekBar seek,int progress,boolean user){
    if(!user||slopeCommit==null)return;
    fullCross.setSlopeAngle(45+progress);refreshSlopeValues();
   }
   public void onStopTrackingTouch(android.widget.SeekBar seek){if(slopeCommit!=null)slopeCommit.accept(fullCross.slopeAngle());}
  });
  addSole=new Button(context);configureAction(addSole);addSole.setText("Grabensohle ergänzen");addSole.setTextColor(0xff28d5c7);addSole.setBackground(WorkspaceStyle.panelGlow(context));addSole.setEnabled(false);
  fillButton=new Button(context);configureAction(fillButton);fillButton.setText("Verfüllung & Oberbau");fillButton.setTextColor(0xff28d5c7);fillButton.setBackground(WorkspaceStyle.panelGlow(context));fillButton.setEnabled(false);
  parameterRows.addView(fillButton,new LinearLayout.LayoutParams(-1,dp(40)));
  parameterRows.addView(addSole,new LinearLayout.LayoutParams(-1,dp(36)));
  soleControls=new LinearLayout(context);soleControls.setOrientation(LinearLayout.VERTICAL);parameterRows.addView(soleControls,new LinearLayout.LayoutParams(-1,-2));
  addSole.setOnClickListener(v->{if(steppedDraft==null)return;java.util.List<SteppedTrenchGeometry.Sole> rows=new java.util.ArrayList<>(steppedDraft.soles);SteppedTrenchGeometry.Sole last=rows.get(rows.size()-1);SteppedTrenchGeometry.Sole added=new SteppedTrenchGeometry.Sole(last.width,last.depth);rows.add(added);expandedSoleId=added.id;commitSoles(rows);});
  TextView widthValue=sliderWidthValue,depthValue=sliderDepthValue;
  TextView pipeValue=parameterRow(parameterRows,"Leitungsdimensionen"),bedValue=parameterRow(parameterRows,"Bettung"),surfaceValue=parameterRow(parameterRows,"Oberbau");
  Runnable refreshValues=()->{
   widthValue.setText(String.format(java.util.Locale.GERMANY,"%.2f m",fullCross.profileWidth()));
   depthValue.setText(String.format(java.util.Locale.GERMANY,"%.2f m",fullCross.profileDepth()));
   syncDimensionSliders();syncSlopeSlider();
   java.util.List<PipeLayout.Pipe> pipes=fullCross.profilePipes();
   java.util.LinkedHashSet<String> names=new java.util.LinkedHashSet<>();
   double min=Double.POSITIVE_INFINITY,max=0;
   for(PipeLayout.Pipe pipe:pipes){names.add(pipe.name);min=Math.min(min,pipe.bedding);max=Math.max(max,pipe.bedding);}
   pipeValue.setText(pipes.isEmpty()?"—":android.text.TextUtils.join(", ",names));
   bedValue.setText(pipes.isEmpty()?"—":Math.abs(max-min)<1e-8?String.format(java.util.Locale.GERMANY,"%.2f m",min):String.format(java.util.Locale.GERMANY,"%.2f–%.2f m",min,max));
   String material=profileMaterial.getText().toString();
   String surface=material.startsWith("Oberfläche: ")?material.substring(12):"—";
   if(dynamicLegend!=null)updateDynamicLegend(material);
   double deck=fullCross.profileDeck(),base=fullCross.profileBase();
   if(deck>0||base>0)surface+="\n"+String.format(java.util.Locale.GERMANY,"%.2f / %.2f m",deck,base);
   surfaceValue.setText(surface);
  };
  android.text.TextWatcher refreshWatcher=new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence s,int start,int count,int after){}
   public void onTextChanged(CharSequence s,int start,int before,int count){refreshValues.run();}
   public void afterTextChanged(android.text.Editable e){}
  };
  profileDimensions.addTextChangedListener(refreshWatcher);
  profileMaterial.addTextChangedListener(refreshWatcher);
  profileMaterial.setVisibility(View.GONE);
  // Calculated values are read-only; editing uses explicit controls and the profile radial menu.
  final LinearLayout portraitPanels=new LinearLayout(context);
  portraitPanels.setOrientation(LinearLayout.HORIZONTAL);portraitPanelHost=portraitPanels;
  final ScrollView catalogScroll=new ScrollView(context);catalogScroll.setBackground(WorkspaceStyle.roundedPanelGlow(context));catalogScroll.setPadding(dp(2),dp(2),dp(2),dp(2));catalogScroll.setClipToPadding(true);
  catalogScroll.setFillViewport(true);WorkspaceStyle.configurePanelScrollbar(catalogScroll);
  panelToggle=new Button(context);configureAction(panelToggle);panelToggle.setTextColor(0xff28d5c7);panelToggle.setTextSize(20);panelToggle.setBackgroundColor(Color.TRANSPARENT);
  profilePage.addView(panelToggle,new LinearLayout.LayoutParams(-1,dp(28)));
  android.content.SharedPreferences layoutPrefs=context.getSharedPreferences("profile_ui",Context.MODE_PRIVATE);
  panelsCollapsed=layoutPrefs.getBoolean("panelsCollapsed",false);
  Runnable applyPanelVisibility=()->{
   boolean wide=getResourcesLandscape();
   portraitPanels.setVisibility(!wide&&!panelsCollapsed&&contextEditor==null?View.VISIBLE:View.GONE);
   catalogScroll.setVisibility(panelsCollapsed?View.GONE:View.VISIBLE);
   profileInfoScroll.setVisibility(panelsCollapsed?View.GONE:View.VISIBLE);
   panelToggle.setText(panelsCollapsed?"⌃":"⌄");
   panelToggle.setContentDescription(panelsCollapsed?"Grabenparameter und Abschnitte einblenden":"Grabenparameter und Abschnitte ausblenden");
   profileWork.requestLayout();fullCross.invalidate();
  };
  panelToggle.setOnClickListener(v->{panelsCollapsed=!panelsCollapsed;layoutPrefs.edit().putBoolean("panelsCollapsed",panelsCollapsed).apply();applyPanelVisibility.run();});
  final boolean[] lastWide={false}, initialized={false};
  profileWork.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
   int width=r-l-profileWork.getPaddingLeft()-profileWork.getPaddingRight();
   int height=b-t-profileWork.getPaddingTop()-profileWork.getPaddingBottom();
   if(width<=0||height<=0)return;
   boolean wide=getResourcesLandscape();
   // Fit the full five parameter rows and default catalog actions when space permits.
   int panelHeight=Math.min(dp(236),Math.min(Math.round(height*.49f),Math.max(dp(216),Math.round(height*.40f))));
   if(initialized[0]&&lastWide[0]==wide){
    if(!wide&&portraitPanels.getLayoutParams().height!=panelHeight)portraitPanels.setLayoutParams(new LinearLayout.LayoutParams(-1,panelHeight));
    if(!wide&&contextEditor!=null&&contextEditor.getLayoutParams().height!=panelHeight)contextEditor.setLayoutParams(new LinearLayout.LayoutParams(-1,panelHeight));
    return;
   }
   if(wide&&hasContextEditor())closeContextEditor();
   initialized[0]=true;lastWide[0]=wide;
   detach(profileCenter);detach(profileInfoScroll);detach(profileCatalog);detach(catalogScroll);detach(portraitPanels);
   profileWork.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
   profileCatalog.setVisibility(View.VISIBLE);
   catalogScroll.addView(profileCatalog,new ScrollView.LayoutParams(-1,-2));
   if(wide){
    profileWork.addView(catalogScroll,new LinearLayout.LayoutParams(Math.round(width*.19f),-1));
    profileWork.addView(profileCenter,new LinearLayout.LayoutParams(0,-1,1));
    profileWork.addView(profileInfoScroll,new LinearLayout.LayoutParams(Math.round(width*.30f),-1));
   }else{
    profileWork.addView(profileCenter,new LinearLayout.LayoutParams(-1,0,1));
    profileWork.addView(portraitPanels,new LinearLayout.LayoutParams(-1,panelHeight));
    LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1);left.setMargins(0,0,dp(5),0);
    portraitPanels.addView(profileInfoScroll,left);
    portraitPanels.addView(catalogScroll,new LinearLayout.LayoutParams(0,-1,1));
   }
   applyPanelVisibility.run();
  });
 }
 private boolean legendExpanded;
 private void updateDynamicLegend(String material){
  if(dynamicLegend==null)return;
  dynamicLegend.removeAllViews();
  java.util.List<PipeLayout.Pipe> pipes=fullCross.profilePipes();
  String materials=fullCross.materialOnlyLegend();
  java.util.List<String> entries=new java.util.ArrayList<>();
  if(materials.startsWith("Legende: "))for(String entry:materials.substring(9).split(" · "))if(!entry.trim().isEmpty())entries.add(entry);
  TextView header=sheetText("Legende   ·   "+entries.size()+" Schichten   ·   "+pipes.size()+" Leitungen   "+(legendExpanded?"▴":"▾"),11,true);
  header.setTextColor(0xff28d5c7);header.setGravity(android.view.Gravity.CENTER_VERTICAL);header.setPadding(dp(8),0,dp(8),0);
  header.setOnClickListener(v->{legendExpanded=!legendExpanded;updateDynamicLegend(profileMaterial.getText().toString());});
  dynamicLegend.addView(header,new LinearLayout.LayoutParams(-1,dp(28)));
  if(!legendExpanded)return;
  ScrollView scroll=new ScrollView(context);WorkspaceStyle.configurePanelScrollbar(scroll);
  LinearLayout list=new LinearLayout(context);list.setOrientation(1);scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
  for(String entry:entries){
   LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(8),0,dp(8),0);
   String key=entry.toLowerCase(java.util.Locale.ROOT);
   int pattern=ProfileMaterialRenderer.patternForMaterial(entry).ordinal();
   row.addView(new ProfileHatchView(context,pattern),new LinearLayout.LayoutParams(dp(26),dp(10)));
   TextView label=sheetText(entry,11,false);label.setTextColor(0xffeeeeee);label.setPadding(dp(8),0,0,0);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));list.addView(row,new LinearLayout.LayoutParams(-1,dp(24)));
  }
  for(int i=0;i<pipes.size();i++){
   final int index=i;PipeLayout.Pipe pipe=pipes.get(i);
   LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(8),0,dp(8),0);
   boolean selected=fullCross.legendSelectedPipe()==i;
   TextView number=sheetText(fullCross.utilityNumber(i),11,true);number.setTextColor(0xff28d5c7);row.addView(number,new LinearLayout.LayoutParams(dp(32),-2));
   TextView label=sheetText(pipe.name,11,false);label.setTextColor(selected?0xff28d5c7:0xffeeeeee);label.setMaxLines(2);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
   row.setBackgroundColor(selected?0x2528d5c7:Color.TRANSPARENT);row.setOnClickListener(v->fullCross.toggleLegendPipe(index));list.addView(row,new LinearLayout.LayoutParams(-1,dp(34)));
  }
  int available=profileCenter.getHeight();int cap=available>0?Math.max(dp(48),Math.min(dp(132),available/3)):dp(96);
  dynamicLegend.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(cap,dp(24)*entries.size()+dp(34)*pipes.size())));
 }
 void buildActions(java.util.function.BiConsumer<Button,Boolean> style, java.util.function.BiConsumer<Button,String> settingsIcon){
  dynamicLegend=new LinearLayout(context);dynamicLegend.setOrientation(LinearLayout.VERTICAL);dynamicLegend.setGravity(android.view.Gravity.CENTER);dynamicLegend.setBackgroundColor(0xff080d0e);profileCenter.addView(dynamicLegend,new LinearLayout.LayoutParams(-1,-2));fullCross.setCompactLabels(true);fullCross.setLegendSelectionChanged(()->updateDynamicLegend(profileMaterial.getText().toString()));updateDynamicLegend(profileMaterial.getText().toString());
  profileEdit=new Button(context);profileEdit.setText("Grabenmaße bearbeiten");style.accept(profileEdit,false);configureAction(profileEdit);
  profileDimensions.setOnClickListener(v->profileEdit.performClick());profileDimensions.setContentDescription("Grabenbreite und Grabentiefe bearbeiten");
  editSectionProfile=new Button(context);style.accept(editSectionProfile,false);settingsIcon.accept(editSectionProfile,"Abschnitt bearbeiten");
  baseSettings=new Button(context);style.accept(baseSettings,false);settingsIcon.accept(baseSettings,"Standard-Profil verwalten");
  applyProfile=new Button(context);style.accept(applyProfile,true);applyProfile.setText("Übernehmen");configureAction(applyProfile);
  LinearLayout fullTabs=new LinearLayout(context);fullTabs.setPadding(dp(4),0,dp(4),dp(4));profileCenter.addView(fullTabs,0,new LinearLayout.LayoutParams(-1,dp(44)));profilePage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{boolean wide=getResourcesLandscape();int next=wide?dp(30):0;fullTabs.setVisibility(wide?View.VISIBLE:View.GONE);if(fullTabs.getLayoutParams().height!=next){fullTabs.getLayoutParams().height=next;fullTabs.requestLayout();}});
  String[] names={"Aufbau","Leitungen","Material","Mengenermittlung"};fullButtons=new Button[names.length];
  for(int i=0;i<names.length;i++){Button b=new Button(context);fullButtons[i]=b;style.accept(b,i==0);b.setText(names[i]);b.setAllCaps(false);b.setTextSize(11);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(0,0,0,0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(2),0,dp(2),0);fullTabs.addView(b,lp);}
  LinearLayout profileActions=new LinearLayout(context);profilePage.addView(profileActions,new LinearLayout.LayoutParams(-1,dp(40)));
  for(Button b:new Button[]{editSectionProfile,baseSettings}){android.graphics.drawable.Drawable icon=b.getCompoundDrawables()[1];b.setCompoundDrawables(icon,null,null,null);b.setMinHeight(0);b.setMinimumHeight(0);b.setTextSize(12);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(6),0,dp(6),0);}
  // Section editing belongs to the Abschnitte panel, not Grabenparameter.
  TextView catalogTitle=panelHeading("Abschnitte",false);profileCatalog.addView(catalogTitle);
  Button standard=new Button(context);standardCard=standard;style.accept(standard,true);standard.setText("Standardprofil");configureAction(standard);standard.setOnClickListener(v->baseSettings.performClick());catalogRow(standard,true);profileCatalog.addView(standard,catalogParams(34));
  Button section=new Button(context);sectionCard=section;style.accept(section,false);section.setText("Abschnitt");configureAction(section);section.setOnClickListener(v->editSectionProfile.performClick());catalogRow(section,false);profileCatalog.addView(section,catalogParams(32));
  savedProfiles=new LinearLayout(context);savedProfiles.setOrientation(LinearLayout.VERTICAL);profileCatalog.addView(savedProfiles);
  for(Button b:new Button[]{baseSettings,profileEdit,applyProfile}){configureAction(b);b.setTextSize(11);LinearLayout.LayoutParams actionLp=new LinearLayout.LayoutParams(0,-1,1);actionLp.setMargins(dp(2),dp(2),dp(2),dp(2));profileActions.addView(b,actionLp);}
  Button more=new Button(context);moreActions=more;more.setText("Weitere Aktionen ▾");configureAction(more);style.accept(more,false);configureAction(more);
  catalogRow(more,false);profileCatalog.addView(more,catalogParams(28));
  more.setOnClickListener(v->{android.widget.PopupMenu menu=new android.widget.PopupMenu(context,more);
   Button[] actions={profileEdit,applyProfile,fullButtons[1],fullButtons[2],fullButtons[3]};
   for(int i=0;i<actions.length;i++)menu.getMenu().add(0,i,i,actions[i].getText());
   menu.getMenu().add(0,actions.length,actions.length,"Standardprofil verwalten");if(templateMenu!=null)menu.getMenu().add(0,actions.length+1,actions.length+1,"Gespeicherte Profile");menu.setOnMenuItemClickListener(item->{if(item.getItemId()==actions.length+1&&templateMenu!=null)templateMenu.run();else if(item.getItemId()==actions.length)baseSettings.performClick();else actions[item.getItemId()].performClick();return true;});menu.show();});
  profilePage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
   boolean wide=getResourcesLandscape();profileActions.setVisibility(View.GONE);more.setVisibility(View.VISIBLE);
  });
 }
 private LinearLayout sectionList;
 void bindSections(java.util.List<String> labels,int selected,java.util.function.IntConsumer choose){
  if(sectionList==null){
   sectionList=new LinearLayout(context);sectionList.setOrientation(LinearLayout.VERTICAL);
   profileCatalog.addView(sectionList,1);
  }
  standardCard.setVisibility(View.GONE);sectionCard.setVisibility(View.GONE);
  if(savedProfiles!=null)savedProfiles.setVisibility(View.GONE);
  sectionList.removeAllViews();
  if(labels.isEmpty()){sectionList.addView(sheetText("Keine Abschnitte vorhanden",11,false));}
  double station=0;boolean known=true;
  for(int i=0;i<labels.size();i++){
   final int index=i;String label=labels.get(i);String[] parts=label.split(" · ",2);String name=parts[0],length=parts.length>1?parts[1]:"Maß fehlt";
   String range="Station offen";
   try{
    double metres=Double.parseDouble(length.replace(" m","").replace(",","."));
    if(known&&Double.isFinite(metres)&&metres>0){range=String.format(java.util.Locale.GERMANY,"%.2f – %.2f m",station,station+metres);station+=metres;}else known=false;
   }catch(NumberFormatException ex){if(known)range=String.format(java.util.Locale.GERMANY,"ab %.2f m",station);known=false;}
   Button row=new Button(context);row.setText(label);sectionSelectionRow(row,i==selected,range,length,name);
   sectionList.addView(row,new LinearLayout.LayoutParams(-1,dp(47)));row.setOnClickListener(v->choose.accept(index));
  }

 }
 void bindSavedProfiles(java.util.List<ProfileTemplateStore.Template> templates,Runnable add,java.util.function.Consumer<ProfileTemplateStore.Template> choose){
  if(savedProfiles==null)return;
  savedProfiles.removeAllViews();
  int profileNumber=2;
  for(ProfileTemplateStore.Template template:templates){
   Button row=new Button(context);configureAction(row);catalogRow(row,false);
   profileIndicator(row,false);row.setText("R"+(profileNumber++)+" · "+template.label());row.setSingleLine(false);row.setMaxLines(2);row.setEllipsize(android.text.TextUtils.TruncateAt.END);
   savedProfiles.addView(row,catalogParams(36));row.setOnClickListener(v->choose.accept(template));
  }
  Button addButton=new Button(context);configureAction(addButton);addButton.setText("Profil speichern");catalogRow(addButton,false);addButton.setTextColor(0xff28d5c7);
  savedProfiles.addView(addButton,catalogParams(30));addButton.setOnClickListener(v->add.run());
  templateMenu=()->{
   android.widget.PopupMenu menu=new android.widget.PopupMenu(context,moreActions);
   menu.getMenu().add(0,0,0,"Standardprofil bearbeiten");
   menu.getMenu().add(0,1,1,"Aktuelles Profil speichern");
   for(int i=0;i<templates.size();i++)menu.getMenu().add(0,i+2,i+2,templates.get(i).label());
   menu.setOnMenuItemClickListener(item->{int id=item.getItemId();if(id==0)baseSettings.performClick();else if(id==1)add.run();else choose.accept(templates.get(id-2));return true;});
   menu.show();
  };
 }
 void updateCatalog(String standard,String section,boolean sectionSelected){
  if(standardCard==null||sectionCard==null)return;
  standardCard.setText("R1 · Standardprofil\n"+standard);
  sectionCard.setText(section==null?"Abschnitt auswählen":section);
  catalogRow(standardCard,!sectionSelected);catalogRow(sectionCard,sectionSelected);
  profileIndicator(standardCard,!sectionSelected);profileIndicator(sectionCard,sectionSelected);
 }
 private LinearLayout.LayoutParams catalogParams(int height){
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(height));lp.setMargins(0,dp(1),0,dp(1));return lp;
 }
 private void profileIndicator(Button button,boolean selected){
  android.graphics.drawable.Drawable indicator=new android.graphics.drawable.Drawable(){
   private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   @Override public void draw(android.graphics.Canvas canvas){
    float x=getBounds().exactCenterX(),y=getBounds().exactCenterY(),radius=Math.min(getBounds().width(),getBounds().height())*.38f;
    paint.setColor(selected?0xff28d5c7:0xff879a99);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(Math.max(1,dp(1)));canvas.drawCircle(x,y,radius,paint);
    if(selected){paint.setStyle(android.graphics.Paint.Style.FILL);canvas.drawCircle(x,y,radius*.48f,paint);}
   }
   @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
   @Override public void setColorFilter(android.graphics.ColorFilter filter){paint.setColorFilter(filter);}
   @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
  };
  indicator.setBounds(0,0,dp(14),dp(14));button.setCompoundDrawables(indicator,null,null,null);button.setCompoundDrawablePadding(dp(4));
 }
 private void sectionSelectionRow(Button b,boolean selected,String station,String length,String name){
  configureAction(b);b.setTextSize(12);b.setIncludeFontPadding(false);b.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);
  b.setTextColor(Color.TRANSPARENT);b.setPadding(0,0,0,0);b.setSingleLine(true);b.setSelected(selected);
  b.setContentDescription(name+", "+station+", "+length);
  android.graphics.drawable.Drawable background=new android.graphics.drawable.Drawable(){
   final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   @Override public void draw(android.graphics.Canvas canvas){
    android.graphics.Rect r=getBounds();float density=context.getResources().getDisplayMetrics().density;
    float w=r.width()/density,h=r.height()/density,cy=h/2f;
    if(w<=0||h<=0)return;
    canvas.save();canvas.translate(r.left,r.top);canvas.scale(density,density);
    p.setStyle(android.graphics.Paint.Style.FILL);
    if(selected){
     canvas.save();canvas.translate(24,0);canvas.scale(Math.max(1,w-24),h);
     p.setShader(new android.graphics.RadialGradient(.5f,.5f,.5f,new int[]{0x3b28d5c7,0x1828d5c7,0x0028d5c7},new float[]{0,.55f,1},android.graphics.Shader.TileMode.CLAMP));
     canvas.drawRect(0,0,1,1,p);p.setShader(null);canvas.restore();
    }
    p.setColor(selected?0xff28d5c7:0xff3f6667);p.setStrokeWidth(selected?2.8f:1.2f);canvas.drawLine(13,0,13,h,p);
    p.setColor(selected?0xff28d5c7:Color.BLACK);canvas.drawCircle(13,cy,5.5f,p);
    p.setStyle(android.graphics.Paint.Style.STROKE);p.setColor(0xff28d5c7);p.setStrokeWidth(1.1f);canvas.drawCircle(13,cy,5.5f,p);
    p.setStyle(android.graphics.Paint.Style.FILL);p.setColor(selected?Color.BLACK:0xff28d5c7);canvas.drawCircle(13,cy,1.8f,p);
    p.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));p.setTextSize(12);p.setColor(selected?0xff28d5c7:0xffe6efee);
    canvas.drawText(name,27,cy-3,p);
    p.setTypeface(android.graphics.Typeface.DEFAULT);p.setTextSize(10);p.setColor(0xff8b9e9c);
    // Keep station ranges legible even in the narrow landscape sidebar.
    float stationWidth=p.measureText(station);if(stationWidth>w-33)p.setTextSize(Math.max(8,10*(w-33)/stationWidth));
    canvas.drawText(station,27,cy+12,p);
    p.setTextSize(11);p.setColor(length.equals("Maß fehlt")?0xffefb763:selected?0xff28d5c7:0xffe6efee);
    p.setTextAlign(android.graphics.Paint.Align.RIGHT);canvas.drawText(length,w-19,cy-3,p);p.setTextAlign(android.graphics.Paint.Align.LEFT);
    p.setColor(selected?0xff28d5c7:0xff526564);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(1.4f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
    android.graphics.Path mark=new android.graphics.Path();float x=w-10,y=cy-6;
    if(selected){mark.moveTo(x-4,y);mark.lineTo(x-1,y+3);mark.lineTo(x+5,y-3);}else{mark.moveTo(x-2,y-3);mark.lineTo(x+2,y);mark.lineTo(x-2,y+3);}
    canvas.drawPath(mark,p);canvas.restore();
   }
   @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
   @Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}
   @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
  };
  b.setBackgroundTintList(null);b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1828d5c7),background,new android.graphics.drawable.ColorDrawable(Color.WHITE)));
 }
 private void catalogRow(Button b,boolean selected){
  configureAction(b);b.setTextSize(10);b.setIncludeFontPadding(false);b.setSingleLine(false);b.setMaxLines(2);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
  b.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);
  GradientDrawable bg=editorShape(selected?0xff102628:Color.BLACK,0);bg.setStroke(dp(1),selected?0xff28d5c7:0xff25474a);
  b.setBackgroundTintList(null);b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x3328d5c7),bg,null));b.setTextColor(selected?0xff28d5c7:0xffe6efee);b.setSelected(selected);
 }
 private static String valueFor(String[] lines,String label){
  for(String line:lines){int colon=line.indexOf(':');if(colon>=0&&line.substring(0,colon).trim().equalsIgnoreCase(label))return line.substring(colon+1).trim();}
  return "—";
 }
 private TextView parameterRow(LinearLayout parent,String name){
  LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(3),0,dp(3),0);
  TextView key=sheetText(name,11,false);key.setTextColor(0xffd0d5d5);
  TextView value=sheetText("—",11,true);value.setTextColor(Color.WHITE);value.setGravity(android.view.Gravity.END);
  row.addView(key,new LinearLayout.LayoutParams(0,-2,1));value.setMaxLines(2);value.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(value,new LinearLayout.LayoutParams(0,-2,1));
  // Parameter rows display values; dedicated sliders and radial actions handle editing.
  parent.addView(row,new LinearLayout.LayoutParams(-1,dp(name.equals("Oberbau")?32:21)));
  View rule=new View(context);rule.setBackgroundColor(0xff263b3d);parent.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
  return value;
 }
 private static void detach(View view){if(view.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)view.getParent()).removeView(view);}
 private boolean getResourcesLandscape(){return context.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;}
 private GradientDrawable panelFrame(){GradientDrawable d=editorShape(Color.BLACK,2);d.setStroke(dp(1),0xff008b93);return d;}
 private void configureAction(Button b){b.setAllCaps(false);b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(4),0,dp(4),0);b.setTextSize(12);}
 private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
 void bindDimensionSliders(java.util.function.BiConsumer<Double,Double> commit){
  dimensionCommit=commit;syncDimensionSliders();
 }
 void syncDimensionSliders(){
  if(widthSlider==null||depthSlider==null)return;
  syncingSliders=true;
  draftWidth=fullCross.profileWidth();draftDepth=fullCross.profileDepth();
  widthSlider.setMax(Math.max(590,(int)Math.ceil(draftWidth*100)-10));
  depthSlider.setMax(Math.max(790,(int)Math.ceil(draftDepth*100)-10));
  widthSlider.setProgress(Math.max(0,(int)Math.round(draftWidth*100)-10));
  depthSlider.setProgress(Math.max(0,(int)Math.round(draftDepth*100)-10));
  sliderWidthValue.setText(String.format(java.util.Locale.GERMANY,"%.2f m",draftWidth));
  sliderDepthValue.setText(String.format(java.util.Locale.GERMANY,"%.2f m",draftDepth));
  boolean multi=steppedDraft!=null&&steppedDraft.soles.size()>1;
  singleSoleDimensions.setVisibility(multi?View.GONE:View.VISIBLE);
  widthSlider.setEnabled(dimensionCommit!=null&&!multi);depthSlider.setEnabled(dimensionCommit!=null&&!multi);
  syncingSliders=false;
 }
 private android.widget.SeekBar dimensionSlider(LinearLayout parent,String name,TextView value,int maximum){
  LinearLayout row=new LinearLayout(context);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
  TextView key=sheetText(name,11,false);key.setTextColor(0xffd0d5d5);row.addView(key,new LinearLayout.LayoutParams(0,-2,1));
  value.setTextColor(0xff28d5c7);value.setGravity(android.view.Gravity.END);row.addView(value,new LinearLayout.LayoutParams(-2,-2));
  parent.addView(row,new LinearLayout.LayoutParams(-1,dp(22)));
  android.widget.SeekBar bar=new android.widget.SeekBar(context);bar.setMax(maximum-10);bar.setPadding(dp(6),0,dp(6),0);bar.setContentDescription(name+" in Metern");
  bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  bar.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff28d5c7));
  bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff344849));
  parent.addView(bar,new LinearLayout.LayoutParams(-1,dp(32)));bar.setEnabled(false);
  bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(android.widget.SeekBar seek){}
   public void onProgressChanged(android.widget.SeekBar seek,int progress,boolean user){
    if(!user||syncingSliders||dimensionCommit==null)return;
    double next=(progress+10)/100.0;
    if(bar==widthSlider)draftWidth=next;else draftDepth=next;
    value.setText(String.format(java.util.Locale.GERMANY,"%.2f m",next));
    fullCross.setLayoutData(fullCross.profilePipes(),draftWidth,draftDepth);refreshSlopeValues();
   }
   public void onStopTrackingTouch(android.widget.SeekBar seek){if(dimensionCommit!=null&&!syncingSliders)dimensionCommit.accept(draftWidth,draftDepth);}
  });
  return bar;
 }
 private TextView panelHeading(String label,boolean parameters){
  TextView title=sheetText(label,12,true);title.setTextColor(0xffe6efee);
  title.setPadding(dp(4),dp(4),dp(4),dp(4));title.setGravity(android.view.Gravity.CENTER_VERTICAL);
  title.setBackgroundColor(Color.TRANSPARENT);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
  android.graphics.drawable.Drawable icon=new android.graphics.drawable.Drawable(){
   final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   @Override public void draw(android.graphics.Canvas canvas){
    canvas.save();canvas.translate(getBounds().left,getBounds().top);canvas.scale(getBounds().width()/24f,getBounds().height()/24f);
    p.setColor(0xff28d5c7);p.setStrokeWidth(1.4f);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
    if(parameters){
     for(int i=0;i<3;i++){float y=5+i*7,x=i==1?16:8;canvas.drawLine(2,y,22,y,p);p.setColor(Color.BLACK);p.setStyle(android.graphics.Paint.Style.FILL);canvas.drawCircle(x,y,3,p);p.setColor(0xff28d5c7);p.setStyle(android.graphics.Paint.Style.STROKE);canvas.drawCircle(x,y,3,p);}
    }else{canvas.drawLine(3,12,21,12,p);for(int x=3;x<=21;x+=6)canvas.drawLine(x,7,x,17,p);}
    canvas.restore();
   }
   @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
   @Override public void setColorFilter(android.graphics.ColorFilter filter){p.setColorFilter(filter);}
   @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
  };
  icon.setBounds(0,0,dp(17),dp(17));title.setCompoundDrawables(icon,null,null,null);title.setCompoundDrawablePadding(dp(5));return title;
 }
 private TextView sheetText(String text,int size,boolean bold){TextView v=new TextView(context);v.setText(text);v.setTextSize(size);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
 private GradientDrawable editorShape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
}
