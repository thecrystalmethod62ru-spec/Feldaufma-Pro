package de.feldaufmass.pro;

import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ProjectStateTest {
 @Test public void pdfScopesKeepSingleObjectDrawingSeparateFromProjectData(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String previous=activity.activeProject;
    activity.activeProject=java.util.UUID.randomUUID().toString();
    try{
     RouteSketch route=new RouteSketch(activity,"[]");
     route.singleObjects.add(new RouteSketch.SingleObject(new android.graphics.PointF(.4f,.6f),"Hausanschluss"));
     assertTrue(activity.getPreferences(0).edit().putString("routeSketch",route.encode()).commit());
     activity.l=0;activity.w=0;activity.d=0;
     int[] counts=new int[MainActivity.PdfScope.values().length];
     for(MainActivity.PdfScope scope:MainActivity.PdfScope.values()){
      File file=File.createTempFile("project-plan",".pdf",activity.getCacheDir());
      try{
       activity.writePdf(Uri.fromFile(file),scope);
       try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
           PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page first=pdf.openPage(0)){
        counts[scope.ordinal()]=pdf.getPageCount();
        assertEquals(scope==MainActivity.PdfScope.DATA?595:842,first.getWidth());
       }
      }finally{file.delete();}
     }
     assertEquals(1,counts[1]);assertEquals(counts[0]+counts[1],counts[2]);
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.deleteSharedPreferences("project_"+activity.activeProject);activity.activeProject=previous;}
   });
  }
 }
 @Test public void singleTapStoresHausanschlussWithoutCreatingARoute(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    RouteSketch sketch=new RouteSketch(activity,"[]");sketch.editable=true;
    android.widget.FrameLayout parent=new android.widget.FrameLayout(activity);
    parent.addView(sketch);sketch.layout(0,0,400,400);
    sketch.singleObjectSelected=(point,existing)->sketch.singleObjects.add(new RouteSketch.SingleObject(point,"Hausanschluss"));
    for(int action:new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP}){
     android.view.MotionEvent event=android.view.MotionEvent.obtain(10,20,action,200,200,0);
     try{sketch.onTouchEvent(event);}finally{event.recycle();}
    }
    RouteSketch restored=new RouteSketch(activity,sketch.encode());
    assertEquals(1,restored.singleObjects.size());assertEquals("Hausanschluss",restored.singleObjects.get(0).type);
    assertEquals(sketch.singleObjects.get(0).point,restored.singleObjects.get(0).point);
    assertTrue(restored.vertices.isEmpty());assertFalse(Double.isFinite(restored.measuredLength()));
    restored.vertices.add(new RouteSketch.Vertex(new android.graphics.PointF(0,0),Double.NaN));
    restored.vertices.add(new RouteSketch.Vertex(new android.graphics.PointF(1,1),5));
    RouteSketch mixed=new RouteSketch(activity,restored.encode());
    assertEquals(1,mixed.singleObjects.size());assertEquals(2,mixed.vertices.size());assertEquals(5,mixed.measuredLength(),0);
   });
  }
 }
 @Test public void fittingTextSuggestsOnlyExplicitValues(){
  java.util.List<FittingTextParser.Candidate> found=FittingTextParser.parse(
    "Bogen 22,5° DN 80, Station 12,5 m\nBogen 32°\nMuffe und Flansch\nT Stück DN 80 DN 100\nSchieber");
  assertEquals(3,found.size());assertEquals(MontageCatalog.Fitting.BEND_22_5,found.get(0).type);
  assertEquals("80",found.get(0).dn);assertEquals("12,5",found.get(0).station);
  assertEquals("",found.get(1).dn);assertEquals("",found.get(2).station);
 }
 @Test public void confirmedPipeLengthsAreIndependentOfTrenchLength(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String id=java.util.UUID.randomUUID().toString();
    try{
     org.json.JSONObject pipe=new org.json.JSONObject().put("type","Trinkwasser").put("diameter",90)
       .put("material","PE").put("sdr",11).put("installed",true).put("installedLength",2.1);
     org.json.JSONArray rows=new org.json.JSONArray().put(pipe)
       .put(new org.json.JSONObject(pipe.toString()).put("installedLength",3.2))
       .put(new org.json.JSONObject(pipe.toString()).put("installed",false).put("installedLength",80));
     android.content.SharedPreferences prefs=activity.projectStorage(id);
     assertTrue(prefs.edit().putString("extraUtilities",rows.toString()).putString("length","75").commit());
     assertEquals("Leitungen\n5,3 m  Trinkwasser · Ø 90 mm · PE · SDR 11",activity.projectMaterialText(prefs));
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.deleteSharedPreferences("project_"+id);}
   });
  }
 }
 @Test public void savedMontagePlanHasDrawingAndRegister(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String original=activity.activeProject,testId=java.util.UUID.randomUUID().toString();File file=null;
    try{
     activity.activeProject=testId;
     org.json.JSONObject fitting=new org.json.JSONObject().put("type","TEE").put("station",5).put("offset",1);
     assertTrue(activity.projectStorage(testId).edit().putString("project","Bergstraße").putString("length","12,0")
       .putString("routeSketch","[[0.1,0.2,null],[0.5,0.2,8],[0.5,0.5,4]]")
       .putString("montageFittings",new org.json.JSONArray().put(fitting).toString()).commit());
     file=File.createTempFile("montageplan",".pdf",activity.getCacheDir());
     activity.writeMontagePlan(Uri.fromFile(file));
     try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
         PdfRenderer pdf=new PdfRenderer(fd)){
      assertEquals(2,pdf.getPageCount());
      try(PdfRenderer.Page drawing=pdf.openPage(0)){assertTrue(drawing.getWidth()>drawing.getHeight());}
     }
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.activeProject=original;activity.deleteSharedPreferences("project_"+testId);if(file!=null)file.delete();}
   });
  }
 }
 @Test public void metricDxfPositionsMontageOnSharedRoute(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    try{
     RouteSketch route=new RouteSketch(activity,"[[0.1,0.5,null],[0.5,0.5,8],[0.5,0.8,4]]");
     java.io.StringWriter out=new java.io.StringWriter();
     DxfExport model=new DxfExport(out,route,true);
     assertArrayEquals(new double[]{3,-.5},model.mountingPoint(3,.5),.000001);
     assertNull(model.mountingPoint(8,.5));assertNull(model.mountingPoint(13,0));
     org.json.JSONObject tee=new org.json.JSONObject().put("type","TEE").put("station",3).put("offset",.5);
     org.json.JSONObject joint=new org.json.JSONObject().put("number","S-101").put("type","Steckverbindung").put("station",12);
     model.write("Test",new org.json.JSONArray(),new org.json.JSONArray(),new org.json.JSONArray().put(tee),new org.json.JSONArray().put(joint));
     assertTrue(out.toString().contains("T-Stueck - Station 3.000 m"));
     assertTrue(out.toString().contains("S-101 Steckverbindung - Station 12.000 m"));
    }catch(Exception e){throw new AssertionError(e);}
   });
  }
 }
 @Test public void exportConnectionsWithMissingPhotoKeepsBothPages(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String original=activity.activeProject;
    String testId=java.util.UUID.randomUUID().toString();
    File file=null;
    try{
     activity.activeProject=testId;
     org.json.JSONObject photo=new org.json.JSONObject().put("file","missing_joint_test.jpg");
     org.json.JSONObject joint=new org.json.JSONObject().put("id","j1").put("number","S-101")
         .put("type","Schweißverbindung").put("photos",new org.json.JSONArray().put(photo));
     assertTrue(activity.projectStorage(testId).edit().putString(MontageConnections.KEY,new org.json.JSONArray().put(joint).toString()).commit());
     file=File.createTempFile("joint-register",".pdf",activity.getCacheDir());
     new MontageConnections(activity).writePdf(Uri.fromFile(file));
     try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
         PdfRenderer pdf=new PdfRenderer(fd)){
      assertEquals(2,pdf.getPageCount());
     }
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.activeProject=original;activity.deleteSharedPreferences("project_"+testId);if(file!=null)file.delete();}
   });
  }
 }
 @Test public void utilityPlanLayerAndBackupPreserveSeparatePlanSheets(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String source=java.util.UUID.randomUUID().toString(),target=java.util.UUID.randomUUID().toString();
    java.util.List<File> created=new java.util.ArrayList<>();File zip=null,first=null,second=null;
    try{
     File folder=new File(activity.getFilesDir(),"photos");assertTrue(folder.isDirectory()||folder.mkdirs());
     first=File.createTempFile("schachtschein_test_",".png",folder);second=File.createTempFile("schachtschein_test_",".png",folder);
     android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888);
     try{for(File file:new File[]{first,second})try(java.io.OutputStream out=new java.io.FileOutputStream(file)){assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));}}finally{image.recycle();}
     org.json.JSONArray rows=new org.json.JSONArray();
     for(File file:new File[]{first,second})rows.put(new org.json.JSONObject().put("file",file.getName()).put("name","Gas").put("x",.2).put("y",0).put("scale",1.5).put("rotation",15).put("alpha",120).put("visible",file==first));
     android.content.SharedPreferences prefs=activity.projectStorage(source);assertTrue(prefs.edit().putString("project","Schachtscheine").putString(MainActivity.UTILITY_SHEETS_KEY,rows.toString()).commit());
     zip=File.createTempFile("utility",".zip",activity.getCacheDir());activity.writeProjectBackup(zip,prefs.getAll());
     try(java.io.InputStream in=new java.io.FileInputStream(zip)){activity.readProjectBackup(in,target,created);}
     org.json.JSONArray copy=new org.json.JSONArray(activity.projectStorage(target).getString(MainActivity.UTILITY_SHEETS_KEY,"[]"));
     assertEquals(2,copy.length());assertEquals(1.5,copy.getJSONObject(0).getDouble("scale"),0);
     assertTrue(copy.getJSONObject(0).getBoolean("visible"));assertFalse(copy.getJSONObject(1).getBoolean("visible"));
     assertNotEquals(first.getName(),copy.getJSONObject(0).getString("file"));
     assertTrue(new File(folder,copy.getJSONObject(0).getString("file")).isFile());
     RouteSketch sketch=new RouteSketch(activity,"[[0.1,0.2,null],[0.5,0.2,10]]");String before=sketch.encode();
     sketch.setVisibleLayers(RouteSketch.LAYER_SCHACHTSCHEINE);assertTrue(sketch.layerVisible(RouteSketch.LAYER_SCHACHTSCHEINE));assertFalse(sketch.layerVisible(RouteSketch.LAYER_ROUTE));assertEquals(before,sketch.encode());
    }catch(Exception e){throw new AssertionError(e);}
    finally{if(zip!=null)zip.delete();if(first!=null)first.delete();if(second!=null)second.delete();for(File file:created)file.delete();activity.deleteSharedPreferences("project_"+source);activity.deleteSharedPreferences("project_"+target);}
   });
  }
 }
 @Test public void restoreMetricProjectWithPipesAndBranches(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String source=java.util.UUID.randomUUID().toString(),target=java.util.UUID.randomUUID().toString();
    File zip=null;
    try{
     android.content.SharedPreferences prefs=activity.projectStorage(source);
     assertTrue(prefs.edit().putString("project","Hangweg").putInt("metricOverlapMode",2)
         .putBoolean("metricIncludeCorners",true).putString("metricPipeMinGap","0.12").commit());
     new PipeLayoutStore(prefs).save(java.util.Collections.singletonList(new PipeLayout.Pipe("TW",.1,.16,.01,.2,.12,.8,true)));
     new RouteBranchStore(prefs).save(java.util.Collections.singletonList(new RouteBranch("a","Haus 2",4,.8,1.2,"Pflaster",new double[]{3},new double[]{90})));
     zip=File.createTempFile("metric",".zip",activity.getCacheDir());
     activity.writeProjectBackup(zip,prefs.getAll());
     try(java.io.InputStream in=new java.io.FileInputStream(zip)){
      activity.readProjectBackup(in,target,new java.util.ArrayList<>());
     }
     android.content.SharedPreferences copy=activity.projectStorage(target);
     assertEquals("Hangweg (Import)",copy.getString("project",""));
     assertEquals(2,copy.getInt("metricOverlapMode",0));assertTrue(copy.getBoolean("metricIncludeCorners",false));
     assertEquals("0.12",copy.getString("metricPipeMinGap",""));
     PipeLayout.Pipe pipe=new PipeLayoutStore(copy).load().get(0);
     assertTrue(pipe.fixed);assertEquals(.1,pipe.offset,0);assertEquals(.8,pipe.minCover,0);
     RouteBranch branch=new RouteBranchStore(copy).load().get(0);
     assertEquals("a",branch.id);assertEquals(3,branch.length(),0);
    }catch(Exception e){throw new AssertionError(e);}
    finally{if(zip!=null)zip.delete();activity.deleteSharedPreferences("project_"+source);activity.deleteSharedPreferences("project_"+target);}
   });
  }
 }
 @Test public void materialListCountsOnlyConfirmedInstallations(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    try{
     org.json.JSONObject fitting=new org.json.JSONObject().put("type","TEE").put("dn","80").put("material","PE");
     org.json.JSONArray rows=new org.json.JSONArray().put(fitting);
     assertEquals("",activity.montageMaterialText(rows));
     fitting.put("installed",true);
     rows.put(new org.json.JSONObject(fitting.toString())).put(new org.json.JSONObject(fitting.toString()).put("dn","100"));
     assertEquals("1 Stk.  T-Stück · DN 100 · PE\n2 Stk.  T-Stück · DN 80 · PE",activity.montageMaterialText(rows));
     fitting.put("installed",false);
     assertEquals("1 Stk.  T-Stück · DN 100 · PE\n1 Stk.  T-Stück · DN 80 · PE",activity.montageMaterialText(rows));
    }catch(org.json.JSONException e){throw new AssertionError(e);}
   });
  }
 }
 @Test public void routeProfileSnapshotsRestoreTruncatedRanges() throws Exception {
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String original=activity.activeProject,id=java.util.UUID.randomUUID().toString();
    org.json.JSONArray originalSegments=activity.segments;
    try{
     activity.activeProject=id;
     RouteSketch route=new RouteSketch(activity,"[[0.1,0.1,null],[0.5,0.1,5],[0.8,0.1,5]]");
     String full=route.encode();
     route.vertices.remove(2);
     String shortened=route.encode();
     android.content.SharedPreferences prefs=activity.getPreferences(0);
     org.json.JSONArray surfaces=new org.json.JSONArray("[{\"from\":0,\"to\":10,\"surface\":\"Asphalt\"}]");
     org.json.JSONArray profiles=new org.json.JSONArray("[{\"from\":0,\"to\":10,\"width\":0.8,\"depth\":1.4,\"pipes\":[]}]");
     activity.segments=surfaces;
     assertTrue(prefs.edit().putString("segments",surfaces.toString()).putString(PipeLayoutStore.SECTION_KEY,profiles.toString()).commit());
     android.content.SharedPreferences.Editor edit=prefs.edit();
     activity.segments=activity.stageRouteProfileRemap(full,shortened,edit,false);
     assertTrue(edit.commit());
     assertEquals(5,activity.segments.getJSONObject(0).getDouble("to"),0);
     edit=prefs.edit();
     activity.segments=activity.stageRouteProfileRemap(shortened,full,edit,true);
     assertTrue(edit.commit());
     assertEquals(surfaces.toString(),activity.segments.toString());
     assertEquals(profiles.toString(),prefs.getString(PipeLayoutStore.SECTION_KEY,""));
     edit=prefs.edit();
     activity.segments=activity.stageRouteProfileRemap(full,shortened,edit,true);
     assertTrue(edit.commit());
     assertEquals(5,activity.segments.getJSONObject(0).getDouble("to"),0);
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.activeProject=original;activity.segments=originalSegments;activity.deleteSharedPreferences("project_"+id);}
   });
  }
 }
 @Test public void routeHistoryDistinguishesRestorationFromNewEdits(){
  MainActivity.RouteEditHistory history=new MainActivity.RouteEditHistory("a");
  history.record("b");
  assertFalse(history.restored);
  assertEquals("a",history.step(false));
  assertTrue(history.restored);
  history.record("a");
  assertTrue(history.restored);
  assertEquals("b",history.step(true));
  assertTrue(history.restored);
  history.record("c");
  assertFalse(history.restored);
  assertTrue(history.redo.isEmpty());
 }
 @Test public void routeEditorUndoRedoPreservesMetadata(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    String saved=activity.routeData();
    RouteSketch route=new RouteSketch(activity,"[[0.2,0.2,null],[0.6,0.4,12.5]]");
    RouteSketch.Vertex point=route.vertices.get(1);
    point.name="KVS";point.latitude=52;point.longitude=11;point.accuracy=.4;point.photos.put("point.jpg");
    String original=route.encode(),id=point.id;
    MainActivity.RouteEditHistory history=new MainActivity.RouteEditHistory(original);
    history.record(original);assertTrue(history.undo.isEmpty());
    route.movePoint(1,new android.graphics.PointF(.7f,.5f));history.record(route.encode());
    String moved=route.encode();
    point.metres=17;history.record(route.encode());String measured=route.encode();
    route.vertices.remove(1);history.record(route.encode());
    assertEquals(measured,history.step(false));
    assertEquals(moved,history.step(false));
    RouteSketch restored=new RouteSketch(activity,history.step(false));
    RouteSketch.Vertex v=restored.vertices.get(1);
    assertEquals(id,v.id);assertEquals("KVS",v.name);assertEquals("point.jpg",v.photos.optString(0));
    assertEquals(52,v.latitude,0);assertEquals(11,v.longitude,0);assertEquals(.4,v.accuracy,0);
    assertEquals(12.5,restored.measuredLength(),0);assertEquals(.6,v.point.x,.00001);
    assertEquals(moved,history.step(true));assertEquals(measured,history.step(true));
    restored.vertices.get(1).metres=30;history.record(restored.encode());assertTrue(history.redo.isEmpty());
    for(int j=0;j<60;j++){restored.vertices.get(1).metres=100+j;history.record(restored.encode());}
    assertEquals(50,history.undo.size());
    assertEquals(saved,activity.routeData());
   });
  }
 }
 @Test public void projectsRemainIsolatedAcrossRecreation(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   String a=java.util.UUID.randomUUID().toString(),b=java.util.UUID.randomUUID().toString();
   final String[] original=new String[1],legacyRoute=new String[1],routeA=new String[1];
   scenario.onActivity(activity->{
    original[0]=activity.projectRegistry().getString("active",MainActivity.LEGACY_PROJECT);
    legacyRoute[0]=activity.projectStorage(MainActivity.LEGACY_PROJECT).getString("routeSketch","[]");
   });
   try{
    scenario.onActivity(activity->{
     RouteSketch route=new RouteSketch(activity,"[[0.2,0.2,null],[0.6,0.4,12.5]]");
     route.vertices.get(1).name="KVS";route.vertices.get(1).photos.put("isolated_test.jpg");
     route.vertices.get(1).latitude=52;route.vertices.get(1).longitude=11;route.vertices.get(1).accuracy=.4;
     routeA[0]=route.encode();
     assertTrue(activity.projectStorage(a).edit().putString("project","Projekt A").putString("routeSketch",routeA[0]).putString("width","1.2").putString("objects","[{\"station\":5,\"type\":\"KVS\"}]").commit());
     assertTrue(activity.projectStorage(b).edit().putString("project","Projekt B").putString("width","0.8").commit());
     assertTrue(activity.projectRegistry().edit().putString("active",a).commit());
    });
    scenario.recreate();
    scenario.onActivity(activity->{
     assertEquals(a,activity.activeProject);assertEquals("Projekt A",activity.project.getText().toString());
     assertEquals("1.2",activity.width.getText().toString());assertEquals(routeA[0],activity.routeData());
     assertEquals(1,activity.objects.length());
     assertTrue(activity.projectRegistry().edit().putString("active",b).commit());
    });
    scenario.recreate();
    scenario.onActivity(activity->{
     assertEquals(b,activity.activeProject);assertEquals("Projekt B",activity.project.getText().toString());
     assertEquals("0.8",activity.width.getText().toString());assertEquals("[]",activity.routeData());
     assertEquals(0,activity.objects.length());
     assertTrue(activity.saveRoute(new RouteSketch(activity,"[[0.1,0.1,null],[0.8,0.8,30]]")));
     assertTrue(activity.projectRegistry().edit().putString("active",a).commit());
    });
    scenario.recreate();
    scenario.onActivity(activity->{
     assertEquals(routeA[0],activity.routeData());
     RouteSketch route=new RouteSketch(activity,activity.routeData());
     assertEquals(12.5,route.measuredLength(),0);assertEquals("KVS",route.vertices.get(1).name);
     assertEquals("isolated_test.jpg",route.vertices.get(1).photos.optString(0));assertEquals(.4,route.vertices.get(1).accuracy,0);
     assertEquals(legacyRoute[0],activity.projectStorage(MainActivity.LEGACY_PROJECT).getString("routeSketch","[]"));
     assertEquals(30,new RouteSketch(activity,activity.projectStorage(b).getString("routeSketch","[]")).measuredLength(),0);
    });
   }finally{
    scenario.onActivity(activity->{
     activity.projectRegistry().edit().putString("active",original[0]).commit();
     activity.deleteSharedPreferences("project_"+a);activity.deleteSharedPreferences("project_"+b);
    });
   }
  }
 }
 @Test public void drawingLayersAreIndependentOfSavedRouteGeometry(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    int original=activity.drawingLayers();
    String savedRoute=activity.routeData();
    String savedGps=activity.gpsTrack().toString();
    String savedReference=activity.importedGpsReference().toString();
    RouteSketch route=new RouteSketch(activity,"[[0.2,0.5,null],[0.8,0.5,20]]");
    String geometry=route.encode();
    int mask=RouteSketch.LAYER_GPS_TRACK|RouteSketch.LAYER_GPS_REFERENCE;
    try{
     assertTrue(activity.applyDrawingLayers(mask));
     assertEquals(mask,activity.drawingLayers());
     assertEquals(mask,activity.livePreview.visibleLayers);
     assertFalse(activity.livePreview.layerVisible(RouteSketch.LAYER_ROUTE));
     assertTrue(activity.livePreview.layerVisible(RouteSketch.LAYER_GPS_TRACK));
     assertTrue(activity.livePreview.layerVisible(RouteSketch.LAYER_GPS_REFERENCE));
     route.setVisibleLayers(mask);
     route.darkPreview=true;
     assertEquals(geometry,route.encode());
     assertEquals(20,route.measuredLength(),0);
     assertEquals(savedRoute,activity.routeData());
     assertEquals(savedGps,activity.gpsTrack().toString());
     assertEquals(savedReference,activity.importedGpsReference().toString());
    }finally{assertTrue(activity.applyDrawingLayers(original));}
   });
  }
 }
 @Test public void gpsUndoPreservesLaterMetadata(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    RouteSketch route=new RouteSketch(activity,"[[0.2,0.5,null],[0.8,0.5,20]]");
    RouteSketch.Vertex v=route.vertices.get(1);
    v.latitude=52;v.longitude=11;v.accuracy=.4;v.rememberGpsMove();
    v.point.set(.7f,.6f);v.latitude=52.001;v.name="KVS";v.photos.put("photo.jpg");v.metres=21;
    RouteSketch restored=new RouteSketch(activity,route.encode());
    RouteSketch.Vertex p=restored.vertices.get(1);
    assertTrue(p.undoGpsMove());assertEquals(.8,p.point.x,.0001);assertEquals(.5,p.point.y,.0001);
    assertEquals(52,p.latitude,0);assertEquals(11,p.longitude,0);assertEquals(.4,p.accuracy,0);
    assertEquals("KVS",p.name);assertEquals("photo.jpg",p.photos.optString(0));assertEquals(21,p.metres,0);
    assertFalse(p.undoGpsMove());
   });
  }
 }
 @Test public void gpsCalibrationAndPointMetadata(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    RouteSketch route=new RouteSketch(activity,"[[0.2,0.5,null],[0.8,0.5,20],[0.5,0.7,10]]");
    RouteSketch.Vertex a=route.vertices.get(0),b=route.vertices.get(1),c=route.vertices.get(2);
    a.latitude=b.latitude=52;a.longitude=11;b.longitude=11.001;a.accuracy=b.accuracy=.5;
    assertTrue(RouteSketch.preciseGps(.5));assertFalse(RouteSketch.preciseGps(.51));assertFalse(RouteSketch.preciseGps(Double.NaN));
    android.graphics.PointF target=route.gpsPosition(52,11.0005,2);
    assertNotNull(target);assertEquals(.5,target.x,.0001);assertEquals(.5,target.y,.0001);
    c.name="Hausanschluss 12";c.photos.put("test.jpg");c.latitude=52;c.longitude=11.0005;c.accuracy=.4;
    RouteSketch restored=new RouteSketch(activity,route.encode());
    assertEquals("Hausanschluss 12",restored.vertices.get(2).name);
    assertEquals("test.jpg",restored.vertices.get(2).photos.optString(0));
    assertEquals(.4,restored.vertices.get(2).accuracy,0);
    assertEquals(30,restored.measuredLength(),0);
    b.accuracy=.51;assertNull(route.gpsPosition(52,11.0005,2));
   });
  }
 }
 @Test public void startupRequiresProjectOnlyOnce(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    assertFalse(activity.projectChosen);
    assertFalse(activity.shell.isShown());
    assertFalse(activity.saveDraft());
    activity.enterProject();
    assertTrue(activity.projectChosen);
    assertNull(activity.project.getParent());
    activity.showPage(activity.profilePage);
    assertTrue(activity.profilePage.isShown());
   });
   scenario.recreate();
   scenario.onActivity(activity->{assertTrue(activity.projectChosen);assertTrue(activity.shell.isShown());});
  }
 }
 @Test public void contentClearsVisibleSystemBars(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->activity.enterProject());
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(activity->{
    androidx.core.view.WindowInsetsCompat windowInsets=
      androidx.core.view.ViewCompat.getRootWindowInsets(activity.shell);
    assertNotNull(windowInsets);
    androidx.core.graphics.Insets bars=windowInsets.getInsets(
       androidx.core.view.WindowInsetsCompat.Type.systemBars()
       |androidx.core.view.WindowInsetsCompat.Type.displayCutout());
    assertTrue(bars.top>0);
    assertEquals(bars.top,activity.shell.getPaddingTop());
    assertEquals(bars.bottom,activity.shell.getPaddingBottom());
    assertEquals(bars.left,activity.shell.getPaddingLeft());
    assertEquals(bars.right,activity.shell.getPaddingRight());
    assertTrue(activity.body.getBottom()<=activity.shell.getHeight()-bars.bottom);
   });
  }
 }
 private org.json.JSONObject areaAnsatz(double from,double to,String mode,double quantity)throws Exception{
  return new org.json.JSONObject().put("kind","segment").put("mode",mode).put("unit","m²").put("quantity",quantity)
   .put("snapshot",new org.json.JSONObject().put("from",from).put("to",to).toString());
 }
 @Test public void mainRouteOverlapSeparatesControlAreaFromGrossQuantities(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    try{
     RouteSketch corner=new RouteSketch(activity,"[[0.1,0.2,null],[0.5,0.2,10],[0.5,0.6,10]]");
     org.json.JSONArray profiles=new org.json.JSONArray();
     StripOverlap.Result check=MainActivity.mainRouteOverlap(corner,20,2,1,profiles);
     assertEquals(40,check.gross,0.001);assertEquals(39,check.net,0.001);assertEquals(1,check.overlap,0.001);
     assertEquals(40,MainActivity.mainTrenchQuantities(20,2,1,profiles)[0],0.001);
     RouteSketch straight=new RouteSketch(activity,"[[0.1,0.2,null],[0.5,0.2,10],[0.9,0.2,10]]");
     profiles.put(new org.json.JSONObject().put("from",5).put("to",15).put("width",3).put("depth",1));
     StripOverlap.Result variable=MainActivity.mainRouteOverlap(straight,20,2,1,profiles);
     assertEquals(50,variable.gross,0.001);assertEquals(0,variable.overlap,0.001);
     try{MainActivity.mainRouteOverlap(straight,25,2,1,profiles);fail("Mismatched lengths must not be used");}catch(IllegalArgumentException expected){}
    }catch(Exception e){throw new AssertionError(e);}
   });
  }
 }
 @Test public void measuredPdfCopyMatchesMetricDxfWithoutChangingOriginal(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    RouteSketch original=new RouteSketch(activity,"[[0.1,0.2,null],[0.5,0.2,10],[0.5,0.6,20]]");
    String before=original.encode();
    assertFalse(Double.isFinite(original.uniformMetresPerUnit()));
    RouteSketch scaled=activity.measuredExportRoute(original);
    assertNotNull(scaled);assertEquals(before,original.encode());
    double factor=scaled.uniformMetresPerUnit();assertTrue(Double.isFinite(factor));
    DxfExport dxf=new DxfExport(new java.io.StringWriter(),original,true);
    for(int i=1;i<scaled.vertices.size();i++){
     android.graphics.PointF a=scaled.vertices.get(i-1).point,b=scaled.vertices.get(i).point;
     double[] x=dxf.vertices.get(i-1),y=dxf.vertices.get(i);
     assertEquals(y[0]-x[0],(b.x-a.x)*factor,0.0001);
     assertEquals(y[1]-x[1],(a.y-b.y)*factor,0.0001);
    }
    assertNull(activity.measuredExportRoute(new RouteSketch(activity,"[[0.1,0.2,null],[0.5,0.2,null]]")));
   });
  }
 }
 @Test public void surfaceReportsUseSameValuesInPdfAndDialogs(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    org.json.JSONArray original=activity.segments;double oldLength=activity.l,oldTop=activity.topThickness,oldBase=activity.base;String oldCover=activity.covering;
    try{
     activity.l=20;activity.covering="Asphalt";activity.topThickness=.12;activity.base=.2;
     activity.segments=new org.json.JSONArray()
      .put(new org.json.JSONObject().put("from",0).put("to",10).put("width",1).put("cutWidth",1.5).put("surface","Asphalt"))
      .put(new org.json.JSONObject().put("from",10).put("to",20).put("width",1).put("surface","Pflaster"));
     String area=activity.surfaceAreaReport(),volume=activity.surfaceVolumeReport(),pdf=activity.surfaceReportForExport();
     assertTrue(area.contains("Nachschnitt zusätzlich: 5,000 m²"));
     assertTrue(volume.contains("Deckschicht: 1,800 m³"));
     assertTrue(volume.contains("Deckschichtstärke fehlt"));
     assertTrue(pdf.contains(area));assertTrue(pdf.contains(volume));
     activity.segments.put(new org.json.JSONObject().put("from",5).put("to",7).put("width",1));
     assertTrue(activity.surfaceReportForExport().contains("Mengen offen"));
    }catch(Exception e){throw new AssertionError(e);}
    finally{activity.segments=original;activity.l=oldLength;activity.covering=oldCover;activity.topThickness=oldTop;activity.base=oldBase;}
   });
  }
 }
 @Test public void shoringTotalsRemainOpenWhenSavedSectionsConflict(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    android.content.SharedPreferences prefs=activity.getPreferences(0);
    String original=prefs.getString("metricVerbauSections",null);double oldLength=activity.l;
    try{
     activity.l=20;
     assertTrue(prefs.edit().putString("metricVerbauSections","[[0,10,1,0],[5,15,0,2]]").commit());
     assertTrue(activity.shoringReport().contains("gesamt: 30,00 m²"));
     assertTrue(prefs.edit().putString("metricVerbauSections","[[0,10,1,0],[5,15,2,0]]").commit());
     assertTrue(activity.shoringReport().contains("Gesamtmenge offen"));
     assertFalse(activity.shoringReport().contains("gesamt:"));
     activity.l=8;
     assertTrue(activity.shoringReport().contains("Gesamtmenge offen"));
    }finally{
     activity.l=oldLength;
     android.content.SharedPreferences.Editor restore=prefs.edit();
     if(original==null)restore.remove("metricVerbauSections");else restore.putString("metricVerbauSections",original);
     assertTrue(restore.commit());
    }
   });
  }
 }
 @Test public void reinstatementIntervalsRespectProfileWidthsAndExplicitCut() throws Exception {
  org.json.JSONArray profiles=new org.json.JSONArray().put(new org.json.JSONObject().put("from",5).put("to",10).put("width",2).put("depth",1));
  org.json.JSONArray surfaces=new org.json.JSONArray().put(new org.json.JSONObject().put("from",8).put("to",12).put("cutWidth",3));
  java.util.List<double[]> parts=MainActivity.cutIntervals(20,1,1,.2,.3,profiles,surfaces);
  double area=0,length=0;for(double[] part:parts){length+=part[0];area+=part[0]*part[1];}
  assertEquals(20,length,1e-9);assertEquals(39,area,1e-9);
  surfaces.put(new org.json.JSONObject().put("from",9).put("to",15).put("cutWidth",2));
  try{MainActivity.cutIntervals(20,1,1,.2,.3,profiles,surfaces);fail("Overlapping surface sections must be rejected");}
  catch(IllegalArgumentException expected){}
 }
 @Test public void changingTrenchProfilesUseSameAreaVolumeAndRebDimensions() throws Exception {
  org.json.JSONArray profiles=new org.json.JSONArray()
   .put(new org.json.JSONObject().put("from",15).put("to",20).put("width",2).put("depth",1))
   .put(new org.json.JSONObject().put("from",5).put("to",10).put("width",1.5).put("depth",2));
  double[] quantities=MainActivity.mainTrenchQuantities(20,1,1,profiles);
  assertEquals(27.5,quantities[0],0.000001);
  assertEquals(35,quantities[1],0.000001);
  assertEquals(java.util.Arrays.asList("5*1=","5*1,5=","5*1=","5*2="),
   MainActivity.trenchRebFormulas(20,1,1,profiles,false));
  assertEquals(java.util.Arrays.asList("5*1*1=","5*1,5*2=","5*1*1=","5*2*1="),
   MainActivity.trenchRebFormulas(20,1,1,profiles,true));
  profiles.put(new org.json.JSONObject().put("from",8).put("to",12).put("width",1).put("depth",1));
  try{MainActivity.mainTrenchQuantities(20,1,1,profiles);fail("Overlapping profiles must not yield a total");}
  catch(IllegalArgumentException expected){}
 }
 @Test public void overlappingTrenchAndReinstatementAreasAreNotAdded() throws Exception {
  org.json.JSONObject trench=areaAnsatz(0,10,"area",10),cut=areaAnsatz(0,10,"cut",15);
  org.json.JSONObject next=areaAnsatz(10,20,"cut",15),partial=areaAnsatz(9,12,"area",3);
  assertTrue(MainActivity.duplicateSegmentArea(trench,cut));
  assertTrue(MainActivity.duplicateSegmentArea(trench,partial));
  assertFalse(MainActivity.duplicateSegmentArea(trench,next));
  org.json.JSONObject position=new org.json.JSONObject().put("unit","m²");
  position.put("ansatz",new org.json.JSONArray().put(trench).put(next));
  assertEquals(25,MainActivity.sumAnsatz(position),0);
  position.put("ansatz",new org.json.JSONArray().put(trench).put(cut));
  assertTrue(Double.isNaN(MainActivity.sumAnsatz(position)));
  position.put("ansatz",new org.json.JSONArray().put(trench).put(partial));
  assertTrue(Double.isNaN(MainActivity.sumAnsatz(position)));
 }
 @Test public void sectionProfileAndSurfaceSaveTogetherAndRejectOverlap() throws Exception {
  android.content.Context context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
  String name="test_section_atomic_"+java.util.UUID.randomUUID();
  android.content.SharedPreferences prefs=context.getSharedPreferences(name,0);
  try{
   PipeLayoutStore store=new PipeLayoutStore(prefs);
   org.json.JSONArray surfaces=new org.json.JSONArray("[{\"from\":0,\"to\":5,\"width\":1.2,\"surface\":\"Asphalt\"}]");
   store.saveSectionWithSurfaces(0,5,1.2,1.5,java.util.Collections.emptyList(),surfaces);
   String saved=store.sections().toString();
   assertEquals(1.2,store.sections().getJSONObject(0).getDouble("width"),0);
   assertEquals(surfaces.toString(),prefs.getString("segments",""));
   try{
    store.saveSectionWithSurfaces(3,8,2,2,java.util.Collections.emptyList(),new org.json.JSONArray());
    fail("Overlapping profile must be rejected");
   }catch(IllegalArgumentException expected){}
   assertEquals(saved,store.sections().toString());
   assertEquals(surfaces.toString(),prefs.getString("segments",""));
  }finally{context.deleteSharedPreferences(name);}
 }
 @Test public void inactiveMaterialFieldsDoNotBlockValidProfile(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    activity.length.setText("20");activity.width.setText("1");activity.depth.setText("1.2");
    activity.baseInput.setText("");activity.pipeInput.setText("");activity.leftInput.setText("");activity.rightInput.setText("");
    activity.stoneLength.setText("ungültig");activity.stoneDepth.setText("ungültig");
    activity.asphaltInput.setText("0.12");activity.surface.setSelection(1);
    assertTrue(activity.validProfileForAutosave());
    activity.asphaltInput.setText("2");
    assertFalse(activity.validProfileForAutosave());
    activity.surface.setSelection(4);
    assertTrue(activity.validProfileForAutosave());
    activity.surface.setSelection(2);
    assertFalse(activity.validProfileForAutosave());
   });
  }
 }
 @Test public void routeLengthDifferenceIsReportedWithoutOverwritingConfirmedLength(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    android.content.SharedPreferences prefs=activity.getPreferences(0);
    String original=prefs.getString("length",null);
    try{
     assertTrue(prefs.edit().putString("length","20").commit());
     assertTrue(activity.routeLengthWarning(25).contains("Abweichung"));
     assertEquals("",activity.routeLengthWarning(20));
     assertEquals("",activity.routeLengthWarning(Double.NaN));
     assertEquals("20",prefs.getString("length",""));
    }finally{
     android.content.SharedPreferences.Editor restore=prefs.edit();
     if(original==null)restore.remove("length");else restore.putString("length",original);
     assertTrue(restore.commit());
    }
   });
  }
 }
 @Test public void surfaceOptionsFollowMaterialAndOptionalCatalog(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    activity.enterProject();
    activity.showPage(activity.measurePage);
    activity.surface.setSelection(0);
   });
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(activity->{
    assertTrue(activity.surface.isShown());
    assertFalse(activity.belagsToggle.isShown());
    assertFalse(activity.stoneLength.isShown());
    assertFalse(activity.asphaltInput.isShown());
    assertFalse(activity.handling.isShown());
    android.widget.LinearLayout oldBelag=(android.widget.LinearLayout)activity.handling.getParent();
    android.widget.LinearLayout catalog=(android.widget.LinearLayout)oldBelag.getParent();
    expandFold(catalog);
    assertFalse(activity.handling.isShown());
    expandFold(oldBelag);
    assertTrue(activity.underlying.isShown());
    assertTrue(activity.handling.isShown());
    expandFold(catalog);
    assertFalse(activity.handling.isShown());
    activity.surface.setSelection(2);
   });
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(activity->{
    assertTrue(activity.belagsToggle.isShown());
    assertTrue(activity.stoneLength.isShown());
    assertFalse(activity.asphaltInput.isShown());
    activity.stoneColor.setText("Grau");
    activity.belagsToggle.performClick();
    assertFalse(activity.stoneColor.isShown());
    activity.openBelagsDetails();
    assertTrue(activity.stoneColor.isShown());
    assertEquals("Grau",activity.stoneColor.getText().toString());
    activity.surface.setSelection(1);
   });
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   scenario.onActivity(activity->{
    assertTrue(activity.asphaltInput.isShown());
    assertFalse(activity.belagsToggle.isShown());
    assertFalse(activity.stoneColor.isShown());
   });
  }
 }
 private void expandFold(android.widget.LinearLayout content){
  android.widget.LinearLayout parent=(android.widget.LinearLayout)content.getParent();
  android.view.View toggle=parent.getChildAt(parent.indexOfChild(content)-1);
  assertTrue(toggle instanceof android.widget.Button);
  assertTrue(toggle.performClick());
 }
 @Test public void detailHistoryAndExportUseSavedGeometry() throws Exception {
  try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
   scenario.onActivity(activity -> {
    try { verifyProjectState(activity); } catch (Exception e) { throw new AssertionError(e); }
   });
   scenario.recreate();
   scenario.onActivity(activity -> {
    assertEquals(2, activity.objects.length());
    assertTrue(activity.undoObjectsButton.isEnabled());
    assertFalse(activity.redoObjectsButton.isEnabled());
    activity.undoObjectsButton.performClick();
    assertEquals(1, activity.objects.length());
   });
  }
  try (ActivityScenario<MainActivity> reopened = ActivityScenario.launch(MainActivity.class)) {
   reopened.onActivity(activity -> {
    activity.enterProject();
    assertTrue(activity.redoObjectsButton.isEnabled());
    activity.redoObjectsButton.performClick();
    assertEquals(2, activity.objects.length());
    assertEquals(8, activity.objects.optJSONObject(1).optDouble("station"), 0);
    activity.undoObjectsButton.performClick();
    activity.objectStation.setText("9");
    activity.addObject();
   });
   reopened.recreate();
   reopened.onActivity(activity -> {
    assertFalse(activity.redoObjectsButton.isEnabled());
    assertEquals(9, activity.objects.optJSONObject(1).optDouble("station"), 0);
    activity.objectStation.setText("2");
    activity.addObject();
    assertEquals("3",activity.overviewValues[3].getText().toString());
    android.widget.Button first=(android.widget.Button)activity.stationRows.getChildAt(0);
    assertTrue(first.getText().toString().startsWith("2,00 m"));
    android.widget.Button projectFile=activity.sheetTabs.get(activity.projectFilePage);
     assertNotNull(projectFile);
     assertTrue(projectFile.performClick());
     assertTrue(activity.projectFilePage.isShown());
     java.util.ArrayList<android.view.View> quantityActions=new java.util.ArrayList<>();
     activity.projectFilePage.findViewsWithText(quantityActions,"Mengen",android.view.View.FIND_VIEWS_WITH_TEXT);
     android.widget.Button quantityAction=null;
     for(android.view.View view:quantityActions){if(view instanceof android.widget.Button&&"Mengen".contentEquals(((android.widget.Button)view).getText())){quantityAction=(android.widget.Button)view;break;}}
     assertNotNull("Mengen action in Projektakte",quantityAction);
     assertTrue(quantityAction.performClick());
     assertTrue(activity.quantityPage.isShown());
     assertTrue(projectFile.isSelected());
    activity.sheetTabs.get(activity.planPage).performClick();
    assertTrue(activity.planPage.isShown());
    activity.undoObjectsButton.performClick();
    assertEquals("2",activity.overviewValues[3].getText().toString());
    assertTrue(((android.widget.Button)activity.stationRows.getChildAt(0)).getText().toString().startsWith("5,00 m"));
   });
  }
 }
 @Test public void savedPointsCanBeRealignedWithoutLosingMeasuresOrPhotos(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{
    RouteSketch original=new RouteSketch(activity,"[[0.4,0.4],[0.7,0.6,4.25]]");
    String id=original.vertices.get(1).id;
    original.vertices.get(1).photos.put("punkt_test.jpg");
    for(int angle=0;angle<=90;angle+=15){
     RouteSketch edited=new RouteSketch(activity,original.encode());
     edited.angle=angle;
     edited.movePoint(1,new android.graphics.PointF(.1f,.8f));
     RouteSketch reopened=new RouteSketch(activity,edited.encode());
     android.graphics.PointF p=reopened.vertices.get(1).point,a=reopened.vertices.get(0).point;
     assertEquals(angle,Math.toDegrees(Math.atan2(Math.abs(p.y-a.y),Math.abs(p.x-a.x))),.001);
     assertEquals(4.25,reopened.measuredLength(),0);
     assertEquals(id,reopened.vertices.get(1).id);
     assertEquals("punkt_test.jpg",reopened.vertices.get(1).photos.optString(0));
    }
   });
  }
 }
 @androidx.test.filters.SdkSuppress(minSdkVersion=29)
 @Test public void fullscreenSaveReopensWithMeasuredRouteAndSurfaceBoundary(){
  String projectId=java.util.UUID.randomUUID().toString();
  String[] original=new String[1],expectedRoute=new String[1];
  String surfaces="[{\"from\":0,\"to\":4,\"surface\":\"Asphalt\"},{\"from\":4,\"to\":10,\"surface\":\"Pflaster\"}]";
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   try{
    scenario.onActivity(activity->{
     original[0]=activity.activeProject;
     assertTrue(activity.projectStorage(projectId).edit().putString("segments",surfaces)
      .putString("routeSketch","[[0.1,0.1,null],[0.5,0.1,4],[0.5,0.7,null]]").commit());
     assertTrue(activity.projectRegistry().edit().putString("active",projectId).commit());
    });
    scenario.recreate();
    scenario.onActivity(activity->{
      activity.editRoute(false,true);
      RouteSketch route=null;
      for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
       RouteSketch found=fullscreenSketch(root);
       if(found!=null)route=found;
      }
      assertNotNull("Trasse im Vollbild",route);
      route.vertices.get(2).metres=6;
      route.changed.run();
      expectedRoute[0]=route.encode();
      java.util.ArrayList<android.view.View> matches=new java.util.ArrayList<>();
      route.getRootView().findViewsWithText(matches,"Speichern",android.view.View.FIND_VIEWS_WITH_TEXT);
      android.widget.Button save=null;
      for(android.view.View candidate:matches){
       if(candidate instanceof android.widget.Button && candidate.isShown()){
        assertNull("Mehrere sichtbare Speichern-Schaltflächen",save);
        save=(android.widget.Button)candidate;
       }
      }
      assertNotNull("Speichern im Vollbild",save);
      assertTrue(save.performClick());
     });
    scenario.recreate();
    scenario.onActivity(activity->{
     assertEquals(projectId,activity.activeProject);
     assertEquals(expectedRoute[0],activity.routeData());
     assertEquals(10,new RouteSketch(activity,activity.routeData()).measuredLength(),0);
     assertEquals(2,activity.segments.length());
     assertEquals(4,activity.segments.optJSONObject(1).optDouble("from"),0);
     assertEquals("Pflaster",activity.segments.optJSONObject(1).optString("surface"));
    });
   }finally{
    scenario.onActivity(activity->{
     if(original[0]!=null)activity.projectRegistry().edit().putString("active",original[0]).commit();
    });
    scenario.recreate();
    scenario.onActivity(activity->activity.deleteSharedPreferences("project_"+projectId));
   }
  }
 }
 @Test public void routePersistsAcrossActivityRecreation(){
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   final String[] expected=new String[1];
   scenario.onActivity(activity->{
    RouteSketch route=new RouteSketch(activity,"[[0.2,0.2],[0.6,0.4,12.5],[0.8,0.8]]");
    route.vertices.get(1).photos.put("test_photo.jpg");
    route.angle=45;
    route.movePoint(1,new android.graphics.PointF(.5f,.5f));
    expected[0]=route.encode();
    assertTrue(activity.saveRoute(route));
    activity.refreshRoute();
   });
   scenario.recreate();
   scenario.onActivity(activity->{
    assertEquals(expected[0],activity.routeData());
    RouteSketch reopened=new RouteSketch(activity,activity.routeData());
    assertEquals(3,reopened.vertices.size());
    assertEquals(12.5,reopened.vertices.get(1).metres,0);
    assertTrue(Double.isNaN(reopened.vertices.get(2).metres));
    assertEquals("test_photo.jpg",reopened.vertices.get(1).photos.optString(0));
    reopened.vertices.get(2).metres=7.5;
    assertTrue(activity.saveRoute(reopened));
    assertEquals(20,new RouteSketch(activity,activity.routeData()).measuredLength(),0);
    activity.getPreferences(0).edit().remove("routeSketch").commit();
   });
  }
 }
 private RouteSketch fullscreenSketch(android.view.View view){
  if(view instanceof RouteSketch && ((RouteSketch)view).darkEditor)return (RouteSketch)view;
  if(view instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++){
    RouteSketch found=fullscreenSketch(group.getChildAt(i));
    if(found!=null)return found;
   }
  }
  return null;
 }
 private void touch(RouteSketch route,int action,float x,float y){
  android.view.MotionEvent e=android.view.MotionEvent.obtain(0,10,action,x,y,0);
  try{route.onTouchEvent(e);}finally{e.recycle();}
 }
 private void verifyProjectState(MainActivity activity) throws Exception {
  activity.enterProject();
  activity.showPage(activity.measurePage);
  activity.surface.setSelection(0);
  assertTrue(activity.surface.isShown());
  activity.length.setText("20");
  activity.width.setText("1");
  activity.depth.setText("2");
  // This scenario must not inherit invalid optional fields from other tests.
  for(android.widget.EditText field:new android.widget.EditText[]{activity.stoneLength,activity.stoneWidth,activity.stoneDepth,activity.asphaltInput,activity.baseInput,activity.pipeInput,activity.leftInput,activity.rightInput})field.setText("");
  assertTrue(activity.calculate());
  activity.surface.setSelection(2);
  activity.stoneDepth.setText("8");
  activity.bedding.setText("Splitt");
  activity.baseInput.setText("0.20");
  assertTrue(activity.calculate());
  assertTrue(activity.surfaceLayers.getText().toString().contains("Pflaster · 8 cm"));
  assertTrue(activity.surfaceLayers.getText().toString().contains("Bettung · Splitt"));
  assertEquals(.08,activity.topThickness,.0001);
  RouteSketch route=new RouteSketch(activity,"[]");
  android.widget.FrameLayout holder=new android.widget.FrameLayout(activity);
  holder.addView(route);
  route.layout(0,0,300,300);
  route.editable=true;
  touch(route,android.view.MotionEvent.ACTION_DOWN,40,40);
  touch(route,android.view.MotionEvent.ACTION_MOVE,40,200);
  touch(route,android.view.MotionEvent.ACTION_UP,200,200);
  assertEquals(3,route.vertices.size());
  assertTrue(Double.isNaN(route.measuredLength()));
  route.vertices.get(1).metres=3.25;
  assertTrue(Double.isNaN(route.measuredLength()));
  route.vertices.get(2).metres=6.5;
  activity.getPreferences(0).edit().putString("routeSketch",route.encode()).apply();
  activity.refreshRoute();
  assertTrue(activity.routeSummary.getText().toString().contains("9,75 m"));
  assertEquals(20,activity.l,0);
  activity.objectStation.setText("5");
  activity.addObject();
  assertEquals(1, activity.objects.length());
  activity.objects.getJSONObject(0).put("detailLength","3,5").put("detailWidth","2").put("detailDepth","1");
  activity.saveObjects();
  assertTrue(activity.detailQuantities.getText().toString().contains("7,00 m³"));
  activity.undoObjectsButton.performClick();
  assertFalse(activity.objects.getJSONObject(0).has("detailWidth"));
  assertFalse(activity.detailQuantities.getText().toString().contains("7,00 m³"));
  activity.redoObjectsButton.performClick();
  assertTrue(activity.detailQuantities.getText().toString().contains("7,00 m³"));

  activity.width.setText("4");
  activity.depth.setText("0");
  assertFalse(activity.calculate());
  assertEquals(1, activity.w, 0);
  assertEquals(2, activity.d, 0);
  File report = new File(activity.getCacheDir(),"aufmass.pdf");
  activity.writePdf(Uri.fromFile(report));
  try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY);
       PdfRenderer renderer = new PdfRenderer(fd)) {
   assertTrue(renderer.getPageCount() >= 3);
  }
  activity.undoObjectsButton.performClick();
  activity.objectStation.setText("8");
  activity.addObject();
  assertFalse(activity.redoObjectsButton.isEnabled());
  assertEquals(2, activity.objects.length());
 }
}
