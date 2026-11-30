package de.feldaufmass.pro;

import android.app.Activity;
import android.Manifest;
import android.content.pm.PackageManager;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.*;

 /** Session owner. Call lifecycle and frame methods serially on the rendering thread
  * after installation and permission checks on the UI thread. */
final class ArSessionController implements AutoCloseable {
    private Session session;
    private boolean resumed;
    private final ArMeasure measure = new ArMeasure();

    static ArCoreApk.Availability availability(Activity activity) {
        return ArCoreApk.getInstance().checkAvailability(activity);
    }
    static boolean hasCameraPermission(Activity activity) {
        return activity.checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }
    static ArCoreApk.InstallStatus requestInstall(Activity activity, boolean userRequested)
            throws UnavailableException {
        return ArCoreApk.getInstance().requestInstall(activity,userRequested);
    }
    void open(Activity activity) throws UnavailableException {
        if (session != null) return;
        if (!hasCameraPermission(activity)) throw new SecurityException("Kamerazugriff fehlt");
        Session candidate = new Session(activity);
        try {
            Config config = candidate.getConfig();
            config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
            if (candidate.isDepthModeSupported(Config.DepthMode.AUTOMATIC))
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
            candidate.configure(config);
            session = candidate;
        } catch (RuntimeException e) {
            candidate.close();
            throw e;
        }
    }
    void resume() throws CameraNotAvailableException {
        if (session == null) throw new IllegalStateException("AR-Sitzung fehlt");
        if (!resumed) { session.resume(); resumed=true; }
    }
    void pause() {
        if (session != null && resumed) {
            session.pause(); resumed=false;
            if (measure.hasObservations()) measure.trackingLost();
        }
    }
    Frame frame(int texture, int rotation, int width, int height)
            throws CameraNotAvailableException {
        if (!resumed) throw new IllegalStateException("AR-Sitzung pausiert");
        session.setCameraTextureName(texture);
        session.setDisplayGeometry(rotation,width,height);
        Frame frame = session.update();
        if (frame.getCamera().getTrackingState()!=TrackingState.TRACKING
                && measure.hasObservations()) measure.trackingLost();
        return frame;
    }
    boolean capture(Frame frame,float x,float y) { return capture(frame,x,y,false); }
    boolean capture(Frame frame,float x,float y,boolean helper) {
        if (!resumed || measure.isInterrupted()
                || frame.getCamera().getTrackingState()!=TrackingState.TRACKING) return false;
        for (HitResult hit : frame.hitTest(x,y)) {
            Trackable t=hit.getTrackable();
            if (t.getTrackingState()!=TrackingState.TRACKING) continue;
            if (t instanceof Plane && !((Plane)t).isPoseInPolygon(hit.getHitPose())) continue;
            if (!(t instanceof Plane) && !(t instanceof DepthPoint)) continue;
            Pose p=hit.getHitPose();
            ArMeasure.Point point=new ArMeasure.Point(p.tx(),p.ty(),p.tz());
            if(helper) measure.addHelper(point,true); else measure.add(point,true);
            return true;
        }
        return false;
    }
    ArMeasure measurement() { return measure; }
    @Override public void close() {
        pause();
        if (session!=null) { session.close(); session=null; }
        measure.reset();
    }
}
