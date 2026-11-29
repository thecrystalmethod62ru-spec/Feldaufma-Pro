package de.feldaufmass.pro;

import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class UiScreenshotTest {
 private void seedPreview(MainActivity a){
  // This fixture exists only in the instrumentation APK, never in the production app.
  a.activeProject="ui-preview-fixture";
  a.getPreferences(0).edit().clear()
   .putString("project","NB-2025-017")
   .putString("routeSketch","[[0.32,0.12,null,\"preview-a\"],[0.20,0.40,18.4,\"preview-b\"],[0.42,0.63,12.6,\"preview-c\"],[0.84,0.76,21.2,\"preview-d\"]]")
   .putString("width","0.40").putString("depth","1.00").putString("length","52.20")
   .putString(PipeLayoutStore.KEY,"[{\"name\":\"DN 150\",\"offset\":0.0,\"diameter\":0.15,\"wall\":0.006,\"bedding\":0.1}]").commit();
  a.project.setText("NB-2025-017");a.width.setText("0,40");a.depth.setText("1,00");a.length.setText("52,20");
  if(a.surface!=null)for(int i=0;i<a.surface.getCount();i++){if("Asphalt".equals(String.valueOf(a.surface.getItemAtPosition(i)))){a.surface.setSelection(i);break;}}
  // Match the illustrative pavement dimensions discussed for the reference.
  // Never write these values into production defaults.
  try {
   org.json.JSONArray surfaces=new org.json.JSONArray();
   double[] stations={0,18.4,31.0,52.2};
   PipeLayoutStore store=new PipeLayoutStore(a.getPreferences(0));
   java.util.List<PipeLayout.Pipe> pipes=store.load();
   for(int i=1;i<stations.length;i++){
    surfaces.put(new org.json.JSONObject().put("from",stations[i-1]).put("to",stations[i])
     .put("width",0.40).put("surface","Asphalt").put("topThickness",0.04).put("baseThickness",0.08));
    store.saveSectionWithSurfaces(stations[i-1],stations[i],0.40,1.00,pipes,surfaces);
   }
   a.segments=surfaces;
  }catch(org.json.JSONException e){throw new AssertionError("Invalid preview pavement fixture",e);}
  a.covering="Asphalt";
 }
 private void capture(String name) throws Exception {
  android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
  inst.waitForIdleSync();
  android.os.SystemClock.sleep(900);
  Bitmap bitmap=inst.getUiAutomation().takeScreenshot();
  assertNotNull(bitmap);
  File dir=new File(inst.getTargetContext().getFilesDir(),"ui-screenshots");
  assertTrue(dir.isDirectory()||dir.mkdirs());
  try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){
   assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
  }finally{bitmap.recycle();}
 }
 @Test public void startMenu() throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);a.showProjectStart();});
   capture("01-start-menu");
  }
 }
 private void editor(boolean full,boolean landscape,String name) throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{
    a.setRequestedOrientation(landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    seedPreview(a);a.enterProject();
   });
   android.os.SystemClock.sleep(1000);
   scenario.onActivity(a->a.editRoute(false,full));
   if(full){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     boolean checked=false;
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      if(!root.hasWindowFocus())continue;
      String[] labels={"Auswählen","Zeichnen","Bearbeiten","Maße"};
      int baseline=Integer.MIN_VALUE;
      boolean found=true;
      for(String label:labels){
       android.widget.Button button=visibleButton(root,label);
       if(button==null){found=false;break;}
       android.graphics.drawable.Drawable icon=button.getCompoundDrawables()[1];
       assertNotNull("Missing toolbar icon: "+label,icon);
       int[] location=new int[2];button.getLocationOnScreen(location);
       int top=location[1]+button.getPaddingTop();
       if(baseline==Integer.MIN_VALUE)baseline=top;
       assertTrue("Toolbar icons must share one top baseline: "+label,Math.abs(top-baseline)<=1);
       assertEquals(android.view.Gravity.TOP,button.getGravity()&android.view.Gravity.VERTICAL_GRAVITY_MASK);
      }
      if(found){checked=true;break;}
     }
     assertTrue("Drawing mode toolbar not visible",checked);
    });
   }
   capture(name);
  }
 }
 @Test public void normalPortrait() throws Exception {editor(false,false,"02-normal-portrait");}
 @Test public void normalLandscape() throws Exception {editor(false,true,"03-normal-landscape");}
 @Test public void fullPortrait() throws Exception {editor(true,false,"04-full-portrait");}
 @Test public void fullLandscape() throws Exception {editor(true,true,"05-full-landscape");}
 private android.widget.SeekBar findDimensionSlider(android.view.View view,String label){
  if(view instanceof android.widget.SeekBar&&label.equals(String.valueOf(view.getContentDescription()))&&view.isShown())return (android.widget.SeekBar)view;
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++){android.widget.SeekBar bar=findDimensionSlider(group.getChildAt(i),label);if(bar!=null)return bar;}
  }
  return null;
 }
 private org.json.JSONObject storedSection(MainActivity a,double from,double to){
  try{
   org.json.JSONArray rows=new PipeLayoutStore(a.getPreferences(0)).sections();
   for(int i=0;i<rows.length();i++){org.json.JSONObject row=rows.getJSONObject(i);if(Math.abs(row.getDouble("from")-from)<.00001&&Math.abs(row.getDouble("to")-to)<.00001)return row;}
  }catch(org.json.JSONException e){throw new AssertionError(e);}
  throw new AssertionError("Section not stored: "+from+"–"+to);
 }
 private int visibleDimensionSliders(android.view.View view){
  int count=0;
  if(view instanceof android.widget.SeekBar){
   CharSequence label=view.getContentDescription();
   if(("Breite in Metern".contentEquals(label==null?"":label)||"Tiefe in Metern".contentEquals(label==null?"":label))&&view.isShown()&&view.isEnabled())count++;
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++)count+=visibleDimensionSliders(group.getChildAt(i));
  }
  return count;
 }
 private android.view.View visibleByDescription(android.view.View view,String description){
  if(view.isShown()&&description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
  if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){android.view.View found=visibleByDescription(group.getChildAt(i),description);if(found!=null)return found;}}
  return null;
 }
 private long profileArea(android.view.View view){
  long area=0;
  if(view instanceof PipeLayoutView){android.graphics.Rect rect=new android.graphics.Rect();if(view.isShown()&&view.getGlobalVisibleRect(rect))area=(long)rect.width()*rect.height();}
  if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++)area=Math.max(area,profileArea(group.getChildAt(i)));}
  return area;
 }
 private android.view.View focusedRoot(){
  for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.hasWindowFocus())return root;
  throw new AssertionError("Focused window missing");
 }
 private boolean visibleProfile(android.view.View view){
  if(view instanceof PipeLayoutView){
   android.graphics.Rect bounds=new android.graphics.Rect();
   if(view.isShown()&&view.getGlobalVisibleRect(bounds)&&bounds.width()>80&&bounds.height()>80)return true;
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++)if(visibleProfile(group.getChildAt(i)))return true;
  }
  return false;
 }
 private android.widget.Button visibleButton(android.view.View view,String label){
  if(view instanceof android.widget.Button){
   android.widget.Button b=(android.widget.Button)view;
   android.graphics.Rect bounds=new android.graphics.Rect();
   if(label.contentEquals(b.getText())&&b.isShown()&&b.isEnabled()&&b.isClickable()&&b.getGlobalVisibleRect(bounds)&&!bounds.isEmpty())return b;
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++){
    android.widget.Button b=visibleButton(group.getChildAt(i),label);if(b!=null)return b;
   }
  }
  return null;
 }
 @androidx.test.filters.SdkSuppress(minSdkVersion=29)
 @Test public void regelprofil() throws Exception { profile(false,"06-regelprofil"); }
 @androidx.test.filters.SdkSuppress(minSdkVersion=29)
 @Test public void regelprofilLandscape() throws Exception { profile(true,"07-regelprofil-landscape"); }
 private void profile(boolean landscape,String name) throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{a.setRequestedOrientation(landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);seedPreview(a);a.enterProject();});
   android.os.SystemClock.sleep(1000);
   scenario.onActivity(a->a.editRoute(false,true));
   boolean[] opened={false};
   for(int attempt=0;attempt<40&&!opened[0];attempt++){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      android.widget.Button tab=visibleButton(root,"Regelprofil");
      if(tab!=null&&root.hasWindowFocus()&&visibleButton(root,"Zeichnungsebene")!=null){assertTrue(tab.performClick());opened[0]=true;break;}
     }
    });
    if(!opened[0])android.os.SystemClock.sleep(250);
   }
   assertTrue("Regelprofil tab not visible",opened[0]);
   boolean[] visible={false};
   for(int attempt=0;attempt<20&&!visible[0];attempt++){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      if(root.hasWindowFocus()&&visibleButton(root,"Zeichnungsebene")!=null&&visibleProfile(root)&&visibleButton(root,"Abschnitte")!=null){visible[0]=true;break;}
     }
    });
    if(!visible[0])android.os.SystemClock.sleep(250);
   }
   assertTrue("Regelprofil content not visible after switching tabs",visible[0]);
   capture(name);
   final long[] expandedArea={0};
   scenario.onActivity(a->{
    android.view.View root=focusedRoot();
    expandedArea[0]=profileArea(root);assertTrue("Drawing must be visible",expandedArea[0]>0);
    android.view.View toggle=visibleByDescription(root,"Grabenparameter und Abschnitte ausblenden");
    assertNotNull("Common collapse control",toggle);assertTrue(toggle.performClick());
   });
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(a->{
    android.view.View root=focusedRoot();
    assertEquals("Both dimension sliders hidden",0,visibleDimensionSliders(root));
    assertNull("Section selection hidden",visibleButton(root,"A2 · 12,60 m"));
    assertTrue("Drawing must gain actual area",profileArea(root)>expandedArea[0]);
   });
   capture(name+"-collapsed");
   scenario.onActivity(a->{
    android.view.View toggle=visibleByDescription(focusedRoot(),"Grabenparameter und Abschnitte einblenden");
    assertNotNull("Common restore control",toggle);assertTrue(toggle.performClick());
   });
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(a->{
    android.view.View root=focusedRoot();
    assertEquals("Both dimension sliders restored",2,visibleDimensionSliders(root));
    assertNotNull("Section selection restored",visibleButton(root,"A2 · 12,60 m"));
   });
   scenario.onActivity(a->{
    boolean stillVisible=false;
    for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
     if(root.hasWindowFocus()&&visibleButton(root,"Zeichnungsebene")!=null&&visibleProfile(root)&&visibleButton(root,"Abschnitte")!=null){stillVisible=true;break;}
    }
    assertTrue("Regelprofil must remain foreground during capture",stillVisible);
    int sliders=0;for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.hasWindowFocus())sliders+=visibleDimensionSliders(root);
    assertEquals("Both interactive trench dimension sliders must exist",2,sliders);
   });
   // Change A2 through its real slider, then check persistent isolation from A1 and A3.
   final int[] sliderLocation=new int[2];
   final int[] sliderWidth={0},sliderHeight={0};
   final String[] otherSections=new String[2];
   scenario.onActivity(a->{
    android.widget.Button selected=null;
    for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
     if(root.hasWindowFocus()){selected=visibleButton(root,"A2 · 12,60 m");if(selected!=null)break;}
    }
    assertNotNull("A2 section must be selectable",selected);assertTrue(selected.performClick());
    otherSections[0]=storedSection(a,0,18.4).toString();otherSections[1]=storedSection(a,31,52.2).toString();
   });
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(a->{
    android.widget.SeekBar bar=null;
    for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.hasWindowFocus()){bar=findDimensionSlider(root,"Breite in Metern");if(bar!=null)break;}
    assertNotNull(bar);bar.getLocationOnScreen(sliderLocation);sliderWidth[0]=bar.getWidth();sliderHeight[0]=bar.getHeight();
   });
   android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
   float x=sliderLocation[0]+sliderWidth[0]*.35f,y=sliderLocation[1]+sliderHeight[0]*.5f;
   long now=android.os.SystemClock.uptimeMillis();
   android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,x,y,0);
   android.view.MotionEvent up=android.view.MotionEvent.obtain(now,now+100,android.view.MotionEvent.ACTION_UP,x,y,0);
   try{inst.sendPointerSync(down);inst.sendPointerSync(up);}finally{down.recycle();up.recycle();}
   inst.waitForIdleSync();
   scenario.onActivity(a->{
    assertEquals("A1 must remain unchanged",otherSections[0],storedSection(a,0,18.4).toString());
    assertEquals("A3 must remain unchanged",otherSections[1],storedSection(a,31,52.2).toString());
    assertTrue("A2 width must be saved",Math.abs(storedSection(a,18.4,31).optDouble("width")-.4)>.01);
    assertEquals("A2 depth must remain unchanged",1.0,storedSection(a,18.4,31).optDouble("depth"),.00001);
   });
  }
 }
}
