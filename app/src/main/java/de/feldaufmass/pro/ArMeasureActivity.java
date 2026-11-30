package de.feldaufmass.pro;

import android.app.Activity;
import android.os.Bundle;
import android.opengl.GLSurfaceView;
import android.opengl.GLES20;
import android.widget.*;
import android.view.*;
import android.content.Intent;
import com.google.ar.core.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import java.util.Locale;

public final class ArMeasureActivity extends Activity {
    private final ArSessionController controller = new ArSessionController();
    private GLSurfaceView surface;
    private TextView status;
    private boolean installRequested;
    private volatile boolean active;
    private volatile boolean capture, undo, reset, accept;
    private volatile int rotation;
    private final int teal=0xff32d8ca;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xff080b0c);
        status=new TextView(this); status.setTextColor(teal); status.setPadding(16,16,16,16);
        status.setText("AR-Aufmaß (Beta) – Initialisierung");
        root.addView(status);
        surface=new GLSurfaceView(this); surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(new Renderer());
        FrameLayout preview=new FrameLayout(this);
        preview.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        View reticle=new View(this) {
            private final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float x=getWidth()/2f,y=getHeight()/2f,r=18*getResources().getDisplayMetrics().density;
                paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2*getResources().getDisplayMetrics().density);
                c.drawCircle(x,y,r,paint);
                c.drawLine(x-r*1.5f,y,x+r*1.5f,y,paint);
                c.drawLine(x,y-r*1.5f,x,y+r*1.5f,paint);
            }
        };
        reticle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        preview.addView(reticle,new FrameLayout.LayoutParams(-1,-1));
        root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(this);
        addButton(bar,"Rückgängig",()->undo=true);
        addButton(bar,"Punkt setzen",()->capture=true);
        addButton(bar,"Neu",()->reset=true);
        root.addView(bar);
        LinearLayout bottom=new LinearLayout(this);
        addButton(bottom,"Abbrechen",()->finish());
        addButton(bottom,"Aufmaß übernehmen",()->accept=true);
        root.addView(bottom);
        setContentView(root);
    }
    private void addButton(LinearLayout row,String label,Runnable action) {
        Button b=new Button(this); b.setText(label); b.setTextColor(teal);
        b.setOnClickListener(v->action.run());
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    @Override protected void onResume() {
        super.onResume();
        if (!ArSessionController.hasCameraPermission(this)) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},7); return;
        }
        startSession();
    }
    private void startSession() {
        if(active || isFinishing()) return;
        try {
            if(ArSessionController.availability(this).isUnsupported()) {
                status.setText("ARCore wird nicht unterstützt"); return;
            }
            if(ArSessionController.requestInstall(this,!installRequested)==ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                installRequested=true; return;
            }
            controller.open(this); controller.resume();
            rotation=getWindowManager().getDefaultDisplay().getRotation();
            active=true; surface.onResume();
        } catch(Exception e) { status.setText("AR nicht verfügbar: "+e.getClass().getSimpleName()); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==7 && results.length>0 && results[0]==0) startSession();
        else if(code==7) status.setText("Kamerazugriff erforderlich");
    }
    @Override protected void onPause() {
        if(active) { active=false; surface.onPause(); controller.pause(); }
        capture=undo=reset=accept=false;
        super.onPause();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        rotation=getWindowManager().getDefaultDisplay().getRotation();
    }
    @Override protected void onDestroy() {
        controller.close(); super.onDestroy();
    }
    private final class Renderer implements GLSurfaceView.Renderer {
        private final ArCameraBackground background=new ArCameraBackground();
        private int texture,width,height;
        private long hitWarningUntil;
        private String previous="";
        public void onSurfaceCreated(GL10 gl,EGLConfig config) { texture=background.create(); }
        public void onSurfaceChanged(GL10 gl,int w,int h) { width=w;height=h;GLES20.glViewport(0,0,w,h); }
        public void onDrawFrame(GL10 gl) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            if(!active || width<=0 || height<=0) return;
            try {
                Frame frame=controller.frame(texture,rotation,width,height);
                background.draw(frame);
                ArMeasure m=controller.measurement();
                if(reset){reset=false;m.reset();}
                if(undo){undo=false;m.undo();}
                boolean hitFailed=false;
                if(capture){capture=false;hitFailed=!controller.capture(frame,width/2f,height/2f);if(hitFailed)hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;else hitWarningUntil=0;}
                hitFailed=android.os.SystemClock.elapsedRealtime()<hitWarningUntil;
                String message=String.format(Locale.GERMANY,"AR-Aufmaß (Beta) | %d Punkte | %.2f m | %s",m.points().size(),m.horizontalLength(),m.isInterrupted()?"Tracking verloren – Neu":hitFailed?"Keine Fläche erkannt":frame.getCamera().getTrackingState()==TrackingState.TRACKING?"Tracking aktiv":"Tracking wartet");
                if(!message.equals(previous)){previous=message;runOnUiThread(()->status.setText(message));}
                if(accept){
                    accept=false;
                    if(!m.isInterrupted() && m.points().size()>=2 && m.horizontalLength()>0){
                        double[] xyz=new double[m.points().size()*3]; int i=0;
                        for(ArMeasure.Point p:m.points()){xyz[i++]=p.x;xyz[i++]=p.y;xyz[i++]=p.z;}
                        runOnUiThread(()->{setResult(RESULT_OK,new Intent().putExtra("ar_points",xyz));finish();});
                    }
                }
            } catch(Exception e) {
                controller.measurement().trackingLost();
                String error="AR-Fehler: "+e.getClass().getSimpleName();
                if(!error.equals(previous)){previous=error;runOnUiThread(()->status.setText(error));}
            }
        }
    }
}
