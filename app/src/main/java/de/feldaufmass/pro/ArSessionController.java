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
    private volatile String cpuResolution="–";
    String cpuResolution(){return cpuResolution;}
    private final ArCameraDiagnostics cameraDiagnostics=new ArCameraDiagnostics();
    String cameraDiagnostic(){return cameraDiagnostics.report()+"\n\n"+visualAnchorDiagnostic();}
    private long recoveredSince;
    private boolean recovering;
    private Pose recoveryBaseline;
    private static final double RECOVERY_TRANSLATION_M=0.03;
    private static final double RECOVERY_ROTATION_RAD=Math.toRadians(2);
    boolean spatialReady(){return resumed&&latestTrackingCameraPose!=null&&!recovering&&!workspaceTrackingPaused()&&!measure.isInterrupted()&&(!visualWorkspace||!workspaceGate.pending());}
    String recoveryDiagnostic(){
        if(anchorDisagreement)return "Ankerabweichung";
        if(workspaceAnchor!=null&&workspaceAnchor.getTrackingState()!=TrackingState.TRACKING)return "Referenzanker: "+workspaceAnchor.getTrackingState();
        if(visualWorkspace&&workspaceGate.pending())return "OpenCV · Ankersprung wird geprüft";
        if(recovering)return "Ankerkorrektur wird stabilisiert";
        if(latestTrackingCameraPose==null)return "Kamera-Tracking fehlt";
        return "AR-Position bereit";
    }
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
    static final boolean CLOUD_ANCHORS_ENABLED=false;
    private volatile boolean eisSupported,eisEnabled;
    private int eisWidth,eisHeight;
    private int lastAimRotation=-1;
    private final float[] eisView=new float[16],eisProjection=new float[16];
    private boolean eisAimMismatch;
    boolean eisAimMismatch(){return eisEnabled&&eisAimMismatch;}
    boolean eisSupported(){return eisSupported;}
    boolean eisEnabled(){return eisEnabled;}
    void open(Activity activity) throws UnavailableException {open(activity,false);}
    void open(Activity activity,boolean requestEis) throws UnavailableException {open(activity,requestEis,false);}
    void open(Activity activity,boolean requestEis,boolean requestHdCpu) throws UnavailableException {open(activity,requestEis,requestHdCpu?720:0);}
    void open(Activity activity,boolean requestEis,int requestedCpuHeight) throws UnavailableException {
        if (session != null) return;
        if (!hasCameraPermission(activity)) throw new SecurityException("Kamerazugriff fehlt");
        Session candidate = new Session(activity);
        try {
            Config config = candidate.getConfig();
            config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
            if (candidate.isDepthModeSupported(Config.DepthMode.AUTOMATIC))
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
            config.setCloudAnchorMode(CLOUD_ANCHORS_ENABLED?Config.CloudAnchorMode.ENABLED:Config.CloudAnchorMode.DISABLED);
            // Compare CPU resolution only: preserve camera identity, texture,
            // frame-rate range and depth/stereo usage. No live-session switch.
            CameraConfig original=candidate.getCameraConfig();
            boolean hdSelected=false;
            if(requestedCpuHeight==720||requestedCpuHeight==1080){
                int requestedCpuWidth=requestedCpuHeight==720?1280:1920;
                try{
                    CameraConfigFilter filter=new CameraConfigFilter(candidate);
                    filter.setFacingDirection(CameraConfig.FacingDirection.BACK);
                    for(CameraConfig choice:candidate.getSupportedCameraConfigs(filter)){
                        if(choice.getImageSize().getWidth()==requestedCpuWidth&&choice.getImageSize().getHeight()==requestedCpuHeight
                                &&choice.getCameraId().equals(original.getCameraId())
                                &&choice.getTextureSize().equals(original.getTextureSize())
                                &&choice.getFpsRange().equals(original.getFpsRange())
                                &&choice.getDepthSensorUsage()==original.getDepthSensorUsage()
                                &&choice.getStereoCameraUsage()==original.getStereoCameraUsage()){
                            candidate.setCameraConfig(choice);hdSelected=true;break;
                        }
                    }
                }catch(RuntimeException unsupported){
                    candidate.setCameraConfig(original);hdSelected=false;
                }
            }
            try{candidate.configure(config);}
            catch(UnsupportedConfigurationException unsupported){
                if(!hdSelected)throw unsupported;
                candidate.setCameraConfig(original);candidate.configure(config);
            }
            eisSupported=candidate.isImageStabilizationModeSupported(Config.ImageStabilizationMode.EIS);
            eisEnabled=false;
            if(requestEis&&eisSupported){
                config.setImageStabilizationMode(Config.ImageStabilizationMode.EIS);
                try{candidate.configure(config);eisEnabled=true;}
                catch(UnsupportedConfigurationException unsupported){
                    config.setImageStabilizationMode(Config.ImageStabilizationMode.OFF);
                    candidate.configure(config);
                    eisSupported=false;
                }
            }
            android.util.Size selectedSize=candidate.getCameraConfig().getImageSize();
            cpuResolution=selectedSize.getWidth()+" × "+selectedSize.getHeight();
            cameraDiagnostics.inspect(activity,candidate);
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
        resetRenderState();
        workspaceGate.interrupt();
        if (session != null && resumed) {
            // A lifecycle pause retains this same ARCore session and its coordinate frame.
            // Only a terminal tracking loss requires re-registration.
            session.pause(); stoppedAnchorSince=0; resumed=false;latestTrackingCameraPose=null;aimSamples.clear();resetMotion();recovering=measure.hasSpatialObservations();recoveredSince=0;recoveryBaseline=null;
        }
    }
    Frame frame(int texture, int rotation, int width, int height)
            throws CameraNotAvailableException {
        if (!resumed) throw new IllegalStateException("AR-Sitzung pausiert");
        session.setCameraTextureName(texture);
        session.setDisplayGeometry(rotation,width,height);
        Frame frame = session.update();
        cameraDiagnostics.observe(frame);
        int[] cpuSize=frame.getCamera().getImageIntrinsics().getImageDimensions();
        if(cpuSize[0]>0&&cpuSize[1]>0){
            String actual=cpuSize[0]+" × "+cpuSize[1];
            if(!actual.equals(cpuResolution))cpuResolution=actual;
        }
        // Samples taken at a different viewport or rotation are not comparable.
        if(eisWidth!=width||eisHeight!=height||lastAimRotation!=rotation){
            aimSamples.clear();
            resetMotion();
            // The new viewport must start with the actual workspace pose.
            renderStabilizer.reset();
            lastAimRotation=rotation;
        }
        eisWidth=width;eisHeight=height;eisAimMismatch=false;
        long diagnosticNow=android.os.SystemClock.elapsedRealtime();
        if(diagnosticNow>=nextDiagnosticSample){
            nextDiagnosticSample=diagnosticNow+1000L;
            try(com.google.ar.core.PointCloud cloud=frame.acquirePointCloud()){
                java.nio.FloatBuffer points=cloud.getPoints();
                diagnosticFeatureCount=points.remaining()/4;
                diagnosticConfidentCount=0; diagnosticMaxConfidence=0; diagnosticNonzero=0; diagnosticInvalid=0;
                while(points.remaining()>=4){float x=points.get(),y=points.get(),z=points.get(),c=points.get();if(Float.isFinite(x)&&Float.isFinite(y)&&Float.isFinite(z)&&Float.isFinite(c)){diagnosticMaxConfidence=Math.max(diagnosticMaxConfidence,c);if(c>0)diagnosticNonzero++;if(c>=0.5f)diagnosticConfidentCount++;}else diagnosticInvalid++;}
                diagnosticCloudAgeMs=(frame.getTimestamp()-cloud.getTimestamp())/1000000L;
                diagnosticPlanes=0;
                for(Plane p:session.getAllTrackables(Plane.class))if(p.getTrackingState()==TrackingState.TRACKING&&p.getSubsumedBy()==null)diagnosticPlanes++;
            }catch(RuntimeException e){diagnosticFeatureCount=-1;}
        }
        latestTrackingCameraPose=frame.getCamera().getTrackingState()==TrackingState.TRACKING?frame.getCamera().getPose():null;
        // Reset even if this frame never reaches the overlay renderer.
        if(latestTrackingCameraPose==null)renderStabilizer.reset();
        if(latestTrackingCameraPose!=null){
            if(diagnosticStart==0)diagnosticStart=diagnosticNow;
            if(diagnosticLastPose==null)diagnosticLastPose=latestTrackingCameraPose;
            float dx=latestTrackingCameraPose.tx()-diagnosticLastPose.tx();
            float dy=latestTrackingCameraPose.ty()-diagnosticLastPose.ty();
            float dz=latestTrackingCameraPose.tz()-diagnosticLastPose.tz();
            double step=Math.sqrt(dx*dx+dy*dy+dz*dz);
            if(step>=.05){if(step<1.0)diagnosticTravel+=step;diagnosticLastPose=latestTrackingCameraPose;}
        }else diagnosticLastPose=null;
        // An empty measurement must not be held hostage by a stale anchor.
        // Keep registered frames and any real observations intact.
        if(!measure.hasSpatialObservations()&&!measure.isInterrupted()
                &&(recovering||workspaceTrackingPaused())){
            clearWorkspaceAnchor();
            recovering=false;recoveredSince=0;recoveryBaseline=null;
        }
        // PAUSED can recover within this session. observe() already rejects those frames.
        if (frame.getCamera().getTrackingState()==TrackingState.STOPPED
                && measure.hasSpatialObservations()) measure.trackingLost();
        updateAnchorConsistency();
        // Recover using a previously established local anchor only when independently
        // corroborated and compatible with the last trusted project transform.
        if(frame.getCamera().getTrackingState()==TrackingState.TRACKING&&measure.hasSpatialObservations()
                &&workspaceAnchor!=null&&workspaceAnchor.getTrackingState()!=TrackingState.TRACKING
                &&!measure.isInterrupted())tryLocalRecovery(frame);
        updateVisualWorkspaceCorrection(frame);
        // A stopped primary anchor may still be recoverable from independent check anchors.
        // Give those anchors time to resume tracking before declaring terminal loss.
        if(workspaceAnchor!=null&&workspaceAnchor.getTrackingState()==TrackingState.STOPPED&&measure.hasSpatialObservations()){
            long now=android.os.SystemClock.elapsedRealtime();
            if(stoppedAnchorSince==0)stoppedAnchorSince=now;
            if(now-stoppedAnchorSince>=5000L)measure.trackingLost();
        }else stoppedAnchorSince=0;
        if(measure.hasSpatialObservations()&&(frame.getCamera().getTrackingState()!=TrackingState.TRACKING||workspaceTrackingPaused())){recovering=true;recoveredSince=0;recoveryBaseline=null;}
        else if(recovering){
            long now=frame.getTimestamp();
            Pose correction=workspaceCorrection();
            boolean changed=correction!=null&&(recoveryBaseline==null||distanceSquared(correction,recoveryBaseline)>RECOVERY_TRANSLATION_M*RECOVERY_TRANSLATION_M||rotationDifference(correction,recoveryBaseline)>RECOVERY_ROTATION_RAD);
            if(now<=0||changed||recoveredSince==0||now<recoveredSince){recoveredSince=now;recoveryBaseline=correction;}
            if(now>0&&now-recoveredSince>=400_000_000L){recovering=false;recoveredSince=0;recoveryBaseline=null;}
        }
        updateAnchorRange(frame);
        updateCameraMotion(frame);
        updateAim(frame,width/2f,height/2f);
        return frame;
    }
    private long stoppedAnchorSince;
    private Anchor workspaceAnchor;
    private Pose initialAnchorPose;
    private Pose lastWorkspaceCorrection;
    private boolean visualWorkspace;
    private final ArWorkspacePoseGate workspaceGate=new ArWorkspacePoseGate();
    private final ArWorkspacePoseGate.Geometry workspaceGeometry=new ArWorkspacePoseGate.Geometry();
    private void updateVisualWorkspaceCorrection(Frame frame){
        if(!visualWorkspace)return;
        if(latestTrackingCameraPose==null||workspaceTrackingPaused()||workspaceAnchor==null||initialAnchorPose==null){workspaceGate.interrupt();return;}
        boolean wasPending=workspaceGate.pending();
        Pose raw=workspaceAnchor.getPose().compose(initialAnchorPose.inverse());
        workspaceGeometry.reset();
        ArRegistration correction=routeCorrection;
        measure.forEachSpatialPoint(p->{
            workspaceGeometry.add(p.x,p.y,p.z);
            if(correction!=null){
                ArMeasure.Point shifted=correction.map(p);
                workspaceGeometry.add(shifted.x,shifted.y,shifted.z);
            }
        });
        lastWorkspaceCorrection=workspaceGate.observe(frame.getTimestamp(),raw,
            measure.hasSpatialObservations()?workspaceGeometry:null);
        if(wasPending||workspaceGate.pending()){aimSamples.clear();renderStabilizer.reset();}
    }
    private static final double ANCHOR_SPACING_M=2.0, ANCHOR_DISAGREEMENT_M=0.10;
    private static final int MAX_CHECK_ANCHORS=12;
    private static final class CheckAnchor {
        final Anchor anchor; final Pose original;
        CheckAnchor(Anchor anchor,Pose original){this.anchor=anchor;this.original=original;}
    }
    private final java.util.List<CheckAnchor> checkAnchors=new java.util.ArrayList<>();
    private boolean anchorDisagreement;
    private final ArLocalAnchorAgreement localAnchorAgreement=new ArLocalAnchorAgreement();
    private volatile String localAnchorDiagnostic="ARCore · Lokale Anker: noch keine Prüfung";
    private long localAnchorReportAt;
    boolean visualLocalAnchorCheckAdvised(){return visualWorkspace&&localAnchorAgreement.conflicting();}
    private double nearestAnchorDistance=Double.NaN;
    double nearestAnchorDistance(){return nearestAnchorDistance;}
    boolean anchorRangeWarning(){return Double.isFinite(nearestAnchorDistance)&&nearestAnchorDistance>5.0;}
    boolean anchorRangeExceeded(){return Double.isFinite(nearestAnchorDistance)&&nearestAnchorDistance>8.0;}
    private void updateAnchorRange(Frame frame){
        nearestAnchorDistance=Double.NaN;
        if(workspaceAnchor==null||frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return;
        Pose camera=frame.getCamera().getPose();double best=Double.POSITIVE_INFINITY;
        if(workspaceAnchor.getTrackingState()==TrackingState.TRACKING)best=distanceSquared(camera,workspaceAnchor.getPose());
        for(CheckAnchor check:checkAnchors)if(check.anchor.getTrackingState()==TrackingState.TRACKING)best=Math.min(best,distanceSquared(camera,check.anchor.getPose()));
        if(Double.isFinite(best))nearestAnchorDistance=Math.sqrt(best);
    }
    boolean workspaceTrackingPaused(){return anchorDisagreement||(workspaceAnchor!=null&&workspaceAnchor.getTrackingState()!=TrackingState.TRACKING);}
    boolean visualWorkspaceNeedsRecheck(){return visualWorkspace&&workspaceGate.recheckRequired();}
    boolean visualWorkspacePreviewNeeded(){
        return visualWorkspace&&lastWorkspaceCorrection!=null&&(workspaceGate.pending()||workspaceTrackingPaused());
    }
    String visualAnchorDiagnostic(){return workspaceGate.report()+"\n"+localAnchorDiagnostic;}
    boolean visualBackgroundCheckAvailable(){
        return visualWorkspace&&resumed&&latestTrackingCameraPose!=null&&!recovering
                &&!measure.isInterrupted()&&!workspaceTrackingPaused()&&workspaceAnchor!=null&&initialAnchorPose!=null;
    }
    boolean visualBackgroundCorrectionNeeded(){return workspaceGate.pending()||workspaceGate.backgroundCheckAdvised();}
    // The raw anchor and the camera must be sampled in the same frame.
    Pose visualBackgroundRawTransform(){
        return visualBackgroundCheckAvailable()?workspaceAnchor.getPose().compose(initialAnchorPose.inverse()):null;
    }
    Object visualBackgroundAnchorIdentity(){return initialAnchorPose;}
    boolean applyBackgroundVisualCorrection(Pose relative,Object anchorIdentity){
        if(!visualBackgroundCheckAvailable()||!visualBackgroundCorrectionNeeded()
                ||anchorIdentity!=initialAnchorPose)return false;
        workspaceGeometry.reset();
        ArRegistration correction=routeCorrection;
        measure.forEachSpatialPoint(p->{
            workspaceGeometry.add(p.x,p.y,p.z);
            if(correction!=null){ArMeasure.Point shifted=correction.map(p);workspaceGeometry.add(shifted.x,shifted.y,shifted.z);}
        });
        if(!ArVisualCorrectionGate.bounded(relative,workspaceGeometry))return false;
        Pose anchorNow=workspaceAnchor.getPose();
        Pose target=anchorNow.compose(initialAnchorPose.inverse()).compose(relative);
        // The raw anchor may have jumped while the worker was running.
        if(!ArVisualCorrectionGate.boundedTransition(lastWorkspaceCorrection,target,workspaceGeometry))return false;
        // Existing secondary anchors remain independent; do not rewrite their
        // project coordinates merely to make them agree with a new correction.
        for(CheckAnchor check:checkAnchors){
            if(check.anchor.getTrackingState()!=TrackingState.TRACKING)continue;
            if(distanceSquared(target.compose(check.original),check.anchor.getPose())
                    >ANCHOR_DISAGREEMENT_M*ANCHOR_DISAGREEMENT_M)return false;
        }
        // Change only the mapping of the existing anchor, not the measurement,
        // its undo history or the stored landmark map.
        initialAnchorPose=target.inverse().compose(anchorNow);
        lastWorkspaceCorrection=target;
        workspaceGate.seed(target);
        aimSamples.clear();renderStabilizer.reset();
        return true;
    }
    boolean visualBackgroundCheckAdvised(){return visualWorkspace&&workspaceGate.backgroundCheckAdvised();}
    boolean workspaceAnchorPaused(){return workspaceAnchor!=null&&workspaceAnchor.getTrackingState()==TrackingState.PAUSED;}
    boolean anchorDisagreement(){return anchorDisagreement;}
    private void updateAnchorConsistency(){
        anchorDisagreement=false;
        localAnchorAgreement.reset();
        if(workspaceAnchor==null||initialAnchorPose==null||workspaceAnchor.getTrackingState()!=TrackingState.TRACKING){
            localAnchorDiagnostic="ARCore · Lokale Anker: Hauptanker nicht verfügbar";return;
        }
        Pose correction=workspaceAnchor.getPose().compose(initialAnchorPose.inverse());
        if(correction==null)return;
        for(CheckAnchor check:checkAnchors){
            if(check.anchor.getTrackingState()!=TrackingState.TRACKING)continue;
            Pose expected=correction.compose(check.original),actual=check.anchor.getPose();
            double dx=expected.tx()-actual.tx(),dy=expected.ty()-actual.ty(),dz=expected.tz()-actual.tz();
            if(dx*dx+dy*dy+dz*dz>ANCHOR_DISAGREEMENT_M*ANCHOR_DISAGREEMENT_M)anchorDisagreement=true;
            if(latestTrackingCameraPose!=null)
                localAnchorAgreement.observe(correction,initialAnchorPose,check.original,actual,latestTrackingCameraPose);
        }
        long now=android.os.SystemClock.elapsedRealtime();
        if(now>=localAnchorReportAt){
            localAnchorReportAt=now+500;
            localAnchorDiagnostic=localAnchorAgreement.report();
        }
    }
    private void tryLocalRecovery(Frame frame){
        if(lastWorkspaceCorrection==null)return;
        CheckAnchor candidate=null;Pose candidateCorrection=null;
        double nearest=Double.POSITIVE_INFINITY;
        Pose camera=frame.getCamera().getPose();
        for(CheckAnchor check:checkAnchors){
            if(check.anchor.getTrackingState()!=TrackingState.TRACKING)continue;
            Pose correction=check.anchor.getPose().compose(check.original.inverse());
            if(distanceSquared(correction,lastWorkspaceCorrection)>RECOVERY_TRANSLATION_M*RECOVERY_TRANSLATION_M
                    ||rotationDifference(correction,lastWorkspaceCorrection)>RECOVERY_ROTATION_RAD)continue;
            int corroboration=0;boolean conflict=false;
            for(CheckAnchor other:checkAnchors){
                if(other==check||other.anchor.getTrackingState()!=TrackingState.TRACKING)continue;
                Pose expected=correction.compose(other.original);
                if(distanceSquared(expected,other.anchor.getPose())>ANCHOR_DISAGREEMENT_M*ANCHOR_DISAGREEMENT_M){conflict=true;break;}
                corroboration++;
            }
            if(conflict||corroboration==0)continue;
            double distance=distanceSquared(camera,check.anchor.getPose());
            if(distance<nearest){nearest=distance;candidate=check;candidateCorrection=correction;}
        }
        if(candidate==null)return;
        Anchor old=workspaceAnchor;
        Pose oldOriginal=initialAnchorPose;
        checkAnchors.remove(candidate);
        workspaceAnchor=candidate.anchor;initialAnchorPose=candidate.original;
        if(old.getTrackingState()==TrackingState.STOPPED)old.detach();
        else checkAnchors.add(new CheckAnchor(old,oldOriginal));
        if(!visualWorkspace)lastWorkspaceCorrection=candidateCorrection;
        else workspaceGate.interrupt();
        recovering=true;recoveredSince=0;recoveryBaseline=null;aimSamples.clear();
        updateAnchorConsistency();
    }
    private void addCheckAnchor(Pose hit){
        if(workspaceAnchor==null||workspaceTrackingPaused())return;
        Pose correction=workspaceCorrection();if(correction==null)return;
        Pose original=correction.inverse().compose(Pose.makeTranslation(hit.tx(),hit.ty(),hit.tz()));
        if(initialAnchorPose==null||distanceSquared(original,initialAnchorPose)<ANCHOR_SPACING_M*ANCHOR_SPACING_M)return;
        for(java.util.Iterator<CheckAnchor> it=checkAnchors.iterator();it.hasNext();){
            CheckAnchor check=it.next();
            if(check.anchor.getTrackingState()==TrackingState.STOPPED){check.anchor.detach();it.remove();}
            else if(distanceSquared(original,check.original)<ANCHOR_SPACING_M*ANCHOR_SPACING_M)return;
        }
        try{
            Anchor next=session.createAnchor(Pose.makeTranslation(hit.tx(),hit.ty(),hit.tz()));
            // Retain a bounded pool of nearby controls as the route grows.
            if(checkAnchors.size()>=MAX_CHECK_ANCHORS){
                int farthest=0;double distance=-1;
                for(int i=0;i<checkAnchors.size();i++){
                    double d=distanceSquared(original,checkAnchors.get(i).original);
                    if(d>distance){distance=d;farthest=i;}
                }
                checkAnchors.remove(farthest).anchor.detach();
            }
            checkAnchors.add(new CheckAnchor(next,original));
        }catch(RuntimeException ignored){/* primary anchor remains valid */}
    }
    private static double rotationDifference(Pose a,Pose b){
        float[] x=a.getRotationQuaternion(),y=b.getRotationQuaternion();
        double dot=Math.abs(x[0]*y[0]+x[1]*y[1]+x[2]*y[2]+x[3]*y[3]);
        return 2*Math.acos(Math.min(1.0,dot));
    }
    private static double distanceSquared(Pose a,Pose b){
        double dx=a.tx()-b.tx(),dy=a.ty()-b.ty(),dz=a.tz()-b.tz();
        return dx*dx+dy*dy+dz*dz;
    }
    private void clearWorkspaceAnchor(){
        resetRenderState();
        for(CheckAnchor check:checkAnchors)check.anchor.detach();
        checkAnchors.clear();anchorDisagreement=false;localAnchorAgreement.reset();localAnchorReportAt=0;localAnchorDiagnostic="ARCore · Lokale Anker: noch keine Prüfung";nearestAnchorDistance=Double.NaN;aimSamples.clear();resetMotion();
        if(workspaceAnchor!=null)workspaceAnchor.detach();
        workspaceAnchor=null;initialAnchorPose=null;lastWorkspaceCorrection=null;
        visualWorkspace=false;workspaceGate.clear();
    }
    private void ensureWorkspaceAnchor(Pose pose){
        if(workspaceAnchor==null){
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
        if(visualWorkspace)return lastWorkspaceCorrection; // only the frame gate may change this transform
        if(workspaceAnchor.getTrackingState()==TrackingState.TRACKING&&!anchorDisagreement){
            // Secondary anchors validate the coordinate frame, but must not move it
            // when their tracking state changes. Use one persistent origin.
            lastWorkspaceCorrection=workspaceAnchor.getPose().compose(initialAnchorPose.inverse());
        }
        return lastWorkspaceCorrection;
    }

    private Pose previousCameraPose;
    private long previousCameraTime,lastFreshCameraArrival;
    private static final long MAX_CAMERA_STALE_NS=250_000_000L;
    private boolean cameraMoving=true;
    boolean cameraMoving(){
        return cameraMoving||lastFreshCameraArrival==0
                ||android.os.SystemClock.elapsedRealtimeNanos()-lastFreshCameraArrival>=MAX_CAMERA_STALE_NS;
    }
    private void resetMotion(){previousCameraPose=null;previousCameraTime=0;lastFreshCameraArrival=0;cameraMoving=true;}
    private void updateCameraMotion(Frame frame){
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING){resetMotion();return;}
        long time=frame.getTimestamp();
        long arrival=android.os.SystemClock.elapsedRealtimeNanos();
        if(time<=0){resetMotion();renderStabilizer.reset();return;}
        if(time==previousCameraTime){
            // Repeated render frames are not fresh camera observations.
            if(lastFreshCameraArrival==0||arrival-lastFreshCameraArrival>=MAX_CAMERA_STALE_NS){
                cameraMoving=true;previousCameraPose=null;
                renderStabilizer.reset();
            }
            return;
        }
        // Camera timestamps alone do not reveal a real-world delivery stall.
        if(time<previousCameraTime||(lastFreshCameraArrival!=0&&arrival-lastFreshCameraArrival>=MAX_CAMERA_STALE_NS)){
            previousCameraPose=null;
            renderStabilizer.reset();
        }
        lastFreshCameraArrival=arrival;
        Pose pose=frame.getCamera().getPose();
        cameraMoving=true;
        if(previousCameraPose!=null&&time>previousCameraTime){
            double dt=(time-previousCameraTime)*1e-9;
            if(dt<=0.25){
                double dx=pose.tx()-previousCameraPose.tx(),dy=pose.ty()-previousCameraPose.ty(),dz=pose.tz()-previousCameraPose.tz();
                float[] a=pose.getRotationQuaternion(),b=previousCameraPose.getRotationQuaternion();
                double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
                double angle=2*Math.acos(Math.min(1.0,dot));
                double speed=Math.sqrt(dx*dx+dy*dy+dz*dz)/dt,angularSpeed=angle/dt;
                cameraMoving=!Double.isFinite(speed)||!Double.isFinite(angularSpeed)||speed>0.25||angularSpeed>Math.toRadians(25);
            }
        }
        previousCameraPose=pose;previousCameraTime=time;
    }
    private final ArAimFilter aimSamples=new ArAimFilter();
    private void updateAim(Frame frame,float x,float y){
        if(cameraMoving){aimSamples.clear();return;}
        ArMeasure.Point hit=observe(frame,x,y,false);
        if(hit==null){aimSamples.clear();return;}
        aimSamples.add(frame.getTimestamp(),referenceProjectPoint(hit));
    }
    private boolean reducedAimCaptured;
    boolean consumeReducedAimCapture(){
        boolean result=reducedAimCaptured;reducedAimCaptured=false;return result;
    }
    private ArMeasure.Point measurementAim(boolean strictOnly){
        if(cameraMoving()||eisAimMismatch())return null;
        return strictOnly?aimSamples.stable():aimSamples.acceptable();
    }
    private ArMeasure.Point stableAim(){
        return cameraMoving()||eisAimMismatch()?null:aimSamples.stable();
    }
    boolean aimStable(){return stableAim()!=null;}
    boolean aimAcceptable(){return measurementAim(false)!=null;}
    // Advisory state only. It never substitutes for the existing spatial
    // and sample-consistency checks in the measurement capture methods.
    enum AimState { MOVING, NO_SURFACE, COLLECTING, INCONSISTENT, STABLE }
    AimState aimState(boolean stable){
        if(stable)return AimState.STABLE;
        if(cameraMoving())return AimState.MOVING;
        if(aimSamples.isEmpty())return AimState.NO_SURFACE;
        if(!aimSamples.ready())
            return AimState.COLLECTING;
        return AimState.INCONSISTENT;
    }

    /** Capture control observations without mutating saved project geometry. */
    ArMeasure.Point observe(Frame frame,float x,float y) {
        if(cameraMoving())return null;
        return observe(frame,x,y,true);
    }
    ArMeasure.Point previewHit(Frame frame,float x,float y){return observe(frame,x,y,false);}
    private ArMeasure.Point observe(Frame frame,float x,float y,boolean createAnchor) {
        return observe(frame,x,y,createAnchor,createAnchor);
    }
    private ArMeasure.Point observe(Frame frame,float x,float y,boolean createAnchor,boolean addControlAnchor) {
        return observe(frame,x,y,createAnchor,addControlAnchor,null);
    }
    private ArMeasure.Point observe(Frame frame,float x,float y,boolean createAnchor,boolean addControlAnchor,ArMeasure.Point stable) {
        return observe(frame,x,y,createAnchor,addControlAnchor,stable,ArAimFilter.SPREAD_M);
    }
    private ArMeasure.Point observe(Frame frame,float x,float y,boolean createAnchor,boolean addControlAnchor,ArMeasure.Point stable,double tolerance) {
        if (!resumed || frame.getCamera().getTrackingState()!=TrackingState.TRACKING || (!measure.isInterrupted()&&!spatialReady())){
            if(stable!=null)aimSamples.clear();
            return null;
        }
        for (HitResult hit : frame.hitTest(x,y)) {
            Trackable t=hit.getTrackable();
            if (t.getTrackingState()!=TrackingState.TRACKING) continue;
            if (t instanceof Plane && !((Plane)t).isPoseInPolygon(hit.getHitPose())) continue;
            if (!(t instanceof Plane) && !(t instanceof DepthPoint)) continue;
            Pose p=hit.getHitPose();
            if(!Float.isFinite(p.tx())||!Float.isFinite(p.ty())||!Float.isFinite(p.tz())){
                aimSamples.clear();return null;
            }
            if(eisEnabled){
                frame.getCamera().getViewMatrix(eisView,0);
                frame.getCamera().getProjectionMatrix(eisProjection,0,.05f,200f);
                double error=ArEisProjectionCheck.errorPixels(eisView,eisProjection,p.tx(),p.ty(),p.tz(),
                        eisWidth,eisHeight,x,y);
                eisAimMismatch=!ArEisProjectionCheck.consistent(error,eisWidth,eisHeight);
                if(eisAimMismatch){aimSamples.clear();return null;}
            }
            ArMeasure.Point live=new ArMeasure.Point(p.tx(),p.ty(),p.tz());
            if(stable!=null&&!ArAimFilter.matches(referenceProjectPoint(live),stable,tolerance)){
                aimSamples.clear();return null;
            }
            if(createAnchor&&workspaceAnchor==null&&!measure.isInterrupted()&&!measure.hasSpatialObservations()){
                ensureWorkspaceAnchor(p);
                if(workspaceAnchor==null||workspaceTrackingPaused()){
                    if(stable!=null)aimSamples.clear();
                    return null;
                }
            }
            if(addControlAnchor&&!measure.isInterrupted())addCheckAnchor(p);
            return live;
        }
        if(stable!=null)aimSamples.clear();
        return null;
    }
    boolean capture(Frame frame,float x,float y) { return capture(frame,x,y,false); }
    boolean capture(Frame frame,float x,float y,boolean helper) {
        return captureInternal(frame,x,y,helper,false);
    }
    boolean captureReference(Frame frame,float x,float y){return captureInternal(frame,x,y,true,true);}
    private boolean captureInternal(Frame frame,float x,float y,boolean helper,boolean reference) {
        if(measure.isInterrupted())return false;
        ArMeasure.Point stable=measurementAim(reference);
        if(stable==null)return false;
        boolean reduced=stableAim()==null;
        double tolerance=reduced?ArAimFilter.ACCEPTABLE_SPREAD_M:ArAimFilter.SPREAD_M;
        // A reduced-quality measurement must not become a control anchor.
        ArMeasure.Point point=observe(frame,x,y,true,!reduced,stable,tolerance);
        if(point==null||!ArAimFilter.matches(referenceProjectPoint(point),stable,tolerance)){
            aimSamples.clear();return false;
        }
        reducedAimCaptured|=reduced;
        ArRegistration correction=routeCorrection;
        // Stable samples stay in the reference frame even while route alignment changes.
        point=!reference&&correction!=null?correction.inverse(stable):stable;
        if(helper)measure.addHelper(point,true);else measure.add(point,true);
        return true;
    }
    /** Stable area corner in the same saved coordinate frame as route geometry.
     * Does not append a route point or helper to the measurement.
     */
    ArMeasure.Point captureAreaCorner(Frame frame,float x,float y){
        if(measure.isInterrupted())return null;
        ArMeasure.Point stable=measurementAim(false);
        if(stable==null)return null;
        if(cameraMoving()||!spatialReady())return null;
        boolean reduced=stableAim()==null;
        double tolerance=reduced?ArAimFilter.ACCEPTABLE_SPREAD_M:ArAimFilter.SPREAD_M;
        // Area corners use the existing workspace frame, not additional route control anchors.
        ArMeasure.Point observed=observe(frame,x,y,true,false,stable,tolerance);
        if(observed==null||!ArAimFilter.matches(referenceProjectPoint(observed),stable,tolerance)){
            aimSamples.clear();return null;
        }
        reducedAimCaptured|=reduced;
        ArRegistration correction=routeCorrection;
        return correction==null?stable:correction.inverse(stable);
    }
    // Apply the same reticle stability check to utility and fitting measurements.
    // Validate before creating a control anchor, and never store a single noisy hit.
    ArMeasure.Point stableUtilityPoint(Frame frame,float x,float y){
        if(cameraMoving()||!spatialReady())return null;
        ArMeasure.Point stable=measurementAim(false);
        if(stable==null)return null;
        boolean reduced=stableAim()==null;
        double tolerance=reduced?ArAimFilter.ACCEPTABLE_SPREAD_M:ArAimFilter.SPREAD_M;
        ArMeasure.Point confirmed=observe(frame,x,y,true,!reduced,stable,tolerance);
        if(confirmed==null||!ArAimFilter.matches(referenceProjectPoint(confirmed),stable,tolerance)){
            aimSamples.clear();return null;
        }
        reducedAimCaptured|=reduced;
        ArRegistration correction=routeCorrection;
        return correction==null?stable:correction.inverse(stable);
    }
    boolean captureUtility(Frame frame,float x,float y,String id){
        if(measure.isInterrupted())return false;
        ArMeasure.Point point=stableUtilityPoint(frame,x,y);if(point==null)return false;
        return measure.appendUtilityPoint(id,point);
    }
    boolean captureFitting(Frame frame,float x,float y,String lineId,String key,String label,double depth){
        if(measure.isInterrupted()||measure.utilities().stream().noneMatch(l->l.id.equals(lineId)))return false;
        ArMeasure.Point point=stableUtilityPoint(frame,x,y);if(point==null)return false;
        if(Double.isFinite(depth)){
            if(depth<=0)return false;
            measure.addFitting(lineId,key,label,ArMeasure.LocationQuality.VERMUTET,new ArMeasure.Point(point.x,point.y-depth,point.z),String.format(java.util.Locale.GERMANY,"AR-Geländeoberfläche; geschätzte Tiefe %.3f m",depth));
        }else measure.addFitting(lineId,key,label,ArMeasure.LocationQuality.GEMESSEN,point,"AR-Sichtmessung (Oberfläche)");return true;
    }
    // Reference coordinates remain independent of manual route alignment.
    ArMeasure.Point referenceProjectPoint(ArMeasure.Point live){
        Pose correction=workspaceCorrection();
        return correction==null?live:transformPoint(correction.inverse(),live);
    }
    ArMeasure.Point referenceCameraPoint(ArMeasure.Point saved){
        Pose correction=workspaceCorrection();
        return correction==null?saved:transformPoint(correction,saved);
    }
    // A single display transform for the entire rendered frame. The raw
    // workspace correction continues to serve all measurement operations.
    private final ArRenderStabilizer renderStabilizer=new ArRenderStabilizer();
    private Pose renderCorrection;
    private Anchor renderAnchor;
    private ArRegistration renderRouteCorrection;
    // Called after the GL thread is paused, or on the render thread when
    // the workspace is cleared. Never modify the saved project transform.
    private void resetRenderState(){
        renderStabilizer.reset();
        renderCorrection=null;
        renderAnchor=null;
        renderRouteCorrection=null;
    }
    void beginRenderFrame(long timestamp,boolean stabilize){
        Pose raw=workspaceCorrection();
        ArRegistration route=routeCorrection;
        if(renderAnchor!=workspaceAnchor||renderRouteCorrection!=route){
            renderStabilizer.reset();
            renderAnchor=workspaceAnchor;
            renderRouteCorrection=route;
        }
        if(raw==null){renderStabilizer.reset();renderCorrection=null;return;}
        float[] rotation=raw.getRotationQuaternion();
        float[] translation=renderStabilizer.update(timestamp,raw.getTranslation(),rotation,stabilize&&spatialReady()
                &&lastFreshCameraArrival!=0
                &&android.os.SystemClock.elapsedRealtimeNanos()-lastFreshCameraArrival<MAX_CAMERA_STALE_NS);
        renderCorrection=new Pose(translation,rotation);
    }
    ArMeasure.Point renderReferencePoint(ArMeasure.Point saved){
        return renderCorrection==null?saved:transformPoint(renderCorrection,saved);
    }
    ArMeasure.Point renderPoint(ArMeasure.Point saved){
        ArRegistration correction=renderRouteCorrection;
        return renderReferencePoint(correction==null?saved:correction.map(saved));
    }
    private volatile ArRegistration routeCorrection;
    void setRouteCorrection(ArRegistration correction){routeCorrection=correction;}
    ArRegistration routeCorrection(){return routeCorrection;}
    ArMeasure.Point projectPoint(ArMeasure.Point live){
        ArMeasure.Point raw=referenceProjectPoint(live);
        ArRegistration correction=routeCorrection;
        return correction==null?raw:correction.inverse(raw);
    }
    ArMeasure.Point cameraPoint(ArMeasure.Point saved){
        ArRegistration correction=routeCorrection;
        return referenceCameraPoint(correction==null?saved:correction.map(saved));
    }
    boolean restoreRegistered(ArMeasure saved,ArMeasure.Point[] reference,ArMeasure.Point[] observed,double tolerance) throws org.json.JSONException {
        return restoreRegistered(saved,reference,observed,tolerance,0);
    }
    boolean restoreRegistered(ArMeasure saved,ArMeasure.Point[] reference,ArMeasure.Point[] observed,double tolerance,double yawRadians) throws org.json.JSONException {
        if(!Double.isFinite(yawRadians))return false;
        if(!resumed||saved==null||!saved.hasSpatialObservations()||!saved.isInterrupted()||reference==null||reference.length<1)return false;
        java.util.List<ArMeasure.Point> known=new java.util.ArrayList<>(saved.points());
        known.addAll(saved.helpers());known.addAll(saved.objects());known.addAll(saved.references());
        java.util.Set<ArMeasure.Point> used=new java.util.HashSet<>();
        for(ArMeasure.Point p:reference)if(!known.contains(p)||!used.add(p))return false;
        if(observed==null||observed.length!=reference.length)return false;
        for(ArMeasure.Point p:observed)if(p==null)return false;
        // Single-point recovery translates the entire saved project; yaw remains unverified.
        if(reference.length>=2){
        // Validate baseline and independent third control when present.
        double baseline=reference[0].horizontalTo(reference[1]);
        if(baseline<ArRegistration.MIN_BASELINE)return false;
        double dx=reference[1].x-reference[0].x,dz=reference[1].z-reference[0].z;
        double spread=0;
        for(int i=2;i<reference.length;i++)
            spread=Math.max(spread,Math.abs(dx*(reference[i].z-reference[0].z)-dz*(reference[i].x-reference[0].x))/baseline);
        if(reference.length>=3&&spread<0.5)return false;
        }
        ArRegistration next=reference.length==1?ArRegistration.single(reference[0],observed[0],yawRadians):ArRegistration.fit(reference,observed);
        if(!next.within(tolerance))return false;
        // Keep the fitted project frame on a trackable, hostable ARCore anchor.
        ArMeasure.Point origin=observed[0];
        Anchor anchor=session.createAnchor(Pose.makeTranslation((float)origin.x,(float)origin.y,(float)origin.z));
        try{
            double halfYaw=-Math.atan2(next.sin,next.cos)/2;
            Pose liveToProject=new Pose(new float[]{(float)next.tx,(float)next.ty,(float)next.tz},
                    new float[]{0,(float)Math.sin(halfYaw),0,(float)Math.cos(halfYaw)});
            Pose projectAnchor=liveToProject.compose(anchor.getPose());
            if(!applyResolvedWorkspace(saved,anchor,projectAnchor))return false;
            anchor=null;
        }finally{if(anchor!=null)anchor.detach();}
        return true;
    }
    private Pose latestTrackingCameraPose;
    private HostCloudAnchorFuture cloudHostFuture;
    private Anchor cloudHostingAnchor;
    private long cloudHostGeneration;
    private String productionScanKey;
    private long productionScanStarted;
    private CloudHostResult productionHostCallback;
    private String productionHostedId;
    private Anchor productionCheckAnchor;
    private long productionCheckStarted,productionCheckSample;
    private int productionCheckStable;
    private double productionCheckBest=Double.POSITIVE_INFINITY;
    private String productionCheckStatus="";
    String productionCheckStatus(){return productionCheckStatus;}
    private String productionHostFailure="";
    String productionHostFailure(){return productionHostFailure;}
    ArMeasure.Point productionCloudTarget(){
        if(productionScanKey==null||cloudHostingAnchor==null||cloudHostingAnchor.getTrackingState()!=TrackingState.TRACKING)return null;
        Pose p=cloudHostingAnchor.getPose();return new ArMeasure.Point(p.tx(),p.ty(),p.tz());
    }
    boolean productionCloudScanning(){return productionScanKey!=null&&productionHostCallback==null&&cloudHostFuture==null;}
    void cancelCloudHost(){
        cloudHostGeneration++;
        productionScanKey=null;productionScanStarted=0;probeViewDirections.clear();
        productionHostCallback=null;productionHostedId=null;
        if(productionCheckAnchor!=null){productionCheckAnchor.detach();productionCheckAnchor=null;}
        productionCheckStarted=productionCheckSample=0;productionCheckStable=0;productionCheckBest=Double.POSITIVE_INFINITY;productionCheckStatus="";
        nextDiagnosticSample=0;
        diagnosticStart=0;
        diagnosticLastPose=null;
        diagnosticTravel=0;
        diagnosticFeatureCount=-1;
        scanPoor=scanSufficient=scanGood=0;
        if(cloudHostFuture!=null){cloudHostFuture.cancel();cloudHostFuture=null;}
        if(cloudHostingAnchor!=null){cloudHostingAnchor.detach();cloudHostingAnchor=null;}
    }
    interface CloudHostResult { void complete(String id, Pose originalPose, Anchor.CloudAnchorState state); }
    private long nextDiagnosticSample;
    private int scanPoor,scanSufficient,scanGood;
    private long diagnosticStart;
    private Pose diagnosticLastPose;
    private double diagnosticTravel;
    private int diagnosticFeatureCount=-1;
    private int diagnosticConfidentCount,diagnosticPlanes,diagnosticNonzero,diagnosticInvalid;
    private float diagnosticMaxConfidence;
    private long diagnosticCloudAgeMs;
    private String cloudGeometryDiagnostic(){return diagnosticFeatureCount<0?" · Punktwolke nicht verfügbar":String.format(java.util.Locale.GERMANY," · Punkte %d/%d · Konf.max %.7f · >0 %d · NaN %d · Ebenen %d · Alter %d ms",diagnosticConfidentCount,diagnosticFeatureCount,diagnosticMaxConfidence,diagnosticNonzero,diagnosticInvalid,diagnosticPlanes,diagnosticCloudAgeMs);}

    String cloudFeatureQualityLabel(){
        if(session==null||!resumed||latestTrackingCameraPose==null)return "Tracking abwarten";
        try{
            Session.FeatureMapQuality quality=session.estimateFeatureMapQualityForHosting(latestTrackingCameraPose);
            if(quality==Session.FeatureMapQuality.GOOD)scanGood++;
            else if(quality==Session.FeatureMapQuality.SUFFICIENT)scanSufficient++;
            else scanPoor++;
            if(quality==Session.FeatureMapQuality.GOOD)return "Scanqualität: gut"+cloudGeometryDiagnostic();
            if(quality==Session.FeatureMapQuality.SUFFICIENT)return "Scanqualität: ausreichend"+cloudGeometryDiagnostic();
            return "Scanqualität: unzureichend · Merkmale: "+(diagnosticFeatureCount<0?"—":String.valueOf(diagnosticFeatureCount))+String.format(java.util.Locale.GERMANY," · Weg: %.1f m · %d s",diagnosticTravel,diagnosticStart==0?0:(android.os.SystemClock.elapsedRealtime()-diagnosticStart)/1000)+" · U/A/G: "+scanPoor+"/"+scanSufficient+"/"+scanGood+cloudGeometryDiagnostic();
        }catch(RuntimeException e){return "Scanqualität nicht verfügbar";}
    }
    private String cloudHostDiagnostic="";
    String cloudHostDiagnostic(){return cloudHostDiagnostic.isEmpty()?cloudFeatureQualityLabel():cloudHostDiagnostic;}
    boolean hostWorkspaceAnchor(CloudHostResult callback){
        return hostReferenceAnchor(null,callback);
    }
    boolean hostReferenceAnchor(ArMeasure.Point reference,CloudHostResult callback){
        cloudHostDiagnostic="";
        if(cloudHostFuture!=null||cloudResolveFuture!=null||productionHostCallback!=null){cloudHostDiagnostic="Cloud-Operation läuft";return false;}
        if(callback==null||session==null||!resumed){cloudHostDiagnostic="AR-Sitzung nicht bereit";return false;}
        if(latestTrackingCameraPose==null){cloudHostDiagnostic="Kamera-Tracking fehlt";return false;}
        if(measure.isInterrupted()||!measure.hasSpatialObservations()||workspaceAnchor==null||initialAnchorPose==null){
            if(productionCloudScanning())cancelCloudHost();
            cloudHostDiagnostic="Lokale Messreferenz fehlt";return false;
        }
        if(workspaceTrackingPaused()){cloudHostDiagnostic="Referenzanker-Tracking pausiert";return false;}
        try{
            Pose correction=workspaceCorrection();
            if(correction==null){cloudHostDiagnostic="Projektkoordinaten nicht verfügbar";return false;}
            String key=reference==null?"workspace":"ref:"+reference.id;
            long now=android.os.SystemClock.elapsedRealtime();
            if(productionScanKey!=null&&!productionScanKey.equals(key))cancelCloudHost();
            if(productionCloudScanning()&&now-productionScanStarted>=60000L){
                cancelCloudHost();cloudHostDiagnostic="Scan abgelaufen · festen Bereich erneut anvisieren";return false;
            }
            if(cloudHostingAnchor==null){
                Pose candidate=reference==null?latestTrackingCameraPose.compose(Pose.makeTranslation(0f,0f,-1f)):
                    correction.compose(Pose.makeTranslation((float)reference.x,(float)reference.y,(float)reference.z));
                cloudHostingAnchor=session.createAnchor(candidate);
                productionScanKey=key;productionScanStarted=now;probeViewDirections.clear();
            }
            if(!key.equals(productionScanKey)){cloudHostDiagnostic="Andere Cloud-Referenz aktiv";return false;}
            if(!scanCloudProbe())return false;
            // Keep the exact scanned anchor; compute its project pose immediately
            // before hosting, in the same frame as the canonical route coordinates.
            productionHostFailure="";productionCheckStatus="Hosting läuft";
            productionHostCallback=callback;
            ++cloudHostGeneration;
            cloudHostFuture=session.hostCloudAnchorAsync(cloudHostingAnchor,365,null);
            return true;
        }catch(RuntimeException e){cancelCloudHost();cloudHostDiagnostic="Cloud-Hosting: "+e.getClass().getSimpleName();android.util.Log.w("Feldaufmass","Cloud anchor hosting failed",e);return false;}
    }
    // Poll on the rendering thread. Verify the resolved anchor against the still
    // tracked original before persisting a reference to a measured route.
    boolean pollProductionHost(){
        if(productionHostCallback==null)return false;
        try{
            if(cloudHostFuture!=null){
                if(cloudHostFuture.getState()==FutureState.PENDING)return true;
                if(cloudHostFuture.getState()!=FutureState.DONE){failProductionHost("Hosting abgebrochen");return false;}
                Anchor.CloudAnchorState state=cloudHostFuture.getResultCloudAnchorState();
                if(state!=Anchor.CloudAnchorState.SUCCESS){failProductionHost("Hosting: "+state);return false;}
                productionHostedId=cloudHostFuture.getResultCloudAnchorId();
                cloudHostFuture=null;
                if(productionHostedId==null||productionHostedId.isEmpty()){failProductionHost("Cloud-ID fehlt");return false;}
                ++cloudResolveGeneration;
                cloudResolveFuture=session.resolveCloudAnchorAsync(productionHostedId,null);
                productionCheckStatus="Cloud-Kontrolle: Position wird gesucht";
                return true;
            }
            long now=android.os.SystemClock.elapsedRealtime();
            if(productionCheckAnchor==null){
                if(cloudResolveFuture==null){failProductionHost("Kontrollsuche fehlt");return false;}
                if(cloudResolveFuture.getState()==FutureState.PENDING)return true;
                if(cloudResolveFuture.getState()!=FutureState.DONE){failProductionHost("Kontrollsuche abgebrochen");return false;}
                Anchor.CloudAnchorState state=cloudResolveFuture.getResultCloudAnchorState();
                productionCheckAnchor=state==Anchor.CloudAnchorState.SUCCESS?cloudResolveFuture.getResultAnchor():null;
                cloudResolveFuture=null;
                if(productionCheckAnchor==null){failProductionHost("Cloud-Kontrolle: "+state);return false;}
                productionCheckStarted=now;productionCheckSample=0;productionCheckStable=0;
            }
            if(now-productionCheckStarted>=10000L){
                String result=productionCheckStatus;
                if(Double.isFinite(productionCheckBest))result+=String.format(java.util.Locale.GERMANY," · Bestwert %.1f cm",100*productionCheckBest);
                failProductionHost("Cloud-Kontrolle abgelehnt: "+result);return false;
            }
            if(now-productionCheckSample<500L)return true;
            productionCheckSample=now;
            if(productionCheckAnchor.getTrackingState()!=TrackingState.TRACKING||
                cloudHostingAnchor==null||cloudHostingAnchor.getTrackingState()!=TrackingState.TRACKING||!spatialReady()){
                productionCheckStable=0;productionCheckStatus="Tracking stabilisieren";return true;
            }
            Pose current=workspaceCorrection();
            if(current==null){productionCheckStable=0;productionCheckStatus="Projektkoordinaten fehlen";return true;}
            Pose local=cloudHostingAnchor.getPose(), remote=productionCheckAnchor.getPose();
            Pose projectPose=current.inverse().compose(local);
            Pose candidate=remote.compose(projectPose.inverse());
            double max=0;
            java.util.List<ArMeasure.Point> points=new java.util.ArrayList<>(measure.points());
            points.addAll(measure.references());points.addAll(measure.helpers());points.addAll(measure.objects());points.addAll(measure.areaCorners);
            for(ArMeasure.Point p:points){
                double error=distanceSquared(Pose.makeTranslation(current.transformPoint(new float[]{(float)p.x,(float)p.y,(float)p.z})),Pose.makeTranslation(candidate.transformPoint(new float[]{(float)p.x,(float)p.y,(float)p.z})));
                max=Math.max(max,Math.sqrt(error));
            }
            double angle=rotationDifference(local,remote);
            productionCheckBest=Math.min(productionCheckBest,max);
            if(max<=.05&&angle<=Math.toRadians(3))productionCheckStable++;
            else productionCheckStable=0;
            productionCheckStatus=String.format(java.util.Locale.GERMANY,"%.1f cm / %.1f° · Kontrolle %d/3",max*100,Math.toDegrees(angle),productionCheckStable);
            if(productionCheckStable<3)return true;
            Pose original=current.inverse().compose(remote);
            CloudHostResult callback=productionHostCallback;
            String id=productionHostedId;
            cancelCloudHost();
            callback.complete(id,original,Anchor.CloudAnchorState.SUCCESS);
            return true;
        }catch(RuntimeException e){failProductionHost("Cloud-Kontrolle: "+e.getClass().getSimpleName());return false;}
    }
    private void failProductionHost(String reason){
        cancelCloudProbe();productionHostFailure=reason;
    }
    // Explicit isolated probe: no project anchor, no measurement modification.
    boolean cloudOperationPending(){return cloudHostingAnchor!=null||cloudHostFuture!=null||cloudResolveFuture!=null;}
    private final java.util.List<float[]> probeViewDirections=new java.util.ArrayList<>();
    boolean prepareCloudProbe(){
        cloudHostDiagnostic="";
        if(cloudOperationPending()||session==null||!resumed||latestTrackingCameraPose==null){cloudHostDiagnostic="Cloud oder Tracking nicht bereit";return false;}
        try{
            // Keep the same target throughout the scan and host that exact anchor.
            cloudHostingAnchor=session.createAnchor(latestTrackingCameraPose.compose(Pose.makeTranslation(0,0,-1f)));
            probeViewDirections.clear();
            cloudHostDiagnostic="Testpunkt gesetzt · denselben Bereich aus mehreren Blickwinkeln scannen";
            return true;
        }catch(RuntimeException e){cancelCloudHost();cloudHostDiagnostic="Cloud-Test: "+e.getClass().getSimpleName();return false;}
    }
    boolean scanCloudProbe(){
        if(cloudHostingAnchor==null||cloudHostingAnchor.getTrackingState()!=TrackingState.TRACKING||latestTrackingCameraPose==null){
            cloudHostDiagnostic="Referenzpunkt: Tracking abwarten";return false;
        }
        Pose target=cloudHostingAnchor.getPose(),camera=latestTrackingCameraPose;
        float[] local=camera.inverse().transformPoint(target.getTranslation());
        double distance=Math.sqrt(local[0]*local[0]+local[1]*local[1]+local[2]*local[2]);
        if(distance<0.35||distance>3||-local[2]/distance<Math.cos(Math.toRadians(35))){
            cloudHostDiagnostic="Referenzpunkt erneut anvisieren · Abstand 0,35–3 m";return false;
        }
        Session.FeatureMapQuality quality=session.estimateFeatureMapQualityForHosting(camera);
        // Geometric view coverage and Google's quality estimate are independent.
        // Three geometrically distinct views are required before hosting.
        // Google still decides whether it can process the actual dataset.
        float[] direction={(float)((camera.tx()-target.tx())/distance),(float)((camera.ty()-target.ty())/distance),(float)((camera.tz()-target.tz())/distance)};
        boolean distinct=true;
        for(float[] old:probeViewDirections){
            double dot=old[0]*direction[0]+old[1]*direction[1]+old[2]*direction[2];
            if(dot>Math.cos(Math.toRadians(15))){distinct=false;break;}
        }
        if(distinct&&probeViewDirections.size()<3)probeViewDirections.add(direction);
        cloudHostDiagnostic="Scan: "+quality+" · Blickwinkel "+probeViewDirections.size()+"/3"+cloudGeometryDiagnostic();
        return probeViewDirections.size()>=3;
    }
    boolean hostCloudProbe(){
        if(cloudHostingAnchor==null||productionScanKey!=null||cloudHostingAnchor.getTrackingState()!=TrackingState.TRACKING||cloudHostFuture!=null||cloudResolveFuture!=null)return false;
        try{
            ++cloudHostGeneration;
            cloudHostFuture=session.hostCloudAnchorAsync(cloudHostingAnchor,365,null);
            return true;
        }catch(RuntimeException e){cancelCloudHost();cloudHostDiagnostic="Cloud-Test: "+e.getClass().getSimpleName();return false;}
    }
    boolean resolveCloudProbe(String id){
        cloudHostDiagnostic="";
        if(cloudOperationPending()||session==null||!resumed||latestTrackingCameraPose==null||id==null||id.trim().isEmpty()){cloudHostDiagnostic="Cloud oder Tracking nicht bereit";return false;}
        try{
            ++cloudResolveGeneration;
            cloudResolveFuture=session.resolveCloudAnchorAsync(id,null);
            return true;
        }catch(RuntimeException e){cloudHostDiagnostic="Resolve: "+e.getClass().getSimpleName();return false;}
    }
    static final class CloudProbeOutcome {
        final String result,id;
        CloudProbeOutcome(String result,String id){this.result=result;this.id=id;}
    }
    CloudProbeOutcome pollCloudProbe(boolean host){
        if(host){
            if(cloudHostFuture==null)return new CloudProbeOutcome("Hosting: keine aktive Operation",null);
            FutureState state=cloudHostFuture.getState();
            if(state==FutureState.PENDING)return null;
            if(state!=FutureState.DONE){cancelCloudHost();return new CloudProbeOutcome("Hosting: "+state,null);}
            Anchor.CloudAnchorState result=cloudHostFuture.getResultCloudAnchorState();
            String id=result==Anchor.CloudAnchorState.SUCCESS?cloudHostFuture.getResultCloudAnchorId():null;
            cancelCloudHost();
            return new CloudProbeOutcome("Hosting: "+result,id);
        }
        if(cloudResolveFuture==null)return new CloudProbeOutcome("Resolve: keine aktive Operation",null);
        FutureState state=cloudResolveFuture.getState();
        if(state==FutureState.PENDING)return null;
        if(state!=FutureState.DONE){cancelCloudResolve();return new CloudProbeOutcome("Resolve: "+state,null);}
        Anchor.CloudAnchorState result=cloudResolveFuture.getResultCloudAnchorState();
        Anchor anchor=result==Anchor.CloudAnchorState.SUCCESS?cloudResolveFuture.getResultAnchor():null;
        String tracking=anchor==null?"kein Anker":anchor.getTrackingState().name();
        if(anchor!=null)anchor.detach();
        cloudResolveFuture=null;
        return new CloudProbeOutcome("Resolve: "+result+" · "+tracking+" · Trasse unverändert",null);
    }
    void cancelCloudProbe(){
        cancelCloudHost();
        if(cloudResolveFuture!=null){
            // No callback owns the probe anchor: detach a result that completed during cancellation.
            if(!cloudResolveFuture.cancel()&&cloudResolveFuture.getState()==FutureState.DONE
                &&cloudResolveFuture.getResultCloudAnchorState()==Anchor.CloudAnchorState.SUCCESS){
                Anchor anchor=cloudResolveFuture.getResultAnchor();if(anchor!=null)anchor.detach();
            }
            cloudResolveFuture=null;++cloudResolveGeneration;
        }
    }
    private Anchor stagedCloudAnchor;
    private Pose stagedCloudOriginal;
    boolean hasStagedCloudRestore(){return stagedCloudAnchor!=null;}
    boolean stageCloudRestore(Anchor anchor,Pose original){
        if(anchor==null||original==null||anchor.getTrackingState()!=TrackingState.TRACKING)return false;
        clearStagedCloudRestore();stagedCloudAnchor=anchor;stagedCloudOriginal=original;return true;
    }
    void clearStagedCloudRestore(){
        if(stagedCloudAnchor!=null)stagedCloudAnchor.detach();
        stagedCloudAnchor=null;stagedCloudOriginal=null;
    }
    // Both anchors are still tracked in the same live coordinate system.
    // Compare the two independently reconstructed project transforms.
    String verifyStagedCloudRestore(ArMeasure saved,Anchor second,Pose original){
        if(stagedCloudAnchor==null||stagedCloudOriginal==null||second==null||original==null||
            stagedCloudAnchor.getTrackingState()!=TrackingState.TRACKING||second.getTrackingState()!=TrackingState.TRACKING)
            return "Tracking beider Referenzen fehlt";
        Pose first=stagedCloudAnchor.getPose().compose(stagedCloudOriginal.inverse());
        Pose next=second.getPose().compose(original.inverse());
        java.util.List<ArMeasure.Point> points=new java.util.ArrayList<>(saved.points());
        points.addAll(saved.references());points.addAll(saved.helpers());points.addAll(saved.objects());points.addAll(saved.areaCorners);
        double max=0;
        for(ArMeasure.Point p:points){
            float[] xyz={(float)p.x,(float)p.y,(float)p.z};
            float[] u=first.transformPoint(xyz),v=next.transformPoint(xyz);
            max=Math.max(max,ArCloudAgreement.distance(u,v));
        }
        // Include both anchor locations, even for an area/utility-only draft.
        for(Pose p:new Pose[]{stagedCloudOriginal,original})
            max=Math.max(max,ArCloudAgreement.distance(first.transformPoint(p.getTranslation()),next.transformPoint(p.getTranslation())));
        double angle=Math.toDegrees(rotationDifference(first,next));
        if(!ArCloudAgreement.accept(max,angle))
            return String.format(java.util.Locale.GERMANY,"Cloud-Referenzen widersprechen sich: %.1f cm / %.1f°",max*100,angle);
        return null;
    }
    interface CloudResolveResult { void complete(Anchor anchor, Anchor.CloudAnchorState state); }
    private ResolveCloudAnchorFuture cloudResolveFuture;
    private long cloudResolveGeneration;
    boolean resolveWorkspaceAnchor(String id, CloudResolveResult callback){
        if(session==null||!resumed||id==null||id.trim().isEmpty()||callback==null||cloudResolveFuture!=null)return false;
        try{
            final long generation=++cloudResolveGeneration;
            cloudResolveFuture=session.resolveCloudAnchorAsync(id,(anchor,state)->{
                if(generation!=cloudResolveGeneration){if(anchor!=null)anchor.detach();return;}
                cloudResolveFuture=null;
                callback.complete(anchor,state);
            });
            return true;
        }catch(RuntimeException e){return false;}
    }
    // OpenCV landmarks are stored in the canonical workspace frame, not the
    // manually corrected route frame. Capture only while the local anchor is tracked.
    Pose localReferenceCaptureTransform(){
        if(!spatialReady()||workspaceAnchor==null||initialAnchorPose==null)return null;
        Pose correction=workspaceCorrection();
        return correction==null?null:correction.inverse();
    }
    // Called only after independent visual estimates have passed stability checks.
    boolean applyLocalReferenceWorkspace(ArMeasure saved, Pose projectToWorld) throws org.json.JSONException {
        if(!resumed||session==null||saved==null||!saved.isInterrupted()||projectToWorld==null)return false;
        for(float v:projectToWorld.getTranslation())if(!Float.isFinite(v))return false;
        for(float v:projectToWorld.getRotationQuaternion())if(!Float.isFinite(v))return false;
        Anchor anchor=session.createAnchor(projectToWorld);
        try{
            Pose original=projectToWorld.inverse().compose(anchor.getPose());
            if(!applyResolvedWorkspace(saved,anchor,original,true))return false;
            // Start from the independently confirmed OpenCV transform, not a later anchor sample.
            visualWorkspace=true;workspaceGate.seed(projectToWorld);lastWorkspaceCorrection=projectToWorld;
            anchor=null;
            return true;
        }finally{if(anchor!=null)anchor.detach();}
    }
    boolean applyResolvedWorkspace(ArMeasure saved, Anchor anchor, Pose originalPose) throws org.json.JSONException {
        return applyResolvedWorkspace(saved,anchor,originalPose,false);
    }
    private boolean applyResolvedWorkspace(ArMeasure saved,Anchor anchor,Pose originalPose,boolean preserveLiveHistory) throws org.json.JSONException {
        if(!resumed||saved==null||!saved.hasSpatialObservations()||anchor==null||originalPose==null||anchor.getTrackingState()!=TrackingState.TRACKING)return false;
        if(measure.hasSpatialObservations()&&!measure.isInterrupted())return false;
        // A verified transform changes only the workspace frame. If the
        // live project geometry is identical, do not reload it or erase undo.
        boolean sameLive=preserveLiveHistory&&measure.isInterrupted()&&measure.hasSpatialObservations()
                &&ArDraftStore.sameJson(measure.draft(),saved.draft());
        if(!sameLive)measure.restoreDraft(saved.draft());
        clearWorkspaceAnchor();
        workspaceAnchor=anchor;initialAnchorPose=originalPose;
        lastWorkspaceCorrection=anchor.getPose().compose(originalPose.inverse());
        if(sameLive)measure.registrationReconfirmed();
        else measure.registrationConfirmed();
        recovering=true;recoveredSince=0;recoveryBaseline=null;
        return true;
    }
    void cancelCloudResolve(){
        clearStagedCloudRestore();
        cloudResolveGeneration++;
        if(cloudResolveFuture!=null){cloudResolveFuture.cancel();cloudResolveFuture=null;}
    }
    void resetMeasurement(){routeCorrection=null;cancelCloudHost();cancelCloudResolve();clearWorkspaceAnchor();measure.reset();recovering=false;recoveredSince=0;recoveryBaseline=null;}
    ArMeasure measurement() { return measure; }
    @Override public void close() {
        pause();
        resetMeasurement();
        if (session!=null) { session.close(); session=null; }
    }
}
