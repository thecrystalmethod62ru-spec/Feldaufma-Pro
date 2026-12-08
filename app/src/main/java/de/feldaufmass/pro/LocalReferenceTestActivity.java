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
    private TextView status;
    private Session session;
    private LocalReferenceRecovery recovery;
    private final AtomicInteger command=new AtomicInteger();
    private int texture,width,height;
    private volatile boolean running;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this);status.setText("OpenCV Test · Cloud deaktiviert");
        root.addView(status);
        surface=new GLSurfaceView(this);
        surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(this);
        root.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        String[] labels={"Referenz speichern","Position wiederherstellen"};
        for(int i=0;i<labels.length;i++){
            final int action=i+1;
            Button b=new Button(this);b.setText(labels[i]);
            b.setOnClickListener(v->command.set(action));root.addView(b);
        }
        setContentView(root);
    }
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
            if(session==null)session=LocalReferenceSession.open(this);
            session.resume();
            running=true;surface.onResume();
        }catch(Exception e){report("AR nicht verfügbar: "+e.getMessage());}
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(r==7&&g.length>0&&g[0]==0)start();
    }
    @Override protected void onPause(){
        running=false;command.set(0);surface.onPause();
        if(session!=null)session.pause();
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(recovery!=null)recovery.close();
        if(session!=null)session.close();
        super.onDestroy();
    }
    @Override public void onSurfaceCreated(GL10 gl,EGLConfig config){
        int[] ids=new int[1];GLES20.glGenTextures(1,ids,0);texture=ids[0];
        GLES20.glBindTexture(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glTexParameteri(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
    }
    @Override public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;GLES20.glViewport(0,0,w,h);}
    @Override public void onDrawFrame(GL10 gl){
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
        if(!running||session==null||width==0)return;
        try{
            session.setCameraTextureName(texture);
            session.setDisplayGeometry(getWindowManager().getDefaultDisplay().getRotation(),width,height);
            Frame frame=session.update();
            int action=command.getAndSet(0);
            if(action==0)return;
            if(recovery==null)recovery=new LocalReferenceRecovery(this);
            if(action==1)report("Referenz gespeichert: "+recovery.save(frame)+" Merkmale");
            else{
                LocalReferenceRecovery.Estimate e=recovery.recover(frame);
                report(e==null?"Keine sichere Position":String.format(java.util.Locale.GERMANY,
                    "Position: %.3f / %.3f / %.3f m · %d Treffer · %.2f px",
                    e.cameraPosition[0],e.cameraPosition[1],e.cameraPosition[2],e.inliers,e.rmsPixels));
            }
        }catch(Exception e){report("Test: "+e.getClass().getSimpleName()+" "+e.getMessage());}
    }
}
