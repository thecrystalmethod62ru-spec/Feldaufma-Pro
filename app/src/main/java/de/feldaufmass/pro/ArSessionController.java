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
            // A lifecycle pause retains this same ARCore session and its coordinate frame.
            // Only a terminal tracking loss requires re-registration.
            session.pause(); resumed=false;
        }
    }
    Frame frame(int texture, int rotation, int width, int height)
            throws CameraNotAvailableException {
        if (!resumed) throw new IllegalStateException("AR-Sitzung pausiert");
        session.setCameraTextureName(texture);
        session.setDisplayGeometry(rotation,width,height);
        Frame frame = session.update();
        // PAUSED can recover within this session. observe() already rejects those frames.
        if (frame.getCamera().getTrackingState()==TrackingState.STOPPED
                && measure.hasObservations()) measure.trackingLost();
        if(workspaceAnchor!=null&&workspaceAnchor.getTrackingState()==TrackingState.STOPPED&&measure.hasObservations())measure.trackingLost();
        updateAnchorConsistency();
        return frame;
    }
    private ArRegistration registration;
    private Anchor workspaceAnchor;
    private Pose initialAnchorPose;
    private Pose lastWorkspaceCorrection;
    private static final double ANCHOR_SPACING_M=2.0, ANCHOR_DISAGREEMENT_M=0.10;
    private static final int MAX_CHECK_ANCHORS=12;
    private static final class CheckAnchor {
        final Anchor anchor; final Pose original;
        CheckAnchor(Anchor anchor,Pose original){this.anchor=anchor;this.original=original;}
    }
    private final java.util.List<CheckAnchor> checkAnchors=new java.util.ArrayList<>();
    private boolean anchorDisagreement;
    boolean workspaceTrackingPaused(){return anchorDisagreement||(workspaceAnchor!=null&&workspaceAnchor.getTrackingState()!=TrackingState.TRACKING);}
    boolean anchorDisagreement(){return anchorDisagreement;}
    private void updateAnchorConsistency(){
        anchorDisagreement=false;
        if(workspaceAnchor==null||workspaceAnchor.getTrackingState()!=TrackingState.TRACKING)return;
        Pose correction=workspaceCorrection();
        if(correction==null)return;
        for(CheckAnchor check:checkAnchors){
            if(check.anchor.getTrackingState()!=TrackingState.TRACKING)continue;
            Pose expected=correction.compose(check.original),actual=check.anchor.getPose();
            double dx=expected.tx()-actual.tx(),dy=expected.ty()-actual.ty(),dz=expected.tz()-actual.tz();
            if(dx*dx+dy*dy+dz*dz>ANCHOR_DISAGREEMENT_M*ANCHOR_DISAGREEMENT_M){anchorDisagreement=true;break;}
        }
    }
    private void addCheckAnchor(Pose hit){
        if(workspaceAnchor==null||workspaceTrackingPaused()||registration!=null||checkAnchors.size()>=MAX_CHECK_ANCHORS)return;
        Pose correction=workspaceCorrection();if(correction==null)return;
        Pose original=correction.inverse().compose(Pose.makeTranslation(hit.tx(),hit.ty(),hit.tz()));
        Pose previous=checkAnchors.isEmpty()?initialAnchorPose:checkAnchors.get(checkAnchors.size()-1).original;
        if(previous==null)return;
        double dx=original.tx()-previous.tx(),dy=original.ty()-previous.ty(),dz=original.tz()-previous.tz();
        if(dx*dx+dy*dy+dz*dz<ANCHOR_SPACING_M*ANCHOR_SPACING_M)return;
        try{checkAnchors.add(new CheckAnchor(session.createAnchor(Pose.makeTranslation(hit.tx(),hit.ty(),hit.tz())),original));}catch(RuntimeException ignored){/* primary anchor remains valid */}
    }
    private void clearWorkspaceAnchor(){
        for(CheckAnchor check:checkAnchors)check.anchor.detach();
        checkAnchors.clear();anchorDisagreement=false;
        if(workspaceAnchor!=null)workspaceAnchor.detach();
        workspaceAnchor=null;initialAnchorPose=null;lastWorkspaceCorrection=null;
    }
    private void ensureWorkspaceAnchor(Pose pose){
        if(workspaceAnchor==null&&registration==null){
            try{workspaceAnchor=session.createAnchor(Pose.makeTranslation(pose.tx(),pose.ty(),pose.tz()));initialAnchorPose=workspaceAnchor.getPose();}
            catch(RuntimeException ignored){clearWorkspaceAnchor();}
        }
    }
    private ArMeasure.Point transformPoint(Pose transform,ArMeasure.Point p){
        float[] v=transform.transformPoint(new float[]{(float)p.x,(float)p.y,(float)p.z});
        return new ArMeasure.Point(v[0],v[1],v[2]);
    }
    private Pose workspaceCorrection(){
        if(workspaceAnchor==null||initialAnchorPose==null)return null;
        if(workspaceAnchor.getTrackingState()==TrackingState.TRACKING)
            lastWorkspaceCorrection=workspaceAnchor.getPose().compose(initialAnchorPose.inverse());
        return lastWorkspaceCorrection;
    }

    /** Capture control observations without mutating saved project geometry. */
    ArMeasure.Point observe(Frame frame,float x,float y) {
        return observe(frame,x,y,true);
    }
    ArMeasure.Point previewHit(Frame frame,float x,float y){return observe(frame,x,y,false);}
    private ArMeasure.Point observe(Frame frame,float x,float y,boolean createAnchor) {
        if (!resumed || frame.getCamera().getTrackingState()!=TrackingState.TRACKING || (!measure.isInterrupted()&&workspaceTrackingPaused())) return null;
        for (HitResult hit : frame.hitTest(x,y)) {
            Trackable t=hit.getTrackable();
            if (t.getTrackingState()!=TrackingState.TRACKING) continue;
            if (t instanceof Plane && !((Plane)t).isPoseInPolygon(hit.getHitPose())) continue;
            if (!(t instanceof Plane) && !(t instanceof DepthPoint)) continue;
            Pose p=hit.getHitPose();
            if(createAnchor&&workspaceAnchor==null&&registration==null&&!measure.isInterrupted()&&!measure.hasObservations()){
                ensureWorkspaceAnchor(p);
                if(workspaceAnchor==null||workspaceTrackingPaused())return null;
            }
            if(createAnchor&&!measure.isInterrupted())addCheckAnchor(p);
            return new ArMeasure.Point(p.tx(),p.ty(),p.tz());
        }
        return null;
    }
    boolean capture(Frame frame,float x,float y) { return capture(frame,x,y,false); }
    boolean capture(Frame frame,float x,float y,boolean helper) {
        if(measure.isInterrupted())return false;
        ArMeasure.Point point=observe(frame,x,y);
        if(point==null)return false;
        point=projectPoint(point);
        if(helper)measure.addHelper(point,true);else measure.add(point,true);
        return true;
    }
    boolean captureUtility(Frame frame,float x,float y,String id){
        if(measure.isInterrupted())return false;
        ArMeasure.Point point=observe(frame,x,y);if(point==null)return false;
        point=projectPoint(point);
        return measure.appendUtilityPoint(id,point);
    }
    boolean captureFitting(Frame frame,float x,float y,String lineId,String key,String label,double depth){
        if(measure.isInterrupted()||measure.utilities().stream().noneMatch(l->l.id.equals(lineId)))return false;
        ArMeasure.Point point=observe(frame,x,y);if(point==null)return false;
        point=projectPoint(point);
        if(Double.isFinite(depth)){
            if(depth<=0)return false;
            measure.addFitting(lineId,key,label,ArMeasure.LocationQuality.VERMUTET,new ArMeasure.Point(point.x,point.y-depth,point.z),String.format(java.util.Locale.GERMANY,"AR-Geländeoberfläche; geschätzte Tiefe %.3f m",depth));
        }else measure.addFitting(lineId,key,label,ArMeasure.LocationQuality.GEMESSEN,point,"AR-Sichtmessung (Oberfläche)");return true;
    }
    ArMeasure.Point projectPoint(ArMeasure.Point live){
        if(registration!=null)return registration.map(live);
        Pose correction=workspaceCorrection();
        return correction==null?live:transformPoint(correction.inverse(),live);
    }
    ArMeasure.Point cameraPoint(ArMeasure.Point saved){
        if(registration!=null)return registration.inverse(saved);
        Pose correction=workspaceCorrection();
        return correction==null?saved:transformPoint(correction,saved);
    }
    boolean restoreRegistered(ArMeasure saved,ArMeasure.Point[] reference,ArMeasure.Point[] observed,double tolerance) throws org.json.JSONException {
        if(!resumed||saved==null||!saved.hasObservations()||!saved.isInterrupted()||reference==null||reference.length<3)return false;
        java.util.List<ArMeasure.Point> known=new java.util.ArrayList<>(saved.points());
        known.addAll(saved.helpers());known.addAll(saved.objects());known.addAll(saved.references());
        java.util.Set<ArMeasure.Point> used=new java.util.HashSet<>();
        for(ArMeasure.Point p:reference)if(!known.contains(p)||!used.add(p))return false;
        // Reject nearly collinear saved controls: a third independent reference is required.
        double baseline=reference[0].horizontalTo(reference[1]);
        if(baseline<ArRegistration.MIN_BASELINE)return false;
        double dx=reference[1].x-reference[0].x,dz=reference[1].z-reference[0].z;
        double spread=0;
        for(int i=2;i<reference.length;i++)
            spread=Math.max(spread,Math.abs(dx*(reference[i].z-reference[0].z)-dz*(reference[i].x-reference[0].x))/baseline);
        if(spread<0.5)return false;
        ArRegistration next=ArRegistration.fit(reference,observed);
        if(!next.within(tolerance))return false;
        measure.restoreDraft(saved.draft());
        clearWorkspaceAnchor();registration=next;measure.registrationConfirmed();
        return true;
    }
    void resetMeasurement(){clearWorkspaceAnchor();registration=null;measure.reset();}
    ArMeasure measurement() { return measure; }
    @Override public void close() {
        pause();
        resetMeasurement();
        if (session!=null) { session.close(); session=null; }
    }
}
