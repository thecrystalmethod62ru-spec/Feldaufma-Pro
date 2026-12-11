package de.feldaufmass.pro;

import android.content.Context;
import com.google.ar.core.Frame;
import com.google.ar.core.TrackingState;
import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;

/** Experimental recovery only. Does not modify anchors or production measurements. */
final class LocalReferenceRecovery implements AutoCloseable {
    private final LocalReferenceStore store;
    private final LocalReferenceFeatures features;
    private final LocalReferenceTrace trace;
    private LocalReferencePerformance comparisonPerformance;
    private int comparisonBudget=4, failedComparisonBudget=2;
    private long lastPhotoShadowMs=-10000;
    private final ArPhotoRetryPolicy photoRetry=new ArPhotoRetryPolicy();
    private final ArExpansionLearning expansionLearning=new ArExpansionLearning();
    private final ArDetectorRetryPolicy detectorRetry=new ArDetectorRetryPolicy();
    private final ArNeuralSearchPolicy neuralShadowPolicy=new ArNeuralSearchPolicy();
    private final ArWitnessContinuity witnessContinuity=new ArWitnessContinuity();
    private final ArWitnessHistoryCheck historyCheck=new ArWitnessHistoryCheck();
    private boolean photoContinuityEnabled;
    void enablePhotoContinuity(){photoContinuityEnabled=true;}
    void enableSearchComparison(LocalReferencePerformance performance){comparisonPerformance=performance;}
    LocalReferenceTrace trace(){return trace;}
    LocalReferenceRecovery(Context context) {this(context,null);}
    LocalReferenceRecovery(Context context,String projectId) {
        store=new LocalReferenceStore(context,projectId);
        features=new LocalReferenceFeatures();
        trace=new LocalReferenceTrace(context,projectId!=null&&projectId.startsWith("production:"));
    }
    private LocalReferenceLandmarks pending;
    private long pendingRevision=-1;
    private final java.util.List<Integer> viewEnds=new java.util.ArrayList<>();
    private final java.util.List<LocalReferenceVisualLink.ImageEvidence> pendingImages=new java.util.ArrayList<>();
    private final java.util.List<LocalReferencePhoto> pendingPhotos=new java.util.ArrayList<>();
    private int redundantPhotoFrames;
    private final LocalReferencePendingPolicy pendingPolicy=new LocalReferencePendingPolicy();
    private LocalReferenceLandmarks nearbyRecoveryMap;
    private static final double LOCAL_SEARCH_RADIUS_METRES=8.0;
    private static final double[] SEARCH_RADII={4.0,8.0,12.0,16.0};
    private double[] nearbyCenter;
    private int nearbyRadiusIndex;
    private double[] insufficientLocalCenter;
    private static final int LOCAL_SEARCH_LIMIT=3000;
    private long recoveryMapRevision=-1;
    private void clearRecoveryMap(){
        clearNearbyRecoveryMap();
        recoveryMapRevision=-1;
        consecutiveLocal=0;nearbyCenter=null;nearbyRadiusIndex=0;insufficientLocalCenter=null;
        lastRecoveryFrameTimestamp=-1;photoRetry.reset();expansionLearning.reset();detectorRetry.reset();neuralShadowPolicy.reset();witnessContinuity.reset();historyCheck.reset();
    }
    private com.google.ar.core.Pose lastPose;
    private long lastRecoveryFrameTimestamp=-1;
    private int views,consecutiveLocal;
    private int globalInterval=ArLearningHistory.DEFAULT_GLOBAL_INTERVAL;
    private int baselineGlobalInterval=ArLearningHistory.DEFAULT_GLOBAL_INTERVAL;
    private boolean advancedGlobal;
    void setGlobalInterval(int interval){setGlobalIntervals(interval,interval);}
    void setGlobalIntervals(int interval,int baseline){globalInterval=interval;baselineGlobalInterval=baseline;}
    boolean advancedGlobal(){return advancedGlobal;}
    private int guideFeatures,guideMatches;
    private ArLearningHistory.Method learningMethod=ArLearningHistory.Method.UNKNOWN;
    ArLearningHistory.Method learningMethod(){return learningMethod;}
    private boolean guideClustered;
    private String guideImageHint="";
    private ArRecoveryStrategy.Cause guideFailure=ArRecoveryStrategy.Cause.UNKNOWN;
    ArRecoveryStrategy.Cause guideFailure(){return guideFailure;}
    String guideImageHint(){return guideImageHint;}
    int guideFeatures(){return guideFeatures;}
    int guideMatches(){return guideMatches;}
    boolean guideClustered(){return guideClustered;}
    private void updateGuideEvidence(){
        guideMatches=LocalReferenceExperiment.guideMatches();
        String diagnostic=LocalReferenceExperiment.diagnostic();
        guideClustered=diagnostic!=null&&diagnostic.startsWith("Merkmale zu eng verteilt");
    }
    private long lastCaptureAttemptMs=-1;
    private long lastCaptureFrameTimestamp=-1;
    private static final long INITIAL_CAPTURE_INTERVAL_MS=250L;
    private static final long EXTENDED_CAPTURE_INTERVAL_MS=750L;
    private String captureDiagnostic="Kamera bereit";
    boolean extensionRejected;
    private String checkpointDiagnostic="";
    String checkpointDiagnostic(){return checkpointDiagnostic;}
    String captureDiagnostic(){return captureDiagnostic;}
    void cancelCapture(){if(pending!=null)pending.close();pending=null;pendingRevision=-1;viewEnds.clear();pendingImages.clear();pendingPhotos.clear();redundantPhotoFrames=0;pendingPolicy.reset();lastPose=null;views=0;lastCaptureAttemptMs=-1;lastCaptureFrameTimestamp=-1;captureDiagnostic="Kamera bereit";}
    static String referenceQuality(int landmarks){
        return landmarks>=800?"gut":landmarks>=300?"ausreichend":"unzureichend";
    }
    // Conservative spatial coverage estimate, not a guarantee of pose accuracy.
    static String referenceQuality(java.util.List<Point3> points){
        java.util.HashSet<String> cells=new java.util.HashSet<>();
        java.util.HashSet<String> unique=new java.util.HashSet<>();
        for(Point3 p:points){
            if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))continue;
            unique.add(cellKey(landmarkCell(p.x),landmarkCell(p.y),landmarkCell(p.z)));
            cells.add((long)Math.floor(p.x/0.25)+":"+(long)Math.floor(p.y/0.25)+":"+(long)Math.floor(p.z/0.25));
        }
        int valid=unique.size();
        if(valid>=800&&cells.size()>=24)return "gut";
        if(valid>=300&&cells.size()>=8)return "ausreichend";
        return "unzureichend";
    }
    static String referenceQuality(LocalReferenceLandmarks map){
        String spatial=referenceQuality(map.points);
        if("unzureichend".equals(spatial))return spatial;
        java.util.HashSet<String> positions=new java.util.HashSet<>();
        java.util.HashSet<String> directions=new java.util.HashSet<>();
        for(float[] p:map.viewpoints){
            if(p==null||p.length!=7)continue;
            positions.add(cellKey((long)Math.floor(p[0]/0.25),(long)Math.floor(p[1]/0.25),(long)Math.floor(p[2]/0.25)));
            double x=p[3],y=p[4],z=p[5],w=p[6];
            double fx=-2*(x*z+w*y),fy=-2*(y*z-w*x),fz=-(1-2*(x*x+y*y));
            directions.add(cellKey((long)Math.floor(fx/0.35),(long)Math.floor(fy/0.35),(long)Math.floor(fz/0.35)));
        }
        // Legacy maps remain usable but cannot claim verified viewpoint coverage.
        if(map.viewpoints.size()<3)return "unzureichend";
        if("gut".equals(spatial)&&map.viewpoints.size()>=8&&positions.size()>=3&&directions.size()>=3)return "gut";
        return "ausreichend";
    }
    String savedReferenceQuality() throws Exception {
        if(!store.exists())return "unzureichend";
        try(LocalReferenceLandmarks map=store.load()){return referenceQuality(map);}
    }
    // Read count and quality from the same persisted snapshot.
    static final class ReferenceStats {
        final int landmarks;
        final String quality,chainWarning;
        final ArLocalCoverage coverage;
        final boolean recurringDeficit;
        final int recoveryPriority;
        ReferenceStats(int landmarks,String quality){this(landmarks,quality,"");}
        ReferenceStats(int landmarks,String quality,String chainWarning){this(landmarks,quality,chainWarning,null);}
        ReferenceStats(int landmarks,String quality,String chainWarning,ArLocalCoverage coverage){
            this(landmarks,quality,chainWarning,coverage,false);
        }
        ReferenceStats(int landmarks,String quality,String chainWarning,ArLocalCoverage coverage,boolean recurringDeficit){
            this(landmarks,quality,chainWarning,coverage,recurringDeficit,0);
        }
        ReferenceStats(int landmarks,String quality,String chainWarning,ArLocalCoverage coverage,boolean recurringDeficit,int recoveryPriority){
            this.landmarks=landmarks;this.quality=quality;this.chainWarning=chainWarning;this.coverage=coverage;
            this.recurringDeficit=recurringDeficit;this.recoveryPriority=recoveryPriority;
        }
    }
    ReferenceStats savedReferenceStats() throws Exception {
        if(!store.exists())return new ReferenceStats(0,"unzureichend");
        try(LocalReferenceLandmarks map=store.load()){
            return new ReferenceStats(map.points.size(),referenceQuality(map));
        }
    }
    // Capture cadence must reflect the current location, not the total number
    // of landmarks accumulated kilometres away.
    ReferenceStats savedReferenceStats(com.google.ar.core.Pose position) throws Exception {
        if(!store.exists())return new ReferenceStats(0,"unzureichend","",new ArLocalCoverage(0,0,0,0,0,0));
        double[] center={position.tx(),position.ty(),position.tz()};
        try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadNear(center,4.0,LOCAL_SEARCH_LIMIT)){
            LocalReferenceLandmarks map=snapshot.map;
            java.util.Set<String> distinct=new java.util.HashSet<>(),coverage=new java.util.HashSet<>();
            java.util.Set<String> reliable=new java.util.HashSet<>(),reliableCells=new java.util.HashSet<>();
            LocalReferenceChainRisk worst=LocalReferenceChainRisk.SEED;
            boolean found=false,unknown=false;
            for(int i=0;i<map.points.size();i++){
                if(map.support(i)<2||map.anchorLevel(i)==LocalReferenceSelection.UNKNOWN_LEVEL)continue;
                Point3 p=map.points.get(i);
                double dx=p.x-center[0],dy=p.y-center[1],dz=p.z-center[2];
                if(!Double.isFinite(dx*dx+dy*dy+dz*dz)||dx*dx+dy*dy+dz*dz>16)continue;
                String fine=LocalReferenceSelection.cell(p,0.025),coarse=LocalReferenceSelection.cell(p,0.25);
                distinct.add(fine);coverage.add(coarse);
                if(reliableLandmark(map,i)){reliable.add(fine);reliableCells.add(coarse);}
                LocalReferenceChainRisk risk=map.chainRisk(i);
                found=true;
                if(risk.known())worst=LocalReferenceChainRisk.worst(worst,risk);
                else unknown=true;
            }
            java.util.Set<String> positions=new java.util.HashSet<>(),directions=new java.util.HashSet<>();
            for(float[] p:map.viewpoints){
                if(p==null||p.length!=7)continue;
                double dx=p[0]-center[0],dy=p[1]-center[1],dz=p[2]-center[2];
                if(dx*dx+dy*dy+dz*dz>16)continue;
                positions.add(LocalReferenceSelection.cell(new Point3(p[0],p[1],p[2]),0.25));
                double x=p[3],y=p[4],z=p[5],w=p[6];
                directions.add(LocalReferenceSelection.cell(new Point3(-2*(x*z+w*y),-2*(y*z-w*x),-(1-2*(x*x+y*y))),0.35));
            }
            ArLocalCoverage local=new ArLocalCoverage(distinct.size(),coverage.size(),positions.size(),
                    directions.size(),reliable.size(),reliableCells.size());
            String warning=worst.warning();
            if(unknown||!found)warning=warning.isEmpty()?LocalReferenceChainRisk.UNKNOWN.warning():warning+" · weitere Historie unbekannt";
            boolean recurring=store.rememberCoverage(center,local.deficit,snapshot.revision);
            return new ReferenceStats(snapshot.total,local.quality,warning,local,recurring,store.recoveryPriority(center,snapshot.revision));
        }
    }
    int savedLandmarks() throws Exception {
        if(!store.exists())return 0;
        try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadMetadata()){return snapshot.total;}
    }
    int views(){return views;}
    int landmarks(){return pending==null?0:pending.points.size();}
    static final class CaptureFrame {
        final LocalReferenceFeatures.ImageData image;
        final LocalReferenceLandmarks.CloudData cloud;
        final com.google.ar.core.Pose transform,position;
        final long revision,timestamp;
        CaptureFrame(LocalReferenceFeatures.ImageData image,LocalReferenceLandmarks.CloudData cloud,
                     com.google.ar.core.Pose transform,com.google.ar.core.Pose position,long revision,long timestamp){
            this.image=image;this.cloud=cloud;this.transform=transform;this.position=position;
            this.revision=revision;this.timestamp=timestamp;
        }
    }
    private boolean captureAllowed(com.google.ar.core.Pose pose,long timestamp,long capturedRevision){
        if(pending!=null&&pendingRevision!=capturedRevision)cancelCapture();
        // A throttled attempt must not repeat a previous failure hint.
        captureDiagnostic="Kamera bereit";
        if(lastPose!=null){
            float[] a=lastPose.getRotationQuaternion(),b=pose.getRotationQuaternion();
            double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
            double dx=pose.tx()-lastPose.tx(),dy=pose.ty()-lastPose.ty(),dz=pose.tz()-lastPose.tz();
            if(dx*dx+dy*dy+dz*dz<0.0144 && dot>VIEW_ROTATION_DOT_THRESHOLD){
                String direction=pending==null?"":LocalReferenceCameraGuide.missingViewHint(
                    pending.viewpoints,pose.getTranslation(),pose.getRotationQuaternion());
                captureDiagnostic=direction.isEmpty()?"Anderen Blickwinkel aufnehmen – seitlich bewegen":direction;
                return false;
            }
        }
        if(pending!=null&&LocalReferencePendingPolicy.repeatsView(pending.viewpoints,
                pose.getTranslation(),pose.getRotationQuaternion())){
            String direction=LocalReferenceCameraGuide.missingViewHint(pending.viewpoints,
                    pose.getTranslation(),pose.getRotationQuaternion());
            captureDiagnostic=direction.isEmpty()?"Anderen Blickwinkel aufnehmen – seitlich bewegen":direction;
            return false;
        }
        long now=android.os.SystemClock.elapsedRealtime();
        long interval=views>=8?EXTENDED_CAPTURE_INTERVAL_MS:INITIAL_CAPTURE_INTERVAL_MS;
        if(lastCaptureAttemptMs>=0&&now-lastCaptureAttemptMs<interval)return false;
        if(timestamp==0||timestamp==lastCaptureFrameTimestamp)return false;
        lastCaptureAttemptMs=now;return true;
    }
    CaptureFrame snapshotCapture(Frame frame,com.google.ar.core.Pose transform) throws Exception {
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return null;
        long revision=store.revision(),timestamp=frame.getTimestamp();
        com.google.ar.core.Pose camera=frame.getCamera().getPose();
        com.google.ar.core.Pose position=transform==null?camera:transform.compose(camera);
        if(!captureAllowed(position,timestamp,revision))return null;
        LocalReferenceFeatures.ImageData image=LocalReferenceFeatures.snapshot(frame);
        LocalReferenceLandmarks.CloudData cloud=LocalReferenceLandmarks.snapshotCloud(frame,camera);
        return new CaptureFrame(image,cloud,transform,position,revision,timestamp);
    }
    // Return -1 when the captured point cloud is sparse; a later LIVE frame
    // may use ARCore surface hit tests. Never hit-test an expired frame.
    int collectSnapshot(CaptureFrame frame,java.util.function.BooleanSupplier valid) throws Exception {
        if(!valid.getAsBoolean()||frame.revision!=store.revision())return 0;
        try(LocalReferenceFeatures.Sample sample=features.extract(frame.image);
            LocalReferenceLandmarks map=LocalReferenceLandmarks.captureCloud(frame.cloud,sample,frame.image.width,frame.image.height)){
            if(!valid.getAsBoolean()||frame.revision!=store.revision())return 0;
            lastCaptureFrameTimestamp=frame.timestamp;
            if(!acceptCapture(map,sample,frame.transform,frame.position,frame.revision))return -1;
            // Only detached worker frames, never a second camera capture.
            if(valid.getAsBoolean()&&store.revision()==frame.revision&&sample.scanHint.isEmpty()){
                try{
                    int view=pendingPhotos.size()-1;
                    float[] position=pending.viewpoints.get(view);
                    LocalReferencePhotoIndex.Signature sig=LocalReferencePhotoIndex.signature(frame.image.pixels,frame.image.width,frame.image.height);
                    if(sig.usable()){
                        if(redundantPendingPhoto(sig,position)||store.redundantPhoto(sig,position,frame.revision))
                            redundantPhotoFrames++;
                        else pendingPhotos.set(view,LocalReferencePhoto.capture(frame.image,sig));
                    }
                }catch(RuntimeException e){android.util.Log.w("OpenCVPhoto","Reference photo skipped",e);}
            }
            return 1;
        }
    }
    private boolean redundantPendingPhoto(LocalReferencePhotoIndex.Signature signature,float[] position){
        String key=LocalReferencePhoto.slot(position);
        if(key==null)return false;
        for(int i=0;i<pendingPhotos.size()-1;i++){
            LocalReferencePhoto prior=pendingPhotos.get(i);
            if(prior==null)continue;
            float[] pose=pending.viewpoints.get(i);
            if(!key.equals(LocalReferencePhoto.slot(pose)))continue;
            double distance=Math.hypot(Math.hypot((double)pose[0]-position[0],(double)pose[1]-position[1]),(double)pose[2]-position[2]);
            if(LocalReferencePhotoIndex.redundantCapture(prior.signature,signature,distance))return true;
        }
        return false;
    }
    boolean collect(Frame frame) throws Exception {return collect(frame,null);}
    boolean collect(Frame frame, com.google.ar.core.Pose worldToReference) throws Exception {
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return false;
        long capturedRevision=store.revision(),timestamp=frame.getTimestamp();
        com.google.ar.core.Pose pose=frame.getCamera().getPose();
        if(worldToReference!=null)pose=worldToReference.compose(pose);
        if(!captureAllowed(pose,timestamp,capturedRevision))return false;
        try(LocalReferenceFeatures.Sample sample=features.capture(frame);
            LocalReferenceLandmarks map=LocalReferenceLandmarks.capture(frame,sample)){
            if(capturedRevision!=store.revision())return false;
            lastCaptureFrameTimestamp=timestamp;
            return acceptCapture(map,sample,worldToReference,pose,capturedRevision);
        }
    }
    private boolean acceptCapture(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,com.google.ar.core.Pose worldToReference,
                                  com.google.ar.core.Pose pose,long capturedRevision){
            int orbCount=sample.pixels.size();
            if(map.points.size()<12){
                captureDiagnostic="Nur "+map.points.size()+"/12 3D-Merkmale · ORB "+orbCount+" – "+(!sample.scanHint.isEmpty()?sample.scanHint:orbCount<12?"strukturierte Fläche anvisieren":"langsam bewegen, Oberfläche erfassen");return false;
            }
            captureDiagnostic="Blickwinkel akzeptiert · "+map.points.size()+" 3D-Merkmale";
            if(pending!=null){
                int first=LocalReferencePendingPolicy.firstToKeep(viewEnds,map.points.size());
                if(first>0)retainPendingViews(LocalReferencePendingPolicy.suffix(views,first));
            }
            if(pending==null){pending=new LocalReferenceLandmarks();pendingRevision=capturedRevision;}
            int count=Math.min(map.points.size(),LocalReferencePendingPolicy.MAX_POINTS-pending.points.size());
            LocalReferenceVisualLink.ImageEvidence image=new LocalReferenceVisualLink.ImageEvidence(sample,map.sourcePixels,count);
            for(int i=0;i<count;i++){
                Point3 p=map.points.get(i);
                if(worldToReference!=null){
                    float[] local=worldToReference.transformPoint(new float[]{(float)p.x,(float)p.y,(float)p.z});
                    p=new Point3(local[0],local[1],local[2]);
                }
                Mat row=map.descriptors.row(i);
                try{pending.descriptors.push_back(row);}finally{row.release();}
                pending.points.add(p);
            }
            float[] t=pose.getTranslation(),q=pose.getRotationQuaternion();
            pending.viewpoints.add(new float[]{t[0],t[1],t[2],q[0],q[1],q[2],q[3]});
            viewEnds.add(pending.points.size());pendingImages.add(image);pendingPhotos.add(null);
            lastPose=pose;views++;pendingPolicy.observed();return true;
    }
    // Rebuild only pending data. Saved coordinates and descriptors are untouched.
    private void retainPendingViews(java.util.BitSet keep){
        if(pending==null||keep.cardinality()==views)return;
        LocalReferenceLandmarks retained=new LocalReferenceLandmarks();
        java.util.List<Integer> ends=LocalReferencePendingPolicy.compactEnds(viewEnds,keep);
        java.util.List<LocalReferenceVisualLink.ImageEvidence> images=new java.util.ArrayList<>();
        java.util.List<LocalReferencePhoto> photos=new java.util.ArrayList<>();
        try{
            int begin=0;
            for(int v=0;v<viewEnds.size();v++){
                int end=viewEnds.get(v);
                if(keep.get(v)){
                    for(int i=begin;i<end;i++){
                        Mat row=pending.descriptors.row(i);
                        try{retained.descriptors.push_back(row);}finally{row.release();}
                        retained.points.add(pending.points.get(i));
                    }
                    retained.viewpoints.add(pending.viewpoints.get(v).clone());images.add(pendingImages.get(v));photos.add(pendingPhotos.get(v));
                }
                begin=end;
            }
        }catch(RuntimeException e){retained.close();throw e;}
        pending.close();pending=retained;
        viewEnds.clear();viewEnds.addAll(ends);pendingImages.clear();pendingImages.addAll(images);pendingPhotos.clear();pendingPhotos.addAll(photos);views=ends.size();
        if(views==0){pending.close();pending=null;pendingRevision=-1;}
    }
    int finishCapture() throws Exception {return finishCapture(null);}
    int finishCapture(java.util.List<float[]> route) throws Exception {
        if(views<3||landmarks()<36)throw new IllegalStateException("Mindestens 3 Blickwinkel erforderlich – alte Referenz bleibt erhalten");
        int n=landmarks();store.save(pending,route);clearRecoveryMap();cancelCapture();return n;
    }
    boolean readyCheckpoint(){return readyCheckpoint(3,36);}
    boolean readyCheckpoint(int minViews,int minPoints){
        return pendingPolicy.ready(views,landmarks(),minViews,minPoints);
    }
    // A delayed job may never recreate a map deleted or replaced after capture.
    int checkpoint() throws Exception {
        checkpointDiagnostic="";
        if(!readyCheckpoint())return 0;
        long expected=pendingRevision;
        try{return extendCapture(expected);}
        catch(Exception e){
            // Do not repeatedly retry a stale batch after a replacement,
            // deletion, or backup restoration. Unchanged generations may retry.
            if(store.revision()!=expected)cancelCapture();
            throw e;
        }
    }
    // Production maps share a canonical frame; append atomically, retaining old landmarks.
    int extendCapture() throws Exception {return extendCapture(-1);}
    private int extendCapture(long expectedRevision) throws Exception {
        extensionRejected=false;
        if(views<3||landmarks()<36)return 0;
        if(expectedRevision>=0&&store.revision()!=expectedRevision){cancelCapture();throw new java.io.IOException("Referenzkarte wurde geändert");}
        if(!store.exists()){
            if(expectedRevision<0)return finishCapture();
            int n=landmarks();int v=views;
            store.saveIfRevision(pending,null,expectedRevision);
            String photoReport=saveVerifiedPhotos(null,expectedRevision+1);
            checkpointDiagnostic="Startkarte gespeichert · "+v+" Ansichten · "+n+" neue Merkmale"+photoReport;
            clearRecoveryMap();cancelCapture();return n;
        }
        try(LocalReferenceStore.SpatialSnapshot snapshot=store.loadCapture(pending,expectedRevision)){
            long revision=snapshot.revision;
            // A recovered backup may legitimately advance the generation.
            // Append checks the revision again inside the store transaction.
            LocalReferenceLandmarks old=snapshot.map;
            int originalCount=old.points.size(),originalViews=old.viewpoints.size();
            LocalReferenceSelection.Evidence evidence=LocalReferenceSelection.overlapAgreement(old,pending,viewEnds);
            String directDiagnostic=evidence.diagnostic.report(),visualDiagnostic="";
            if(evidence.points.isEmpty()){
                // Full-image fallback is independent of ARCore's sparse ORB
                // sampling. Only a metric-validated, corroborated pose may
                // authorize new rows; existing geometry is never corrected here.
                LocalReferenceVisualLink.Outcome visual=LocalReferenceVisualLink.verify(old,pending,viewEnds,pendingImages);
                visualDiagnostic=" · "+visual.report;
                if(!visual.evidence.points.isEmpty())evidence=visual.evidence;
            }
            checkpointDiagnostic="Karte "+snapshot.total+" · Puffer "+views+" Ansichten / "+landmarks()
                    +" Merkmale · bestätigte Ansichten "+evidence.views.cardinality()
                    +" · akzeptierte Beobachtungen "+evidence.points.cardinality()
                    +" · bestätigte Kartenmerkmale "+evidence.confirmed.size()+" · "+directDiagnostic+visualDiagnostic;
            if(evidence.points.isEmpty()){
                checkpointDiagnostic="NICHT VERKNÜPFT · "+checkpointDiagnostic;
                // A failed overlap is not a tracking failure. Keep the unverified
                // batch in RAM, but retry only after a genuinely new view.
                pendingPolicy.attempted();
                extensionRejected=true;
                captureDiagnostic="Zwischenspeicher: "+views+" Blickwinkel · "+landmarks()
                        +" Merkmale unbestätigt – mit Überlappung weiter erfassen";
                return 0;
            }
            while(old.support.size()<old.points.size())old.support.add(1);
            for(int index:evidence.confirmed)old.support.set(index,Math.min(255,old.support(index)+1));
            while(old.anchorLevels.size()<old.points.size())old.anchorLevels.add(old.anchorLevel(old.anchorLevels.size()));
            while(old.chainRisks.size()<old.points.size())old.chainRisks.add(old.chainRisk(old.chainRisks.size()));
            for(java.util.Map.Entry<Integer,LocalReferenceChainRisk> improvement:evidence.riskImprovements.entrySet()){
                int j=improvement.getKey();
                if(improvement.getValue().betterThan(old.chainRisk(j)))
                    old.chainRisks.set(j,improvement.getValue());
            }
            for(java.util.Map.Entry<Integer,Integer> path:evidence.shorterPaths.entrySet())
                old.anchorLevels.set(path.getKey(),path.getValue());
            int added=0;
            ArMapRefreshEvidence refresh=new ArMapRefreshEvidence();
            java.util.HashMap<String,java.util.ArrayList<Point3>> index=new java.util.HashMap<>();
            java.util.Map<String,Integer> cellCounts=new java.util.HashMap<>();
            java.util.List<Point3> correctedPoints=new java.util.ArrayList<>();
            java.util.Set<String> densityCells=new java.util.HashSet<>();
            for(int i=evidence.points.nextSetBit(0);i>=0;i=evidence.points.nextSetBit(i+1)){
                Point3 p=evidence.correct(pending.points.get(i));
                correctedPoints.add(p);
                densityCells.add(LocalReferenceSelection.cell(p,0.25));
            }
            java.util.Set<String> duplicateCells=LocalReferenceSelection.neighborCells(correctedPoints,0.02);
            for(Point3 q:old.points){
                if(duplicateCells.contains(LocalReferenceSelection.cell(q,0.02)))indexLandmark(index,q);
                String cell=LocalReferenceSelection.cell(q,0.25);
                if(densityCells.contains(cell))cellCounts.merge(cell,1,Integer::sum);
            }
            for(int i=0;i<pending.points.size();i++){
                if(!evidence.points.get(i))continue;
                Point3 p=evidence.correct(pending.points.get(i));
                String cell=LocalReferenceSelection.cell(p,0.25);
                if(cellCounts.getOrDefault(cell,0)>=6)continue;
                boolean duplicate=false;
                long cx=landmarkCell(p.x),cy=landmarkCell(p.y),cz=landmarkCell(p.z);
                for(int dx=-1;dx<=1&&!duplicate;dx++)
                    for(int dy=-1;dy<=1&&!duplicate;dy++)
                        for(int dz=-1;dz<=1&&!duplicate;dz++){
                            java.util.ArrayList<Point3> nearby=index.get(cellKey(cx+dx,cy+dy,cz+dz));
                            if(nearby==null)continue;
                            for(Point3 q:nearby){
                                double x=p.x-q.x,y=p.y-q.y,z=p.z-q.z;
                                if(x*x+y*y+z*z<0.0004){duplicate=true;break;}
                            }
                        }
                if(duplicate)continue;
                Mat row=pending.descriptors.row(i);
                try{old.descriptors.push_back(row);}finally{row.release();}
                cellCounts.merge(cell,1,Integer::sum);
                old.anchorLevels.add(evidence.levels[i]);old.chainRisks.add(evidence.risks[i]);old.points.add(p);indexLandmark(index,p);added++;
                refresh.landmark(p.x,p.y,p.z);
            }

            java.util.HashMap<String,java.util.ArrayList<float[]>> viewIndex=new java.util.HashMap<>();
            java.util.List<Point3> correctedViews=new java.util.ArrayList<>();
            for(int i=evidence.views.nextSetBit(0);i>=0;i=evidence.views.nextSetBit(i+1)){
                float[] pose=evidence.correctView(pending.viewpoints.get(i));
                correctedViews.add(new Point3(pose[0],pose[1],pose[2]));
            }
            java.util.Set<String> nearbyViews=LocalReferenceSelection.neighborCells(correctedViews,0.12);
            ArViewDensityPolicy viewDensity=new ArViewDensityPolicy();
            for(float[] prior:old.viewpoints){
                if(nearbyViews.contains(LocalReferenceSelection.cell(new Point3(prior[0],prior[1],prior[2]),0.12)))
                    indexView(viewIndex,prior);
                viewDensity.remember(prior);
            }
            for(int i=0;i<pending.viewpoints.size();i++){
                if(!evidence.views.get(i))continue;
                float[] candidate=evidence.correctView(pending.viewpoints.get(i));
                boolean duplicate=false;
                long cx=viewCell(candidate[0]),cy=viewCell(candidate[1]),cz=viewCell(candidate[2]);
                for(int dx=-1;dx<=1&&!duplicate;dx++)
                    for(int dy=-1;dy<=1&&!duplicate;dy++)
                        for(int dz=-1;dz<=1&&!duplicate;dz++){
                            java.util.ArrayList<float[]> nearby=viewIndex.get(cellKey(cx+dx,cy+dy,cz+dz));
                            if(nearby==null)continue;
                            for(float[] prior:nearby){
                                double x=candidate[0]-prior[0],y=candidate[1]-prior[1],z=candidate[2]-prior[2];
                                double dot=Math.abs(candidate[3]*prior[3]+candidate[4]*prior[4]+candidate[5]*prior[5]+candidate[6]*prior[6]);
                                if(x*x+y*y+z*z<0.0144&&dot>VIEW_ROTATION_DOT_THRESHOLD){duplicate=true;break;}
                            }
                        }
                if(!duplicate&&!viewDensity.redundant(candidate)){
                    float[] copy=candidate.clone();old.viewpoints.add(copy);indexView(viewIndex,copy);
                    viewDensity.remember(copy);refresh.view(copy);
                }
            }
            if(snapshot.streaming){
                try(LocalReferenceLandmarks additions=new LocalReferenceLandmarks()){
                    for(int i=originalCount;i<old.points.size();i++){
                        Mat row=old.descriptors.row(i);
                        try{additions.descriptors.push_back(row);}finally{row.release();}
                        additions.points.add(old.points.get(i));
                        additions.anchorLevels.add(old.anchorLevel(i));
                        additions.chainRisks.add(old.chainRisk(i));
                        additions.support.add(old.support(i));
                    }
                    for(int i=originalViews;i<old.viewpoints.size();i++)additions.viewpoints.add(old.viewpoints.get(i));
                    LocalReferenceStore.Extension delta=new LocalReferenceStore.Extension(revision,snapshot.total,additions);
                    for(int i:evidence.confirmed)delta.confirmed.add(snapshot.original.get(i));
                    for(java.util.Map.Entry<Integer,Integer> path:evidence.shorterPaths.entrySet())
                        delta.levels.put(snapshot.original.get(path.getKey()),path.getValue());
                    for(java.util.Map.Entry<Integer,LocalReferenceChainRisk> risk:evidence.riskImprovements.entrySet())
                        delta.risks.put(snapshot.original.get(risk.getKey()),risk.getValue());
                    store.append(delta);
                }
            }else{
                store.saveIfRevision(old,snapshot.route.isEmpty()?null:snapshot.route,revision);
            }
            clearRecoveryMap();
            // The append has published exactly one revision. Do not carry a
            // pending batch across a concurrent replacement or backup restore.
            long committed=store.revision();
            if(revision==pendingRevision&&committed==revision+1){
                checkpointDiagnostic+=saveVerifiedPhotos(evidence,committed);
                // Only newly stored, verified map observations can lower
                // the refresh priority. Rejected or stale batches never do.
                int refreshed=store.confirmMapRefresh(refresh,committed);
                if(refreshed>0)checkpointDiagnostic+=" · "+refreshed+" Referenzbereiche ergänzt";
                java.util.BitSet keep=LocalReferencePendingPolicy.unverified(views,evidence.views);
                retainPendingViews(keep);
                pendingPolicy.attempted();
                if(pending!=null)pendingRevision=committed;
                else cancelCapture();
            }else cancelCapture();
            checkpointDiagnostic="GESPEICHERT · "+checkpointDiagnostic+" · neu gespeichert "+added
                    +" · Restpuffer "+views+" Ansichten / "+landmarks()+" Merkmale";
            return added;
        }
    }
    // Photos are ancillary evidence. Disk errors must never invalidate a committed map.
    private String saveVerifiedPhotos(LocalReferenceSelection.Evidence evidence,long revision){
        int saved=0,retained=0,skipped=0;
        for(int i=0;i<pendingPhotos.size();i++){
            if(evidence!=null&&!evidence.views.get(i))continue;
            LocalReferencePhoto photo=pendingPhotos.get(i);
            if(photo==null){skipped++;continue;}
            float[] pose=evidence==null?pending.viewpoints.get(i):evidence.correctView(pending.viewpoints.get(i));
            try{
                switch(store.savePhotoIfRevision(photo,pose,revision)){
                    case SAVED:saved++;break;
                    case RETAINED:retained++;break;
                    case SKIPPED:skipped++;break;
                }
            }catch(java.io.IOException|RuntimeException e){skipped++;android.util.Log.w("OpenCVPhoto","Reference photo not saved",e);}
        }
        String report=" · Fotos "+saved+" gespeichert / "+retained+" behalten / "+skipped+" übersprungen"
                +" · redundante JPEGs vermieden (seit Checkpoint): "+redundantPhotoFrames;
        redundantPhotoFrames=0;
        return report;
    }
    private static final double VIEW_ROTATION_DOT_THRESHOLD=Math.cos(Math.toRadians(6));
    private static long viewCell(double value){return (long)Math.floor(value/0.12);}
    private static void indexView(java.util.HashMap<String,java.util.ArrayList<float[]>> index,float[] pose){
        String key=cellKey(viewCell(pose[0]),viewCell(pose[1]),viewCell(pose[2]));
        java.util.ArrayList<float[]> bucket=index.get(key);
        if(bucket==null){bucket=new java.util.ArrayList<>();index.put(key,bucket);}
        bucket.add(pose);
    }
    private static long landmarkCell(double value){return (long)Math.floor(value/0.02);}
    private static String cellKey(long x,long y,long z){return x+":"+y+":"+z;}
    private static void indexLandmark(java.util.HashMap<String,java.util.ArrayList<Point3>> index,Point3 p){
        String key=cellKey(landmarkCell(p.x),landmarkCell(p.y),landmarkCell(p.z));
        java.util.ArrayList<Point3> bucket=index.get(key);
        if(bucket==null){bucket=new java.util.ArrayList<>();index.put(key,bucket);}
        bucket.add(p);
    }
    static final class Estimate {
        final double[] cameraPosition;
        final double[] cameraToProjectRotation;
        final int inliers, matches;
        final double rmsPixels;
        final double savedGuideHeading;
        final int stableInliers;
        final boolean photoAdvisory;
        private final long[] witnessIds;
        long[] witnessIds(){return witnessIds.clone();}
        Estimate(double[] p,double[] r,int n,int matches,double rms){
            this(p,r,n,matches,rms,Double.NaN);
        }
        Estimate(double[] p,double[] r,int n,int matches,double rms,double savedGuideHeading){
            this(p,r,n,matches,rms,savedGuideHeading,-1);
        }
        Estimate(double[] p,double[] r,int n,int matches,double rms,double savedGuideHeading,int stableInliers){
            this(p,r,n,matches,rms,savedGuideHeading,stableInliers,false);
        }
        Estimate(double[] p,double[] r,int n,int matches,double rms,double savedGuideHeading,int stableInliers,boolean photoAdvisory){
            this(p,r,n,matches,rms,savedGuideHeading,stableInliers,photoAdvisory,new long[0]);
        }
        Estimate(double[] p,double[] r,int n,int matches,double rms,double savedGuideHeading,int stableInliers,boolean photoAdvisory,long[] witnesses){
            this.photoAdvisory=photoAdvisory;
            this.witnessIds=photoAdvisory?new long[0]:witnesses.clone();
            cameraPosition=p;cameraToProjectRotation=r;inliers=n;this.matches=matches;rmsPixels=rms;
            this.savedGuideHeading=savedGuideHeading;this.stableInliers=stableInliers;
        }
    }
    // Convert the visual camera estimate into the rigid project-to-session pose.
    static com.google.ar.core.Pose projectToWorld(com.google.ar.core.Pose camera, Estimate e){
        double[] r=e.cameraToProjectRotation;
        // Quaternion of the transposed camera-to-project rotation.
        double m00=r[0],m01=r[3],m02=r[6],m10=r[1],m11=r[4],m12=r[7],m20=r[2],m21=r[5],m22=r[8];
        double x,y,z,w,s;
        if(m00+m11+m22>0){s=2*Math.sqrt(1+m00+m11+m22);w=s/4;x=(m21-m12)/s;y=(m02-m20)/s;z=(m10-m01)/s;}
        else if(m00>m11&&m00>m22){s=2*Math.sqrt(1+m00-m11-m22);w=(m21-m12)/s;x=s/4;y=(m01+m10)/s;z=(m02+m20)/s;}
        else if(m11>m22){s=2*Math.sqrt(1+m11-m00-m22);w=(m02-m20)/s;x=(m01+m10)/s;y=s/4;z=(m12+m21)/s;}
        else{s=2*Math.sqrt(1+m22-m00-m11);w=(m10-m01)/s;x=(m02+m20)/s;y=(m12+m21)/s;z=s/4;}
        double norm=Math.sqrt(x*x+y*y+z*z+w*w);
        if(!Double.isFinite(norm)||norm<1e-8)throw new IllegalArgumentException("Invalid visual rotation");
        com.google.ar.core.Pose rotation=new com.google.ar.core.Pose(new float[3],new float[]{(float)(x/norm),(float)(y/norm),(float)(z/norm),(float)(w/norm)});
        float[] offset=rotation.rotateVector(new float[]{(float)-e.cameraPosition[0],(float)-e.cameraPosition[1],(float)-e.cameraPosition[2]});
        return camera.compose(new com.google.ar.core.Pose(offset,rotation.getRotationQuaternion()));
    }
    private void clearNearbyRecoveryMap(){
        if(nearbyRecoveryMap!=null){nearbyRecoveryMap.close();nearbyRecoveryMap=null;}
    }
    // A successful whole-map pose can narrow subsequent confirmation frames.
    // The local set is only a cache: it never replaces the persistent map.
    static java.util.List<Integer> nearbyIndices(java.util.List<Point3> points,double[] center){
        return nearbyIndices(points,center,LOCAL_SEARCH_RADIUS_METRES);
    }
    static java.util.List<Integer> nearbyIndices(java.util.List<Point3> points,double[] center,double radius){
        java.util.List<Integer> indices=new java.util.ArrayList<>();
        for(int i=0;i<points.size();i++){
            Point3 p=points.get(i);
            double dx=p.x-center[0],dy=p.y-center[1],dz=p.z-center[2];
            if(dx*dx+dy*dy+dz*dz<=radius*radius)indices.add(i);
        }
        if(indices.size()>LOCAL_SEARCH_LIMIT){
            indices.sort(java.util.Comparator.comparingDouble(i->{
                Point3 p=points.get(i);
                double dx=p.x-center[0],dy=p.y-center[1],dz=p.z-center[2];
                return dx*dx+dy*dy+dz*dz;
            }));
            return new java.util.ArrayList<>(indices.subList(0,LOCAL_SEARCH_LIMIT));
        }
        return indices;
    }
    // Count spatially distinct, repeated landmarks rather than raw descriptor rows.
    static boolean usableLocalCoverage(java.util.List<Point3> points,java.util.List<Integer> indices,
                                       java.util.function.IntPredicate reliable){
        java.util.Set<String> distinct=new java.util.HashSet<>(),coverage=new java.util.HashSet<>();
        for(int i:indices){
            if(!reliable.test(i))continue;
            Point3 p=points.get(i);
            distinct.add(LocalReferenceSelection.cell(p,0.025));
            coverage.add(LocalReferenceSelection.cell(p,0.25));
        }
        return distinct.size()>=36&&coverage.size()>=8;
    }
    // A negative local-coverage lookup is only a cache hint. Global search
    // remains enabled on every frame without a usable local map.
    static boolean sameInsufficientCoverageLocation(double[] a,double[] b){
        if(a==null||b==null||a.length!=3||b.length!=3)return false;
        double dx=a[0]-b[0],dy=a[1]-b[1],dz=a[2]-b[2];
        double d=dx*dx+dy*dy+dz*dz;
        return Double.isFinite(d)&&d<.0625;
    }
    private void refreshNearbyRecoveryMap(double[] center,java.util.function.BooleanSupplier cancelled) throws java.io.IOException {
        if(nearbyCenter!=null&&nearbyRecoveryMap!=null){
            double x=center[0]-nearbyCenter[0],y=center[1]-nearbyCenter[1],z=center[2]-nearbyCenter[2];
            if(x*x+y*y+z*z<1.0)return;
        }
        if(cancelled.getAsBoolean()||sameInsufficientCoverageLocation(insufficientLocalCenter,center))return;
        nearbyCenter=center.clone();
        if(selectNearbyRecoveryMap(0,cancelled))insufficientLocalCenter=null;
        else if(!cancelled.getAsBoolean()&&store.revision()==recoveryMapRevision)insufficientLocalCenter=center.clone();
    }
    private boolean selectNearbyRecoveryMap(int startRadius,java.util.function.BooleanSupplier cancelled) throws java.io.IOException {
        clearNearbyRecoveryMap();
        if(nearbyCenter==null)return false;
        for(int i=startRadius;i<SEARCH_RADII.length;i++){
            if(cancelled.getAsBoolean()||store.revision()!=recoveryMapRevision)return false;
            LocalReferenceStore.SpatialSnapshot snapshot=store.loadNear(nearbyCenter,SEARCH_RADII[i],LOCAL_SEARCH_LIMIT);
            boolean keep=false;
            try{
                if(cancelled.getAsBoolean()||store.revision()!=recoveryMapRevision)return false;
                LocalReferenceLandmarks candidate=snapshot.map;
                java.util.List<Integer> rows=new java.util.ArrayList<>();
                for(int j=0;j<candidate.points.size();j++)rows.add(j);
                if(usableLocalCoverage(candidate.points,rows,
                        j->reliableLandmark(candidate,j))){
                    nearbyRecoveryMap=candidate;nearbyRadiusIndex=i;keep=true;return true;
                }
            }finally{if(!keep)snapshot.close();}
        }
        return false;
    }
    // Repeated geometrically linked observations are stronger provenance,
    // not proof that the physical object is permanent.
    private static boolean reliableLandmark(LocalReferenceLandmarks map,int index){
        LocalReferenceChainRisk risk=map.chainRisk(index);
        return map.support(index)>1&&map.anchorLevel(index)!=LocalReferenceSelection.UNKNOWN_LEVEL
                &&risk.known()&&!risk.elevated();
    }
    // Repeated descriptors on the same small patch are not independent
    // stable witnesses. Count occupied metric cells rather than raw rows.
    static int distinctReliableCells(java.util.List<Point3> points,int[] rows,
                                     java.util.function.IntPredicate reliable,double size){
        return reliableCells(points,rows,reliable,size).size();
    }
    private static java.util.Set<String> reliableCells(java.util.List<Point3> points,int[] rows,
                                     java.util.function.IntPredicate reliable,double size){
        java.util.HashSet<String> cells=new java.util.HashSet<>();
        for(int i:rows){
            if(i<0||i>=points.size()||!reliable.test(i))continue;
            Point3 p=points.get(i);
            if(Double.isFinite(p.x)&&Double.isFinite(p.y)&&Double.isFinite(p.z))
                cells.add(LocalReferenceSelection.cell(p,size));
        }
        return cells;
    }
    private static long[] witnessIdentifiers(LocalReferenceLandmarks map,LocalReferenceExperiment.Result pose){
        if(pose==null)return new long[0];
        java.util.TreeSet<Long> ids=new java.util.TreeSet<>();
        byte[] descriptor=new byte[32];
        for(int i:pose.inlierReferenceRows){
            if(i<0||i>=map.points.size()||!reliableLandmark(map,i))continue;
            Point3 p=map.points.get(i);
            if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))continue;
            if(map.descriptors.get(i,0,descriptor)!=32)continue;
            ids.add(ArWitnessHistory.identifier(p.x,p.y,p.z,descriptor));
            if(ids.size()>ArWitnessHistory.MAX_OBSERVATION)ids.pollLast();
        }
        long[] result=new long[ids.size()];int n=0;for(long id:ids)result[n++]=id;
        return result;
    }
    private static int stableInliers(LocalReferenceLandmarks map,LocalReferenceExperiment.Result pose){
        return pose==null?0:distinctReliableCells(map.points,pose.inlierReferenceRows,
                i->reliableLandmark(map,i),.025);
    }
    private static int stableInlierCells(LocalReferenceLandmarks map,LocalReferenceExperiment.Result pose){
        return pose==null?0:distinctReliableCells(map.points,pose.inlierReferenceRows,
                i->reliableLandmark(map,i),.25);
    }
    private static LocalReferenceExperiment.Result solve(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample){
        return LocalReferenceExperiment.solve(map.descriptors,map.points,sample.descriptors,sample.pixels,sample.intrinsics);
    }
    Estimate recover(Frame frame) throws Exception {
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return null;
        return recover(LocalReferenceFeatures.snapshot(frame),frame.getCamera().getPose(),frame.getTimestamp());
    }
    void resetSearch(){clearRecoveryMap();}
    Estimate recover(LocalReferenceFeatures.ImageData image,com.google.ar.core.Pose camera,long timestamp) throws Exception {
        return recover(image,camera,timestamp,()->false);
    }
    Estimate recover(LocalReferenceFeatures.ImageData image,com.google.ar.core.Pose camera,long timestamp,
                     java.util.function.BooleanSupplier cancelled) throws Exception {
        advancedGlobal=false;
        guideFeatures=0;guideMatches=0;guideClustered=false;guideImageHint="";guideFailure=ArRecoveryStrategy.Cause.UNKNOWN;learningMethod=ArLearningHistory.Method.UNKNOWN;
        if(cancelled.getAsBoolean())return null;
        long revision=store.revision();
        if(recoveryMapRevision!=revision){
            clearRecoveryMap();
            recoveryMapRevision=revision;
        }
        if(timestamp<=0||timestamp<=lastRecoveryFrameTimestamp)return null;
        lastRecoveryFrameTimestamp=timestamp;
        boolean globalAttempt=ArLearningHistory.globalDue(nearbyRecoveryMap!=null,consecutiveLocal,globalInterval);
        boolean extraGlobal=globalAttempt&&!ArLearningHistory.globalDue(nearbyRecoveryMap!=null,consecutiveLocal,baselineGlobalInterval);
        learningMethod=globalAttempt?ArLearningHistory.Method.GLOBAL:ArLearningHistory.Method.NEARBY;
        int fastTrial=photoContinuityEnabled?detectorRetry.threshold(timestamp):0;
        if(fastTrial>0&&comparisonPerformance!=null)
            comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.UNKNOWN,"Empfindlichere ORB-Suche – neuer Kameraframe");
        try(LocalReferenceFeatures.Sample sample=features.extract(image,fastTrial)){
            guideFeatures=sample.descriptors.rows();
            guideImageHint=sample.scanHint;
            // Fewer than twelve current features cannot produce twelve
            // distinct matches. Avoid the expensive map read for this frame.
            if(photoContinuityEnabled&&guideFeatures<12){
                guideFailure=ArRecoveryStrategy.Cause.TOO_FEW_FEATURES;
                if(!cancelled.getAsBoolean()&&store.revision()==revision)
                    detectorRetry.observe(guideFailure,guideImageHint,false);
                if(comparisonPerformance!=null){
                    comparisonPerformance.searchFailure("ORB Treffer 0/12",guideFeatures,0);
                    comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.TOO_FEW_FEATURES,"Neues Kamerabild");
                }
                if(comparisonPerformance!=null&&!cancelled.getAsBoolean()&&store.revision()==revision)
                    comparisonPerformance.neuralShadowDecision(neuralShadowPolicy,timestamp,
                        android.os.SystemClock.elapsedRealtime(),guideFailure,false,false,
                        guideImageHint==null||guideImageHint.isEmpty());
                clearNearbyRecoveryMap();consecutiveLocal=0;return null;
            }
            ArRecoveryStrategy.Cause globalFailure=ArRecoveryStrategy.Cause.UNKNOWN;
            LocalReferenceExperiment.Result pose=null;
            int stable=0,stableCells=0;
            java.util.Set<String> witnessCells=null;
            long[] witnessIds=new long[0];
            boolean global=globalAttempt,expansionMiss=false;
            double[] expansionScope=null;
            if(!global){
                long localStart=android.os.SystemClock.elapsedRealtime();
                pose=solve(nearbyRecoveryMap,sample);
                if(comparisonPerformance!=null&&!cancelled.getAsBoolean()&&store.revision()==revision)
                    comparisonPerformance.recoveryAttempt(LocalReferencePerformance.RecoveryPath.LOCAL,
                        android.os.SystemClock.elapsedRealtime()-localStart,pose!=null);
                if(pose==null){
                    ArRecoveryStrategy.Cause cause=ArRecoveryStrategy.classify(guideFeatures,LocalReferenceExperiment.diagnostic());
                    boolean expand=!photoContinuityEnabled||ArRecoveryStrategy.expandLocal(cause);
                    boolean skipExpansion=photoContinuityEnabled&&expand&&expansionLearning.skipOnce(
                            android.os.SystemClock.elapsedRealtime(),revision,nearbyCenter);
                    if(skipExpansion)expand=false;
                    if(photoContinuityEnabled&&comparisonPerformance!=null)
                        comparisonPerformance.recoveryStrategy(cause,expand?"Lokalen Suchradius erweitern":
                            skipExpansion?"Globale Suche – erfolglose Erweiterung einmal übersprungen":"Globale Suche");
                    if(expand){
                        long expandStart=android.os.SystemClock.elapsedRealtime();
                        if(photoContinuityEnabled&&nearbyCenter!=null)expansionScope=nearbyCenter.clone();
                        if(selectNearbyRecoveryMap(nearbyRadiusIndex+1,cancelled))
                            pose=solve(nearbyRecoveryMap,sample);
                        expansionMiss=pose==null;
                        if(photoContinuityEnabled&&!expansionMiss)expansionLearning.reset();
                        if(comparisonPerformance!=null&&!cancelled.getAsBoolean()&&store.revision()==revision)
                            comparisonPerformance.recoveryAttempt(LocalReferencePerformance.RecoveryPath.EXPANDED,
                                android.os.SystemClock.elapsedRealtime()-expandStart,pose!=null);
                    }
                }
                updateGuideEvidence();
                if(pose!=null){
                    stable=stableInliers(nearbyRecoveryMap,pose);
                    if(photoContinuityEnabled){
                        stableCells=stableInlierCells(nearbyRecoveryMap,pose);
                        LocalReferenceLandmarks source=nearbyRecoveryMap;
                        witnessCells=reliableCells(source.points,pose.inlierReferenceRows,i->reliableLandmark(source,i),.025);
                        witnessIds=witnessIdentifiers(source,pose);
                    }
                    trace.record(nearbyRecoveryMap,sample,camera,pose,LocalReferenceExperiment.diagnostic(),null,timestamp);
                }
                else{global=true;learningMethod=ArLearningHistory.Method.NEARBY_THEN_GLOBAL;}
            }
            if(cancelled.getAsBoolean())return null;
            if(store.revision()!=recoveryMapRevision){clearRecoveryMap();return null;}
            if(global){
                consecutiveLocal=0;
                // Stream all reference descriptors in bounded blocks. Keep both
                // global nearest competitors for each current camera feature,
                // then use the unchanged mutual-ratio and geometric pose checks.
                if(sample.descriptors.rows()<2){
                    guideFailure=ArRecoveryStrategy.Cause.TOO_FEW_FEATURES;
                    if(comparisonPerformance!=null)comparisonPerformance.searchFailure("ORB Treffer 0/12",guideFeatures,0);
                    clearNearbyRecoveryMap();return null;
                }
                advancedGlobal=extraGlobal;
                long globalStart=System.nanoTime();
                try(LocalReferenceStore.SpatialSnapshot candidates=store.loadGlobalCandidates(sample.descriptors,cancelled)){
                    if(store.revision()!=recoveryMapRevision){clearRecoveryMap();return null;}
                    pose=LocalReferenceExperiment.solve(candidates.map.descriptors,candidates.map.points,
                            sample.descriptors,sample.pixels,sample.intrinsics,candidates.globalReverse);
                    stable=stableInliers(candidates.map,pose);
                    if(photoContinuityEnabled&&pose!=null){
                        stableCells=stableInlierCells(candidates.map,pose);
                        witnessCells=reliableCells(candidates.map.points,pose.inlierReferenceRows,i->reliableLandmark(candidates.map,i),.025);
                        witnessIds=witnessIdentifiers(candidates.map,pose);
                    }
                    long globalNs=System.nanoTime()-globalStart;
                    if(photoContinuityEnabled&&!cancelled.getAsBoolean()&&store.revision()==revision){
                        // Learn only from distributed, historically supported
                        // global candidates, not an arbitrary solver success.
                        // Even these candidates are not confirmed ground truth.
                        boolean supportedGlobal=pose!=null&&ArRecoveryStrategy.retainLocalSearch(pose.inliers,stable,stableCells);
                        if(expansionMiss&&expansionScope!=null)
                            expansionLearning.observe(android.os.SystemClock.elapsedRealtime(),revision,expansionScope,false,supportedGlobal);
                        else if(!supportedGlobal)expansionLearning.reset();
                    }
                    if(comparisonPerformance!=null&&!cancelled.getAsBoolean()&&store.revision()==revision)
                        comparisonPerformance.recoveryAttempt(LocalReferencePerformance.RecoveryPath.GLOBAL,globalNs/1_000_000L,pose!=null);
                    updateGuideEvidence();
                    if(pose==null){
                        globalFailure=ArRecoveryStrategy.classify(guideFeatures,LocalReferenceExperiment.diagnostic());
                        guideFailure=globalFailure;
                        if(comparisonPerformance!=null&&!cancelled.getAsBoolean()){
                            comparisonPerformance.searchFailure(LocalReferenceExperiment.diagnostic(),guideFeatures,guideMatches);
                            if(photoContinuityEnabled)comparisonPerformance.recoveryStrategy(globalFailure,
                                ArRecoveryStrategy.photoAdvisory(globalFailure,guideImageHint)?"Foto-Zwischenprüfung möglich":"Neues Kamerabild");
                        }
                    }
                    trace.record(candidates.map,sample,camera,pose,LocalReferenceExperiment.diagnostic(),candidates.globalReverse,timestamp);
                    compareDirectSearch(sample,pose,candidates.total,globalNs,revision,cancelled);
                    compareDetectorShadow(image,camera,candidates.total,revision,cancelled);
                }
            }
            if(photoContinuityEnabled&&!cancelled.getAsBoolean()&&store.revision()==revision){
                detectorRetry.observe(globalFailure,guideImageHint,pose!=null);
                if(comparisonPerformance!=null)
                    comparisonPerformance.neuralShadowDecision(neuralShadowPolicy,timestamp,
                        android.os.SystemClock.elapsedRealtime(),globalFailure,pose!=null,
                        global,guideImageHint==null||guideImageHint.isEmpty());
            }
            if(cancelled.getAsBoolean()||pose==null){
                boolean tryPhoto=!photoContinuityEnabled||ArRecoveryStrategy.photoAdvisory(globalFailure,guideImageHint);
                Estimate advisory=global&&tryPhoto&&!cancelled.getAsBoolean()?comparePhotoShadow(image,sample,camera,timestamp,revision,cancelled):null;
                clearNearbyRecoveryMap();
                // Do not seed a nearby-only search from an appearance-selected region.
                return photoContinuityEnabled&&!cancelled.getAsBoolean()&&store.revision()==revision?advisory:null;
            }
            Mat rv=new Mat(3,1,CvType.CV_64F), rotation=new Mat();
            try {
                rv.put(0,0,pose.rotationVector);
                Calib3d.Rodrigues(rv,rotation);
                double[] r=new double[9];rotation.get(0,0,r);
                double[] p=new double[3], inverse=new double[9];
                for(int i=0;i<3;i++){
                    for(int j=0;j<3;j++){
                        inverse[i*3+j]=r[j*3+i];
                        p[i]-=r[j*3+i]*pose.translation[j];
                    }
                }
                // OpenCV camera axes (right, down, forward) to ARCore
                // camera axes (right, up, backward).
                for(int i=0;i<3;i++){
                    inverse[i*3+1]*=-1;
                    inverse[i*3+2]*=-1;
                }
                if(cancelled.getAsBoolean())return null;
                boolean witnessTurnover=photoContinuityEnabled&&store.revision()==revision&&witnessContinuity.observe(timestamp,revision,witnessCells,camera.getTranslation(),camera.getRotationQuaternion());
                if(witnessTurnover&&comparisonPerformance!=null)
                    comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.UNKNOWN,"Merkmalwechsel bei ähnlicher Kameraansicht – nächste Suche global");
                boolean historicalTurnover=photoContinuityEnabled&&!global&&!witnessTurnover
                        &&witnessIds.length>=8&&!cancelled.getAsBoolean()
                        &&store.revision()==revision
                        &&ArRecoveryStrategy.retainLocalSearch(pose.inliers,stable,stableCells)
                        &&historyCheck.allow(timestamp,revision,p)
                        &&store.witnessHistoryRecommendsGlobal(p,witnessIds,revision);
                if(historicalTurnover&&comparisonPerformance!=null)
                    comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.UNKNOWN,
                        "Langzeit-Merkmalhistorie weicht ab – nächste Suche global");
                boolean changedScene=photoContinuityEnabled&&!global&&pose.sceneEvidence.concentrated();
                if(changedScene&&comparisonPerformance!=null)
                    comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.GEOMETRY_REJECTED,
                        "Lokal widersprüchliche Bildbereiche – nächste Suche global");
                if(changedScene||witnessTurnover||historicalTurnover||!(photoContinuityEnabled?ArRecoveryStrategy.retainLocalSearch(pose.inliers,stable,stableCells)
                        :ArRecoveryStrategy.retainLocalSearch(pose.inliers,stable))){
                    // A temporary obstruction or a changed scene can leave
                    // only weakly linked matches. Return the original
                    // candidate to the metric gate, but make the next
                    // observation independent of this local search cache.
                    clearNearbyRecoveryMap();consecutiveLocal=0;
                    if(comparisonPerformance!=null&&photoContinuityEnabled)
                        comparisonPerformance.recoveryStrategy(ArRecoveryStrategy.Cause.UNKNOWN,
                                "Schwache oder lokal konzentrierte Merkmalshistorie – nächste Suche global");
                }else if(global)refreshNearbyRecoveryMap(p,cancelled);
                else consecutiveLocal++;
                if(cancelled.getAsBoolean())return null;
                if(store.revision()!=recoveryMapRevision){clearRecoveryMap();return null;}
                double guideHeading=Double.NaN;
                // Reuse already loaded local viewpoints; do not read extra
                // map regions solely to produce an advisory hint.
                if(nearbyRecoveryMap!=null&&Math.hypot(inverse[2],inverse[8])>=0.35){
                    double currentHeading=Math.atan2(-inverse[2],inverse[8]);
                    LocalReferenceLandmarks source=nearbyRecoveryMap;
                    guideHeading=photoContinuityEnabled?LocalReferenceCameraGuide.supportedHeading(
                            source.viewpoints,p,currentHeading,source.points,i->reliableLandmark(source,i)):
                            LocalReferenceCameraGuide.savedHeading(source.viewpoints,p,currentHeading);
                }
                return new Estimate(p,inverse,pose.inliers,pose.matches,pose.rmsPixels,guideHeading,stable,false,witnessIds);
            }finally{rv.release();rotation.release();}
        }
    }
    // A photo-selected pose can be an advisory continuity check only. It is
    // never a vote for the final pose, and the next search stays global.
    private Estimate comparePhotoShadow(LocalReferenceFeatures.ImageData image,LocalReferenceFeatures.Sample sample,
            com.google.ar.core.Pose camera,long timestamp,long revision,java.util.function.BooleanSupplier cancelled){
        long start=android.os.SystemClock.elapsedRealtime();
        if(start-lastPhotoShadowMs<1000||store.revision()!=revision||sample.descriptors.rows()<12)return null;
        LocalReferencePhotoIndex.Signature signature=LocalReferencePhotoIndex.signature(image.pixels,image.width,image.height);
        float[] position=camera.getTranslation(),cameraRotation=camera.getRotationQuaternion();
        if(photoContinuityEnabled&&!photoRetry.allow(start,revision,signature,position,cameraRotation))return null;
        lastPhotoShadowMs=start;
        boolean candidateFound=false;
        try{
            LocalReferencePhotoIndex.Search search=store.findPhoto(image,revision,cancelled);
            if(photoContinuityEnabled&&!cancelled.getAsBoolean()&&store.revision()==revision)
                photoRetry.observe(start,revision,signature,search.status,position,cameraRotation);
            if(comparisonPerformance!=null&&!cancelled.getAsBoolean())comparisonPerformance.photoSearch(search.status,android.os.SystemClock.elapsedRealtime()-start);
            LocalReferencePhotoIndex.Match match=search.match;
            if(match==null||cancelled.getAsBoolean()||store.revision()!=revision)return null;
            try(LocalReferenceStore.SpatialSnapshot region=store.loadNear(match.center,8.0,LOCAL_SEARCH_LIMIT)){
                if(cancelled.getAsBoolean()||store.revision()!=revision)return null;
                LocalReferenceExperiment.Result shadow=solve(region.map,sample);
                int stable=stableInliers(region.map,shadow);
                if(comparisonPerformance!=null)comparisonPerformance.photoShadow(match.distance,
                    shadow==null?0:shadow.inliers,stable,android.os.SystemClock.elapsedRealtime()-start);
                if(!photoContinuityEnabled||cancelled.getAsBoolean()||store.revision()!=revision)return null;
                if(shadow==null||shadow.inliers<12||2L*stable<shadow.inliers||stable<8
                        ||LocalReferenceRouteMath.requiredFrames(shadow.inliers,shadow.matches)!=3){
                    photoRetry.geometryRejected(android.os.SystemClock.elapsedRealtime(),revision,signature,position,cameraRotation);
                    return null;
                }
                Mat rv=new Mat(3,1,CvType.CV_64F),rotation=new Mat();
                try{
                    rv.put(0,0,shadow.rotationVector);Calib3d.Rodrigues(rv,rotation);
                    double[] r=new double[9],p=new double[3],inverse=new double[9];rotation.get(0,0,r);
                    for(int i=0;i<3;i++){
                        for(int j=0;j<3;j++){inverse[i*3+j]=r[j*3+i];p[i]-=r[j*3+i]*shadow.translation[j];}
                        inverse[i*3+1]*=-1;inverse[i*3+2]*=-1;
                    }
                    trace.photoAdvisory(region.map,sample,camera,shadow,timestamp);
                    candidateFound=true;
                    return new Estimate(p,inverse,shadow.inliers,shadow.matches,shadow.rmsPixels,Double.NaN,stable,true);
                }finally{rv.release();rotation.release();}
            }
        }catch(Exception e){android.util.Log.w("OpenCVPhoto","Photo search comparison skipped",e);}
        finally{
            if(comparisonPerformance!=null&&!cancelled.getAsBoolean()&&store.revision()==revision)
                comparisonPerformance.recoveryAttempt(LocalReferencePerformance.RecoveryPath.PHOTO,
                    android.os.SystemClock.elapsedRealtime()-start,candidateFound);
        }
        return null;
    }

    // Shadow comparison: only the production solver result may reach the renderer.
    // Small maps only, four successful and two failed global attempts per worker lifetime.
    private void compareDetectorShadow(LocalReferenceFeatures.ImageData image,com.google.ar.core.Pose camera,
            int total,long revision,java.util.function.BooleanSupplier cancelled){
        // Extra work is opt-in, bounded to the first twelve production trace
        // records and small maps. No experimental pose enters recovery.
        if(!trace.detectorShadowPending()||image.height<720||total<12||total>1000
                ||cancelled.getAsBoolean()||store.revision()!=revision)return;
        long start=android.os.SystemClock.elapsedRealtime();
        try(LocalReferenceFeatures.Sample sample=features.extract(image,8)){
            if(sample.descriptors.rows()<2||cancelled.getAsBoolean())return;
            try(LocalReferenceStore.SpatialSnapshot candidate=store.loadGlobalCandidates(sample.descriptors,cancelled)){
                if(cancelled.getAsBoolean()||store.revision()!=revision||candidate.total!=total)return;
                LocalReferenceExperiment.Result pose=LocalReferenceExperiment.solve(candidate.map.descriptors,candidate.map.points,
                    sample.descriptors,sample.pixels,sample.intrinsics,candidate.globalReverse);
                if(cancelled.getAsBoolean()||store.revision()!=revision)return;
                trace.detectorShadow(candidate.map,sample,camera,pose,LocalReferenceExperiment.diagnostic(),
                    candidate.globalReverse,android.os.SystemClock.elapsedRealtime()-start);
            }
        }catch(Exception e){android.util.Log.w("Feldaufmass","Detector replay comparison skipped",e);}
    }

    private void compareDirectSearch(LocalReferenceFeatures.Sample sample,LocalReferenceExperiment.Result global,
            int total,long globalNs,long revision,java.util.function.BooleanSupplier cancelled){
        if(comparisonPerformance==null||(global==null?failedComparisonBudget<=0:comparisonBudget<=0)||total<12||total>1000
                ||cancelled.getAsBoolean()||store.revision()!=revision)return;
        if(global==null)failedComparisonBudget--;else comparisonBudget--;
        long start=System.nanoTime();
        try(LocalReferenceLandmarks whole=store.load()){
            if(whole.points.size()!=total||cancelled.getAsBoolean()||store.revision()!=revision)return;
            LocalReferenceExperiment.Result direct=solve(whole,sample);
            long directNs=System.nanoTime()-start;
            if(cancelled.getAsBoolean()||store.revision()!=revision)return;
            double cm=Double.NaN,deg=Double.NaN;
            if(global!=null&&direct!=null){
                Mat a=new Mat(3,1,CvType.CV_64F),b=new Mat(3,1,CvType.CV_64F),ra=new Mat(),rb=new Mat();
                try{
                    a.put(0,0,global.rotationVector);b.put(0,0,direct.rotationVector);
                    Calib3d.Rodrigues(a,ra);Calib3d.Rodrigues(b,rb);
                    double[] x=new double[9],y=new double[9];ra.get(0,0,x);rb.get(0,0,y);
                    double squared=0,dot=0;
                    for(int i=0;i<3;i++){
                        double delta=0;
                        for(int j=0;j<3;j++)
                            delta+=x[j*3+i]*global.translation[j]-y[j*3+i]*direct.translation[j];
                        squared+=delta*delta;
                    }
                    for(int i=0;i<9;i++)dot+=x[i]*y[i];
                    cm=100*Math.sqrt(squared);
                    deg=Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,(dot-1)/2))));
                }finally{a.release();b.release();ra.release();rb.release();}
            }
            comparisonPerformance.searchComparison(total,globalNs,directNs,
                global==null?0:global.inliers,direct==null?0:direct.inliers,
                global==null?Double.NaN:global.rmsPixels,direct==null?Double.NaN:direct.rmsPixels,cm,deg);
        }catch(Exception e){
            android.util.Log.w("Feldaufmass","OpenCV shadow comparison skipped",e);
        }
    }
    void trimOptionalMemory(){features.trimScratch();store.trimOptionalMemory();}
    @Override public void close(){trace.stop();cancelCapture();clearRecoveryMap();features.close();}
}
