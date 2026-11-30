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
    a.enterProject();
   });
   android.os.SystemClock.sleep(1000);
   scenario.onActivity(a->a.editRoute(false,full));
   capture(name);
   scenario.onActivity(a->{if(android.os.Build.VERSION.SDK_INT>=29){boolean found=false;for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){if(root.hasWindowFocus()&&visibleButton(root,"Zeichnungsebene")!=null){assertNavigationIcons(root,landscape);found=true;break;}}assertTrue("Focused editor navigation not visible",found);}});
  }
 }
 @Test public void normalPortrait() throws Exception {editor(false,false,"02-normal-portrait");}
 @Test public void normalLandscape() throws Exception {editor(false,true,"03-normal-landscape");}
 @Test public void fullPortrait() throws Exception {editor(true,false,"04-full-portrait");}
 @Test public void fullLandscape() throws Exception {editor(true,true,"05-full-landscape");}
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
 private android.widget.Button visibleAction(android.view.View view,String description){
  if(view instanceof android.widget.Button){
   android.widget.Button b=(android.widget.Button)view;
   android.graphics.Rect bounds=new android.graphics.Rect();
   if(description.contentEquals(b.getContentDescription()==null?"":b.getContentDescription())&&b.isShown()&&b.isEnabled()&&b.isClickable()&&b.getGlobalVisibleRect(bounds)&&!bounds.isEmpty())return b;
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup g=(android.view.ViewGroup)view;
   for(int i=0;i<g.getChildCount();i++){android.widget.Button b=visibleAction(g.getChildAt(i),description);if(b!=null)return b;}
  }
  return null;
 }
 private boolean visibleHeading(android.view.View view,String label){
  if(view instanceof android.widget.TextView&&!(view instanceof android.widget.Button)){
   android.graphics.Rect bounds=new android.graphics.Rect();
   if(label.contentEquals(((android.widget.TextView)view).getText())&&view.isShown()&&view.getGlobalVisibleRect(bounds)&&!bounds.isEmpty())return true;
  }
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup g=(android.view.ViewGroup)view;
   for(int i=0;i<g.getChildCount();i++)if(visibleHeading(g.getChildAt(i),label))return true;
  }
  return false;
 }
 private void assertNavigationIcons(android.view.View root,boolean landscape){
  for(String name:new String[]{"Zeichnungsebene","Regelprofil","Längsschnitt","Projektakte"}){
   android.widget.Button tab=visibleButton(root,name);
   assertNotNull("Missing navigation tab: "+name,tab);
   assertNotNull("Missing navigation icon: "+name,tab.getCompoundDrawables()[landscape?0:1]);
  }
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
 @androidx.test.filters.SdkSuppress(minSdkVersion=29)
 @Test public void regelprofil() throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);a.enterProject();});
   android.os.SystemClock.sleep(1000);
   scenario.onActivity(a->a.editRoute(false,true));
   boolean[] opened={false};
   for(int attempt=0;attempt<40&&!opened[0];attempt++){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      if(!root.hasWindowFocus())continue;
      android.widget.Button tab=visibleButton(root,"Regelprofil");
      if(tab!=null){assertTrue(tab.performClick());opened[0]=true;break;}
     }
    });
    if(!opened[0])android.os.SystemClock.sleep(250);
   }
   // Preserve the actual screen even when navigation or visibility fails.
   capture("06-regelprofil");
   assertTrue("Regelprofil tab not visible",opened[0]);
   boolean[] visible={false};
   for(int attempt=0;attempt<20&&!visible[0];attempt++){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      if(root.hasWindowFocus()&&visibleProfile(root)&&visibleHeading(root,"Abschnitte")){assertNull("Redundant Abschnitte header button",visibleButton(root,"Abschnitte"));assertNavigationIcons(root,false);assertNotNull("Profile rotation icon not visible",visibleAction(root,"Bildschirm drehen"));visible[0]=true;break;}
     }
    });
    if(!visible[0])android.os.SystemClock.sleep(250);
   }
   capture("06-regelprofil");
   assertTrue("Regelprofil content not visible after switching tabs",visible[0]);
  }
 }
 @androidx.test.filters.SdkSuppress(minSdkVersion=29)
 @Test public void projectProfileOpensSharedToolbar() throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);a.enterProject();});
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(a->{android.widget.Button tab=visibleButton(a.getWindow().getDecorView(),"Regelprofil");assertNotNull(tab);assertTrue(tab.performClick());});
   boolean[] found={false};
   for(int attempt=0;attempt<30&&!found[0];attempt++){
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{
     for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
      if(!root.hasWindowFocus()||!visibleProfile(root))continue;
      if(visibleButton(root,"Favoriten")==null||visibleButton(root,"Assistent")==null||visibleButton(root,"Speichern")==null||visibleButton(root,"Leitungsbau")==null||visibleButton(root,"Unterlagen")==null)continue;
      assertNull("Auswählen must be hidden in Regelprofil",visibleButton(root,"Auswählen"));
      assertNull("Zeichnen must be hidden in Regelprofil",visibleButton(root,"Zeichnen"));
      android.widget.Button assistant=visibleButton(root,"Assistent");
      android.view.View toolbar=(android.view.View)assistant.getParent();
      assertTrue("Assistent must be centered",Math.abs(assistant.getX()+assistant.getWidth()/2f-toolbar.getWidth()/2f)<=3f);
      assertNull("Bearbeiten must be hidden in Regelprofil",visibleButton(root,"Bearbeiten"));
      assertNull("Maße must be hidden in Regelprofil",visibleButton(root,"Maße"));
      found[0]=true;break;
     }
    });
    if(!found[0])android.os.SystemClock.sleep(250);
   }
   capture("08-project-profile-toolbar");
   assertTrue("Project Regelprofil must open with updated favorites toolbar",found[0]);
  }
 }
 @Test public void mainProfileRotationInsideDrawing() throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(a->{a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);a.enterProject();a.showPage(a.profilePage);});
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(a->{
    ProfilePageLayout ui=a.mainProfileLayout;
    assertNotNull(ui);
    assertTrue(ui.fullCross.getParent() instanceof android.widget.FrameLayout);
    android.widget.FrameLayout frame=(android.widget.FrameLayout)ui.fullCross.getParent();
    android.widget.Button rotate=visibleAction(frame,"Bildschirm drehen");
    assertNotNull("Rotation must be visible inside profile drawing",rotate);
    assertNotNull("Rotation must use a graphic icon",rotate.getCompoundDrawables()[1]);
    android.graphics.Rect canvas=new android.graphics.Rect(),button=new android.graphics.Rect();
    assertTrue(frame.getGlobalVisibleRect(canvas));
    assertTrue(rotate.getGlobalVisibleRect(button));
    assertTrue("Rotation must remain within drawing bounds",canvas.contains(button));
    assertTrue(rotate.performClick());
    assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,a.getRequestedOrientation());
   });
   InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   capture("07-regelprofil-rotation");
  }
 }

}
