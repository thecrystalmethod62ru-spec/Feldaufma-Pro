package de.feldaufmass.pro;

import android.app.Activity;
import android.os.Bundle;
import android.opengl.GLSurfaceView;
import android.opengl.GLES20;
import android.widget.*;
import android.view.*;
import com.google.ar.core.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public final class LocalReferenceTestActivity extends Activity implements GLSurfaceView.Renderer {
    private GLSurfaceView surface;
    private TextView status, cloudStatus;
    private final java.util.ArrayList<float[]> controlDraft=new java.util.ArrayList<>();
    // Canonical session draft geometry. Never accumulate frame-to-frame transforms.
    private final java.util.ArrayList<float[]> anchorLocalDraft=new java.util.ArrayList<>();
    private java.util.ArrayList<float[]> controlProject=new java.util.ArrayList<>();
    private java.util.ArrayList<float[]> controlWorld=new java.util.ArrayList<>();
    private volatile float[][] controlScreen=new float[0][];
    private View controlOverlay;
    private int checkIndex=0;
    private volatile float manualDistance=1f;
    private boolean restored=false;
    private boolean newRouteRequested=false;
    private volatile boolean draftDirty=false;
    private java.util.ArrayList<float[]> pendingRoute;
    private android.content.SharedPreferences projectPreferences(){
        String id=getIntent().getStringExtra("ar_project_id");
        return id==null||id.isEmpty()?getPreferences(0):getSharedPreferences("opencv_project:"+id,MODE_PRIVATE);
    }
    private static final String DRAFT_KEY="opencv_route_draft_v1";
    private Object backCallback;
    private android.app.AlertDialog exitDialog;
    private boolean discardRecoveryConfirmed=false;
    // Session-local only: no Cloud Anchor and no reuse across Session instances.
    private Anchor draftAnchor;
    private Pose draftAnchorPose;
    // Fixed mapping from the live local anchor to the saved OpenCV map.
    private double[] anchorToMapOrigin, anchorToMapRotation;
    private boolean waitingForDraftTracking;
    private void clearDraftAnchor(){if(draftAnchor!=null)draftAnchor.detach();draftAnchor=null;draftAnchorPose=null;anchorLocalDraft.clear();anchorToMapOrigin=null;anchorToMapRotation=null;waitingForDraftTracking=false;}
    private void setDraftAnchor(float[] point){
        Anchor next=session.createAnchor(Pose.makeTranslation(point[0],point[1],point[2]));
        clearDraftAnchor();draftAnchor=next;draftAnchorPose=next.getPose();
    }
    private boolean refreshDraftAnchor(Frame frame){
        if(draftAnchor==null)return controlDraft.isEmpty();
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING||draftAnchor.getTrackingState()!=TrackingState.TRACKING){
            controlScreen=new float[0][];controlOverlay.postInvalidate();return false;
        }
        Pose next=draftAnchor.getPose();
        controlDraft.clear();
        for(float[] local:anchorLocalDraft)controlDraft.add(next.transformPoint(local));
        controlWorld=new java.util.ArrayList<>(controlDraft);draftAnchorPose=next;
        if(waitingForDraftTracking){waitingForDraftTracking=false;report("Lokaler Entwurf wieder sichtbar · Kontrollpunkt prüfen");}
        return true;
    }
    private Pose worldToReference(){return draftAnchorPose==null?null:draftAnchorPose.inverse();}
    private int finishReference() throws Exception {
        java.util.ArrayList<float[]> saved=new java.util.ArrayList<>();
        for(float[] p:draftAnchorPose==null?controlDraft:anchorLocalDraft)saved.add(p.clone());
        int count=recovery.finishCapture(saved);
        discardCheckpoint();
        // The committed reference supersedes any journal even if journal cleanup fails.
        pendingRoute=null;
        controlProject=saved;
        if(draftAnchorPose!=null){anchorToMapOrigin=new double[3];anchorToMapRotation=new double[]{1,0,0,0,1,0,0,0,1};}
        newRouteRequested=false;draftDirty=false;
        return count;
    }
    private void linkAnchorToRecoveredMap(Pose camera,LocalReferenceRecovery.Estimate e){
        if(draftAnchorPose==null)return;
        Pose anchorToCamera=camera.inverse().compose(draftAnchorPose);
        float[] origin=anchorToCamera.getTranslation();
        double[] r=e.cameraToProjectRotation;
        anchorToMapOrigin=e.cameraPosition.clone();anchorToMapRotation=new double[9];
        for(int i=0;i<3;i++){
            for(int j=0;j<3;j++)anchorToMapOrigin[i]+=r[i*3+j]*origin[j];
            float[] basis=new float[3];basis[i]=1;
            float[] axis=anchorToCamera.rotateVector(basis);
            for(int j=0;j<3;j++)for(int k=0;k<3;k++)anchorToMapRotation[j*3+i]+=r[j*3+k]*axis[k];
        }
    }
    private boolean canSaveRouteOnly(){return anchorToMapOrigin!=null&&anchorToMapRotation!=null&&draftAnchorPose!=null&&anchorLocalDraft.size()>=controlProject.size()&&anchorLocalDraft.size()==controlDraft.size();}
    private java.util.ArrayList<float[]> buildRouteInMap() {
        if(!canSaveRouteOnly())throw new IllegalStateException("Ungültiger Trassenentwurf");
        return LocalReferenceRouteMath.append(controlProject,pendingRoute,anchorLocalDraft,anchorToMapOrigin,anchorToMapRotation);
    }
    private void checkpointRoute() throws Exception {
        java.util.ArrayList<float[]> points=buildRouteInMap();
        org.json.JSONArray rows=new org.json.JSONArray();
        for(float[] p:points){org.json.JSONArray row=new org.json.JSONArray();for(float v:p){if(!Float.isFinite(v))throw new java.io.IOException("Ungültiger Punkt");row.put((double)v);}rows.put(row);}
        org.json.JSONObject data=new org.json.JSONObject();
        data.put("reference",new LocalReferenceStore(this,getIntent().getStringExtra("ar_project_id")).fingerprint());data.put("points",rows);
        if(!projectPreferences().edit().putString(DRAFT_KEY,data.toString()).commit())throw new java.io.IOException("Entwurf konnte nicht gespeichert werden");
        pendingRoute=points;
    }
    private void loadRouteCheckpoint() throws Exception {
        pendingRoute=null;
        String raw=projectPreferences().getString(DRAFT_KEY,null);if(raw==null)return;
        org.json.JSONObject data=new org.json.JSONObject(raw);
        if(!new LocalReferenceStore(this,getIntent().getStringExtra("ar_project_id")).fingerprint().equals(data.getString("reference")))return;
        org.json.JSONArray rows=data.getJSONArray("points");
        if(rows.length()<=controlProject.size()||rows.length()>100)throw new java.io.IOException("Ungültiger Entwurf");
        java.util.ArrayList<float[]> points=new java.util.ArrayList<>();
        for(int i=0;i<rows.length();i++){
            org.json.JSONArray row=rows.getJSONArray(i);if(row.length()!=3)throw new java.io.IOException("Ungültiger Punkt");
            float[] p=new float[3];for(int j=0;j<3;j++){p[j]=(float)row.getDouble(j);if(!Float.isFinite(p[j]))throw new java.io.IOException("Ungültiger Punkt");}
            if(i<controlProject.size()&&!java.util.Arrays.equals(p,controlProject.get(i)))throw new java.io.IOException("Entwurf passt nicht zur Trasse");
            points.add(p);
        }
        pendingRoute=points;
    }
    private boolean discardCheckpoint(){
        if(!projectPreferences().edit().remove(DRAFT_KEY).commit()){report("Entwurf konnte nicht gelöscht werden");return false;}
        pendingRoute=null;return true;
    }
    private boolean saveRouteOnly() throws Exception {
        if(!canSaveRouteOnly()){report("Zuerst Referenz speichern oder Position wiederherstellen");return false;}
        if(!draftDirty){report("Trasse ist bereits gespeichert");return true;}
        java.util.ArrayList<float[]> saved=buildRouteInMap();
        LocalReferenceStore store=new LocalReferenceStore(this,getIntent().getStringExtra("ar_project_id"));
        try(LocalReferenceLandmarks map=store.load()){store.save(map,saved);}
        discardCheckpoint();
        pendingRoute=null;
        controlProject=saved;draftDirty=false;newRouteRequested=false;
        report("Trasse gespeichert · "+saved.size()+" Punkte · Referenz unverändert");
        return true;
    }
    private void loadControls(){
        controlProject.clear();
        String data=projectPreferences().getString("controls",projectPreferences().getString("control",""));
        for(String row:data.split(";"))try{String[] a=row.split(",");float[] p={Float.parseFloat(a[0]),Float.parseFloat(a[1]),Float.parseFloat(a[2])};if(Float.isFinite(p[0])&&Float.isFinite(p[1])&&Float.isFinite(p[2]))controlProject.add(p);}catch(Exception ignored){}
    }
    private void projectControl(Frame frame){
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING){controlScreen=new float[0][];controlOverlay.postInvalidate();return;}
        float[] v=new float[16],q=new float[16],m=new float[16],out=new float[4];
        frame.getCamera().getViewMatrix(v,0);frame.getCamera().getProjectionMatrix(q,0,0.05f,100f);android.opengl.Matrix.multiplyMM(m,0,q,0,v,0);
        float[][] screen=new float[controlWorld.size()][];
        for(int i=0;i<screen.length;i++){float[] p=controlWorld.get(i);android.opengl.Matrix.multiplyMV(out,0,m,0,new float[]{p[0],p[1],p[2],1},0);if(out[3]>0.05f)screen[i]=new float[]{out[0]/out[3],out[1]/out[3]};}
        controlScreen=screen;controlOverlay.postInvalidate();
    }
    private Session session;
    private LocalReferenceRecovery recovery;
    private final AtomicInteger command=new AtomicInteger();
    private int texture,width,height;
    private int cameraProgram;
    private final java.nio.FloatBuffer quad=buffer(new float[]{-1,-1,1,-1,-1,1,1,1});
    private long lastTrackingNotice;
    private long nextCloudDiagnostic;
    
    private void sampleCloud(Frame frame){
        long now=android.os.SystemClock.elapsedRealtime();if(now<nextCloudDiagnostic)return;nextCloudDiagnostic=now+1000;
        String cloudDiagnostic;
        try(PointCloud cloud=frame.acquirePointCloud()){
            java.nio.FloatBuffer b=cloud.getPoints();int n=b.remaining()/4,positive=0,valid=0,invalid=0;float max=0;
            while(b.remaining()>=4){float x=b.get(),y=b.get(),z=b.get(),c=b.get();if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z)||!Float.isFinite(c)){invalid++;continue;}if(c>0)positive++;if(c>=0.5f)valid++;max=Math.max(max,c);}
            int planes=0;for(Plane p:session.getAllTrackables(Plane.class))if(p.getTrackingState()==TrackingState.TRACKING&&p.getSubsumedBy()==null)planes++;
            cloudDiagnostic=String.format(java.util.Locale.GERMANY,"Cloud %d/%d · >0 %d · max %.7f · ungültig %d · Ebenen %d · Δ %d ms",valid,n,positive,max,invalid,planes,(frame.getTimestamp()-cloud.getTimestamp())/1000000L);
        }catch(RuntimeException e){cloudDiagnostic="Cloud: "+e.getClass().getSimpleName();}
        final String detail=cloudDiagnostic;
        runOnUiThread(()->{if(running)cloudStatus.setText(detail);});
    }
    private long lastRecoveryFrame;
    private long lastRecoveryAttempt;
    private volatile long commandDeadline;
    private double[] previousOffset, previousRotation;
    private int stableFrames, attempts, requiredStableFrames=3;
    private double recoveryMaxShift=Double.NaN;
    private void resetRecovery(){previousOffset=null;previousRotation=null;recoveryMaxShift=Double.NaN;stableFrames=0;requiredStableFrames=3;attempts=0;lastRecoveryFrame=0;lastRecoveryAttempt=0;}
    private final java.nio.FloatBuffer transformed=buffer(new float[8]);
    private static java.nio.FloatBuffer buffer(float[] values){java.nio.FloatBuffer b=java.nio.ByteBuffer.allocateDirect(values.length*4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();b.put(values).position(0);return b;}
    private static int shader(int type,String source){int id=GLES20.glCreateShader(type);GLES20.glShaderSource(id,source);GLES20.glCompileShader(id);int[] ok=new int[1];GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));return id;}
    private void drawCamera(Frame frame){
        if(frame.getTimestamp()==0)return;
        quad.position(0);transformed.position(0);
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,quad,Coordinates2d.TEXTURE_NORMALIZED,transformed);
        quad.position(0);transformed.position(0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glUseProgram(cameraProgram);
        int p=GLES20.glGetAttribLocation(cameraProgram,"aPosition"),t=GLES20.glGetAttribLocation(cameraProgram,"aUv");
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(cameraProgram,"uCamera"),0);
        GLES20.glEnableVertexAttribArray(p);GLES20.glEnableVertexAttribArray(t);
        GLES20.glVertexAttribPointer(p,2,GLES20.GL_FLOAT,false,0,quad);GLES20.glVertexAttribPointer(t,2,GLES20.GL_FLOAT,false,0,transformed);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(p);GLES20.glDisableVertexAttribArray(t);
    }
    private volatile boolean running;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this);status.setLines(3);status.setEllipsize(android.text.TextUtils.TruncateAt.END);status.setText("OpenCV Test · Cloud deaktiviert");
        root.addView(status);
        cloudStatus=new TextView(this);cloudStatus.setLines(2);cloudStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);cloudStatus.setText("ARCore-Punktwolke: wartet auf Kamera");root.addView(cloudStatus);
        surface=new GLSurfaceView(this);
        surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(this);
        FrameLayout cameraBox=new FrameLayout(this);cameraBox.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        controlOverlay=new View(this){final android.graphics.Paint paint=new android.graphics.Paint(3);@Override protected void onDraw(android.graphics.Canvas canvas){paint.setColor(0xff00dddd);paint.setStrokeWidth(3);float x=getWidth()/2f,y=getHeight()/2f;canvas.drawLine(x-12,y,x+12,y,paint);canvas.drawLine(x,y-12,x,y+12,paint);float[][] points=controlScreen;float[] prev=null;paint.setTextSize(24);for(int i=0;i<points.length;i++){float[] p=points[i];if(p==null){prev=null;continue;}float px=(p[0]+1)*getWidth()/2,py=(1-p[1])*getHeight()/2;if(prev!=null)canvas.drawLine((prev[0]+1)*getWidth()/2,(1-prev[1])*getHeight()/2,px,py,paint);paint.setStyle(android.graphics.Paint.Style.STROKE);canvas.drawCircle(px,py,14,paint);paint.setStyle(android.graphics.Paint.Style.FILL);canvas.drawText(String.valueOf(i+1),px+18,py-10,paint);prev=p;}}};cameraBox.addView(controlOverlay,new FrameLayout.LayoutParams(-1,-1));root.addView(cameraBox,new LinearLayout.LayoutParams(-1,0,1));
        loadControls();
        LinearLayout toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.CENTER_VERTICAL);toolbar.setOrientation(LinearLayout.HORIZONTAL);
        Button menu=new Button(this);menu.setText("Menü");toolbar.addView(menu,new LinearLayout.LayoutParams(0,-2,1));
        Button plus=new Button(this);plus.setText("+");plus.setTextSize(32);plus.setTextColor(0xff00dddd);plus.setContentDescription("Kontrollpunkt setzen; lange drücken für Messmodus");toolbar.addView(plus,new LinearLayout.LayoutParams(0,-2,1));
        Button restore=new Button(this);restore.setText("Position");toolbar.addView(restore,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(toolbar);
        LinearLayout options=new LinearLayout(this);options.setGravity(Gravity.CENTER_VERTICAL);
        TextView mode=new TextView(this);mode.setText("Punkt: Automatisch");options.addView(mode,new LinearLayout.LayoutParams(0,-2,1));
        CheckBox fixedHeight=new CheckBox(this);fixedHeight.setText("Höhe fixieren");options.addView(fixedHeight);root.addView(options);
        final int[] pointMode={3};
        plus.setOnClickListener(v->{if(fixedHeight.isChecked()){queueAction(8+ (pointMode[0]==7?1:0));}else requestAction(pointMode[0]);});
        plus.setOnLongClickListener(v->{String[] names={"Automatisch","Manueller Abstand"};int[] actions={3,7};new android.app.AlertDialog.Builder(this).setTitle("Messmodus").setItems(names,(d,i)->{pointMode[0]=actions[i];mode.setText("Punkt: "+names[i]);}).show();return true;});
        menu.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("OpenCV Test").setItems(new String[]{"Trasse speichern","Referenz speichern","Neue Testtrasse","Kontrollmessung","Testaufnahme starten","Testaufnahme teilen"},(d,i)->{if(i==4||i==5)traceAction(i==4);else requestAction(new int[]{12,1,4,5}[i]);}).show());
        restore.setOnClickListener(v->requestAction(2));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
        if(android.os.Build.VERSION.SDK_INT>=33){
            android.window.OnBackInvokedCallback callback=this::requestExit;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);
            backCallback=callback;
        }
    }
    @Override public void onBackPressed(){requestExit();}
    private void requestExit(){
        if(isFinishing()||(exitDialog!=null&&exitDialog.isShowing()))return;
        // Inspect draft state on the same thread that creates points and saves the file.
        if(!running){showExitConfirmation(draftDirty,false);return;}
        surface.queueEvent(()->{
            command.set(0);resetRecovery();if(recovery!=null)recovery.cancelCapture();
            boolean dirty=draftDirty, canSave=canSaveRouteOnly();
            runOnUiThread(()->showExitConfirmation(dirty,canSave));
        });
    }
    private void showExitConfirmation(boolean dirty,boolean canSave){
        if(isFinishing()||isDestroyed()||(exitDialog!=null&&exitDialog.isShowing()))return;
        if(!dirty&&!draftDirty){finish();return;}
        android.app.AlertDialog.Builder builder=new android.app.AlertDialog.Builder(this).setTitle("Ungespeicherte Testtrasse")
            .setMessage(canSave?"Neue Punkte zur gespeicherten Trasse hinzufügen? Die Referenz bleibt unverändert.":"Neue Punkte sind noch nicht gespeichert. Zum Speichern zuerst Referenz speichern wählen.")
            .setNegativeButton("Weiter messen",null)
            .setNeutralButton("Verwerfen und verlassen",(d,w)->{if(discardCheckpoint())finish();});
        if(canSave)builder.setPositiveButton("Speichern und verlassen",(d,w)->saveAndExit());
        exitDialog=builder.create();exitDialog.show();
    }
    private void saveAndExit(){
        if(!running){report("Kamera pausiert – bitte erneut speichern");return;}
        surface.queueEvent(()->{
            command.set(0);resetRecovery();if(recovery!=null)recovery.cancelCapture();
            try{
                if(saveRouteOnly())runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&!draftDirty)finish();});
            }catch(Exception e){report("Speichern fehlgeschlagen – Entwurf bleibt erhalten: "+e.getMessage());}
        });
    }
    private void queueAction(int action){
        if(!running)return;
        surface.queueEvent(()->{resetRecovery();discardRecoveryConfirmed=action==10;if(recovery!=null)recovery.cancelCapture();commandDeadline=android.os.SystemClock.elapsedRealtime()+(action==1?25000:15000);command.set(action);});
    }
    private void traceAction(boolean start){
        if(!running){report("Kamera nicht bereit");return;}
        surface.queueEvent(()->{
            try{
                if(recovery==null)recovery=new LocalReferenceRecovery(this,getIntent().getStringExtra("ar_project_id"));
                LocalReferenceTrace trace=recovery.trace();
                if(start){
                    trace.start();
                    report("Testaufnahme aktiv · Position wählen · max. 24 Versuche");
                }else{
                    trace.stop();
                    java.io.File file=trace.file();
                    if(!file.isFile()||file.length()==0){report("Keine Testaufnahme · zuerst Position prüfen");return;}
                    runOnUiThread(()->{
                        try{
                            android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".photos",file);
                            android.content.Intent send=new android.content.Intent(android.content.Intent.ACTION_SEND);
                            send.setType("application/octet-stream");send.putExtra(android.content.Intent.EXTRA_STREAM,uri);
                            send.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(android.content.Intent.createChooser(send,"OpenCV-Testdaten teilen"));
                        }catch(Exception e){report("Teilen fehlgeschlagen: "+e.getMessage());}
                    });
                }
            }catch(Exception e){report("Testaufnahme: "+e.getMessage());}
        });
    }
    private void requestAction(int action){
        if(!running)return;
        if(action!=7){queueAction(action);return;}
        EditText input=new EditText(this);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);input.setText(String.valueOf(manualDistance));
        new android.app.AlertDialog.Builder(this).setTitle("Abstand zur Kamera (m)").setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Punkt setzen",(d,w)->{
            try{float distance=Float.parseFloat(input.getText().toString().replace(',','.'));if(!Float.isFinite(distance)||distance<0.05f||distance>20f)throw new IllegalArgumentException();manualDistance=distance;queueAction(7);}
            catch(Exception e){report("Abstand muss zwischen 0,05 und 20 m liegen");}
        }).show();
    }
    // Only metric surface hits; never use approximate Instant Placement for a measurement.
    private HitResult surfaceHit(Frame frame){
        for(HitResult hit:frame.hitTest(width/2f,height/2f)){
            Trackable target=hit.getTrackable();
            float distance=hit.getDistance();
            if(target.getTrackingState()!=TrackingState.TRACKING||!Float.isFinite(distance)||distance<0.05f||distance>20f)continue;
            if(target instanceof Plane && ((Plane)target).isPoseInPolygon(hit.getHitPose()))return hit;
            if(target instanceof DepthPoint && distance>=0.2f && distance<=8f)return hit;
        }
        return null;
    }
    private String hitSource(HitResult hit){return hit.getTrackable() instanceof DepthPoint?"ARCore-Tiefe (Schätzung)":"Ebene";}
    private void report(String s){runOnUiThread(()->status.setText(s));}
    @Override protected void onResume(){
        super.onResume();
        if(checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},7);return;
        }
        start();
    }
    private void start(){
        if(running)return;
        try{
            if(!org.opencv.android.OpenCVLoader.initLocal())throw new IllegalStateException("OpenCV");
            String routeWarning=null;
            try{
                java.util.ArrayList<float[]> saved=new LocalReferenceStore(this,getIntent().getStringExtra("ar_project_id")).readRoute();
                if(saved!=null)controlProject=saved;
            }catch(java.io.IOException e){controlProject.clear();routeWarning="Referenzdatei beschädigt – neue Testtrasse erforderlich";}
            if(draftAnchor==null){try{loadRouteCheckpoint();}catch(Exception e){routeWarning="Entwurf nicht lesbar – gespeicherte Referenz bleibt erhalten";}}
            if(session==null)session=LocalReferenceSession.open(this);
            session.resume();
            running=true;surface.onResume();
            report(waitingForDraftTracking?"Entwurf vorhanden – warte auf lokales Tracking":pendingRoute!=null?"Entwurf gesichert – Position zum Fortsetzen wählen":routeWarning==null?"OpenCV Test · Cloud deaktiviert · Kamera bereit":routeWarning);
        }catch(Exception e){report("AR nicht verfügbar: "+e.getMessage());}
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(r==7){
            if(g.length>0&&g[0]==0)start();
            else report("Kameraberechtigung erforderlich");
        }
    }
    @Override protected void onPause(){
        running=false;surface.onPause();
        waitingForDraftTracking=draftAnchor!=null&&!controlDraft.isEmpty();
        if(!waitingForDraftTracking){restored=false;newRouteRequested=false;draftDirty=false;checkIndex=0;controlWorld.clear();controlDraft.clear();clearDraftAnchor();}
        controlScreen=new float[0][];command.set(0);resetRecovery();if(recovery!=null)recovery.cancelCapture();
        if(session!=null)session.pause();
        cloudStatus.setText("ARCore-Punktwolke: pausiert");
        report(waitingForDraftTracking?"Lokaler Entwurf pausiert · noch nicht dauerhaft gespeichert":"OpenCV Test · Referenz bleibt gespeichert");
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(android.os.Build.VERSION.SDK_INT>=33&&backCallback!=null){getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);backCallback=null;}
        if(exitDialog!=null){exitDialog.dismiss();exitDialog=null;}
        if(recovery!=null)recovery.close();
        clearDraftAnchor();
        if(session!=null)session.close();
        super.onDestroy();
    }
    @Override public void onSurfaceCreated(GL10 gl,EGLConfig config){
        int vs=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 aPosition; attribute vec2 aUv; varying vec2 vUv; void main(){gl_Position=vec4(aPosition,0.0,1.0);vUv=aUv;}");
        int fs=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 vUv; uniform samplerExternalOES uCamera; void main(){gl_FragColor=texture2D(uCamera,vUv);}");
        cameraProgram=GLES20.glCreateProgram();GLES20.glAttachShader(cameraProgram,vs);GLES20.glAttachShader(cameraProgram,fs);GLES20.glLinkProgram(cameraProgram);GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);
        int[] linked=new int[1];GLES20.glGetProgramiv(cameraProgram,GLES20.GL_LINK_STATUS,linked,0);if(linked[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(cameraProgram));
        int[] ids=new int[1];GLES20.glGenTextures(1,ids,0);texture=ids[0];
        GLES20.glBindTexture(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glTexParameteri(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
    }
    @Override public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;GLES20.glViewport(0,0,w,h);}
    @Override public void onDrawFrame(GL10 gl){
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
        if(!running||session==null||width==0)return;
        int action=0;
        try{
            session.setCameraTextureName(texture);
            session.setDisplayGeometry(getWindowManager().getDefaultDisplay().getRotation(),width,height);
            Frame frame=session.update();
            drawCamera(frame);
            sampleCloud(frame);
            boolean draftTracking=refreshDraftAnchor(frame);
            if(draftTracking)projectControl(frame);
            action=command.getAndSet(0);
            if(action==0)return;
            if(!draftTracking&&action!=2&&action!=4&&action!=10&&action!=11){
                report("Lokaler Entwurf nicht verfolgbar – Position oder Neue Testtrasse wählen");return;
            }
            if(android.os.SystemClock.elapsedRealtime()>commandDeadline){
                resetRecovery();
                if(action==1&&recovery!=null&&recovery.views()>=3){int n=finishReference();report("Referenz gespeichert: "+n+" Merkmale · "+controlProject.size()+" Punkte");return;}
                String reason=action==1&&recovery!=null?" · "+recovery.views()+"/3 Blickwinkel · "+recovery.captureDiagnostic():"";
                if(recovery!=null)recovery.cancelCapture();
                report("Zeitlimit erreicht"+reason+" – erneut versuchen");
                return;
            }
            if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING){
                resetRecovery();
                command.compareAndSet(0,action);
                long now=android.os.SystemClock.elapsedRealtime();
                if(now-lastTrackingNotice>1000){
                    lastTrackingNotice=now;
                    report("Tracking noch nicht bereit – Kamera langsam bewegen");
                }
                return;
            }
            if(action==12){saveRouteOnly();return;}
            if(action==5){
                if(!restored||controlWorld.isEmpty()){report("Zuerst Position wiederherstellen");return;}
                int index=checkIndex%controlWorld.size();
                HitResult hit=surfaceHit(frame);
                if(hit!=null){
                    float[] actual=hit.getHitPose().getTranslation(),expected=controlWorld.get(index);
                    double dx=100.0*(actual[0]-expected[0]),dy=100.0*(actual[1]-expected[1]),dz=100.0*(actual[2]-expected[2]);
                    checkIndex=(index+1)%controlWorld.size();
                    report(String.format(java.util.Locale.GERMANY,"P%d: ΔX %+.1f · ΔY %+.1f · ΔZ %+.1f cm · 3D %.1f cm · %s · Nächster: P%d",index+1,dx,dy,dz,Math.sqrt(dx*dx+dy*dy+dz*dz),hitSource(hit),checkIndex+1));return;
                }
                report("P"+(index+1)+": Keine Oberfläche am Fadenkreuz – langsam bewegen");return;
            }
            // Position can safely realign the current draft when every point is journaled.
            boolean completeJournal=pendingRoute!=null&&pendingRoute.size()==controlDraft.size()&&canSaveRouteOnly();
            if((action==2&&draftDirty&&!discardRecoveryConfirmed&&!completeJournal)||(action==4&&(draftDirty||pendingRoute!=null))){
                final int confirmedAction=action==2?10:11;
                runOnUiThread(()->{if(!running||isFinishing())return;
                    new android.app.AlertDialog.Builder(this).setTitle("Ungespeicherte Testtrasse")
                        .setMessage("Neue Punkte wurden noch nicht gespeichert. Möchten Sie die Änderungen verwerfen?")
                        .setNegativeButton("Abbrechen",null)
                        .setPositiveButton("Verwerfen",(d,w)->queueAction(confirmedAction)).show();
                });return;
            }
            // Confirmation authorizes replacement, but keep the current draft if recovery fails.
            if(action==10)action=2;
            if(action==11)action=4;
            if(action==4){if(!discardCheckpoint())return;clearDraftAnchor();restored=false;newRouteRequested=true;draftDirty=false;checkIndex=0;controlDraft.clear();controlWorld.clear();report("Neue Testtrasse – Punkte setzen; alte Referenz bleibt bis zum Speichern");return;}
            // A saved route must be restored into the current coordinate system first.
            // Explicitly starting a new test route is the only alternative.
            if((action==3||action==6||action==7||action==8||action==9)&&controlDraft.isEmpty()&&(!controlProject.isEmpty()||pendingRoute!=null)&&!newRouteRequested){
                report("Gespeicherte Trasse zuerst über Position wiederherstellen oder Neue Testtrasse wählen");return;
            }
            if(action==1&&controlDraft.isEmpty()&&(!controlProject.isEmpty()||pendingRoute!=null)){
                report("Gespeicherte Trasse zuerst wiederherstellen oder neue Punkte setzen – Referenz bleibt erhalten");return;
            }
            if(action==8||action==9){if(controlDraft.isEmpty()){if(action==9){runOnUiThread(()->requestAction(7));return;}action=3;}else action=6;}
            if(action==3||action==6||action==7){
                if(controlDraft.size()>=100){report("Maximal 100 Testpunkte");return;}
                float[] point=null;
                String source="";
                if(action==7){point=frame.getCamera().getDisplayOrientedPose().transformPoint(new float[]{0,0,-manualDistance});}
                else if(action==6){
                    if(controlDraft.isEmpty()){report("Zuerst einen Kontrollpunkt auf bekannter Höhe setzen");return;}
                    Pose pose=frame.getCamera().getDisplayOrientedPose();
                    float[] origin=pose.getTranslation(),dir=pose.rotateVector(new float[]{0,0,-1});
                    float y=controlDraft.get(controlDraft.size()-1)[1];
                    if(Math.abs(dir[1])<0.05f){report("Kamera stärker zur festen Höhe neigen");return;}
                    float t=(y-origin[1])/dir[1];
                    if(!Float.isFinite(t)||t<0.05f||t>20f){report("Feste Höhe außerhalb des Zielbereichs");return;}
                    point=new float[]{origin[0]+t*dir[0],y,origin[2]+t*dir[2]};
                }else{
                    HitResult hit=surfaceHit(frame);
                    if(hit!=null){point=hit.getHitPose().getTranslation();source=" · "+hitSource(hit);}
                }
                if(point==null){report(controlDraft.isEmpty()?"Keine Oberfläche am Fadenkreuz – langsam bewegen oder manuellen Abstand nutzen":"Keine Oberfläche am Fadenkreuz – Höhe fixieren oder manuellen Abstand nutzen");return;}
                if(controlDraft.isEmpty())setDraftAnchor(point);
                anchorLocalDraft.add(draftAnchorPose.inverse().transformPoint(point));
                restored=false;draftDirty=true;checkIndex=0;controlDraft.add(point);controlWorld=new java.util.ArrayList<>(controlDraft);
                if(canSaveRouteOnly())try{checkpointRoute();}catch(Exception e){report("Punkt gesetzt · Entwurf nicht gesichert – Trasse speichern");return;}
                report("Kontrollpunkt "+controlDraft.size()+" gesetzt"+(action==6?" · feste Höhe":action==7?" · manueller Abstand":source)+(canSaveRouteOnly()?" – Trasse speichern":" – Referenz speichern"));return;
            }
            if(recovery==null)recovery=new LocalReferenceRecovery(this,getIntent().getStringExtra("ar_project_id"));
            if(action==1){
                long now=android.os.SystemClock.elapsedRealtime();
                if(now-lastRecoveryAttempt<350){command.compareAndSet(0,1);return;}
                lastRecoveryAttempt=now;
                recovery.collect(frame,worldToReference());
                if(recovery.views()>=8){
                    int n=finishReference();report("Referenz gespeichert: "+n+" Merkmale · 8 Blickwinkel · "+controlProject.size()+" Punkte");resetRecovery();
                }else{
                    report("Referenz scannen: "+recovery.views()+"/8 · "+recovery.landmarks()+" Merkmale\n"+recovery.captureDiagnostic());
                    command.compareAndSet(0,1);
                }
            }
            else{
                long now=android.os.SystemClock.elapsedRealtime();
                if(frame.getTimestamp()==lastRecoveryFrame || now-lastRecoveryAttempt<250){command.compareAndSet(0,2);return;}
                lastRecoveryAttempt=now;
                lastRecoveryFrame=frame.getTimestamp();attempts++;
                java.util.List<float[]> routeToRecover=pendingRoute!=null&&!discardRecoveryConfirmed?pendingRoute:controlProject;
                LocalReferenceRecovery.Estimate e=recovery.recover(frame);
                double alignmentAngle=Double.NaN;
                String alignmentReason="PnP rejected";
                if(e!=null){
                    // Compare the project-to-session transform, not the moving camera pose.
                    // R_world_project = R_world_camera * transpose(R_project_camera).
                    Pose camera=frame.getCamera().getPose();
                    double[] r=e.cameraToProjectRotation, alignment=new double[9];
                    for(int i=0;i<3;i++){
                        float[] axis=camera.rotateVector(new float[]{(float)r[i*3],(float)r[i*3+1],(float)r[i*3+2]});
                        for(int j=0;j<3;j++)alignment[j*3+i]=axis[j];
                    }
                    // Compare at the first saved point (or project origin) to avoid
                    // magnifying angular noise at a distant coordinate origin.
                    float[] pivot=routeToRecover.isEmpty()?new float[3]:routeToRecover.get(0);
                    float[] local=new float[3];
                    for(int j=0;j<3;j++)for(int i=0;i<3;i++)local[j]+=r[i*3+j]*(pivot[i]-e.cameraPosition[i]);
                    float[] mapped=camera.transformPoint(local);
                    double[] p={mapped[0],mapped[1],mapped[2]};
                    double trace=0;
                    if(previousRotation!=null)for(int j=0;j<9;j++)trace+=previousRotation[j]*alignment[j];
                    double angle=previousRotation==null?Double.NaN:Math.acos(Math.max(-1,Math.min(1,(trace-1)/2)));
                    alignmentAngle=angle;
                    recoveryMaxShift=Double.NaN;
                    if(previousOffset!=null && previousRotation!=null){
                        recoveryMaxShift=LocalReferenceRouteMath.maxShift(routeToRecover,pivot,previousOffset,previousRotation,p,alignment);
                    }
                    if(Double.isFinite(recoveryMaxShift)&&angle<=Math.toRadians(3)&&recoveryMaxShift<=0.05){stableFrames++;alignmentReason="consistent";}
                    else{stableFrames=1;alignmentReason=!Double.isFinite(recoveryMaxShift)?"first candidate":angle>Math.toRadians(3)?"rotation exceeds 3 deg":"route shift exceeds 5 cm";}
                    int currentRequired=LocalReferenceRouteMath.requiredFrames(e.inliers,e.matches);
                    if(stableFrames==1)requiredStableFrames=currentRequired;
                    else requiredStableFrames=Math.max(requiredStableFrames,currentRequired);
                    if(stableFrames==1){
                        previousOffset=p.clone();
                        previousRotation=alignment;
                    }
                }else{stableFrames=0;requiredStableFrames=3;previousOffset=null;previousRotation=null;recoveryMaxShift=Double.NaN;}
                if(stableFrames<requiredStableFrames){
                    recovery.trace().alignment(routeToRecover,stableFrames,requiredStableFrames,recoveryMaxShift,alignmentAngle,alignmentReason,false);
                    String detail=e==null?LocalReferenceExperiment.diagnostic():String.format(java.util.Locale.GERMANY,"%d/%d Inlier · %.2f px",e.inliers,e.matches,e.rmsPixels)+(Double.isFinite(recoveryMaxShift)?String.format(java.util.Locale.GERMANY," · Trassenabweichung %.1f cm",100*recoveryMaxShift):"");
                    if(now<commandDeadline-250){report("Position prüfen: "+stableFrames+"/"+requiredStableFrames+" · "+detail);command.compareAndSet(0,2);}
                    else{report("Keine stabile Position · "+detail);resetRecovery();}
                    return;
                }
                java.util.ArrayList<float[]> recoveredWorld=new java.util.ArrayList<>();
                for(float[] point:routeToRecover){float[] local=new float[3];for(int j=0;j<3;j++)for(int i=0;i<3;i++)local[j]+=e.cameraToProjectRotation[i*3+j]*(point[i]-e.cameraPosition[i]);recoveredWorld.add(frame.getCamera().getPose().transformPoint(local));}
                boolean recoveredDraft=routeToRecover==pendingRoute;
                if(discardRecoveryConfirmed&&!discardCheckpoint()){recovery.trace().alignment(routeToRecover,stableFrames,requiredStableFrames,recoveryMaxShift,alignmentAngle,"checkpoint discard failed",false);return;}
                if(recoveredWorld.isEmpty())clearDraftAnchor();else{setDraftAnchor(recoveredWorld.get(0));linkAnchorToRecoveredMap(frame.getCamera().getPose(),e);}
                controlWorld=recoveredWorld;
                // Recovered points are now in this session's world coordinates.
                // Continue from them, not from stale coordinates of the previous session.
                controlDraft.clear();
                for(float[] point:controlWorld){
                    controlDraft.add(point.clone());
                    anchorLocalDraft.add(draftAnchorPose.inverse().transformPoint(point));
                }
                restored=true;newRouteRequested=false;draftDirty=recoveredDraft;checkIndex=0;
                recovery.trace().alignment(routeToRecover,stableFrames,requiredStableFrames,recoveryMaxShift,alignmentAngle,"route restored",true);
                resetRecovery();
                report(String.format(java.util.Locale.GERMANY,
                    (recoveredDraft?"Entwurf wiederhergestellt: ":"Position bestätigt: ")+"%.3f / %.3f / %.3f m · %d Treffer · %.2f px",
                    e.cameraPosition[0],e.cameraPosition[1],e.cameraPosition[2],e.inliers,e.rmsPixels));
            }
        }catch(com.google.ar.core.exceptions.NotYetAvailableException e){
            if(action!=0 && android.os.SystemClock.elapsedRealtime()<commandDeadline){
                command.compareAndSet(0,action);
                report("Warte auf Kamerabild – Handy ruhig halten");
            }else{resetRecovery();report("Kamerabild noch nicht verfügbar – erneut versuchen");}
        }catch(Exception e){command.set(0);resetRecovery();if(recovery!=null)recovery.cancelCapture();report("Test: "+e.getClass().getSimpleName()+" "+e.getMessage());}
    }
}
