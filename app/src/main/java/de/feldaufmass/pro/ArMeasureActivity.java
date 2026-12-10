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
    private ArSessionController controller;
    private String sessionProject;
    private android.os.Bundle pendingSelectedProfile;
    private static ArSessionController parkedController;
    private static String parkedProject;
    private static android.os.Bundle parkedProfileDefaults;
    private static final android.os.Handler SESSION_CACHE=new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable EXPIRE_SESSION=ArMeasureActivity::discardParked;
    private static void discardParked(){
        SESSION_CACHE.removeCallbacks(EXPIRE_SESSION);
        if(parkedController!=null)parkedController.close();
        parkedController=null;parkedProject=null;parkedProfileDefaults=null;
    }
    private static ArSessionController takeParked(String project,boolean draftExists){
        if(!draftExists||!project.equals(parkedProject)){discardParked();return null;}
        SESSION_CACHE.removeCallbacks(EXPIRE_SESSION);
        ArSessionController result=parkedController;parkedController=null;parkedProject=null;return result;
    }
    private static void park(String project,ArSessionController value,android.os.Bundle defaults){
        discardParked();parkedProject=project;parkedController=value;parkedProfileDefaults=defaults;
        SESSION_CACHE.postDelayed(EXPIRE_SESSION,10*60*1000L);
    }
    private GLSurfaceView surface;
    private TextView status;
    private TextView modeLabel, lengthLabel, segmentLabel, dimensionsLabel, lengthCaption, segmentCaption;
    private Button modePicker, pointListButton, captureButton, measureInputButton;
    private TextView captureLabel;
    private final java.util.ArrayList<Button> arTabs=new java.util.ArrayList<>();
    private View markerOverlay;
    private volatile int routeMenuGeneration;
    private volatile float[] projected = new float[0];
    private volatile float[] cloudTargetProjected=new float[0];
    private volatile float[] helperProjected = new float[0], objectProjected = new float[0], referenceProjected = new float[0];
    private volatile boolean helperCapture, pointDecisionPending;
    private volatile boolean areaMode, areaCapture;
    private volatile long areaModeGeneration;
    private volatile boolean showAreaLayer=true;
    private volatile float[] areaProjected=new float[0];
    private Button areaFinishButton, takeMeasurementButton;
    private final java.util.ArrayList<ArMeasure.Point> areaRedo=new java.util.ArrayList<>();
    private volatile boolean referenceCapture;
    private volatile boolean referenceMode;
    private Button routeModeButton, referenceModeButton;
    private ArDraftStore draftStore;
    private ArLearningHistory learningHistory=new ArLearningHistory();
    private ArTrainingDataset trainingDataset=new ArTrainingDataset();
    private int learningUnsaved;
    private void flushLearningHistory(){if(draftStore!=null&&learningUnsaved>0){draftStore.saveLearningHistory(learningHistory,trainingDataset);learningUnsaved=0;}}
    private static final int REFERENCE_PHOTO_REQUEST=7421;
    private String pendingPhotoId;
    private volatile boolean draftBlocked;
    private volatile String activeUtilityId;
    private final ArAiObjectContext aiObjectContext=new ArAiObjectContext();
    private volatile long aiProjectionTime;
    private volatile ArMeasure.UtilityLine confirmedAxisLine;
    private volatile float[] axisProjected=new float[0];
    private static final class PendingFitting {
        final String lineId,key,label;
        final double depth;
        PendingFitting(String lineId,String key,String label){this(lineId,key,label,Double.NaN);}
        PendingFitting(String lineId,String key,String label,double depth){this.lineId=lineId;this.key=key;this.label=label;this.depth=depth;}
    }
    private volatile PendingFitting pendingFitting;
    private static final class UtilityOverlay {
        final String id,label,kind; final float[] points, widths;
        UtilityOverlay(ArMeasure.UtilityLine line,float[] points,float[] widths){this.id=line.id;this.label=line.name;this.kind=line.kind;this.points=points;this.widths=widths;}
    }
    private volatile java.util.List<UtilityOverlay> utilityOverlays=java.util.Collections.emptyList();
    private static final class FittingOverlay {
        final ArMeasure.UtilityFitting fitting; final float[] point;
        FittingOverlay(ArMeasure.UtilityFitting fitting,float[] point){this.fitting=fitting;this.point=point;}
    }
    private volatile java.util.List<FittingOverlay> fittingOverlays=java.util.Collections.emptyList();
    private volatile ArMeasure savedForRegistration;
    private final java.util.ArrayList<ArMeasure.Point> registrationRefs=new java.util.ArrayList<>(), registrationHits=new java.util.ArrayList<>();
    private volatile ArMeasure.Point requestedReference;
    private volatile boolean registrationPending;
    private volatile ArRegistration recoveryPreview;
    private volatile float[] recoveryProjected=new float[0];
    private volatile float[] anchorRecheckProjected=new float[0];
    private volatile float[] recoveryReferenceProjected=new float[0];
    private volatile java.util.List<float[]> recoveryDetails=java.util.Collections.emptyList();
    private volatile boolean markerRegistration;
    private final ArAprilTagDetector markerDetector=new ArAprilTagDetector();
    private volatile int registrationGeneration;
    private volatile int manualRecoveryGeneration=-1;
    private final ArRecoveryAssistant recoveryAssistant=new ArRecoveryAssistant();
    private ArRecoveryAssistant.Stage lastDiagnosticStage;
    private boolean manualRecoveryActive(){return draftBlocked&&manualRecoveryGeneration==registrationGeneration;}
    private volatile String registrationMessage="";
    private volatile double registrationError=Double.NaN;
    private String lastSavedDraft="";
    private volatile boolean draftSaveFailed;
    private volatile double insertionTolerance=0.30;
    private volatile String[] routeNames=new String[0],helperNames=new String[0],objectNames=new String[0],referenceNames=new String[0];
    private volatile boolean showReferences=true;
    private volatile boolean showRoutePoints=true;
    private volatile double routeWidth=Double.NaN;
    private volatile double routeDepth=0;
    private volatile boolean captureAtSole;
    private volatile int aimColor=0xffef4444;
    private final ArAimFeedback aimFeedback=new ArAimFeedback();
    private volatile boolean aimFeedbackReady;
    private volatile float[] widthReticle=new float[0],cutReticle=new float[0];
    private double cutLeft,cutRight;
    private boolean pavingSurface;
    private volatile boolean showPavingLayer=true;
    private String cutLabel(){return pavingSurface?"Pflastermehrbreite":"Nachschnitt";}
    private int cutColor(){return pavingSurface?0xffc3d7a1:0xffffb547;}
    private boolean cutVisible(){return pavingSurface?showPavingLayer:showCutLayer;}

    private volatile boolean showCutLayer=true;
    private volatile java.util.List<float[]> cutProjected=java.util.Collections.emptyList();
    private volatile java.util.List<float[]> pavingProjected=java.util.Collections.emptyList();
    private volatile String widthReticleLabel="";

    private final java.util.ArrayList<Double> segmentDepths=new java.util.ArrayList<>();
    private final java.util.ArrayList<Double> segmentWidths=new java.util.ArrayList<>();
    private volatile int widthStep=0;
    private volatile ArMeasure.Point diameterTarget;
    private ArMeasure.Point diameterFirst;
    private ArMeasure.Point rectangleSecond;
    private volatile boolean rectangleMeasurement;
    private volatile boolean objectDepthMeasurement;
    private ArMeasure.ObjectDimensions depthMeasurementDimensions;
    private ArMeasure.Point widthFirst;
    private ArRegistration dimensionFrame;
    // Partial dimensions must never combine coordinates from two route alignments.
    private void checkDimensionFrame(){
        ArRegistration current=controller.routeCorrection();
        if(current==dimensionFrame)return;
        dimensionFrame=current;
        boolean restart=false;
        if(widthStep==2){widthStep=1;widthFirst=null;restart=true;}
        if(diameterTarget!=null&&diameterFirst!=null){
            diameterFirst=null;rectangleSecond=null;restart=true;
        }
        if(constructionCaptureStep==2){constructionCaptureStep=1;restart=true;}
        if(guidedTrenchStep>0){
            // Previously captured helpers remain in the project; do not silently delete them.
            guidedTrenchPoints.clear();guidedTrenchStep=0;restart=true;
        }
        if(restart){
            capture=false;
            runOnUiThread(()->{
                if(active&&!isFinishing())Toast.makeText(this,"Ausrichtung geändert – Messung am ersten Punkt neu beginnen.",Toast.LENGTH_SHORT).show();
            });
        }
    }
    private volatile java.util.List<float[]> corridorProjected=java.util.Collections.emptyList();
    private volatile java.util.List<float[]> routeDepthProjected=java.util.Collections.emptyList();
    private volatile boolean showDepth=true;
    private volatile float[] depthProjected=new float[0];
    private volatile float[] roundObjectEdges=new float[0];
    private volatile String[] objectDimensionLabels=new String[0];
    private volatile int[] objectFootprintColors=new int[0],objectFaceColors=new int[0],objectRingColors=new int[0];
    private volatile float[] objectFootprints=new float[0], objectDepthFaces=new float[0];
    private volatile String[] routeDistances=new String[0],routeDepthLabels=new String[0];
    private volatile String routeDirection="";
    private volatile float[] registrationProjected=new float[0];
    private volatile String[] registrationLabels=new String[0];
    private volatile boolean showHelpers=true;
    private volatile boolean showExistingUtilities=true;
    private volatile ArMeasure.Point stakeTarget;
    private volatile ArMeasure.Point coverTarget;
    private volatile float[] stakeProjected=new float[0];
    private volatile double[] stakeGuidance=new double[0];
    private final java.util.List<ProfileUtility> profileUtilities=new java.util.ArrayList<>();
    private volatile boolean showFillLayer=true;
    private volatile boolean showConstructionState=true;
    private volatile boolean showSurfaceLayer=true;
    private volatile int fillOpacity=45;
    private final java.util.List<ProfileFill> profileFill=new java.util.ArrayList<>();
    private volatile java.util.List<FillFace> fillProjected=java.util.Collections.emptyList();
    private static final class FillFace {
        final float[] points;final int color,texture;final boolean surface;
        FillFace(float[] points,int color,boolean surface,int texture){this.points=points;this.color=color;this.surface=surface;this.texture=texture;}
    }
    private static final class ProfileFill {
        final double bottom,thickness,left,width;final String materialName,soleId;final boolean automatic;final int color,texture;final boolean surface;
        ProfileFill(org.json.JSONObject item)throws org.json.JSONException{
            bottom=item.getDouble("bottom");thickness=item.getDouble("thickness");
            left=item.getDouble("left");width=item.getDouble("width");
            if(!Double.isFinite(bottom)||!Double.isFinite(thickness)||!Double.isFinite(left)||!Double.isFinite(width)||bottom<0||thickness<0||width<=0)throw new org.json.JSONException("Ungültige Verfüllschicht");
            soleId=item.optString("soleId","");automatic=item.optBoolean("automatic",false);materialName=item.getString("material");String material=materialName.toLowerCase(java.util.Locale.ROOT);
            texture=material.contains("pflasterbett")||material.contains("sand")?2:material.contains("pflaster")?1:material.contains("rasen")?3:material.contains("mutterboden")||material.contains("oberboden")||material.contains("boden")?2:material.contains("schotter")||material.contains("frostschutz")?4:0;
            surface=material.contains("asphalt")||material.contains("pflaster")||material.contains("mutterboden")||material.contains("oberboden")||material.contains("rasen")||material.contains("schotter")||material.contains("frostschutz")||material.contains("tragschicht");
            color=material.contains("asphalt")?0x45494b:material.contains("pflasterbett")?0xc6ac78:material.contains("pflaster")?0x858987:material.contains("rasen")?0x596b38:material.contains("mutterboden")||material.contains("oberboden")?0x62462c:material.contains("sand")?0xd8bb78:material.contains("schotter")?0x94999b:material.contains("frost")?0xa49b85:material.contains("beton")?0xaaaaaa:0x896342;
        }
    }

    private static final class ProfileUtility {
        final double offset, radius, axisHeight;
        final boolean cable;
        final String name,key;
        final org.json.JSONObject source;

        ProfileUtility(org.json.JSONObject item) throws org.json.JSONException {
            source=new org.json.JSONObject(item.toString());
            offset=item.getDouble("offset");
            radius=item.getDouble("diameter")/2;
            axisHeight=item.getDouble("bedding")+radius;
            cable=item.optBoolean("cable");name=item.optString("name",cable?"Kabel":"Rohr");key=item.optString("catalogKey","");
        }
        PipeLayout.Pipe asPipe() {
            return new PipeLayout.Pipe(name,offset,radius*2,source.optDouble("wall",0),axisHeight-radius,
                source.optDouble("minGap",0),source.optDouble("minCover",0),source.optBoolean("fixed",false),
                source.optString("soleId",null),source.optString("utilityId",null),key);
        }
        org.json.JSONObject at(double x,double bedding) throws org.json.JSONException {
            return new org.json.JSONObject(source.toString()).put("offset",x).put("bedding",bedding);
        }
    }

    private static ArMeasure.Point interpolateUtility(ArMeasure.Point a,ArMeasure.Point b,double t){
        return new ArMeasure.Point(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,a.z+(b.z-a.z)*t);
    }
    private boolean installRequested;
    private volatile boolean active;
    private volatile boolean capture, undo, reset, accept;
    private volatile int rotation;
    private final int teal=0xff32d8ca;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String projectId=getIntent().getStringExtra("ar_project_id");
        if(projectId==null||projectId.isEmpty()){Toast.makeText(this,"Projekt fehlt.",Toast.LENGTH_LONG).show();finish();return;}
        android.os.Bundle incoming=getIntent().getExtras()==null?new android.os.Bundle():new android.os.Bundle(getIntent().getExtras());
        draftStore=new ArDraftStore(this,projectId);
        learningHistory=draftStore.loadLearningHistory();
        trainingDataset=draftStore.loadTrainingDataset();
        boolean selectedSectionUpdate=incoming.containsKey("ar_selected_profile")&&draftStore.exists();
        pendingSelectedProfile=selectedSectionUpdate?new android.os.Bundle(incoming):null;
        // A selected section is an update, not the default geometry of every AR segment.
        android.os.Bundle defaults=selectedSectionUpdate?
            (projectId.equals(parkedProject)&&parkedProfileDefaults!=null?new android.os.Bundle(parkedProfileDefaults):new android.os.Bundle()):incoming;
        pavingSurface=defaults.getBoolean("ar_paving",false);
        cutLeft=Math.max(0,defaults.getDouble("ar_cut_left",0));cutRight=Math.max(0,defaults.getDouble("ar_cut_right",0));
        double plannedWidth=defaults.getDouble("ar_profile_width",Double.NaN);
        double plannedDepth=defaults.getDouble("ar_profile_depth",Double.NaN);
        if(Double.isFinite(plannedWidth)&&plannedWidth>0&&plannedWidth<=100&&Double.isFinite(plannedDepth)&&plannedDepth>0&&plannedDepth<=100){
            routeWidth=plannedWidth;routeDepth=plannedDepth;showDepth=true;
            String payload=defaults.getString("ar_profile_utilities");
            if(payload!=null)try{
                org.json.JSONArray items=new org.json.JSONArray(payload);
                for(int i=0;i<items.length();i++)profileUtilities.add(new ProfileUtility(items.getJSONObject(i)));
            }catch(org.json.JSONException e){
                profileUtilities.clear();
                Toast.makeText(this,"Profil-Leitungen konnten nicht geladen werden.",Toast.LENGTH_LONG).show();
            }
        }
        String fillPayload=defaults.getString("ar_profile_fill");
        if(fillPayload!=null)try{
            org.json.JSONArray items=new org.json.JSONArray(fillPayload);
            for(int i=0;i<items.length();i++)profileFill.add(new ProfileFill(items.getJSONObject(i)));
        }catch(org.json.JSONException ex){profileFill.clear();Toast.makeText(this,"Verfüllprofil konnte nicht geladen werden.",Toast.LENGTH_LONG).show();}
        arVisibility=getSharedPreferences("arVisibility:"+projectId,MODE_PRIVATE);
        showDepth=arVisibility.getBoolean("depth",true);
        showExistingUtilities=arVisibility.getBoolean("utilities",true);
        showPipeLayer=arVisibility.getBoolean("pipes",true);
        showAreaLayer=arVisibility.getBoolean("areas",true);
        showCableLayer=arVisibility.getBoolean("cables",true);
        String suppliedUtilities=defaults.getString("ar_profile_utilities");
        if(suppliedUtilities!=null){
            try{
                org.json.JSONArray rows=new org.json.JSONArray(suppliedUtilities);
                for(int i=0;i<rows.length();i++)new ProfileUtility(rows.getJSONObject(i));
                arVisibility.edit().putString("profileUtilities",suppliedUtilities).apply();
            }catch(org.json.JSONException ignored){}
        }else if(draftStore.exists()){
            try{
                org.json.JSONArray rows=new org.json.JSONArray(arVisibility.getString("profileUtilities","[]"));
                java.util.List<ProfileUtility> restored=new java.util.ArrayList<>();
                for(int i=0;i<rows.length();i++)restored.add(new ProfileUtility(rows.getJSONObject(i)));
                profileUtilities.clear();profileUtilities.addAll(restored);
            }catch(org.json.JSONException ignored){}
        }
        if(state!=null)pendingPhotoId=state.getString("pendingReferencePhoto");
        sessionProject=projectId;
        visualMapScope=draftStore.visualMapScope();
        reloadOriginalBaseline();
        draftBlocked=draftStore.exists();
        controller=takeParked(projectId,draftBlocked);
        if(controller!=null){
            ArMeasure cached=controller.measurement();
            try{
                // Only reuse a live coordinate frame if the persisted geometry agrees.
                if(!draftStore.matchesDraft(cached)||cached.isInterrupted())throw new IllegalStateException("Entwurf geändert");
                draftBlocked=false;lastSavedDraft=cached.draft().toString();
                segmentWidths.addAll(cached.routeWidths);segmentDepths.addAll(cached.routeDepths);
                if(!Double.isFinite(routeWidth))routeWidth=cached.nextRouteWidth;
                if(routeDepth<=0)routeDepth=cached.nextRouteDepth;
                restoreTrenchSections(cached);
                applyPendingSelectedProfile(cached);
                getIntent().replaceExtras(defaults);
            }catch(Exception e){android.util.Log.w("Feldaufmass","Parked AR session rejected",e);controller.close();controller=null;draftBlocked=draftStore.exists();}
        }
        if(controller==null)controller=new ArSessionController();
        try{
            org.json.JSONObject correction=draftStore.loadRouteCorrection();
            if(correction!=null)controller.setRouteCorrection(ArRegistration.projectCorrection(
                correction.getDouble("dx"),correction.getDouble("dy"),correction.getDouble("dz"),
                correction.getDouble("yaw"),correction.getDouble("pivotX"),correction.getDouble("pivotZ")));
        }catch(Exception e){
            android.util.Log.w("Feldaufmass","Route correction could not be restored",e);
            Toast.makeText(this,"Trassenkorrektur konnte nicht geladen werden.",Toast.LENGTH_LONG).show();
        }
        if(draftBlocked)try{
            savedForRegistration=draftStore.load();
            if(savedForRegistration!=null&&!savedForRegistration.hasSpatialObservations()){
                // A material selection alone has no coordinate frame to recover.
                ArMeasure cached=controller.measurement();
                cached.restoreDraft(savedForRegistration.draft());
                lastSavedDraft=cached.draft().toString();
                if(!Double.isFinite(routeWidth))routeWidth=cached.nextRouteWidth;
                if(routeDepth<=0)routeDepth=cached.nextRouteDepth;
                savedForRegistration=null;draftBlocked=false;
            }
        }catch(Exception e){registrationMessage="Entwurf nicht lesbar – Daten bleiben geschützt";}
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xff080b0c);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(android.graphics.Color.BLACK);
        getWindow().setNavigationBarColor(android.graphics.Color.BLACK);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=arButton("‹","Zurück",()->requestArExit(),false);
        header.addView(back,new LinearLayout.LayoutParams(dpAr(48),dpAr(44)));
        TextView title=new TextView(this);title.setText("AR-Aufmaß");title.setTextSize(19);title.setTextColor(0xffeeeeee);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(arButton("Querschnitt","Querschnitt öffnen",()->arMenu("Querschnitt",new String[]{"Nächsten Abschnitt einstellen","Bestehenden Abschnitt bearbeiten"},()->routeDimensionsDialog(),()->chooseArCrossSection()),false),new LinearLayout.LayoutParams(dpAr(106),dpAr(44)));
        Button options=arButton("⋮","Weitere Werkzeuge",()->showToolPicker(),false);
        header.addView(arButton("Ebenen","AR-Ebenen auswählen",()->showArLayers(),false),new LinearLayout.LayoutParams(dpAr(72),dpAr(44)));
        header.addView(options,new LinearLayout.LayoutParams(dpAr(48),dpAr(44)));
        root.addView(header);
        status=new TextView(this);status.setTextColor(teal);status.setTextSize(12);status.setPadding(dpAr(12),dpAr(4),dpAr(12),dpAr(6));
        status.setText(draftBlocked?"Trasse gespeichert – Position wiederherstellen":"AR-Aufmaß (Beta) – Initialisierung");
        status.setLines(3);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("Messstatus").setMessage(status.getText()).setNeutralButton("Fortsetzen",(dialog,which)->beginRegistration()).setPositiveButton("Schließen",null).show());
        // Reserve identical status space for every tracking state; changing text must not resize the camera viewport.
        root.addView(status,new LinearLayout.LayoutParams(-1,dpAr(64)));
        LinearLayout workModes=new LinearLayout(this);
        tiefbauTab=arButton("Tiefbau","Tiefbau aktivieren",()->setArWorkMode(false),true);
        leitungenTab=arButton("Leitungen","Leitungen aktivieren",()->setArWorkMode(true),false);
        workModes.addView(tiefbauTab,new LinearLayout.LayoutParams(0,dpAr(40),1));
        workModes.addView(leitungenTab,new LinearLayout.LayoutParams(0,dpAr(40),1));
        objekteTab=arButton("Objekte","Objektwerkzeuge öffnen",()->showObjectTools(),false);
        workModes.addView(objekteTab,new LinearLayout.LayoutParams(0,dpAr(40),1));
        flaechenTab=arButton("Flächen","Flächenaufmaß aktivieren",()->startAreaCapture(),false);
        workModes.addView(flaechenTab,new LinearLayout.LayoutParams(0,dpAr(40),1));
        // Work modes are placed below the camera for one-handed operation.
        surface=new GLSurfaceView(this); surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(new Renderer());
        FrameLayout preview=new FrameLayout(this);
        preview.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        View reticle=new View(this) {
            private final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float[] pts=showRoutePoints?projected:new float[0];
                if(showRoutePoints&&anchorRecheckProjected.length>=4&&recoveryPreview==null){
                    float[] ghost=anchorRecheckProjected;
                    paint.setColor(0xffffb74d);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dpAr(2));
                    paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{dpAr(8),dpAr(5)},0));
                    for(int i=2;i<ghost.length;i+=2)if(Float.isFinite(ghost[i-2])&&Float.isFinite(ghost[i-1])&&Float.isFinite(ghost[i])&&Float.isFinite(ghost[i+1]))c.drawLine(ghost[i-2]*getWidth(),ghost[i-1]*getHeight(),ghost[i]*getWidth(),ghost[i+1]*getHeight(),paint);
                    paint.setPathEffect(null);paint.setStyle(android.graphics.Paint.Style.FILL);paint.setTextSize(dpAr(12));
                    c.drawText("Letzte Position – nicht bestätigt",dpAr(12),dpAr(24),paint);
                }
                if(draftBlocked&&recoveryPreview!=null){
                    float[] ghost=recoveryProjected;
                    paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dpAr(2));
                    paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{dpAr(8),dpAr(5)},0));
                    for(int i=2;i<ghost.length;i+=2)if(Float.isFinite(ghost[i-2])&&Float.isFinite(ghost[i-1])&&Float.isFinite(ghost[i])&&Float.isFinite(ghost[i+1]))c.drawLine(ghost[i-2]*getWidth(),ghost[i-1]*getHeight(),ghost[i]*getWidth(),ghost[i+1]*getHeight(),paint);
                    for(float[] detail:recoveryDetails)for(int i=2;i<detail.length;i+=2)if(Float.isFinite(detail[i-2])&&Float.isFinite(detail[i-1])&&Float.isFinite(detail[i])&&Float.isFinite(detail[i+1]))c.drawLine(detail[i-2]*getWidth(),detail[i-1]*getHeight(),detail[i]*getWidth(),detail[i+1]*getHeight(),paint);
                    paint.setPathEffect(null);
                    paint.setColor(0xffffb74d);paint.setTextSize(dpAr(12));
                    float[] rp=recoveryReferenceProjected;
                    for(int i=0;i+1<rp.length;i+=2)if(Float.isFinite(rp[i])&&Float.isFinite(rp[i+1])){float x=rp[i]*getWidth(),y=rp[i+1]*getHeight();c.drawCircle(x,y,dpAr(8),paint);paint.setStyle(android.graphics.Paint.Style.FILL);c.drawText("R"+(i/2+1)+" ~",x+dpAr(10),y,paint);paint.setStyle(android.graphics.Paint.Style.STROKE);}
                    paint.setStyle(android.graphics.Paint.Style.FILL);c.drawText("Position geschätzt – Richtung prüfen",dpAr(12),dpAr(24),paint);
                }
                if(showRoutePoints&&!draftBlocked){
                    if(showDepth)for(float[] face:routeDepthProjected){
                        if(face.length<6)continue;
                        android.graphics.Path polygon=new android.graphics.Path();polygon.moveTo(face[0]*getWidth(),face[1]*getHeight());
                        for(int j=2;j<face.length;j+=2)polygon.lineTo(face[j]*getWidth(),face[j+1]*getHeight());polygon.close();
                        paint.setColor(0x2432d8ca);paint.setStyle(android.graphics.Paint.Style.FILL);c.drawPath(polygon,paint);
                        paint.setColor(0xaa32d8ca);paint.setStrokeWidth(1.5f);paint.setStyle(android.graphics.Paint.Style.STROKE);c.drawPath(polygon,paint);
                    }
                    for(float[] corridor:corridorProjected){
                        int i=0;if(corridor.length<6)continue;
                        android.graphics.Path polygon=new android.graphics.Path();polygon.moveTo(corridor[i]*getWidth(),corridor[i+1]*getHeight());
                        for(int j=2;j<corridor.length;j+=2)polygon.lineTo(corridor[i+j]*getWidth(),corridor[i+j+1]*getHeight());polygon.close();
                        paint.setColor(0x4032d8ca);paint.setStyle(android.graphics.Paint.Style.FILL);c.drawPath(polygon,paint);
                        paint.setColor(teal);paint.setStrokeWidth(1.5f);paint.setStyle(android.graphics.Paint.Style.STROKE);c.drawPath(polygon,paint);
                    }
                }
                if(showCutLayer&&!draftBlocked)for(float[] face:cutProjected){
                    if(face.length<6)continue;
                    android.graphics.Path polygon=new android.graphics.Path();polygon.moveTo(face[0]*getWidth(),face[1]*getHeight());
                    for(int j=2;j<face.length;j+=2)polygon.lineTo(face[j]*getWidth(),face[j+1]*getHeight());polygon.close();
                    paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor((0xffffb547&0x00ffffff)|0x35000000);c.drawPath(polygon,paint);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dpAr(2));paint.setColor(0xffffb547);c.drawPath(polygon,paint);
                }
                if(showPavingLayer&&!draftBlocked)for(float[] face:pavingProjected){
                    if(face.length<6)continue;
                    android.graphics.Path polygon=new android.graphics.Path();polygon.moveTo(face[0]*getWidth(),face[1]*getHeight());
                    for(int j=2;j<face.length;j+=2)polygon.lineTo(face[j]*getWidth(),face[j+1]*getHeight());polygon.close();
                    paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor((0xffc3d7a1&0x00ffffff)|0x35000000);c.drawPath(polygon,paint);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dpAr(2));paint.setColor(0xffc3d7a1);c.drawPath(polygon,paint);
                }
                if(!draftBlocked)for(FillFace face:fillProjected){
                    if(face.surface?!showSurfaceLayer:!showFillLayer)continue;
                    float[] v=face.points;if(v.length<6)continue;
                    android.graphics.Path polygon=new android.graphics.Path();
                    polygon.moveTo(v[0]*getWidth(),v[1]*getHeight());
                    for(int i=2;i<v.length;i+=2)polygon.lineTo(v[i]*getWidth(),v[i+1]*getHeight());
                    polygon.close();paint.setStyle(android.graphics.Paint.Style.FILL);
                    paint.setColor((Math.round(255*fillOpacity/100f)<<24)|face.color);c.drawPath(polygon,paint);
                    if(arQuality()>0&&face.texture!=0){
                        android.graphics.RectF bounds=new android.graphics.RectF();polygon.computeBounds(bounds,true);
                        float unit=dpAr(face.texture==1?14:face.texture==4?9:6);
                        if(bounds.width()>2&&bounds.height()>2&&unit>0){
                            int save=c.save();c.clipPath(polygon);
                            paint.setColor((Math.round(100*fillOpacity/100f)<<24)|(face.texture==3?0xb7ce81:0x171b18));
                            paint.setStrokeWidth(Math.max(1,dpAr(1)));
                            int rows=Math.min(100,(int)Math.ceil(bounds.height()/unit)+1);
                            int cols=Math.min(100,(int)Math.ceil(bounds.width()/unit)+1);
                            for(int row=0;row<rows;row++){
                                float yy=bounds.top+row*unit;
                                if(face.texture==1)c.drawLine(bounds.left,yy,bounds.right,yy,paint);
                                for(int col=0;col<cols;col++){
                                    float xx=bounds.left+col*unit+(row%2)*unit/2;
                                    if(face.texture==1)c.drawLine(xx,yy,xx,yy+unit,paint);
                                    else if(face.texture==3)c.drawLine(xx,yy,xx+unit*.25f,yy-unit*.45f,paint);
                                    else c.drawCircle(xx+((row+col)%3)*unit*.13f,yy,unit*(face.texture==4?.22f:.10f),paint);
                                }
                            }
                            c.restoreToCount(save);
                        }
                    }
                }
                paint.setColor(teal); paint.setStrokeWidth(2*getResources().getDisplayMetrics().density);
                paint.setTextSize(13*getResources().getDisplayMetrics().scaledDensity);
                for(int i=0;i<pts.length;i+=2){
                    if(!Float.isFinite(pts[i])||!Float.isFinite(pts[i+1]))continue;
                    float px=pts[i]*getWidth(),py=pts[i+1]*getHeight();
                    if(i>=2&&Float.isFinite(pts[i-2])&&Float.isFinite(pts[i-1])){
                        paint.setStyle(android.graphics.Paint.Style.STROKE);
                        c.drawLine(pts[i-2]*getWidth(),pts[i-1]*getHeight(),px,py,paint);
                        String[] distances=routeDistances;
                        if(showDimensionLayer&&i/2<distances.length){
                            paint.setStyle(android.graphics.Paint.Style.FILL);
                            float mx=(pts[i-2]*getWidth()+px)/2,my=(pts[i-1]*getHeight()+py)/2;
                            String label=distances[i/2];
                            c.drawText(label,mx-paint.measureText(label)/2,my-12,paint);
                            String[] depths=routeDepthLabels;
                            if(showDepth&&i/2<depths.length&&!depths[i/2].isEmpty()){
                                String depth=depths[i/2];float tw=paint.measureText(depth),baseline=my+paint.getTextSize()+4;
                                paint.setColor(0xcc101617);c.drawRoundRect(mx-tw/2-5,baseline-paint.getTextSize(),mx+tw/2+5,baseline+4,4,4,paint);
                                paint.setColor(teal);c.drawText(depth,mx-tw/2,baseline,paint);
                            }
                        }
                    }
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    c.drawCircle(px,py,5*getResources().getDisplayMetrics().density,paint);
                    String[] labels=routeNames;c.drawText(i/2<labels.length?labels[i/2]:"P"+(i/2+1),px+8,py-8,paint);
                }
                if(showRoutePoints&&!draftBlocked&&!routeDirection.isEmpty()){
                    paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(teal);
                    c.drawText(routeDirection,12*getResources().getDisplayMetrics().density,28*getResources().getDisplayMetrics().density,paint);
                }
                if(showRoutePoints&&showDepth&&!draftBlocked){
                    float[] dp=depthProjected;
                    paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{6,4},0));
                    for(int i=0;i+7<dp.length;i+=8){
                        boolean valid=true;for(int j=0;j<8;j++)valid&=Float.isFinite(dp[i+j]);if(!valid)continue;
                        android.graphics.Path p=new android.graphics.Path();p.moveTo(dp[i]*getWidth(),dp[i+1]*getHeight());
                        for(int j=2;j<8;j+=2)p.lineTo(dp[i+j]*getWidth(),dp[i+j+1]*getHeight());p.close();c.drawPath(p,paint);
                    }
                    paint.setPathEffect(null);paint.setStyle(android.graphics.Paint.Style.FILL);
                }
                drawExtra(c,helperProjected,0xffeeb64e,"H",showHelpers);
                if(!draftBlocked){
                    float[] fpShapes=objectFootprints.clone();String[] shapeLabels=objectDimensionLabels;
                    for(int i=0;i<shapeLabels.length&&i*8+7<fpShapes.length;i++)if(shapeLabels[i].startsWith("Ø"))java.util.Arrays.fill(fpShapes,i*8,i*8+8,Float.NaN);
                    drawObjectFaces(c,fpShapes,objectFootprintColors);
                    float[] rings=roundObjectEdges;paint.setColor(0xffffb547);paint.setStrokeWidth(1.5f);
                    for(int i=0;i+3<rings.length;i+=4)if(Float.isFinite(rings[i])&&Float.isFinite(rings[i+1])&&Float.isFinite(rings[i+2])&&Float.isFinite(rings[i+3])){paint.setColor(i/4<objectRingColors.length?objectRingColors[i/4]:0xffffb547);c.drawLine(rings[i]*getWidth(),rings[i+1]*getHeight(),rings[i+2]*getWidth(),rings[i+3]*getHeight(),paint);}
                    float[] fp=objectFootprints;String[] labels=objectDimensionLabels;
                    for(int i=0;showDimensionLayer&&i+7<fp.length&&i/8<labels.length;i+=8){
                        float x=(fp[i]+fp[i+4])*getWidth()/2,y=(fp[i+1]+fp[i+5])*getHeight()/2;
                        if(!Float.isFinite(x)||!Float.isFinite(y))continue;
                        String label=labels[i/8];paint.setTextSize(13*getResources().getDisplayMetrics().scaledDensity);
                        float w=paint.measureText(label);paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(0xdd101515);
                        c.drawRoundRect(x-w/2-5,y+8,x+w/2+5,y+paint.getTextSize()+16,5,5,paint);
                        paint.setColor(i/8<objectFootprintColors.length?objectFootprintColors[i/8]:0xffffb547);c.drawText(label,x-w/2,y+paint.getTextSize()+10,paint);
                    }
                    if(showDepth)drawObjectFaces(c,objectDepthFaces,objectFaceColors);
                }
                drawExtra(c,objectProjected,0xffffb547,"O",true);
                drawExtra(c,referenceProjected,0xff78dca0,"R",showReferences);
                float[] targetCloud=cloudTargetProjected;
                if(!draftBlocked&&targetCloud.length==2&&Float.isFinite(targetCloud[0])&&Float.isFinite(targetCloud[1])){
                    float cx=targetCloud[0]*getWidth(),cy=targetCloud[1]*getHeight(),density=getResources().getDisplayMetrics().density;
                    paint.setColor(0xfff6be57);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(2.5f*density);
                    c.drawCircle(cx,cy,17*density,paint);
                    c.drawLine(cx-6*density,cy,cx+6*density,cy,paint);c.drawLine(cx,cy-6*density,cx,cy+6*density,paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);paint.setTextSize(12*density);
                    c.drawText("Cloud-Scan",cx+20*density,cy-8*density,paint);
                }
                if(draftBlocked){
                    float[] v=registrationProjected;String[] names=registrationLabels;
                    float d=getResources().getDisplayMetrics().density;
                    for(int i=0;i+1<v.length;i+=2){
                        if(!Float.isFinite(v[i])||!Float.isFinite(v[i+1]))continue;
                        float x=v[i]*getWidth(),y=v[i+1]*getHeight();
                        paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(3*d);
                        c.drawCircle(x,y,9*d,paint);
                        paint.setStyle(android.graphics.Paint.Style.FILL);
                        c.drawText((i/2<names.length?names[i/2]:"Referenz "+(i/2+1))+" ✓",x+12*d,y-10*d,paint);
                    }
                }
                if(!draftBlocked&&showExistingUtilities)for(UtilityOverlay line:utilityOverlays){
                    if("Rohr".equals(line.kind)?!showPipeLayer:!showCableLayer)continue;
                    boolean selected=line.id.equals(activeUtilityId)||line.id.equals(aiObjectContext.selected());
                    paint.setColor("Rohr".equals(line.kind)?0xff65bdde:0xffeeb64e);
                    paint.setStrokeWidth((selected?3:1.5f)*getResources().getDisplayMetrics().density);
                    float[] v=line.points;boolean labelled=false;
                    for(int i=0;i<v.length;i+=2){
                        if(!Float.isFinite(v[i])||!Float.isFinite(v[i+1]))continue;
                        float px=v[i]*getWidth(),py=v[i+1]*getHeight();
                        paint.setStyle(android.graphics.Paint.Style.STROKE);
                        if(i>=2&&Float.isFinite(v[i-2])&&Float.isFinite(v[i-1])){
                            float physical=0; // 3D geometry is rendered separately; keep only a thin observation line.
                            paint.setStrokeWidth(physical>0?Math.max(1f,physical):(selected?3:1.5f)*getResources().getDisplayMetrics().density);
                            c.drawLine(v[i-2]*getWidth(),v[i-1]*getHeight(),px,py,paint);
                        }
                        paint.setStrokeWidth((selected?3:1.5f)*getResources().getDisplayMetrics().density);
                        c.drawCircle(px,py,4*getResources().getDisplayMetrics().density,paint);
                        if(!labelled){paint.setStyle(android.graphics.Paint.Style.FILL);c.drawText(line.label+(line.id.equals(aiObjectContext.selected())?" · AI":""),px+8,py-12,paint);labelled=true;}
                    }
                }
                if(!draftBlocked&&showExistingUtilities&&confirmedAxisLine!=null&&("Rohr".equals(confirmedAxisLine.kind)?showPipeLayer:showCableLayer)){
                    float[] v=axisProjected;float d=getResources().getDisplayMetrics().density;
                    paint.setColor(0xff32d8ca);paint.setStrokeWidth(2*d);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{7*d,5*d},0));
                    boolean labelled=false;
                    for(int i=0;i<v.length;i+=2){
                        if(!Float.isFinite(v[i])||!Float.isFinite(v[i+1]))continue;
                        float x=v[i]*getWidth(),y=v[i+1]*getHeight();
                        if(i>=2&&Float.isFinite(v[i-2])&&Float.isFinite(v[i-1]))c.drawLine(v[i-2]*getWidth(),v[i-1]*getHeight(),x,y,paint);
                        if(!labelled){paint.setStyle(android.graphics.Paint.Style.FILL);c.drawText("Achse – geschätzt",x+8*d,y+16*d,paint);paint.setStyle(android.graphics.Paint.Style.STROKE);labelled=true;}
                    }
                    paint.setPathEffect(null);paint.setStyle(android.graphics.Paint.Style.FILL);
                }
                final boolean lightweightFittings=arQuality()==0;
                android.graphics.DashPathEffect fittingDash=null;
                if(!draftBlocked&&showFittingLayer)for(FittingOverlay mark:fittingOverlays){
                    float[] v=mark.point;if(v.length!=2||!Float.isFinite(v[0])||!Float.isFinite(v[1]))continue;
                    float px=v[0]*getWidth(),py=v[1]*getHeight(),d=getResources().getDisplayMetrics().density;
                    ArMeasure.LocationQuality quality=mark.fitting.quality;
                    paint.setColor(quality==ArMeasure.LocationQuality.GEMESSEN?teal:quality==ArMeasure.LocationQuality.ABGELEITET?0xffeeb64e:0xff929292);
                    paint.setStrokeWidth(2*d);paint.setStyle(android.graphics.Paint.Style.STROKE);
                    if(quality!=ArMeasure.LocationQuality.GEMESSEN&&!lightweightFittings){
                        if(fittingDash==null)fittingDash=new android.graphics.DashPathEffect(new float[]{4*d,3*d},0);
                        paint.setPathEffect(fittingDash);
                    }
                    if(lightweightFittings)c.drawCircle(px,py,5*d,paint);
                    else c.drawRect(px-7*d,py-10*d,px+7*d,py+10*d,paint);
                    paint.setPathEffect(null);paint.setStyle(android.graphics.Paint.Style.FILL);
                    c.drawText(mark.fitting.label+" · "+quality.name(),px+10*d,py-10*d,paint);
                }
                float[] target=stakeProjected;
                if(!draftBlocked&&target.length==2&&Float.isFinite(target[0])&&Float.isFinite(target[1])){
                    float tx=target[0]*getWidth(),ty=target[1]*getHeight(),td=getResources().getDisplayMetrics().density;
                    paint.setColor(0xff32d8ca);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(3*td);
                    c.drawCircle(tx,ty,16*td,paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);c.drawText("Absteckziel – geschätzt",tx+18*td,ty,paint);
                }
                double[] guidance=stakeGuidance;
                if(active&&!draftBlocked&&stakeTarget!=null&&guidance.length==3){
                    float density=getResources().getDisplayMetrics().density;
                    float cx=getWidth()/2f,cy=getHeight()/2f;
                    paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.FILL);
                    paint.setTextSize(15*getResources().getDisplayMetrics().scaledDensity);
                    String distanceLabel=String.format(Locale.GERMANY,"Absteckziel: ca. %.1f m (räumlich)",guidance[0]);
                    c.drawText(distanceLabel,Math.max(8*density,cx-paint.measureText(distanceLabel)/2),Math.max(22*density,cy-65*density),paint);
                    if(target.length!=2||!Float.isFinite(target[0])||!Float.isFinite(target[1])){
                        double bearing=guidance[1];
                        float angle=Math.abs(bearing)>150?180:bearing>12?90:bearing< -12?-90:guidance[2]>0?0:180;
                        c.save();c.translate(cx,cy-34*density);c.rotate(angle);
                        android.graphics.Path arrow=new android.graphics.Path();
                        arrow.moveTo(0,-14*density);arrow.lineTo(10*density,5*density);arrow.lineTo(3*density,2*density);arrow.lineTo(3*density,14*density);arrow.lineTo(-3*density,14*density);arrow.lineTo(-3*density,2*density);arrow.lineTo(-10*density,5*density);arrow.close();
                        c.drawPath(arrow,paint);c.restore();
                    }else if(guidance[0]<=0.5){
                        String near="Zielnähe – Lage prüfen";
                        c.drawText(near,Math.max(8*density,cx-paint.measureText(near)/2),cy+55*density,paint);
                    }
                    paint.setTextSize(13*getResources().getDisplayMetrics().scaledDensity);
                }
                if(showAreaLayer&&!draftBlocked){
                    float[] polygon=areaProjected;
                    android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    ink.setColor(teal);ink.setStrokeWidth(dpAr(2));ink.setTextSize(dpAr(12));
                    final boolean closed=controller.measurement().areaClosed&&polygon.length>=6;
                    if(closed){
                        boolean visible=true;for(float coordinate:polygon)if(!Float.isFinite(coordinate)){visible=false;break;}
                        if(visible){android.graphics.Path outline=new android.graphics.Path();outline.moveTo(polygon[0]*getWidth(),polygon[1]*getHeight());
                            for(int i=2;i<polygon.length;i+=2)outline.lineTo(polygon[i]*getWidth(),polygon[i+1]*getHeight());outline.close();
                            ink.setColor(0x4465dfd0);ink.setStyle(android.graphics.Paint.Style.FILL);c.drawPath(outline,ink);
                            ink.setColor(teal);ink.setStyle(android.graphics.Paint.Style.STROKE);c.drawPath(outline,ink);ink.setStyle(android.graphics.Paint.Style.FILL);
                        }
                    }
                    // Retain the closing edge even when a different corner lies behind the camera.
                    if(closed&&Float.isFinite(polygon[0])&&Float.isFinite(polygon[1])&&Float.isFinite(polygon[polygon.length-2])&&Float.isFinite(polygon[polygon.length-1]))
                        c.drawLine(polygon[polygon.length-2]*getWidth(),polygon[polygon.length-1]*getHeight(),polygon[0]*getWidth(),polygon[1]*getHeight(),ink);
                    for(int i=0;i<polygon.length;i+=2){
                        if(!Float.isFinite(polygon[i])||!Float.isFinite(polygon[i+1]))continue;
                        float ax=polygon[i]*getWidth(),ay=polygon[i+1]*getHeight();
                        if(i>=2&&Float.isFinite(polygon[i-2])&&Float.isFinite(polygon[i-1]))c.drawLine(polygon[i-2]*getWidth(),polygon[i-1]*getHeight(),ax,ay,ink);
                        c.drawCircle(ax,ay,dpAr(5),ink);c.drawText("F"+(i/2+1),ax+dpAr(8),ay-dpAr(8),ink);
                    }
                }
                float x=getWidth()/2f,y=getHeight()/2f,r=18*getResources().getDisplayMetrics().density;
                paint.setColor(aimColor);paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2*getResources().getDisplayMetrics().density);
                c.drawCircle(x,y,r,paint);
                c.drawLine(x-r*1.5f,y,x+r*1.5f,y,paint);
                c.drawLine(x,y-r*1.5f,x,y+r*1.5f,paint);
                if(active&&draftBlocked&&requestedReference==null&&!markerRegistration&&!registrationPending&&recoveryPreview==null)
                    drawCameraGuide(c,x,y,r,visualOverlayCue);
                if(cutVisible()&&!draftBlocked){
                    paint.setColor(cutColor());paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(dpAr(2));
                    float[] cut=cutReticle;
                    for(int i=0;i+3<cut.length;i+=4)if(Float.isFinite(cut[i])&&Float.isFinite(cut[i+1])&&Float.isFinite(cut[i+2])&&Float.isFinite(cut[i+3]))c.drawLine(cut[i]*getWidth(),cut[i+1]*getHeight(),cut[i+2]*getWidth(),cut[i+3]*getHeight(),paint);
                    if(cut.length>0){paint.setStyle(android.graphics.Paint.Style.FILL);paint.setTextSize(dpAr(12));String label=String.format(Locale.GERMANY,(pavingSurface?"Pflaster gesamt %.2f m":"Nachschnitt gesamt %.2f m"),routeWidth+cutLeft+cutRight);c.drawText(label,x-paint.measureText(label)/2,y+r*3.7f,paint);}
                }
                paint.setColor(teal);paint.setStyle(android.graphics.Paint.Style.STROKE);
                float[] guide=widthReticle;
                if(guide.length>=8){
                    paint.setStrokeWidth(dpAr(2));
                    for(int i=0;i+3<guide.length;i+=4){
                        if(Float.isFinite(guide[i])&&Float.isFinite(guide[i+1])&&Float.isFinite(guide[i+2])&&Float.isFinite(guide[i+3]))
                            c.drawLine(guide[i]*getWidth(),guide[i+1]*getHeight(),guide[i+2]*getWidth(),guide[i+3]*getHeight(),paint);
                    }
                    paint.setStyle(android.graphics.Paint.Style.FILL);paint.setTextSize(dpAr(12));
                    String label=widthReticleLabel;c.drawText(label,x-paint.measureText(label)/2,y+r*2.7f,paint);
                }
            }
            private void drawCameraGuide(android.graphics.Canvas c,float x,float y,float r,LocalReferenceCameraGuide.Cue cue){
                if(cue==LocalReferenceCameraGuide.Cue.NONE||cue==LocalReferenceCameraGuide.Cue.SEARCH)return;
                float cy=y-r-dpAr(36),cx=x;
                if(cy<dpAr(20))cy=y+r+dpAr(36);
                int color=cue==LocalReferenceCameraGuide.Cue.HOLD?teal:0xffffd740;
                paint.setPathEffect(null);paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(0xe01a2429);
                c.drawCircle(cx,cy,dpAr(21),paint);
                paint.setColor(color);paint.setStrokeWidth(dpAr(2.5f));paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                if(cue==LocalReferenceCameraGuide.Cue.LEFT||cue==LocalReferenceCameraGuide.Cue.RIGHT){
                    float direction=cue==LocalReferenceCameraGuide.Cue.RIGHT?1:-1;
                    float end=cx+direction*dpAr(12);
                    c.drawLine(cx-direction*dpAr(12),cy,end,cy,paint);
                    c.drawLine(end,cy,end-direction*dpAr(8),cy-dpAr(8),paint);
                    c.drawLine(end,cy,end-direction*dpAr(8),cy+dpAr(8),paint);
                }else if(cue==LocalReferenceCameraGuide.Cue.HOLD){
                    // Pause, not a check mark: position still needs verification.
                    c.drawLine(cx-dpAr(4),cy-dpAr(9),cx-dpAr(4),cy+dpAr(9),paint);
                    c.drawLine(cx+dpAr(4),cy-dpAr(9),cx+dpAr(4),cy+dpAr(9),paint);
                }else{
                    c.drawLine(cx,cy-dpAr(10),cx,cy+dpAr(3),paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    c.drawCircle(cx,cy+dpAr(9),dpAr(1.7f),paint);
                }
                paint.setStrokeCap(android.graphics.Paint.Cap.BUTT);paint.setStrokeJoin(android.graphics.Paint.Join.MITER);
                paint.setStyle(android.graphics.Paint.Style.FILL);
            }
            private void drawObjectFaces(android.graphics.Canvas c,float[] coords,int[] colors){
                for(int i=0;i+7<coords.length;i+=8){
                    boolean valid=true;for(int j=0;j<8;j++)valid&=Float.isFinite(coords[i+j]);if(!valid)continue;
                    android.graphics.Path p=new android.graphics.Path();p.moveTo(coords[i]*getWidth(),coords[i+1]*getHeight());
                    for(int j=2;j<8;j+=2)p.lineTo(coords[i+j]*getWidth(),coords[i+j+1]*getHeight());p.close();
                    int color=i/8<colors.length?colors[i/8]:0xffffb547;
                    paint.setColor((color&0x00ffffff)|0x40000000);paint.setStyle(android.graphics.Paint.Style.FILL);c.drawPath(p,paint);
                    paint.setColor(color);paint.setStrokeWidth(1.5f);paint.setStyle(android.graphics.Paint.Style.STROKE);c.drawPath(p,paint);
                }
                paint.setStyle(android.graphics.Paint.Style.FILL);
            }
            private void drawExtra(android.graphics.Canvas c,float[] pts,int color,String prefix,boolean visible){
                if(!visible)return;
                paint.setColor(color);paint.setStyle(android.graphics.Paint.Style.STROKE);
                for(int i=0;i<pts.length;i+=2){
                    if(!Float.isFinite(pts[i])||!Float.isFinite(pts[i+1]))continue;
                    float x=pts[i]*getWidth(),y=pts[i+1]*getHeight();
                    paint.setColor(prefix.equals("O")&&i/2<objectNames.length&&objectNames[i/2].startsWith("Hausanschluss")?0xffffb6c1:color);
                    c.drawCircle(x,y,7*getResources().getDisplayMetrics().density,paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    String[] labels=prefix.equals("H")?helperNames:prefix.equals("R")?referenceNames:objectNames;c.drawText(i/2<labels.length?labels[i/2]:prefix+(i/2+1),x+8,y-8,paint);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                }
            }
        };
        reticle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        markerOverlay=reticle;
        GestureDetector gestures=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent e){return true;}
            @Override public boolean onFling(android.view.MotionEvent first,android.view.MotionEvent last,float vx,float vy){
                if(first==null||last==null||draftBlocked||pointDecisionPending)return false;
                float dx=last.getX()-first.getX(),dy=last.getY()-first.getY();
                if(Math.abs(dx)<dpAr(72)||Math.abs(dx)<Math.abs(dy)*1.5f||Math.abs(vx)<dpAr(180))return false;
                setArWorkMode(dx<0);
                return true;
            }
            @Override public boolean onSingleTapConfirmed(android.view.MotionEvent e){selectMarker(e.getX(),e.getY());return true;}
        });
        gestures.setIsLongpressEnabled(false);
        reticle.setOnTouchListener(new View.OnTouchListener(){
            float x,y;boolean held;
            float[] downProjection;
            final Runnable hold=()->{
                if(!active||draftBlocked||pointDecisionPending||!reticle.isAttachedToWindow())return;
                held=true;
                android.view.MotionEvent cancel=android.view.MotionEvent.obtain(android.os.SystemClock.uptimeMillis(),android.os.SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_CANCEL,x,y,0);
                gestures.onTouchEvent(cancel);cancel.recycle();
                selectRouteContext(x,y,downProjection);
            };
            public boolean onTouch(View v,android.view.MotionEvent e){
                int action=e.getActionMasked();
                if(action==android.view.MotionEvent.ACTION_DOWN){
                    x=e.getX();y=e.getY();held=false;downProjection=projected;reticle.removeCallbacks(hold);reticle.postDelayed(hold,RadialMenu.HOLD_MS);
                }else if(action==android.view.MotionEvent.ACTION_MOVE&&!held&&Math.hypot(e.getX()-x,e.getY()-y)>Math.max(dpAr(20),ViewConfiguration.get(ArMeasureActivity.this).getScaledTouchSlop())){
                    reticle.removeCallbacks(hold);
                }else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL||action==android.view.MotionEvent.ACTION_POINTER_DOWN){
                    reticle.removeCallbacks(hold);
                }
                if(held){RadialMenu.forwardHold(reticle,e);return true;}
                return gestures.onTouchEvent(e);
            }
        });
        preview.addView(reticle,new FrameLayout.LayoutParams(-1,-1));
        modePicker=arButton(draftBlocked?"Trasse wiederfinden ▾":"Trasse messen ▾","Messmodus auswählen",()->{if(draftBlocked)showSavedRouteRecovery();else if(selectedObjectKind!=null)showObjectTools();else if(utilityWorkMode)utilityDialog();else showModePicker();},true);
        FrameLayout.LayoutParams modeParams=new FrameLayout.LayoutParams(dpAr(166),dpAr(44),Gravity.TOP|Gravity.START);
        modeParams.setMargins(dpAr(8),dpAr(8),0,0);preview.addView(modePicker,modeParams);
        Button depthButton=arButton(showDepth?"Tiefe: Ein":"Tiefe: Aus","Tiefenanzeige umschalten",()->{showDepth=!showDepth;markerOverlay.invalidate();},false);
        depthButton.setOnClickListener(v->{showDepth=!showDepth;depthButton.setText(showDepth?"Tiefe: Ein":"Tiefe: Aus");markerOverlay.invalidate();});
        FrameLayout.LayoutParams depthParams=new FrameLayout.LayoutParams(dpAr(108),dpAr(44),Gravity.TOP|Gravity.END);
        depthParams.setMargins(0,dpAr(8),dpAr(8),0);preview.addView(depthButton,depthParams);
        pointListButton=arButton("Punkte: 0 · Liste","Punkteliste öffnen",()->showRoutePointList(),true);
        FrameLayout.LayoutParams listParams=new FrameLayout.LayoutParams(dpAr(150),dpAr(44),Gravity.BOTTOM|Gravity.START);
        listParams.setMargins(dpAr(8),0,0,dpAr(8));preview.addView(pointListButton,listParams);
        LinearLayout referenceBar=new LinearLayout(this);
        routeModeButton=arButton("Trasse","Trassenmodus aktivieren",()->selectReferenceMode(false),true);
        referenceModeButton=arButton("Referenzpunkte","Referenzpunktmodus aktivieren",()->selectReferenceMode(true),false);
        referenceBar.addView(routeModeButton,new LinearLayout.LayoutParams(0,dpAr(44),1));
        referenceBar.addView(referenceModeButton,new LinearLayout.LayoutParams(0,dpAr(44),1));
        referenceModeButton.setOnLongClickListener(v->{showReferenceList();return true;});
        refreshReferenceModeButtons();
        referenceBar.addView(arButton("Manuell ausrichten","Manuelle Registrierung starten",()->confirmManualAlignment(),true),new LinearLayout.LayoutParams(0,dpAr(44),1));
        root.addView(referenceBar);
        LinearLayout referenceActions=new LinearLayout(this);
        referenceActions.addView(arButton("Referenzpunkte verwalten","Referenzpunktliste öffnen",()->showReferenceList(),false),new LinearLayout.LayoutParams(0,dpAr(36),1));
        referenceActions.addView(arButton("Referenzübersicht","Referenzpunkte in Draufsicht",()->showReferenceOverview(),false),new LinearLayout.LayoutParams(0,dpAr(36),1));
        referenceActions.addView(arButton("Trasse ausrichten","Trassenlage korrigieren",()->showRouteAlignment(),true),new LinearLayout.LayoutParams(0,dpAr(36),1));
        referenceActions.setVisibility(View.GONE);
        Button referenceTools=arButton("Weitere Referenzwerkzeuge ▾","Weitere Referenzwerkzeuge anzeigen",()->{
            referenceActions.setVisibility(referenceActions.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
        },false);
        root.addView(referenceTools,new LinearLayout.LayoutParams(-1,dpAr(32)));
        root.addView(referenceActions);
        root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(workModes);
        final float[] modeDown={0};
        View.OnTouchListener modeSwipe=(v,event)->{
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){modeDown[0]=event.getRawX();return false;}
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP){
                float delta=event.getRawX()-modeDown[0];
                if(Math.abs(delta)>dpAr(48)){v.setPressed(false);setArWorkMode(delta<0);return true;}
            }
            return false;
        };
        tiefbauTab.setOnTouchListener(modeSwipe);leitungenTab.setOnTouchListener(modeSwipe);
        LinearLayout metrics=new LinearLayout(this);metrics.setPadding(dpAr(12),dpAr(5),dpAr(12),dpAr(2));
        modeLabel=new TextView(this);
        lengthLabel=arMetric(metrics,"Gesamtlänge","—");
        segmentLabel=arMetric(metrics,"Letzter Abschnitt","—");
        lengthCaption=(TextView)((LinearLayout)lengthLabel.getParent()).getChildAt(0);
        segmentCaption=(TextView)((LinearLayout)segmentLabel.getParent()).getChildAt(0);
        dimensionsLabel=arMetric(metrics,"Breite / Tiefe ✎","—");
        View dimensionsCell=(View)dimensionsLabel.getParent();
        dimensionsCell.setContentDescription("Breite und Tiefe des nächsten Abschnitts bearbeiten");
        dimensionsCell.setOnClickListener(v->routeDimensionsDialog());
        dimensionsCell.setMinimumHeight(dpAr(44));
        root.addView(metrics);
        android.widget.CheckBox fixHeight=new android.widget.CheckBox(this);
        fixHeight.setText("Höhe fixieren");fixHeight.setTextColor(teal);fixHeight.setTextSize(12);
        fixHeight.setContentDescription("Neue Trassenpunkte auf vorheriger Höhe; AR-Originalhöhe bleibt erhalten");
        fixHeight.setOnCheckedChangeListener((button,checked)->{
            alignmentFixHeight=checked;
            if(surface!=null)surface.queueEvent(()->controller.measurement().setHeightFixEnabled(checked));
        });
        LinearLayout elevationRow=new LinearLayout(this);elevationRow.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.RadioGroup elevation=new android.widget.RadioGroup(this);elevation.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.RadioButton gok=new android.widget.RadioButton(this),sole=new android.widget.RadioButton(this);
        gok.setId(View.generateViewId());sole.setId(View.generateViewId());gok.setText("GOK");sole.setText("Grabensohle");
        gok.setTextColor(teal);sole.setTextColor(teal);gok.setTextSize(12);sole.setTextSize(12);
        elevation.addView(gok);elevation.addView(sole);elevation.check(gok.getId());
        elevation.setOnCheckedChangeListener((group,id)->{
            captureAtSole=id==sole.getId();
            if(surface!=null)surface.queueEvent(()->controller.measurement().setCaptureAtSole(captureAtSole));
        });
        elevationRow.addView(elevation,new LinearLayout.LayoutParams(0,-2,1));
        elevationRow.addView(fixHeight,new LinearLayout.LayoutParams(-2,-2));
        root.addView(elevationRow,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER);
        Button undoButton=arButton("↶\nZurück","Rückgängig",()->{if(areaMode){final long generation=areaModeGeneration;surface.queueEvent(()->{if(generation==areaModeGeneration&&areaMode&&!draftBlocked&&!pointDecisionPending&&!controller.measurement().isInterrupted()&&!controller.measurement().areaCorners.isEmpty()){controller.measurement().areaClosed=false;areaRedo.add(controller.measurement().areaCorners.remove(controller.measurement().areaCorners.size()-1));if(controller.measurement().hasObservations())saveDraftIfChanged(controller.measurement());}});}else undo=true;},false);
        captureButton=arButton("+","Punkt setzen",this::requestPointCapture,true);
        captureButton.setTextSize(34);
        installCaptureWheel();

        android.graphics.drawable.GradientDrawable round=new android.graphics.drawable.GradientDrawable();round.setShape(android.graphics.drawable.GradientDrawable.OVAL);round.setColor(0xff102326);round.setStroke(dpAr(2),teal);
        captureButton.setBackground(round);
        Button redoButton=arButton("↷\nWiederholen","Wiederholen",()->{if(areaMode){final long generation=areaModeGeneration;surface.queueEvent(()->{if(generation==areaModeGeneration&&areaMode&&!draftBlocked&&!pointDecisionPending&&!controller.measurement().isInterrupted()&&!areaRedo.isEmpty()){controller.measurement().areaClosed=false;controller.measurement().areaCorners.add(areaRedo.remove(areaRedo.size()-1));saveDraftIfChanged(controller.measurement());}});return;}if(active&&!pointDecisionPending&&!draftBlocked)surface.queueEvent(()->{ArMeasure current=controller.measurement();if(!draftBlocked&&!pointDecisionPending&&!current.isInterrupted()&&current.redo())restoreRouteDimensions(current);});},false);
        bar.addView(undoButton,new LinearLayout.LayoutParams(0,dpAr(58),1));
        LinearLayout.LayoutParams captureParams=new LinearLayout.LayoutParams(dpAr(64),dpAr(64));captureParams.setMargins(dpAr(12),dpAr(4),dpAr(12),dpAr(4));bar.addView(captureButton,captureParams);
        measureInputButton=arButton("✎\nKontrollmaß","Kontrollmaß eingeben",()->contextMeasureInput(),false);
        bar.addView(redoButton,new LinearLayout.LayoutParams(0,dpAr(58),1));
        bar.addView(measureInputButton,new LinearLayout.LayoutParams(0,dpAr(58),1));
        root.addView(bar);
        captureLabel=new TextView(this);captureLabel.setText("Punkt setzen");captureLabel.setGravity(Gravity.CENTER);captureLabel.setTextColor(teal);captureLabel.setTextSize(12);root.addView(captureLabel,new LinearLayout.LayoutParams(-1,dpAr(22)));
        LinearLayout bottom=new LinearLayout(this);bottom.setPadding(dpAr(8),dpAr(3),dpAr(8),dpAr(6));
        Button take=takeMeasurementButton=arButton("Aufmaß übernehmen","Aufmaß übernehmen",()->{if(!draftBlocked)accept=true;else Toast.makeText(this,"Zuerst Registrierung bestätigen.",Toast.LENGTH_SHORT).show();},true);
        areaFinishButton=arButton("Fläche schließen","Fläche schließen",()->finishAreaPreview(),true);
        areaFinishButton.setVisibility(View.GONE);
        bottom.addView(areaFinishButton,new LinearLayout.LayoutParams(-1,dpAr(44)));
        bottom.addView(take,new LinearLayout.LayoutParams(-1,dpAr(44)));root.addView(bottom);
        setContentView(root);
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        // Registration remains accessible from the camera even if startup or permission is delayed.
    }
    private void restoreRouteDimensions(ArMeasure m){
        segmentWidths.clear();segmentWidths.addAll(m.routeWidths);
        segmentDepths.clear();segmentDepths.addAll(m.routeDepths);
        if(!m.points().isEmpty()||Double.isFinite(m.nextRouteWidth))routeWidth=m.nextRouteWidth;
        if(!m.points().isEmpty()||m.nextRouteDepth>0)routeDepth=m.nextRouteDepth;
        if(m.points().isEmpty()){m.nextRouteWidth=routeWidth;m.nextRouteDepth=routeDepth;}
    }
    private void applyPendingSelectedProfile(ArMeasure m){
        android.os.Bundle pending=pendingSelectedProfile;
        if(pending==null)return;
        pendingSelectedProfile=null;
        applySelectedProfile(m,pending);
    }
    private void applySelectedProfile(ArMeasure m,android.os.Bundle incoming){
        String raw=incoming.getString("ar_selected_profile");if(raw==null)return;
        double from=incoming.getDouble("ar_section_from",Double.NaN),to=incoming.getDouble("ar_section_to",Double.NaN);
        int matched=-1;double station=0;
        java.util.List<ArMeasure.Point> points=m.points();
        for(int i=0;i+1<points.size();i++){
            double end=station+points.get(i).horizontalTo(points.get(i+1))*m.scale();
            if(Math.abs(from-station)<=0.005&&Math.abs(to-end)<=0.005){if(matched!=-1){matched=-1;break;}matched=i;}
            station=end;
        }
        if(matched<0||matched>=segmentWidths.size()||matched>=segmentDepths.size()){
            runOnUiThread(()->Toast.makeText(this,"Abschnitt nicht eindeutig zugeordnet – AR-Profil unverändert.",Toast.LENGTH_LONG).show());return;
        }
        try{
            org.json.JSONObject row=new org.json.JSONObject(raw);
            SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
            org.json.JSONArray utilities=new org.json.JSONArray(incoming.getString("ar_profile_utilities","[]")),fill=new org.json.JSONArray(incoming.getString("ar_profile_fill","[]"));
            for(int i=0;i<utilities.length();i++)new ProfileUtility(utilities.getJSONObject(i));
            for(int i=0;i<fill.length();i++)new ProfileFill(fill.getJSONObject(i));
            row.put("width",g.bottomWidth()).put("depth",g.maxDepth()).put("utilities",utilities).put("fill",fill);
            String type=incoming.getString("ar_section_surface","Unbekannt");
            if(!java.util.Arrays.asList("Asphalt","Pflaster","Rasen","Unbekannt").contains(type))type="Unbekannt";
            m.applyProjectSection(matched,row,type,incoming.getDouble("ar_cut_left",0),incoming.getDouble("ar_cut_right",0));
            restoreRouteDimensions(m);
            saveDraftIfChanged(m);
        }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Abschnittsprofil konnte nicht übernommen werden.",Toast.LENGTH_LONG).show());}
    }
    private TextView arMetric(LinearLayout row,String caption,String initial){
        LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER);
        TextView label=new TextView(this);label.setText(caption);label.setTextColor(0xff9aafb0);label.setTextSize(10);label.setGravity(Gravity.CENTER);
        TextView value=new TextView(this);value.setText(initial);value.setTextColor(teal);value.setTextSize(15);value.setGravity(Gravity.CENTER);value.setMaxLines(1);value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(label);col.addView(value,new LinearLayout.LayoutParams(-1,-2));row.addView(col,new LinearLayout.LayoutParams(0,-2,1));return value;
    }
    private static void updateArText(TextView view,String value){if(!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
    private int dpAr(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button arButton(String label,String description,Runnable action,boolean accent){
        Button b=new Button(this);b.setText(label);b.setContentDescription(description);b.setAllCaps(false);b.setTextSize(12);b.setTextColor(accent?teal:0xffeeeeee);b.setGravity(Gravity.CENTER);b.setPadding(dpAr(2),0,dpAr(2),0);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(accent?0xff102326:0xff080b0c);bg.setCornerRadius(dpAr(6));if(accent)bg.setStroke(dpAr(1),teal);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x4432d8ca),bg,null));b.setOnClickListener(v->action.run());return b;
    }
    private void arMenu(String title,String[] names,Runnable... actions){
        new android.app.AlertDialog.Builder(this).setTitle(title).setItems(names,(d,w)->actions[w].run()).setNegativeButton("Schließen",null).show();
    }
    private void routeWidthChoice(boolean start){
        arMenu("Trassenbreite",new String[]{"Breite manuell eingeben","Breite mit AR messen"},()->routeWidthDialog(start),()->{
            if(!active||draftBlocked||pointDecisionPending)return;
            setArWorkMode(false);
            surface.queueEvent(()->{
                if(!active||draftBlocked||pointDecisionPending)return;
                widthFirst=null;widthStep=1;
            });
            Toast.makeText(this,"Linken Grabenrand anvisieren und + drücken.",Toast.LENGTH_LONG).show();
        });
    }
    private void routeWidthDialog(boolean start){
        EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(String.format(Locale.GERMANY,"%.2f",Double.isFinite(routeWidth)?routeWidth:0.40));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Trassenbreite (m)").setMessage("Breite der Trasse für die AR-Darstellung eingeben.").setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{double value=Double.parseDouble(input.getText().toString().replace(',','.'));if(!Double.isFinite(value)||value<=0||value>100)throw new IllegalArgumentException();routeWidth=value;dialog.dismiss();if(start)capture=true;}
            catch(Exception e){input.setError("Gültige Breite zwischen 0 und 100 m eingeben");}
        }));dialog.show();
    }
    private void showRouteAlignment(){
        if(draftBlocked||pointDecisionPending||!controller.spatialReady()||controller.measurement().points().isEmpty()){
            Toast.makeText(this,"Zuerst Trasse wiederfinden.",Toast.LENGTH_SHORT).show();return;
        }
        final ArRegistration previous=controller.routeCorrection();
        final ArMeasure.Point pivot=controller.measurement().points().get(0);
        final double[] values={0,0,0,0};
        if(previous!=null){
            ArMeasure.Point moved=previous.map(pivot);
            values[0]=(moved.x-pivot.x)*100;values[1]=(moved.z-pivot.z)*100;
            values[2]=(moved.y-pivot.y)*100;values[3]=Math.toDegrees(Math.atan2(previous.sin,previous.cos));
        }
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dpAr(12),dpAr(4),dpAr(12),dpAr(4));panel.setBackgroundColor(0xff080b0c);
        String[] names={"X (cm)","Y (cm)","Höhe (cm)","Drehung (°)"};
        int[] limits={200,200,100,180};
        EditText[] fields=new EditText[4];
        Runnable preview=()->controller.setRouteCorrection(ArRegistration.projectCorrection(values[0]/100,values[2]/100,values[1]/100,Math.toRadians(values[3]),pivot.x,pivot.z));
        for(int i=0;i<4;i++){
            final int index=i;
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label=new TextView(this);label.setText(names[i]);label.setTextColor(teal);row.addView(label,new LinearLayout.LayoutParams(dpAr(90),-2));
            android.widget.SeekBar slider=new android.widget.SeekBar(this);slider.setMax(limits[i]*2);
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(teal));
            slider.setProgress((int)Math.max(0,Math.min(limits[i]*2,Math.round(values[i])+limits[i])));
            row.addView(slider,new LinearLayout.LayoutParams(0,-2,1));
            EditText field=new EditText(this);fields[i]=field;field.setSingleLine(true);field.setTextColor(0xffeeeeee);
            field.setInputType( android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            field.setText(String.format(Locale.GERMANY,"%.1f",values[i]));row.addView(field,new LinearLayout.LayoutParams(dpAr(80),-2));panel.addView(row);
            slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(android.widget.SeekBar b){}
                public void onStopTrackingTouch(android.widget.SeekBar b){}
                public void onProgressChanged(android.widget.SeekBar b,int p,boolean user){if(user)field.setText(String.valueOf(p-limits[index]));}
            });
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int c,int f){}
                public void afterTextChanged(android.text.Editable e){}
                public void onTextChanged(CharSequence s,int a,int b,int c){
                    try{double v=Double.parseDouble(s.toString().replace(',','.'));if(!Double.isFinite(v)||Math.abs(v)>limits[index])throw new IllegalArgumentException();values[index]=v;field.setError(null);slider.setProgress((int)Math.round(v)+limits[index]);preview.run();}catch(RuntimeException e){field.setError("Ungültiger Wert");}
                }
            });
        }
        final boolean[] accepted={false};
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Trasse ausrichten").setView(panel).setNegativeButton("Abbrechen",null).setNeutralButton("Zurücksetzen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnDismissListener(d->{if(!accepted[0])controller.setRouteCorrection(previous);});
        dialog.setOnShowListener(d->{
            dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            dialog.getWindow().setGravity(Gravity.BOTTOM);
            dialog.getButton(-3).setOnClickListener(v->{for(EditText field:fields)field.setText("0");});
            dialog.getButton(-1).setOnClickListener(v->{
                for(EditText field:fields)if(field.getError()!=null)return;
                try{
                    if(!draftStore.saveRouteCorrection(values[0]/100,values[2]/100,values[1]/100,Math.toRadians(values[3]),pivot.x,pivot.z))throw new IllegalStateException();
                    preview.run();accepted[0]=true;dialog.dismiss();
                }catch(Exception e){Toast.makeText(this,"Korrektur konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show();}
            });
        });dialog.show();
    }
    private void routeDimensionsDialog(){
        if(draftBlocked||pointDecisionPending)return;
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        EditText breadth=new EditText(this),depth=new EditText(this);
        String[] labels={"Breite (m)","Tiefe (m)"};EditText[] fields={breadth,depth};
        for(int j=0;j<2;j++){TextView label=new TextView(this);label.setText(labels[j]);panel.addView(label);fields[j].setInputType(8194);panel.addView(fields[j]);}
        breadth.setText(String.format(Locale.GERMANY,"%.2f",Double.isFinite(routeWidth)?routeWidth:.40));
        depth.setText(String.format(Locale.GERMANY,"%.2f",routeDepth));
        PipeLayoutView quickPreview=new PipeLayoutView(this);
        panel.addView(quickPreview,0,new LinearLayout.LayoutParams(-1,dpAr(150)));
        quickPreview.setEnabled(false);
        Runnable refreshPreview=()->{try{
            double w=Double.parseDouble(breadth.getText().toString().replace(',','.')),h=Double.parseDouble(depth.getText().toString().replace(',','.'));
            if(w>0&&h>0&&Double.isFinite(w)&&Double.isFinite(h))quickPreview.setLayoutData(java.util.Collections.emptyList(),w,h);
        }catch(RuntimeException ignored){}};
        for(EditText field:fields){
            android.widget.SeekBar slider=new android.widget.SeekBar(this);
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(teal));
            slider.setThumbTintList(android.content.res.ColorStateList.valueOf(teal));
            slider.setMax(299);
            panel.addView(slider,panel.indexOfChild(field)+1,new LinearLayout.LayoutParams(-1,-2));
            field.setSelectAllOnFocus(true);
            Runnable sync=()->{try{double value=Double.parseDouble(field.getText().toString().replace(',','.'));slider.setProgress(Math.max(0,Math.min(299,(int)Math.round(value*100)-1)));}catch(RuntimeException ignored){}refreshPreview.run();};
            slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(android.widget.SeekBar bar){}
                public void onStopTrackingTouch(android.widget.SeekBar bar){}
                public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean user){if(user)field.setText(String.format(Locale.GERMANY,"%.2f",(progress+1)/100.0));}
            });
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence v,int st,int c,int af){}
                public void onTextChanged(CharSequence v,int st,int before,int count){sync.run();}
                public void afterTextChanged(android.text.Editable v){}
            });sync.run();
        }
        android.widget.RadioGroup scope=new android.widget.RadioGroup(this);
        android.widget.RadioButton next=new android.widget.RadioButton(this),all=new android.widget.RadioButton(this);
        next.setId(View.generateViewId());all.setId(View.generateViewId());next.setText("Nächster Abschnitt");all.setText("Gesamte Trasse");next.setTextColor(teal);all.setTextColor(teal);scope.addView(next);scope.addView(all);scope.check(next.getId());panel.addView(scope);
        panel.setBackgroundColor(0xff080b0c);
        for(EditText field:fields){field.setTextColor(0xffeeeeee);field.setSingleLine(true);}
        for(int i=0;i<panel.getChildCount();i++){View child=panel.getChildAt(i);if(child instanceof TextView&&!(child instanceof EditText))((TextView)child).setTextColor(0xffeeeeee);}
        android.app.Dialog dialog=new android.app.Dialog(this);
        LinearLayout sheet=new LinearLayout(this);sheet.setOrientation(LinearLayout.VERTICAL);sheet.setBackgroundColor(0xff080b0c);
        TextView title=new TextView(this);title.setText("Grabenprofil · Schnell einstellen");title.setTextColor(teal);title.setTextSize(16);title.setPadding(dpAr(20),dpAr(10),dpAr(20),dpAr(4));sheet.addView(title);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);sheet.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout buttons=new LinearLayout(this);sheet.addView(buttons);
        buttons.addView(arButton("Abbrechen","Änderungen verwerfen",()->dialog.dismiss(),false),new LinearLayout.LayoutParams(0,dpAr(48),1));
        Button apply=arButton("Übernehmen","Grabenmaße übernehmen",()->{},true);buttons.addView(apply,new LinearLayout.LayoutParams(0,dpAr(48),1));
        dialog.setContentView(sheet);
        apply.setOnClickListener(v->{
            try{double w=Double.parseDouble(breadth.getText().toString().replace(',','.')),h=Double.parseDouble(depth.getText().toString().replace(',','.'));
                if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||w>100||h<0||h>100)throw new IllegalArgumentException();
                boolean whole=scope.getCheckedRadioButtonId()==all.getId();
                surface.queueEvent(()->{ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted())return;routeWidth=w;routeDepth=h;
                    if(whole){segmentWidths.clear();segmentDepths.clear();for(int j=1;j<m.points().size();j++){segmentWidths.add(w);segmentDepths.add(h);}}
                    m.nextRouteWidth=w;m.nextRouteDepth=h;m.routeWidths.clear();m.routeWidths.addAll(segmentWidths);m.routeDepths.clear();m.routeDepths.addAll(segmentDepths);if(m.hasObservations())saveDraftIfChanged(m);
                });dialog.dismiss();
            }catch(IllegalArgumentException ex){depth.setError("Gültige Maße eingeben");}
        });
        dialog.show();
        android.view.Window window=dialog.getWindow();
        if(window!=null){window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setGravity(Gravity.BOTTOM);window.setLayout(-1,Math.min(dpAr(480),(int)(getResources().getDisplayMetrics().heightPixels*.62f)));window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}

    }
    private void contextMeasureInput(){
        if(draftBlocked){beginRegistration();return;}
        if(guidedTrenchStep>=0){showTrenchModeMenu();return;}
        if(activeUtilityId!=null||pendingFitting!=null||coverTarget!=null){utilityDialog();return;}
        arMenu("Maße",new String[]{"Trassenmaße bearbeiten","Breite mit AR messen","Kontrollmaß"},()->routeDimensionsDialog(),()->routeWidthChoice(false),()->controlDialog());
    }
    private volatile boolean showCableLayer=true,showPipeLayer=true,showFittingLayer=true,showDimensionLayer=true;
    private Button tiefbauTab,leitungenTab,objekteTab,flaechenTab;
    private volatile String selectedObjectKind;
    private void selectObjectKind(String kind){
        setArWorkMode(false);
        constructionCaptureStep=0;widthStep=0;widthFirst=null;diameterTarget=null;diameterFirst=null;rectangleSecond=null;
        selectedObjectKind=kind;
        updateWorkTab(tiefbauTab,false);updateWorkTab(leitungenTab,false);updateWorkTab(objekteTab,true);
        if(modePicker!=null)modePicker.setText(kind+" ▾");
        Toast.makeText(this,kind+" anvisieren und + drücken.",Toast.LENGTH_SHORT).show();
    }
    // Resolve the capture mode only after previously queued mode changes.
    private void requestPointCapture(){
        if(!active||pointDecisionPending||alignmentMode||surface==null)return;
        final long generation=areaModeGeneration;
        surface.queueEvent(()->{
            if(!active||pointDecisionPending||alignmentMode||generation!=areaModeGeneration)return;
            if(areaMode&&!draftBlocked){areaCapture=true;return;}
            if(referenceMode&&!draftBlocked){referenceCapture=true;return;}
            if(selectedObjectKind!=null&&!draftBlocked){capture=true;return;}
            if(constructionCaptureStep>0){capture=true;return;}
            if(utilityWorkMode&&activeUtilityId==null&&pendingFitting==null&&coverTarget==null&&!draftBlocked){
                runOnUiThread(()->{
                    if(active&&!isFinishing()&&!pointDecisionPending&&!draftBlocked&&generation==areaModeGeneration)utilityDialog();
                });
                return;
            }
            if(!draftBlocked&&guidedTrenchStep<0&&activeUtilityId==null&&pendingFitting==null
                    &&coverTarget==null&&stakeTarget==null&&widthStep==0&&diameterTarget==null&&!Double.isFinite(routeWidth)){
                runOnUiThread(()->{
                    if(active&&!isFinishing()&&!pointDecisionPending&&!draftBlocked&&generation==areaModeGeneration)routeWidthChoice(true);
                });
            }else capture=true;
        });
    }
    private int captureWheelCategory;
    private void installCaptureWheel(){
        final ArCaptureWheel[] wheel={null};
        final boolean[] held={false},cancelled={false};
        final float[] down={0,0};
        Runnable open=()->{
            if(cancelled[0])return;
            held[0]=true;captureButton.setPressed(false);
            if(draftBlocked||pointDecisionPending||!active)return;
            captureButton.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            wheel[0]=ArCaptureWheel.show(captureButton,new String[]{"Tiefbau","Leitungen","Objekte"},new RadialMenu.Action[][]{
                {new RadialMenu.Action("⌁","Trasse",()->setArWorkMode(false)),
                 new RadialMenu.Action("↔","Breite",()->{setArWorkMode(false);routeWidthChoice(false);}),
                 new RadialMenu.Action("↕","Tiefe",()->{setArWorkMode(false);routeDimensionsDialog();}),
                 new RadialMenu.Action("▱","Fläche",()->startAreaCapture())},
                {new RadialMenu.Action("◎","Leitung wählen",()->{setArWorkMode(true);utilityDialog();}),
                 new RadialMenu.Action("═","Leitung messen",()->setArWorkMode(true)),
                 new RadialMenu.Action("↔","Kontrollmaß",()->contextMeasureInput()),
                 new RadialMenu.Action("▤","Querschnitt",()->chooseArCrossSection())},
                {new RadialMenu.Action("◎","Schacht",()->selectObjectKind("Schacht")),
                 new RadialMenu.Action("⌂","Hausanschluss",()->selectObjectKind("Hausanschluss")),
                 new RadialMenu.Action("⑂","Abzweig",()->selectObjectKind("Abzweig")),
                 new RadialMenu.Action("⊕","Referenzpunkt",()->selectReferenceMode(true))}
            },captureWheelCategory,index->captureWheelCategory=index);
        };
        captureButton.setOnTouchListener((v,event)->{
            if(alignmentMode){
                switch(event.getActionMasked()){
                    case android.view.MotionEvent.ACTION_DOWN:
                        if(alignmentRelease||alignmentCancel){v.setPressed(false);break;}
                        alignmentHeld=true;v.setPressed(true);break;
                    case android.view.MotionEvent.ACTION_UP: alignmentRelease=alignmentHeld&&!alignmentCancel;alignmentHeld=false;v.setPressed(false);break;
                    case android.view.MotionEvent.ACTION_CANCEL: case android.view.MotionEvent.ACTION_POINTER_DOWN: alignmentCancel=true;alignmentHeld=false;alignmentRelease=false;v.setPressed(false);break;
                }return true;
            }
            switch(event.getActionMasked()){
                case android.view.MotionEvent.ACTION_DOWN:
                    if(wheel[0]!=null)wheel[0].finish(null);
                    wheel[0]=null;held[0]=false;cancelled[0]=false;down[0]=event.getX();down[1]=event.getY();
                    v.setPressed(true);v.postDelayed(open,RadialMenu.HOLD_MS);return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    if(wheel[0]!=null)wheel[0].forward(v,event);
                    else if(Math.hypot(event.getX()-down[0],event.getY()-down[1])>android.view.ViewConfiguration.get(this).getScaledTouchSlop()){cancelled[0]=true;v.removeCallbacks(open);v.setPressed(false);}
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    v.removeCallbacks(open);v.setPressed(false);
                    if(wheel[0]!=null){wheel[0].forward(v,event);wheel[0]=null;}
                    else if(!held[0]&&!cancelled[0])v.performClick();
                    return true;
                case android.view.MotionEvent.ACTION_CANCEL:
                case android.view.MotionEvent.ACTION_POINTER_DOWN:
                    cancelled[0]=true;v.removeCallbacks(open);v.setPressed(false);
                    if(wheel[0]!=null){wheel[0].finish(null);wheel[0]=null;}
                    return true;
                default:return true;
            }
        });
    }
    private void showObjectTools(){
        if(!active||draftBlocked||pointDecisionPending)return;
        arMenu("Objekte",new String[]{"Schacht","Hausanschluss","Abzweig","Sonstiges Objekt","Hilfspunkt erfassen","Höhenmessung","Flächenmessung"},
            ()->selectObjectKind("Schacht"),()->selectObjectKind("Hausanschluss"),()->selectObjectKind("Abzweig"),()->selectObjectKind("Objekt"),
            ()->{setArWorkMode(false);helperCapture=true;},
            ()->{setArWorkMode(false);heightDialog();},
            ()->{setArWorkMode(false);areaDialog();});
    }
    private volatile boolean utilityWorkMode;
    private void selectReferenceMode(boolean references){
        if(pointDecisionPending)return;
        if(!draftBlocked)setArWorkMode(false);
        capture=false;
        referenceCapture=false;
        helperCapture=false;
        areaCapture=false;
        areaModeGeneration++;
        areaMode=false;
        refreshAreaActions();
        referenceMode=references;
        if(references)showReferences=true;
        refreshReferenceModeButtons();
        if(markerOverlay!=null)markerOverlay.invalidate();
    }
    private void refreshReferenceModeButtons(){
        updateWorkTab(routeModeButton,!referenceMode&&!areaMode);
        updateWorkTab(referenceModeButton,referenceMode);
        if(referenceModeButton!=null&&referenceMode){
            referenceModeButton.setTextColor(0xffffb74d);
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xff302316);bg.setCornerRadius(dpAr(6));bg.setStroke(dpAr(1),0xffffb74d);
            referenceModeButton.setBackground(bg);
        }
    }
    private void setArWorkMode(boolean utilities){
        if(pointDecisionPending||draftBlocked)return;
        capture=false;referenceCapture=false;helperCapture=false;
        referenceMode=false;
        areaModeGeneration++;
        areaMode=false;areaCapture=false;
        refreshAreaActions();
        refreshReferenceModeButtons();
        selectedObjectKind=null;updateWorkTab(objekteTab,false);updateWorkTab(flaechenTab,false);
        utilityWorkMode=utilities;
        // Incomplete dimensions belong to the previous work mode, not the next + action.
        surface.queueEvent(()->{
            guidedTrenchStep=-1;guidedTrenchPoints.clear();
            widthStep=0;widthFirst=null;constructionCaptureStep=0;
            diameterTarget=null;diameterFirst=null;rectangleSecond=null;
            rectangleMeasurement=false;objectDepthMeasurement=false;depthMeasurementDimensions=null;
        });
        pendingFitting=null;coverTarget=null;stakeTarget=null;
        if(!utilities)activeUtilityId=null;
        updateWorkTab(tiefbauTab,!utilities);updateWorkTab(leitungenTab,utilities);
        if(modePicker!=null)modePicker.setText(utilities?"Leitung wählen ▾":"Grabenmaße ▾");
    }
    private void updateWorkTab(Button button,boolean selected){
        if(button==null)return;
        button.setTextColor(selected?teal:0xffaaaaaa);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(selected?0xff123536:0xff080b0c);bg.setCornerRadius(dpAr(6));
        bg.setStroke(dpAr(1),selected?teal:0xff303636);button.setBackground(bg);
        button.setSelected(selected);
    }
    private void showArLayers(){
        String[] labels={"Graben / Trasse","Kabel","Rohre","Verbindungen","Maße","Grabenverfüllung","Oberflächen / Oberbau","Bauzustand anzeigen","Nachschnitt Asphalt","Pflastermehrbreite","Flächen"};
        boolean[] checked={showRoutePoints,showCableLayer,showPipeLayer,showFittingLayer,showDimensionLayer,showFillLayer,showSurfaceLayer,showConstructionState,showCutLayer,showPavingLayer,showAreaLayer};
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),dpAr(8));
        for(int i=0;i<labels.length;i++){
            final int index=i;
            android.widget.CheckBox box=new android.widget.CheckBox(this);box.setText(labels[i]);box.setChecked(checked[i]);box.setOnCheckedChangeListener((v,value)->checked[index]=value);panel.addView(box);
        }
        TextView opacityLabel=new TextView(this);opacityLabel.setText("Deckkraft Verfüllung: "+fillOpacity+" %");panel.addView(opacityLabel);
        android.widget.SeekBar opacity=new android.widget.SeekBar(this);opacity.setMax(90);opacity.setProgress(fillOpacity-10);panel.addView(opacity);
        opacity.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean user){opacityLabel.setText("Deckkraft Verfüllung: "+(progress+10)+" %");}
            public void onStartTrackingTouch(android.widget.SeekBar bar){}
            public void onStopTrackingTouch(android.widget.SeekBar bar){}
        });
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        new android.app.AlertDialog.Builder(this).setTitle("Ebenen").setView(scroll)
            .setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(dialog,which)->{
                showRoutePoints=checked[0];showCableLayer=checked[1];showPipeLayer=checked[2];showFittingLayer=checked[3];showDimensionLayer=checked[4];showFillLayer=checked[5];showSurfaceLayer=checked[6];showConstructionState=checked[7];showCutLayer=checked[8];showPavingLayer=checked[9];showAreaLayer=checked[10];fillOpacity=opacity.getProgress()+10;markerOverlay.invalidate();
            }).show();
    }
    private void showModePicker(){
        String[] titles={"Trasse","Grabenprofil","Leitungen","Höhe","Fläche","Referenzpunkte","Absteckung"};
        String[] details={"Länge und Verlauf aufnehmen","Breite und Tiefe messen","Rohre und Kabel aufnehmen","Höhenunterschied bestimmen","Fläche aus Messpunkten berechnen","Aufmaß sichern und fortsetzen","Gespeicherte Punkte wiederfinden"};
        String[] symbols={"↗","⊔","═","↕","□","◎","⊕"};
        Runnable[] actions={
            ()->setArWorkMode(false),
            ()->{setArWorkMode(false);showTrenchModeMenu();},()->{setArWorkMode(true);utilityDialog();},()->{setArWorkMode(false);heightDialog();},()->startAreaCapture(),()->selectReferenceMode(true),()->{setArWorkMode(false);chooseStakeTarget();}
        };
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);rows.setPadding(dpAr(12),dpAr(6),dpAr(12),dpAr(6));rows.setBackgroundColor(0xff080b0c);scroll.addView(rows);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Was möchten Sie messen?").setView(scroll).setNegativeButton("Schließen",null).create();
        for(int i=0;i<titles.length;i++){
            final int index=i;
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dpAr(8),dpAr(8),dpAr(8),dpAr(8));row.setMinimumHeight(dpAr(60));
            TextView symbol=new TextView(this);symbol.setText(symbols[i]);symbol.setTextColor(teal);symbol.setTextSize(25);symbol.setGravity(Gravity.CENTER);row.addView(symbol,new LinearLayout.LayoutParams(dpAr(44),dpAr(44)));
            LinearLayout labels=new LinearLayout(this);labels.setOrientation(LinearLayout.VERTICAL);
            TextView title=new TextView(this);title.setText(titles[i]);title.setTextColor(0xffeeeeee);title.setTextSize(16);labels.addView(title);
            TextView detail=new TextView(this);detail.setText(details[i]);detail.setTextColor(0xffa4b3b3);detail.setTextSize(12);labels.addView(detail);
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            TextView arrow=new TextView(this);arrow.setText("›");arrow.setTextColor(teal);arrow.setTextSize(24);row.addView(arrow);
            row.setContentDescription(titles[i]+". "+details[i]);row.setOnClickListener(v->{dialog.dismiss();actions[index].run();});rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
            android.view.View line=new android.view.View(this);line.setBackgroundColor(0xff263838);rows.addView(line,new LinearLayout.LayoutParams(-1,dpAr(1)));
        }
        dialog.show();
    }
    private void showToolPicker(){
        arMenu("Weitere Werkzeuge",new String[]{"Aufmaß-Werkzeuge","Referenz und Hilfspunkte","Bestand und Archiv","Wiederholen","Einstellungen und Fortsetzen"},
            ()->showArMeasurement(),()->showArReferences(),()->showArInventory(),
            ()->{if(active&&!pointDecisionPending&&!draftBlocked)surface.queueEvent(()->{ArMeasure current=controller.measurement();if(!draftBlocked&&!pointDecisionPending&&!current.isInterrupted()&&current.redo())restoreRouteDimensions(current);});},()->showArMore());
    }
    private void showRoutePointList(){
        if(!active)return;
        final boolean listArea=areaMode&&!draftBlocked;
        surface.queueEvent(()->{
            try{
                ArMeasure m=draftBlocked?draftStore.load():controller.measurement();
                if(m==null)return;
                java.util.List<ArMeasure.Point> points=listArea?m.areaCorners:m.points();
                StringBuilder rows=new StringBuilder();
                for(int i=0;i<points.size();i++){
                    rows.append(listArea?"F"+(i+1):m.name(points.get(i),"P"+(i+1)));
                    if(i>0)rows.append(String.format(Locale.GERMANY,"   ·   %.2f m",points.get(i-1).horizontalTo(points.get(i))*m.scale()));
                    rows.append("\n");
                }
                String report=rows.length()==0?(listArea?"Noch keine Eckpunkte. Mit + einen Eckpunkt setzen.":"Noch keine Trassenpunkte. Mit + einen Punkt setzen."):rows.toString();
                runOnUiThread(()->{if(active&&!isFinishing())new android.app.AlertDialog.Builder(this).setTitle(listArea?"Flächen-Eckpunkte":"Trassenpunkte").setMessage(report).setPositiveButton("Schließen",null).show();});
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Punkteliste nicht verfügbar.",Toast.LENGTH_SHORT).show());}
        });
    }
    private void showArMeasurement(){
        arMenu("Aufmaß",new String[]{"Trassenmodus","Höhenmessung","Flächenmessung","Grabenvermessung","Aushubvolumen","Kontrollmaß"},
            ()->{if(!draftBlocked&&!pointDecisionPending){setArWorkMode(false);Toast.makeText(this,"Trassenmodus aktiv",Toast.LENGTH_SHORT).show();}},
            ()->heightDialog(),()->areaDialog(),()->showTrenchModeMenu(),()->trenchVolumeDialog(),()->controlDialog());
    }
    private void showArReferences(){
        if(!cloudEnabled()){
            arMenu("Referenz",new String[]{"Manuell ausrichten","Referenzpunkte","Hilfspunkt setzen","Hilfspunkte ein-/ausblenden","Marker scannen"},()->beginRegistration(),()->showReferenceList(),()->helperCapture=true,()->{showHelpers=!showHelpers;markerOverlay.invalidate();},()->beginRegistration(true));return;
        }
        arMenu("Referenz",new String[]{"Fortsetzen","Referenzpunkte","Hilfspunkt setzen","Hilfspunkte ein-/ausblenden","Alle Hilfspunkte löschen","Marker scannen","Automatische AR-Positionssicherung"},
            ()->beginRegistration(),()->showReferenceList(),()->helperCapture=true,()->{showHelpers=!showHelpers;markerOverlay.invalidate();},
            ()->new android.app.AlertDialog.Builder(this).setTitle("Hilfspunkte löschen?").setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(d,w)->{if(active&&!draftBlocked)surface.queueEvent(()->controller.measurement().clearHelpers());}).show(),()->beginRegistration(true),()->confirmCloudHosting());
    }
    private final ArPausedAnchorRecovery pausedAnchorRecovery=new ArPausedAnchorRecovery();
    private boolean cloudRestoreAttempted;
    private static final long CLOUD_RESTORE_BUDGET_MS=90000L;
    private long cloudResolveDeadline;
    private long cloudResolveTicket;
    private long nextCloudRestoreAttempt;
    private int cloudRestoreFailures;
    private long nextCloudNetworkCheck;
    private boolean cloudNetworkAvailable;
    private void refreshCloudNetwork(long now){
        if(now>=nextCloudNetworkCheck){
            nextCloudNetworkCheck=now+1000L;
            try{
                android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
                android.net.NetworkCapabilities caps=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork());
                boolean online=caps!=null&&caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if(online&&!cloudNetworkAvailable){nextCloudRestoreAttempt=0;cloudRestoreFailures=0;if(!cloudSavePending)nextCloudHostAttempt=0;}
                cloudNetworkAvailable=online;
            }catch(RuntimeException e){cloudNetworkAvailable=true;}
        }
    }
    private LocalReferenceAsyncCapture visualCaptureWorker;
    private volatile String visualMapScope=ArReferenceMapScope.ORIGINAL;
    private String visualMapKey(){return ArReferenceMapScope.key(sessionProject,visualMapScope);}
    /** GL thread only. A manual registration starts a new independent map.
     * Workers keep their old namespace until closed; no new frame can enter it. */
    private ArReconciliationPreview originalBaseline;
    private void reloadOriginalBaseline(){
        originalBaseline=null;
        try{ArMeasure baseline=draftStore.loadVisualOriginalBaseline();if(baseline!=null)originalBaseline=ArReconciliationPreview.from(baseline);}
        catch(Exception e){android.util.Log.w("Feldaufmass","Original baseline unavailable",e);}
    }
    private boolean startIsolatedVisualMap() throws org.json.JSONException {
        String next=ArReferenceMapScope.manual(java.util.UUID.randomUUID());
        if(!draftStore.beginManualVisualMap(next,savedForRegistration))return false;
        reloadOriginalBaseline();
        invalidateVisualSearch();cancelVisualMonitor();cancelOriginalMapCheck();
        if(visualSearch!=null){visualSearch.close();visualSearch=null;}
        if(visualMonitor!=null){visualMonitor.close();visualMonitor=null;}
        if(visualCaptureWorker!=null){visualCaptureWorker.invalidateCapture();visualCaptureWorker.close();visualCaptureWorker=null;}
        visualMapScope=next;
        recoveryPhotoPriority.clear();
        visualLocalCoverage=null;visualCoverageAssessedAt=-1;visualHistoricalRecoveryPriority=0;visualCoverageReport="Spatial AI · Lokale Abdeckung: noch keine Prüfung";
        visualReferenceSaved=false;visualSavedLandmarks=-1;visualSavedQuality="unzureichend";visualChainWarning="";
        visualQualityCell=null;visualQualityPosition=null;visualSamplePosition=null;visualSlowCaptureUntil=0;visualCaptureNext=0;
        visualReportUntil=0;visualSurfaceFallback=false;clearVisualCaptureHint();
        pausedCaptureTransform=null;pausedCaptureDeadline=0;pausedCaptureGeneration=-1;
        return true;
    }
    private LocalReferenceAsyncRecovery originalMapCheck;
    private final ArCrossMapEvidence originalMapEvidence=new ArCrossMapEvidence();
    private Pose originalMapExpected;
    private Object originalMapAnchor;
    private long originalMapTimestamp=-1,originalMapNext;
    private volatile String originalMapDiagnostic="";
    private void cancelOriginalMapCheck(){
        if(originalMapCheck!=null){originalMapCheck.close();originalMapCheck=null;}
        originalMapExpected=null;originalMapAnchor=null;originalMapTimestamp=-1;
        originalMapNext=0;originalMapDiagnostic="";originalMapEvidence.reset();
    }
    /** Read-only cross-map observation. Never apply a pose or write either map.
     * Both poses refer to the same captured ARCore frame, not today's world origin. */
    private void updateOriginalMapCheck(Frame frame,long now){
        if(!active||draftBlocked||cloudEnabled()||cloudProbePending||visualInitFailed
                ||!ArReferenceMapScope.provisional(visualMapScope)||!controller.spatialReady()
                ||alignmentMode||pointDecisionPending||visualMemoryPressure.recentPressure(now)
                ||!frameLoadDiagnostics.allowOptionalWork()
                ||controller.visualBackgroundCorrectionNeeded()||controller.visualLocalAnchorCheckAdvised()
                ||!visualLoad.allowBackgroundCheck(visualRenderFps)){
            cancelOriginalMapCheck();return;
        }
        try{
            if(originalMapCheck!=null&&originalMapTimestamp>=0){
                LocalReferenceAsyncRecovery.Result r=originalMapCheck.poll(registrationGeneration);
                if(r!=null){
                    Pose expected=originalMapExpected;Object anchor=originalMapAnchor;long timestamp=originalMapTimestamp;
                    originalMapExpected=null;originalMapAnchor=null;originalMapTimestamp=-1;
                    if(r.error==null&&r.estimate!=null&&expected!=null&&anchor!=null
                            &&anchor==controller.visualBackgroundAnchorIdentity()&&r.timestamp==timestamp
                            &&LocalReferenceStability.resultFresh(r.timestamp,frame.getTimestamp())
                            &&LocalReferenceRouteMath.requiredFrames(r.estimate.inliers,r.estimate.matches)>0){
                        Pose independent=LocalReferenceRecovery.projectToWorld(r.camera,r.estimate);
                        if(independent!=null){
                            Pose relative=ArVisualCorrectionGate.relative(expected,independent);
                            ArWorkspacePoseGate.Geometry geometry=new ArWorkspacePoseGate.Geometry();
                            controller.measurement().forEachSpatialPoint(p->geometry.add(p.x,p.y,p.z));
                            float[] cameraInProject=expected.inverse().compose(r.camera).getTranslation();
                            Pose relation=originalMapEvidence.observe(r.timestamp,frame.getTimestamp(),
                                registrationGeneration,anchor,relative,r.estimate.inliers,r.estimate.matches,geometry,cameraInProject);
                            double delta=geometry.displacement(Pose.makeTranslation(0,0,0),relation==null?relative:relation);
                            if(Double.isFinite(delta)){
                                if(relation!=null){
                                    originalMapDiagnostic=String.format(Locale.GERMANY,
                                        "Alte Referenz: visuell mehrfach bestätigt · max. Lageunterschied %.1f cm · Streuung %.1f cm · keine Korrektur",delta*100,originalMapEvidence.spreadCm());
                                    if(originalBaseline==null)originalMapDiagnostic+=" · Originalbestand unbekannt – kein Zusammenführen";
                                    else{
                                        ArReconciliationPreview.Result preview=originalBaseline.inspect(controller.measurement(),relation.inverse());
                                        originalMapDiagnostic+=String.format(Locale.GERMANY,
                                            " · Bestand %d · Neu %d · Geändert %d · Entfernt %d · Übergänge %d (max. Längenänderung %.1f cm) · unklare Kanten %d · Neupunkte max. %.1f cm",
                                            preview.unchanged,preview.added,preview.edited,preview.removed,preview.seams,100*preview.maxSeamLengthChange,preview.ambiguousSeams,100*preview.maxNewShift);
                                        double routeMetres=controller.measurement().horizontalLength();
                                        ArReconciliationPolicy.Decision decision=ArReconciliationPolicy.assess(
                                            preview,routeMetres,originalMapEvidence.spreadCm()/100,delta);
                                        originalMapDiagnostic+=String.format(Locale.GERMANY,
                                            " · AR-Assistent: %s · Zieltoleranz %.1f cm (keine Freigabe)",
                                            decision.label,100*ArReconciliationPolicy.tolerance(routeMetres));
                                        try{
                                            if(!draftSaveFailed&&draftStore.saveVisualRelation(visualMapScope,controller.measurement(),
                                                    relation.inverse(),originalMapEvidence.spreadCm()/100,delta,decision))
                                                originalMapDiagnostic+=" · Vergleich lokal gespeichert";
                                        }catch(Exception e){android.util.Log.w("Feldaufmass","Historical comparison not saved",e);}
                                    }
                                }
                                else if(originalMapEvidence.awaitingParallax())
                                    originalMapDiagnostic="Alte Referenz: weiterer Blickwinkel erforderlich · keine Korrektur";
                                else originalMapDiagnostic=String.format(Locale.GERMANY,
                                    "Alte Referenz: Kandidat %d/%d · Lageunterschied bis %.1f cm · nicht bestätigt",
                                    originalMapEvidence.count(),Math.max(3,originalMapEvidence.requiredCount()),delta*100);
                            }else{originalMapEvidence.reset();originalMapDiagnostic="Alte Referenz: Geometrie ungültig";}
                        }else{originalMapEvidence.reset();originalMapDiagnostic="Alte Referenz: keine gültige Pose";}
                    }else{originalMapEvidence.reset();originalMapDiagnostic="Alte Referenz: kein bestätigter Vergleich";}
                }else if(originalMapCheck.available()){
                    originalMapExpected=null;originalMapAnchor=null;originalMapTimestamp=-1;
                    originalMapEvidence.reset();originalMapDiagnostic="Alte Referenz: Vergleich verworfen";
                }
            }
            if(now<originalMapNext||originalMapTimestamp>=0
                    ||(visualCaptureWorker!=null&&visualCaptureWorker.busy())
                    ||(visualMonitor!=null&&visualMonitor.busy())
                    ||(visualSearch!=null&&visualSearch.busy()))return;
            originalMapNext=now+(originalMapEvidence.count()>0?2500:8000);
            if(originalMapCheck==null){
                if(!draftStore.hasOriginalVisualMapHistory())return;
                String originalKey=ArReferenceMapScope.key(sessionProject,ArReferenceMapScope.ORIGINAL);
                if(!new LocalReferenceStore(this,originalKey).exists())return;
                if(!org.opencv.android.OpenCVLoader.initLocal())return;
                originalMapCheck=new LocalReferenceAsyncRecovery(this,originalKey,new LocalReferencePerformance(),false);
            }
            if(!originalMapCheck.available())return;
            Pose worldToProject=controller.localReferenceCaptureTransform();
            Object anchor=controller.visualBackgroundAnchorIdentity();
            if(worldToProject==null||anchor==null)return;
            LocalReferenceFeatures.ImageData image=LocalReferenceFeatures.snapshot(frame);
            if(originalMapCheck.submit(image,frame.getCamera().getPose(),frame.getTimestamp(),registrationGeneration)){
                originalMapExpected=worldToProject.inverse();originalMapAnchor=anchor;originalMapTimestamp=frame.getTimestamp();
            }
        }catch(Exception e){
            cancelOriginalMapCheck();originalMapNext=now+8000;
            originalMapDiagnostic="Alte Referenz: Vergleich nicht verfügbar";
        }
    }
    private boolean originalMapBusy(){return originalMapCheck!=null&&originalMapCheck.busy();}
    private boolean visualSurfaceFallback,visualCaptureTracking;
    private int visualCaptureGeneration=-1;
    private Pose pausedCaptureTransform;
    private int pausedCaptureGeneration=-1;
    private long pausedCaptureDeadline;
    private volatile double visualRenderFps=30;
    private volatile long arAiFpsSampleAt;
    private final LocalReferenceLoadPolicy visualLoad=new LocalReferenceLoadPolicy();
    private final LocalReferencePerformance visualPerformance=new LocalReferencePerformance();
    private android.os.PowerManager visualPower;
    private long visualPowerNext;
    private final ArMemoryPressure visualMemoryPressure=new ArMemoryPressure();
    private final ArFrameLoadDiagnostics frameLoadDiagnostics=new ArFrameLoadDiagnostics();
    private int observedThermal=-1;
    private boolean observedSaver;
    private void refreshVisualPower(long now){
        if(now<visualPowerNext)return;
        visualPowerNext=now+2000;
        if(visualPower==null)visualPower=(android.os.PowerManager)getSystemService(POWER_SERVICE);
        Runtime runtime=Runtime.getRuntime();
        long used=runtime.totalMemory()-runtime.freeMemory(),limit=runtime.maxMemory(),nativeBytes=android.os.Debug.getNativeHeapAllocatedSize();
        visualPerformance.memory(used,limit,nativeBytes);
        if(visualMemoryPressure.observe(now,used,limit,nativeBytes)){
            if(visualSearch!=null)visualSearch.requestMemoryTrim();
            if(visualMonitor!=null)visualMonitor.requestMemoryTrim();
            if(originalMapCheck!=null)originalMapCheck.requestMemoryTrim();
            if(visualCaptureWorker!=null)visualCaptureWorker.requestMemoryTrim();
        }
        if(visualPower==null)return;
        try{
            int severity=android.os.Build.VERSION.SDK_INT>=29?visualPower.getCurrentThermalStatus():-1;
            boolean saver=visualPower.isPowerSaveMode();
            observedThermal=severity;observedSaver=saver;
            visualLoad.update(severity,saver,now);
            visualPerformance.power(severity,saver);
        }catch(RuntimeException unavailable){
            observedThermal=-1;observedSaver=false;
            // Missing thermal information must not be interpreted as cooling.
        }
    }
    private long visualCaptureInterval(){return visualLoad.captureInterval(visualRenderFps);}
    private long visualRecoveryInterval(long elapsed){return visualLoad.recoveryInterval(visualRenderFps,elapsed);}
    private LocalReferenceAsyncRecovery visualSearch,visualMonitor;
    private Pose monitorWorkspace;
    private Object monitorAnchorIdentity;
    private final ArVisualCorrectionGate monitorGate=new ArVisualCorrectionGate();
    private final ArTrackingRisk trackingRisk=new ArTrackingRisk();
    private long nextSpatialDiagnosticFlush;
    private volatile String trackingRiskReport="Spatial AI · Tracking-Risiko: noch keine Prüfung";
    private boolean monitorUrgent;
    private int monitorCorrections,traceAnchorNumber;
    private Object lastTraceAnchor;
    private final ArWorkspacePoseGate.Geometry monitorGeometry=new ArWorkspacePoseGate.Geometry();
    private long monitorNext,monitorTimestamp=-1;
    private int monitorChecks,monitorAccepted,monitorWarnings;
    private volatile String monitorDiagnostic="OpenCV · Hintergrundkontrolle: noch keine Prüfung";
    private void cancelVisualMonitor(){
        if(monitorTimestamp>=0&&visualMonitor!=null)visualMonitor.invalidate();
        monitorTimestamp=-1;monitorWorkspace=null;monitorAnchorIdentity=null;monitorGate.reset();monitorUrgent=false;
        if(visualMonitor!=null)visualMonitor.discardCompleted();
    }
    private void updateVisualMonitor(Frame frame,long now){
        if(!active||draftBlocked||cloudEnabled()||cloudProbePending||visualInitFailed
                ||pointDecisionPending||alignmentOrigin!=null||!controller.visualBackgroundCheckAvailable()
                ||!visualLoad.allowBackgroundCheck(visualRenderFps)||visualSavedLandmarks==0||originalMapBusy()){
            cancelVisualMonitor();return;
        }
        boolean correctionNeeded=controller.visualBackgroundCorrectionNeeded();
        boolean urgent=correctionNeeded||controller.visualLocalAnchorCheckAdvised();
        // An early warning only advances an optional independent check. All
        // existing resource, freshness and correction gates remain unchanged.
        boolean riskCheck=trackingRisk.checkSoon();
        if(riskCheck)monitorNext=Math.min(monitorNext,now+1500);
        if(urgent&&!monitorUrgent)monitorNext=now;
        monitorUrgent=urgent;
        try{
            if(visualMonitor!=null&&monitorTimestamp>=0){
                LocalReferenceAsyncRecovery.Result result=visualMonitor.poll(registrationGeneration);
                if(result!=null){
                    Pose expected=monitorWorkspace;long captured=monitorTimestamp;Object identity=monitorAnchorIdentity;
                    monitorTimestamp=-1;monitorWorkspace=null;monitorAnchorIdentity=null;
                    if(result.timestamp==captured&&expected!=null&&result.error==null&&identity==controller.visualBackgroundAnchorIdentity()&&
                            frame.getTimestamp()>=captured&&frame.getTimestamp()-captured<=500_000_000L){
                        monitorChecks++;
                        Pose independent=result.estimate==null?null:LocalReferenceRecovery.projectToWorld(result.camera,result.estimate);
                        if(visualSearch!=null&&visualSearch.recordingWorkspace()){
                            if(identity!=lastTraceAnchor){lastTraceAnchor=identity;traceAnchorNumber++;}
                            visualSearch.recordWorkspace(result,traceAnchorNumber,expected,independent,monitorGeometry.replayPoints());
                        }
                        if(independent!=null){
                            // Both transforms belong to the same captured ARCore frame.
                            // This comparison is unaffected by a common world rebase.
                            Pose relative=ArVisualCorrectionGate.relative(expected,independent);
                            double discrepancy=monitorGeometry.displacement(Pose.makeTranslation(0,0,0),relative);
                            Pose verified=monitorGate.accept(captured,relative,result.estimate.inliers,result.estimate.matches,
                                monitorGeometry,result.mapRevision,result.generation,identity);
                            if(verified!=null&&correctionNeeded&&controller.applyBackgroundVisualCorrection(verified,identity)){
                                monitorCorrections++;monitorGate.reset();pausedAnchorRecovery.reset();
                                recoveryPhotoPriority.clear();
                                if(visualCaptureWorker!=null)visualCaptureWorker.invalidateCapture();
                                clearVisualCaptureHint();visualSamplePosition=null;visualSlowCaptureUntil=0;
                                capture=helperCapture=referenceCapture=false;
                            }
                            trackingRisk.checked(now,identity,discrepancy);
                            if(Double.isFinite(discrepancy)){
                                monitorAccepted++;if(discrepancy>ArWorkspacePoseGate.WORKING_M)monitorWarnings++;
                                monitorDiagnostic=String.format(java.util.Locale.GERMANY,
                                    "OpenCV · Hintergrundkontrolle: %d/%d Posen · zuletzt %.2f cm · >%d cm: %d · Serie %d · Korrekturen %d",
                                    monitorAccepted,monitorChecks,100*discrepancy,ArAccuracyProfile.ACTIVE.centimetres,monitorWarnings,monitorGate.count(),monitorCorrections);
                            }
                        }else{
                            trackingRisk.checked(now,identity,Double.NaN);
                            monitorGate.reset();
                            monitorDiagnostic=String.format(java.util.Locale.GERMANY,
                                "OpenCV · Hintergrundkontrolle: %d/%d Posen · zuletzt keine unabhängige Position · >%d cm: %d · Korrekturen %d",
                                monitorAccepted,monitorChecks,ArAccuracyProfile.ACTIVE.centimetres,monitorWarnings,monitorCorrections);
                        }
                    }else monitorGate.reset();
                }else if(visualMonitor.available()){monitorTimestamp=-1;monitorWorkspace=null;monitorAnchorIdentity=null;monitorGate.reset();}
            }
            if(now<monitorNext||monitorTimestamp>=0||(visualSearch!=null&&visualSearch.busy())
                    ||(visualCaptureWorker!=null&&visualCaptureWorker.busy()))return;
            if(visualMonitor==null){
                if(!org.opencv.android.OpenCVLoader.initLocal())return;
                visualMonitor=new LocalReferenceAsyncRecovery(this,visualMapKey(),new LocalReferencePerformance(),false);
            }
            if(!visualMonitor.available())return;
            Pose rawWorkspace=controller.visualBackgroundRawTransform();
            Object identity=controller.visualBackgroundAnchorIdentity();
            if(rawWorkspace==null||identity==null)return;
            monitorGeometry.reset();
            ArRegistration correction=controller.routeCorrection();
            controller.measurement().forEachSpatialPoint(p->{
                monitorGeometry.add(p.x,p.y,p.z);
                if(correction!=null){ArMeasure.Point shifted=correction.map(p);monitorGeometry.add(shifted.x,shifted.y,shifted.z);}
            });
            if(!monitorGeometry.available())return;
            monitorNext=now+(urgent?500:visualLoad.backgroundCheckInterval(riskCheck));
            LocalReferenceFeatures.ImageData image=LocalReferenceFeatures.snapshot(frame);
            if(visualMonitor.submit(image,frame.getCamera().getPose(),frame.getTimestamp(),registrationGeneration)){
                monitorWorkspace=rawWorkspace;monitorAnchorIdentity=identity;monitorTimestamp=frame.getTimestamp();
            }
        }catch(Exception e){
            cancelVisualMonitor();monitorNext=now+5000;
            android.util.Log.w("Feldaufmass","Background visual control skipped",e);
        }
    }
    private boolean visualSearching;
    private final LocalReferenceCameraGuide visualCameraGuide=new LocalReferenceCameraGuide();
    private String visualGuideText="Kamera langsam schwenken – feste Umgebung suchen";
    private long visualGuideFrameTime=-1,visualGuideFastUntil;
    private float[] visualGuideQuaternion;
    private long visualGuideAnalysedTime=-1;
    private double visualGuideAnalysedHeading=Double.NaN;
    private float[] visualGuideAnalysedPosition;
    private boolean visualGuideUsingAnchor;
    private volatile LocalReferenceCameraGuide.Cue visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;
    private long visualStableRevision=-1;
    private void invalidateVisualSearch(){
        visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;
        if(visualSearching){
            visualPerformance.spatial.resetSequence();
            visualSearching=false;visualStability.reset();visualStableRevision=-1;
            visualCameraGuide.reset();visualGuideFrameTime=-1;visualGuideQuaternion=null;visualGuideFastUntil=0;
            visualGuideAnalysedTime=-1;visualGuideAnalysedHeading=Double.NaN;visualGuideAnalysedPosition=null;visualGuideUsingAnchor=false;
            visualGuideText="Kamera langsam schwenken – feste Umgebung suchen";
            if(visualSearch!=null)visualSearch.invalidate();
        }
        if(visualSearch!=null)visualSearch.discardCompleted();
    }
    private String visualRecoveryTrigger="AR-Start / gespeicherter Entwurf";
    private final LocalReferenceStability visualStability=new LocalReferenceStability();
    private long visualNextAttempt,visualSearchStarted;
    private int visualGeneration=-1;
    private boolean visualInitFailed;
    private long visualCaptureNext,visualReportUntil,visualSlowCaptureUntil;
    private Pose visualSamplePosition;
    private String visualQualityCell;
    private float[] visualQualityPosition;
    private String visualReport="";
    private volatile String visualConfirmationDiagnostic="OpenCV · Positionsbestätigung: keine Versuche";
    private volatile String lastVisualRegistrationDiagnostic="OpenCV · Wiederherstellung: keine bestätigte Position in dieser Sitzung";
    // Capture advice is transient and independent of persisted reference quality.
    private String visualCaptureHint="";
    private long visualCaptureHintUntil;
    private void clearVisualCaptureHint(){visualCaptureHint="";visualCaptureHintUntil=0;}
    private void updateVisualCaptureHint(String diagnostic,long now){
        String hint=LocalReferenceCameraGuide.captureHint(diagnostic,"gut".equals(visualSavedQuality));
        if(!hint.isEmpty()){visualCaptureHint=hint;visualCaptureHintUntil=now+3500;}
    }
    private boolean visualReferenceSaved;
    private int visualSavedLandmarks=-1;
    private String visualSavedQuality="unzureichend",visualChainWarning="";
    private ArLocalCoverage visualLocalCoverage;
    private final ArRecoveryPhotoPriority recoveryPhotoPriority=new ArRecoveryPhotoPriority();
    private long visualCoverageAssessedAt=-1;
    private int visualHistoricalRecoveryPriority;
    private volatile String visualCoverageReport="Spatial AI · Lokale Abdeckung: noch keine Prüfung";
    private String visualChainSuffix(){return visualChainWarning.isEmpty()?"":" · "+visualChainWarning;}
    private void applyVisualCaptureStats(LocalReferenceAsyncCapture.Result result){
        LocalReferenceRecovery.ReferenceStats stats=result.stats;
        if(stats==null||result.position==null)return;
        visualSavedLandmarks=stats.landmarks;visualSavedQuality=stats.quality;
        visualLocalCoverage=stats.coverage;
        visualHistoricalRecoveryPriority=stats.recoveryPriority;
        visualCoverageAssessedAt=android.os.SystemClock.elapsedRealtime();
        visualCoverageReport=stats.coverage==null?"Spatial AI · Lokale Abdeckung: unbekannt":stats.coverage.report();
        if(stats.recoveryPriority>0)visualCoverageReport+=" · Schwierige Wiederherstellungen: Priorität "+stats.recoveryPriority+"/6";
        if(stats.recurringDeficit){
            visualCoverageReport+=" · Gespeicherter Mangel erneut bestätigt";
            visualPerformance.spatial.record(ArSpatialDiagnostics.Event.COVERAGE_DEFICIT_RECURRING);
            // Historical recurrence is diagnostic only. The live local
            // assessment below scopes extra acquisition to the current cell.
        }
        visualQualityPosition=result.position.getTranslation();
        if(!"gut".equals(stats.quality))visualSlowCaptureUntil=0;
        visualChainWarning=stats.chainWarning;
        visualReferenceSaved=stats.landmarks>0;
        visualQualityCell=LocalReferenceSelection.cell(new org.opencv.core.Point3(
            result.position.tx(),result.position.ty(),result.position.tz()),4);
    }
    private void updateVisualCapture(Frame frame,long now){
        if(!active||draftBlocked||visualInitFailed||!controller.measurement().hasObservations()||now<visualCaptureNext)return;
        boolean resourcesPermit=visualLoad.allowReferenceReinforcement(visualRenderFps)
                &&frameLoadDiagnostics.allowOptionalWork()
                &&!visualMemoryPressure.recentPressure(now)
                &&!controller.visualBackgroundCorrectionNeeded()&&!controller.visualLocalAnchorCheckAdvised()
                &&!pointDecisionPending&&alignmentOrigin==null;
        if(originalMapBusy()||(visualSearch!=null&&visualSearch.busy())||(visualMonitor!=null&&visualMonitor.busy()))return;
        visualCaptureNext=now+visualCaptureInterval();
        Pose transform=controller.localReferenceCaptureTransform();
        if(transform==null)return;
        try{
            if(visualCaptureWorker==null){
                if(visualLoad.paused())return;
                if(!org.opencv.android.OpenCVLoader.initLocal()){visualInitFailed=true;return;}
                visualCaptureWorker=new LocalReferenceAsyncCapture(this,visualMapKey(),visualPerformance);
            }
            LocalReferenceAsyncCapture.Result result=visualCaptureWorker.poll();
            if(result!=null){
                if(result.error!=null)throw result.error;
                applyVisualCaptureStats(result);
                if(result.sparse){
                    visualSurfaceFallback=true;
                    updateVisualCaptureHint(result.diagnostic,now);
                }
                if(result.captured){
                    clearVisualCaptureHint();
                    visualSurfaceFallback=false;
                    cloudStatus="OpenCV · "+result.views+" Blickwinkel · "+result.landmarks+" neue Merkmale · Referenzqualität: "+visualSavedQuality+visualChainSuffix();
                }
                if(result.rejected){
                    clearVisualCaptureHint();
                    cloudStatus="OpenCV · "+result.diagnostic+" · "+visualSavedLandmarks
                            +" gespeichert · Referenzqualität: "+visualSavedQuality+visualChainSuffix();
                    // A rejected overlap needs more observations, not a retry
                    // loop on the same batch or a multi-second scan lockout.
                    visualSlowCaptureUntil=0;
                    visualCaptureNext=now+visualCaptureInterval();return;
                }
                if(result.stats!=null){
                    clearVisualCaptureHint();
                    cloudStatus="OpenCV · "+visualSavedLandmarks+" Merkmale · Referenzqualität: "+visualSavedQuality+visualChainSuffix();
                    visualSlowCaptureUntil=result.checkpoint?now+("gut".equals(visualSavedQuality)?5000:350):0;
                }
                if(result.checkpoint){
                    visualCaptureNext=now+Math.max(visualCaptureInterval(),Math.min(2500,result.elapsedMs/3));
                    return;
                }
            }
            LocalReferenceRecovery captureEngine=visualCaptureWorker.idle();
            if(captureEngine==null)return;
            if(visualLoad.paused()){
                // Preserve already collected usable data, but do not acquire
                // new images or perform optional quality scans while too hot.
                if(captureEngine.readyCheckpoint())visualCaptureWorker.submit(null,true);
                return;
            }
            Pose position=transform.compose(frame.getCamera().getPose());
            String qualityCell=LocalReferenceSelection.cell(new org.opencv.core.Point3(position.tx(),position.ty(),position.tz()),4);
            if(visualSavedLandmarks<0||!qualityCell.equals(visualQualityCell)
                    ||LocalReferenceCameraGuide.qualityRefreshNeeded(visualQualityPosition,position.getTranslation())
                    ||(resourcesPermit&&visualLocalCoverage!=null&&visualLocalCoverage.deficit!=ArLocalCoverage.Deficit.NONE
                        &&now>=visualCoverageAssessedAt&&now-visualCoverageAssessedAt>ArLocalCoverage.PRIORITY_AGE_MS)){
                visualLocalCoverage=null;visualCoverageAssessedAt=-1;visualHistoricalRecoveryPriority=0;
                clearVisualCaptureHint();
                visualCoverageReport="Spatial AI · Lokale Abdeckung: neue Prüfung angefordert";
                visualCaptureWorker.submit(position,false);return;
            }
            boolean localPriority=visualLocalCoverage!=null
                    &&visualLocalCoverage.prioritize(now,visualCoverageAssessedAt,qualityCell.equals(visualQualityCell),
                        visualQualityPosition,position.getTranslation());
            boolean historicalPriority=visualHistoricalRecoveryPriority>0&&visualCoverageAssessedAt>=0
                    &&now>=visualCoverageAssessedAt&&now-visualCoverageAssessedAt<=ArLocalCoverage.PRIORITY_AGE_MS
                    &&qualityCell.equals(visualQualityCell)
                    &&!LocalReferenceCameraGuide.qualityRefreshNeeded(visualQualityPosition,position.getTranslation());
            boolean photoPriority=recoveryPhotoPriority.permitted(now,registrationGeneration,visualMapKey(),
                    position.getTranslation(),resourcesPermit,trackingRisk);
            boolean reinforce=resourcesPermit&&(trackingRisk.reinforce(now)
                    ||((localPriority||historicalPriority)&&trackingRisk.reinforceForCoverage(now))||photoPriority);
            if(photoPriority&&visualCaptureHint.isEmpty()){
                visualCaptureHint="Spatial AI · Zusätzliche Referenzansicht erfassen";visualCaptureHintUntil=now+3500;
            }
            if(resourcesPermit&&localPriority&&visualCaptureHint.isEmpty()){
                visualCaptureHint=visualLocalCoverage.deficit.hint;visualCaptureHintUntil=now+3500;
            }
            if(!reinforce&&now<visualSlowCaptureUntil&&visualSamplePosition!=null){
                double dx=position.tx()-visualSamplePosition.tx(),dy=position.ty()-visualSamplePosition.ty(),dz=position.tz()-visualSamplePosition.tz();
                float[] a=position.getRotationQuaternion(),b=visualSamplePosition.getRotationQuaternion();
                double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
                if(dx*dx+dy*dy+dz*dz<0.25&&dot>Math.cos(Math.toRadians(6)))return;
            }
            boolean strongReference="gut".equals(visualSavedQuality);
            int checkpointViews=visualReferenceSaved?(strongReference?4:3):3;
            int checkpointLandmarks=visualReferenceSaved?(strongReference?50:36):36;
            // A deferred overlap can only be retried after collecting fresh views.
            if(captureEngine.readyCheckpoint(checkpointViews,checkpointLandmarks)){
                visualCaptureWorker.submit(position,true);return;
            }
            visualSamplePosition=position;
            visualSlowCaptureUntil=now+("gut".equals(visualSavedQuality)?2500:350);
            if(visualSurfaceFallback){
                // Surface hit tests need a current live frame. Limit their
                // cadence when rendering is already under pressure.
                visualSurfaceFallback=false;
                visualCaptureNext=now+Math.max(1000,visualCaptureInterval());
                long started=android.os.SystemClock.elapsedRealtime();boolean collected=false;
                try{collected=captureEngine.collect(frame,transform);}
                finally{visualPerformance.record(LocalReferencePerformance.Stage.SURFACE,android.os.SystemClock.elapsedRealtime()-started,collected);}
                if(!collected){
                    updateVisualCaptureHint(captureEngine.captureDiagnostic(),now);
                    return;
                }
                clearVisualCaptureHint();
                cloudStatus="OpenCV · "+captureEngine.views()+" Blickwinkel · "+captureEngine.landmarks()+" neue Merkmale · Referenzqualität: "+visualSavedQuality+visualChainSuffix();
                if(captureEngine.readyCheckpoint(checkpointViews,checkpointLandmarks))
                    visualCaptureWorker.submit(position,true);
            }else{
                LocalReferenceRecovery.CaptureFrame snapshot=captureEngine.snapshotCapture(frame,transform);
                if(snapshot!=null){
                    if(visualCaptureWorker.submitFrame(snapshot,checkpointViews,checkpointLandmarks)&&reinforce){
                        trackingRisk.reinforcementCaptured();
                        if(photoPriority)recoveryPhotoPriority.requested();
                    }
                }
                else{
                    updateVisualCaptureHint(captureEngine.captureDiagnostic(),now);
                    // Guidance only. Existing specific camera hints take precedence.
                    if(resourcesPermit&&localPriority&&visualCaptureHint.isEmpty()){
                        visualCaptureHint=visualLocalCoverage.deficit.hint;visualCaptureHintUntil=now+3500;
                    }
                }
            }
        }catch(com.google.ar.core.exceptions.NotYetAvailableException e){
            visualCaptureNext=now+visualCaptureInterval();
        }catch(LocalReferenceStore.MapResourceException e){
            clearVisualCaptureHint();
            visualCaptureNext=now+5000;
            cloudStatus="OpenCV · Nicht genug Arbeitsspeicher · bisherige Referenz bleibt erhalten";
            android.util.Log.w("Feldaufmass","OpenCV reference memory",e);
        }catch(Exception e){
            clearVisualCaptureHint();
            visualCaptureNext=now+5000;
            cloudStatus="OpenCV · Referenz konnte nicht gespeichert werden";
            android.util.Log.w("Feldaufmass","OpenCV reference capture",e);
        }
    }
    private void updateVisualRecovery(Frame frame,long now){
        if(!active||!draftBlocked||savedForRegistration==null||manualRecoveryActive()||registrationPending||requestedReference!=null||markerRegistration||visualInitFailed){
            invalidateVisualSearch();return;
        }
        if(visualLoad.paused()){
            invalidateVisualSearch();return;
        }
        if((visualCaptureWorker!=null&&visualCaptureWorker.busy())||(visualMonitor!=null&&visualMonitor.busy()))return;
        if(!visualSearching||visualGeneration!=registrationGeneration){
            invalidateVisualSearch();visualSearching=true;
            visualPerformance.spatial.startRecoveryAdvice();
            recoveryPhotoPriority.clear();
            visualGeneration=registrationGeneration;visualSearchStarted=now;visualNextAttempt=0;
        }
        Pose liveCamera=frame.getCamera().getPose();
        float[] currentQuaternion=liveCamera.getRotationQuaternion();
        float[] currentPosition=liveCamera.getTranslation();
        long frameTime=frame.getTimestamp();
        if(visualGuideQuaternion!=null&&LocalReferenceCameraGuide.movingTooFast(
                visualGuideFrameTime,visualGuideQuaternion,frameTime,currentQuaternion))
            visualGuideFastUntil=now+400;
        if(frameTime>visualGuideFrameTime){visualGuideFrameTime=frameTime;visualGuideQuaternion=currentQuaternion;}
        boolean fastMotion=now<visualGuideFastUntil;
        if(visualStableRevision!=-1&&visualStableRevision!=LocalReferenceStore.currentRevision()){
            visualPerformance.spatial.discard(ArSpatialDiagnostics.Event.MAP_CHANGED);
            visualStability.reset();visualCameraGuide.reset();visualStableRevision=-1;
            visualGuideUsingAnchor=false;visualGuideAnalysedPosition=null;
            visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
            cloudStatus="OpenCV · "+visualGuideText;
        }
        if(visualGuideUsingAnchor){
            String hint=visualCameraGuide.anchorHint(frameTime,frame.getCamera().getPose().getTranslation(),
                    LocalReferenceCameraGuide.heading(currentQuaternion));
            visualGuideUsingAnchor=!hint.isEmpty();
            visualGuideText=visualGuideUsingAnchor?hint:"Kamera langsam schwenken – feste Orientierungspunkte suchen";
            cloudStatus="OpenCV · "+visualGuideText;
        }else if(visualGuideText.startsWith("Vorsichtig")&&!LocalReferenceCameraGuide.holdFresh(
                visualGuideAnalysedTime,frameTime,visualGuideAnalysedHeading,LocalReferenceCameraGuide.heading(currentQuaternion),visualGuideAnalysedPosition,currentPosition)){
            visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
            cloudStatus="OpenCV · "+visualGuideText;
        }else if((visualGuideText.startsWith("Kamera ruhig halten")||LocalReferenceCameraGuide.isImageHint(visualGuideText))&&!LocalReferenceCameraGuide.holdFresh(
                visualGuideAnalysedTime,frameTime,visualGuideAnalysedHeading,
                LocalReferenceCameraGuide.heading(currentQuaternion),visualGuideAnalysedPosition,currentPosition)){
            visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
            cloudStatus="OpenCV · "+visualGuideText;
        }
        try{
            if(visualSearch==null){
                if(!org.opencv.android.OpenCVLoader.initLocal()){visualInitFailed=true;return;}
                visualSearch=new LocalReferenceAsyncRecovery(this,visualMapKey(),visualPerformance);
            }
            LocalReferenceAsyncRecovery.Result result=visualSearch.poll(registrationGeneration);
            if(result==null){
                visualOverlayCue=LocalReferenceCameraGuide.cue(visualGuideText,fastMotion);
                if(fastMotion)cloudStatus="OpenCV · Kamera langsamer bewegen";
                else if(cloudStatus.equals("OpenCV · Kamera langsamer bewegen"))
                    cloudStatus="OpenCV · "+visualGuideText;
                if(now>=visualNextAttempt&&visualSearch.available()){
                    LocalReferenceFeatures.ImageData image=LocalReferenceFeatures.snapshot(frame);
                    boolean provisional=ArReferenceMapScope.provisional(visualMapScope);
                    int learnedInterval=learningHistory.globalInterval(provisional);
                    int searchInterval=visualPerformance.spatial.recoveryGlobalInterval(learnedInterval,
                            visualLoad.allowAdaptiveSearch(visualRenderFps,now)&&frameLoadDiagnostics.allowOptionalWork()
                                    &&!visualMemoryPressure.recentPressure(now)&&!fastMotion
                                    &&learningHistory.allowOptionalAcceleration(provisional)
                                    &&visualPerformance.spatial.allowSceneAcceleration(now));
                    if(visualSearch.submit(image,frame.getCamera().getPose(),frame.getTimestamp(),registrationGeneration,
                            searchInterval,learnedInterval)){
                        visualNextAttempt=now+visualRecoveryInterval(0);
                        cloudStatus="OpenCV · "+(fastMotion?"Kamera langsamer bewegen":visualGuideText);
                    }
                }
                return;
            }
            if(!active||!draftBlocked||manualRecoveryActive()||registrationPending||requestedReference!=null||markerRegistration
                    ||visualGeneration!=registrationGeneration||result.generation!=registrationGeneration)return;
            if(result.error!=null)throw result.error;
            // Throttle long or unsuccessful searches without weakening pose checks.
            boolean prolonged=now-visualSearchStarted>=60000;
            visualNextAttempt=visualLoad.nextRecoveryAttempt(now,visualNextAttempt,visualRenderFps,
                result.elapsedMs,result.estimate!=null&&!result.estimate.photoAdvisory&&!fastMotion&&LocalReferenceStability.resultFresh(result.timestamp,frameTime),
                prolonged);
            // Never feed an obsolete map result into the current evidence series.
            if(result.mapRevision!=LocalReferenceStore.currentRevision()){
                visualPerformance.spatial.discard(ArSpatialDiagnostics.Event.MAP_CHANGED);
                visualStability.reset();visualCameraGuide.reset();visualStableRevision=-1;
                visualGuideUsingAnchor=false;visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;
                return;
            }
            if(visualStableRevision!=result.mapRevision){
                visualPerformance.spatial.resetSequence();
                visualStability.reset();visualCameraGuide.reset();visualGuideUsingAnchor=false;visualStableRevision=result.mapRevision;
            }
            boolean currentFrame=LocalReferenceStability.resultFresh(result.timestamp,frameTime);
            visualLoad.observeSearch(now,result.elapsedMs,currentFrame);
            if(!currentFrame){
                visualPerformance.spatial.discard(ArSpatialDiagnostics.Event.STALE_FRAME);
                visualStability.discardResult(result.timestamp<=frameTime?result.timestamp:-1);
                visualCameraGuide.reset();visualGuideUsingAnchor=false;
                visualGuideAnalysedPosition=null;
                visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
                visualOverlayCue=LocalReferenceCameraGuide.cue(visualGuideText,fastMotion);
                cloudStatus="OpenCV · "+visualGuideText;
                return;
            }
            LocalReferenceRecovery.Estimate e=result.estimate;
            if(e==null||e.photoAdvisory)visualPerformance.spatial.solverFailure(result.failure);
            visualGuideText=visualCameraGuide.observe(result.timestamp,result.camera.getTranslation(),
                    result.camera.getRotationQuaternion(),result.features,result.matches,e!=null,result.clustered);
            // Do not continue an old directional hint after the phone has
            // already turned away from the analysed image.
            double analysed=LocalReferenceCameraGuide.heading(result.camera.getRotationQuaternion());
            double current=LocalReferenceCameraGuide.heading(currentQuaternion);
            visualGuideAnalysedTime=result.timestamp;visualGuideAnalysedHeading=analysed;
            visualGuideAnalysedPosition=result.camera.getTranslation();
            if(visualGuideText.startsWith("Vorsichtig")&&!LocalReferenceCameraGuide.holdFresh(
                    result.timestamp,frameTime,analysed,current,visualGuideAnalysedPosition,currentPosition))
                visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
            if(visualGuideText.startsWith("Kamera ruhig halten")&&!LocalReferenceCameraGuide.holdFresh(
                    result.timestamp,frameTime,analysed,current,visualGuideAnalysedPosition,currentPosition))
                visualGuideText="Kamera langsam schwenken – feste Orientierungspunkte suchen";
            visualGuideText=LocalReferenceCameraGuide.recoveryImageHint(visualGuideText,result.imageHint,e!=null,
                    result.timestamp,frameTime,analysed,current,visualGuideAnalysedPosition,currentPosition);
            // Check pose drift at every kind of saved geometry, not only the trench centerline.
            java.util.ArrayList<ArMeasure.Point> geometry=new java.util.ArrayList<>(savedForRegistration.points());
            geometry.addAll(savedForRegistration.objects());
            geometry.addAll(savedForRegistration.helpers());
            geometry.addAll(savedForRegistration.areaCorners);
            for(ArMeasure.UtilityLine line:savedForRegistration.utilities())geometry.addAll(line.vertices);
            for(ArMeasure.UtilityFitting fitting:savedForRegistration.fittings())geometry.add(fitting.position);
            java.util.ArrayList<float[]> points=new java.util.ArrayList<>();
            ArRegistration correction=controller.routeCorrection();
            for(ArMeasure.Point p:geometry){
                points.add(new float[]{(float)p.x,(float)p.y,(float)p.z});
                if(correction!=null){
                    ArMeasure.Point shifted=correction.map(p);
                    points.add(new float[]{(float)shifted.x,(float)shifted.y,(float)shifted.z});
                }
            }
            for(ArMeasure.Point p:savedForRegistration.references())points.add(new float[]{(float)p.x,(float)p.y,(float)p.z});
            if(points.isEmpty())points.add(new float[3]);
            Pose candidate=e==null?null:LocalReferenceRecovery.projectToWorld(result.camera,e);
            boolean photoAdvisory=e!=null&&e.photoAdvisory;
            Pose verified=null;
            if(photoAdvisory){
                int evidenceBeforePhoto=visualStability.count();
                boolean bridged=visualStability.bridgePhoto(result.timestamp,candidate,points);
                // Duplicate/older photo frames leave an existing metric series intact.
                // Do not report a lost bridge when the gate did not discard evidence.
                if(bridged||evidenceBeforePhoto==0||visualStability.count()==0)
                    visualPerformance.photoBridge(bridged);
                // Advisory poses cannot drive the view, learning outcome or anchor hints.
                candidate=null;
                visualGuideText=bridged?"Foto-Referenz erkannt – unabhängige Position prüfen":"Foto-Referenz nicht bestätigt – Position erneut prüfen";
            }else verified=visualStability.acceptRecovery(result.timestamp,candidate,e==null?0:e.inliers,e==null?0:e.matches,points,result.camera.getTranslation(),e==null?0:e.stableInliers);
            visualConfirmationDiagnostic=visualStability.diagnostic();
            visualGuideUsingAnchor=false;
            if(candidate!=null){
                // Require two mutually consistent poses before an unverified
                // project orientation can guide a subsequent lost frame.
                if(visualStability.count()>=2&&Double.isFinite(e.savedGuideHeading)){
                    float[] forward=candidate.rotateVector(new float[]{(float)Math.sin(e.savedGuideHeading),0,
                            (float)-Math.cos(e.savedGuideHeading)});
                    if(Math.hypot(forward[0],forward[2])>=0.35)
                        visualCameraGuide.rememberAnchor(result.timestamp,result.camera.getTranslation(),
                                Math.atan2(forward[0],-forward[2]));
                    else visualCameraGuide.clearAnchor();
                }else visualCameraGuide.clearAnchor();
            }else{
                String hint=visualCameraGuide.anchorHint(frameTime,frame.getCamera().getPose().getTranslation(),current);
                if(!hint.isEmpty()){visualGuideText=hint;visualGuideUsingAnchor=true;}
            }
            if(visualStability.awaitingParallax()){
                visualGuideText="Kamera langsam 10–20 cm seitlich bewegen – Referenzposition prüfen";
                visualGuideUsingAnchor=false;
            }
            visualOverlayCue=LocalReferenceCameraGuide.cue(visualGuideText,fastMotion);
            cloudStatus="OpenCV · "+(fastMotion?"Kamera langsamer bewegen":visualGuideText)
                    +(e!=null?" ("+visualStability.count()+"/"+visualStability.requiredCount()+") · bestätigte Merkmale "+e.stableInliers+"/"+e.inliers:" · Treffer "+result.matches)
                    +(prolonged?" · Manuell ausrichten möglich":"");
            if(result.mapRevision!=LocalReferenceStore.currentRevision()){
                visualPerformance.spatial.discard(ArSpatialDiagnostics.Event.MAP_CHANGED);
                visualStability.reset();visualCameraGuide.reset();visualGuideUsingAnchor=false;
                visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;return;
            }
            if(!fastMotion&&candidate==null&&!visualGuideUsingAnchor
                    &&(result.imageHint==null||result.imageHint.isEmpty())
                    &&LocalReferenceCameraGuide.holdFresh(result.timestamp,frameTime,analysed,current,visualGuideAnalysedPosition,currentPosition))
                visualCameraGuide.issuedDirection(result.timestamp,result.camera.getTranslation(),analysed,
                    result.features,result.matches,visualGuideText);
            visualPerformance.spatial.observeScene(now,result.imageHint,!photoAdvisory&&candidate!=null,result.clustered);
            if(e!=null&&candidate!=null)
                visualPerformance.spatial.observeLandmarkProvenance(e.inliers,e.stableInliers,photoAdvisory);
            visualPerformance.spatial.mapRevalidation.observe(result.timestamp,result.mapRevision,
                    result.camera.getTranslation(),e==null||photoAdvisory,
                    result.failure,result.imageHint,result.features,result.clustered,fastMotion);
            boolean applied=verified!=null&&controller.applyLocalReferenceWorkspace(savedForRegistration,verified);
            if(applied){
                long elapsed=Math.max(0,now-visualSearchStarted);
                boolean difficult=visualPerformance.spatial.recoveryPhotoPriority(elapsed);
                float[] confirmedCamera=verified.inverse().compose(result.camera).getTranslation();
                visualSearch.rememberVerifiedWitnesses(confirmedCamera,result);
                if(difficult)recoveryPhotoPriority.start(now,registrationGeneration,visualMapKey(),confirmedCamera);
                // Ambiguous intermediate durations do not erase history.
                if(difficult||elapsed<=10000)
                    visualSearch.rememberVerifiedRecovery(confirmedCamera,difficult,result.mapRevision);
                boolean recheck=visualPerformance.spatial.mapRevalidation.needsRecheck(result.timestamp,result.mapRevision,
                        result.camera.getTranslation());
                if(recheck){
                    visualPerformance.spatial.record(ArSpatialDiagnostics.Event.MAP_REVALIDATION_NEEDED);
                    recoveryPhotoPriority.start(now,registrationGeneration,visualMapKey(),confirmedCamera);
                    visualSearch.rememberRevalidation(confirmedCamera,true,result.mapRevision);
                }else if(elapsed<=10000&&e!=null&&ArRecoveryStrategy.retainLocalSearch(e.inliers,e.stableInliers))
                    visualSearch.rememberRevalidation(confirmedCamera,false,result.mapRevision);
            }
            visualPerformance.spatial.adaptiveGlobalOutcome(result.advancedGlobal,
                    !photoAdvisory&&candidate!=null,applied);
            if(!photoAdvisory)visualPerformance.spatial.metricResult(candidate!=null,visualStability.lastResetCause(),verified!=null,applied);
            ArLearningHistory.Outcome learningOutcome=applied?ArLearningHistory.Outcome.VISUALLY_APPLIED:
                verified!=null?ArLearningHistory.Outcome.APPLICATION_REJECTED:candidate!=null?ArLearningHistory.Outcome.CANDIDATE:ArLearningHistory.Outcome.MISS;
            boolean provisionalLearning=ArReferenceMapScope.provisional(visualMapScope);
            learningHistory.record(result.learningMethod,learningOutcome,result.elapsedMs,provisionalLearning,
                    result.advancedGlobal&&result.learningMethod==ArLearningHistory.Method.GLOBAL);
            trainingDataset.record(result.learningMethod,learningOutcome,result.elapsedMs,provisionalLearning);
            if(applied)FeldaufmassApplication.record(AiDiagnosticHistory.Event.AR_VISUALLY_APPLIED);
            else if(verified!=null)FeldaufmassApplication.record(AiDiagnosticHistory.Event.AR_APPLICATION_REJECTED);
            learningUnsaved++;if(applied||learningUnsaved>=8)flushLearningHistory();
            visualSearch.recordAlignment(result,points,visualStability.count(),visualStability.requiredCount(),
                visualStability.deviationCm()/100,visualConfirmationDiagnostic,verified!=null,applied,visualRecoveryTrigger,controller.visualAnchorDiagnostic());
            if(applied){
                visualRecoveryTrigger="";
                visualPerformance.record(LocalReferencePerformance.Stage.RESTORE,Math.max(0,now-visualSearchStarted),true);
                restoreTrenchSections(controller.measurement());
                restoreRouteDimensions(controller.measurement());
                draftBlocked=false;markerRegistration=false;registrationMessage="";lastSavedDraft="";accept=false;
                applyPendingSelectedProfile(controller.measurement());
                visualReportUntil=now+12000;
                visualReport=String.format(java.util.Locale.GERMANY,
                    "OpenCV · wiederhergestellt · Streuung %.1f cm · %.1f px RMS · %d/%d Treffer · Kontrollmaß erforderlich",
                    visualStability.deviationCm(),e.rmsPixels,e.inliers,e.matches);
                lastVisualRegistrationDiagnostic=String.format(java.util.Locale.GERMANY,
                    "OpenCV · letzte Wiederherstellung: %d Bestätigungsbilder · Streuung %.2f cm · RMS %.2f px · %d/%d Inlier/Treffer · Bildalter %d ms · Kartenversion %d · absolute Lage nicht unabhängig geprüft",
                    visualStability.count(),visualStability.deviationCm(),e.rmsPixels,e.inliers,e.matches,
                    (frameTime-result.timestamp)/1_000_000L,result.mapRevision);
                visualStability.reset();visualCameraGuide.reset();visualGuideUsingAnchor=false;visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;
            }
        }catch(com.google.ar.core.exceptions.NotYetAvailableException e){visualNextAttempt=now+visualRecoveryInterval(0);}
        catch(java.io.FileNotFoundException e){
            visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;visualCameraGuide.reset();visualGuideUsingAnchor=false;visualGuideText="";
            cloudStatus="OpenCV · keine lokale Referenz";visualNextAttempt=now+Math.max(5000,visualRecoveryInterval(0));
        }
        catch(Exception e){
            visualPerformance.spatial.discard(ArSpatialDiagnostics.Event.WORKER_ERROR);
            visualStability.reset();visualCameraGuide.reset();visualGuideUsingAnchor=false;visualOverlayCue=LocalReferenceCameraGuide.Cue.NONE;visualGuideText="";
            cloudStatus="OpenCV · Position noch nicht bestätigt";visualNextAttempt=now+Math.max(1000,visualRecoveryInterval(0));
        }
    }
    private void tryCloudRestore(){
        if(!cloudEnabled())return;
        if(!active||!draftBlocked||savedForRegistration==null||registrationPending||cloudRestoreStopped)return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(cloudRestoreAttempted&&cloudResolveDeadline==0)return;
        if(cloudRestoreStarted==0)cloudRestoreStarted=now;
        if(now-cloudRestoreStarted>=CLOUD_RESTORE_BUDGET_MS){stopCloudRestore();return;}
        if(cloudRestoreAttempted){
            if(cloudResolveDeadline>0&&now>=cloudResolveDeadline){cloudResolveTicket++;controller.cancelCloudResolve();cloudStatus="Cloud-Referenz: Zeitüberschreitung";scheduleCloudRestoreRetry();}
            return;
        }
        refreshCloudNetwork(now);
        if(!cloudNetworkAvailable){cloudStatus="AR-Referenz wartet auf Internet";return;}
        if(now<nextCloudRestoreAttempt)return;
        cloudRestoreAttempted=true;
        try{
            java.util.List<org.json.JSONObject> candidates=new java.util.ArrayList<>();
            java.util.Set<String> ids=new java.util.HashSet<>();
            org.json.JSONObject legacy=draftStore.loadCloudReference();
            if(legacy!=null&&ids.add(legacy.getString("id")))candidates.add(legacy);
            for(ArMeasure.Point point:savedForRegistration.references()){
                org.json.JSONObject candidate=draftStore.loadPointCloudReference(point.id);
                if(candidate!=null&&ids.add(candidate.getString("id")))candidates.add(candidate);
            }
            org.json.JSONObject primary=candidates.isEmpty()?null:candidates.get(0), secondary=null;
            double farthest=1.0; // metres; nearby duplicate views are not independent controls.
            if(primary!=null)for(int i=1;i<candidates.size();i++){
                org.json.JSONObject item=candidates.get(i);
                org.json.JSONArray p=primary.getJSONArray("translation"),q=item.getJSONArray("translation");
                double dx=p.getDouble(0)-q.getDouble(0),dy=p.getDouble(1)-q.getDouble(1),dz=p.getDouble(2)-q.getDouble(2);
                double baseline=Math.sqrt(dx*dx+dy*dy+dz*dz);
                if(Double.isFinite(baseline)&&baseline>=farthest){farthest=baseline;secondary=item;}
            }
            final boolean pair=secondary!=null;
            final boolean second=pair&&controller.hasStagedCloudRestore();
            org.json.JSONObject ref=pair?(second?secondary:primary):candidates.isEmpty()?null:candidates.get(cloudRestoreCursor%candidates.size());
            if(ref==null){cloudStatus="Cloud aktiv · keine Referenz gespeichert · zuerst manuell registrieren";offerRecoveryPlan();return;}
            org.json.JSONArray t=ref.getJSONArray("translation"),q=ref.getJSONArray("rotation");
            float[] translation=new float[3],rotation=new float[4];
            for(int i=0;i<3;i++)translation[i]=(float)t.getDouble(i);
            for(int i=0;i<4;i++)rotation[i]=(float)q.getDouble(i);
            Pose original=new Pose(translation,rotation);
            final int generation=registrationGeneration;
            registrationMessage=pair?"Cloud-Kontrolle "+(second?"2/2":"1/2")+" · Umgebung scannen":"Cloud-Referenz wird gesucht …";
            final long ticket=++cloudResolveTicket;
            cloudResolveDeadline=Math.min(cloudRestoreStarted+CLOUD_RESTORE_BUDGET_MS,now+30000L);
            boolean started=controller.resolveWorkspaceAnchor(ref.getString("id"),(anchor,state)->surface.queueEvent(()->{
                if(ticket!=cloudResolveTicket){if(anchor!=null)anchor.detach();return;}
                cloudResolveDeadline=0;
                boolean applied=false,staged=false,rejected=false;
                try{
                    if(active&&draftBlocked&&generation==registrationGeneration&&state==Anchor.CloudAnchorState.SUCCESS){
                        if(pair&&!second){
                            staged=controller.stageCloudRestore(anchor,original);
                            if(staged){
                                cloudRestoreAttempted=false;nextCloudRestoreAttempt=0;
                                registrationMessage="Cloud-Kontrolle 1/2 · zweite Referenz anvisieren";
                                cloudStatus="Erste Cloud-Referenz gefunden";
                                return;
                            }
                        }else if(second){
                            String error=controller.verifyStagedCloudRestore(savedForRegistration,anchor,original);
                            controller.clearStagedCloudRestore();
                            if(error!=null){
                                rejected=true;stopCloudRestore();cloudStatus=error;
                                registrationMessage="Cloud-Kontrolle fehlgeschlagen · manuell ausrichten";
                                return;
                            }
                        }
                    }
                    if(active&&draftBlocked&&generation==registrationGeneration&&state==Anchor.CloudAnchorState.SUCCESS&&(!pair||second)&&controller.applyResolvedWorkspace(savedForRegistration,anchor,original)){
                        applied=true;
                        restoreTrenchSections(controller.measurement());
                        restoreRouteDimensions(controller.measurement());
                        draftBlocked=false;markerRegistration=false;registrationMessage="";lastSavedDraft="";accept=false;
                        applyPendingSelectedProfile(controller.measurement());
                        cloudRestoreCursor=0;cloudRestoreFailures=0;nextCloudRestoreAttempt=0;cloudStatus=pair?"AR-Position wiederhergestellt · 2 Cloud-Referenzen stimmen überein · Kontrollmaß erforderlich":"AR-Position wiederhergestellt · nur 1 Cloud-Referenz · Kontrollmaß erforderlich";
                    }
                }catch(Exception ignored){}
                finally{
                    if(!applied&&!staged&&anchor!=null)anchor.detach();
                    if(!applied&&!staged&&!rejected&&generation==registrationGeneration){cloudStatus="Cloud-Referenz: "+state;scheduleCloudRestoreRetry();}
                }
            }));
            if(!started)scheduleCloudRestoreRetry();
        }catch(Exception e){cloudStatus="Cloud-Referenz nicht lesbar: "+e.getClass().getSimpleName();android.util.Log.w("Feldaufmass","Cloud reference restore failed",e);scheduleCloudRestoreRetry();}
    }
    private int cloudRestoreCursor;
    private long cloudRestoreStarted;
    private boolean cloudRestoreStopped;
    private void resetCloudRestoreBudget(){controller.clearStagedCloudRestore();cloudRestoreStarted=0;cloudRestoreStopped=false;cloudRestoreCursor=0;cloudResolveDeadline=0;}
    private void stopCloudRestore(){
        cloudRestoreStopped=true;cloudRestoreAttempted=true;cloudResolveDeadline=0;cloudResolveTicket++;
        controller.cancelCloudResolve();
        cloudStatus="Automatische Suche beendet";
        registrationMessage="Position nicht gefunden · Manuell ausrichten";
        offerRecoveryPlan();
    }
    private void scheduleCloudRestoreRetry(){
        controller.clearStagedCloudRestore();
        cloudRestoreCursor=(cloudRestoreCursor+1)%1000000;
        cloudResolveDeadline=0;
        cloudRestoreFailures=Math.min(cloudRestoreFailures+1,4);
        if(cloudRestoreStarted>0&&android.os.SystemClock.elapsedRealtime()-cloudRestoreStarted>=CLOUD_RESTORE_BUDGET_MS){stopCloudRestore();return;}
        long delay=500L;
        nextCloudRestoreAttempt=android.os.SystemClock.elapsedRealtime()+delay;
        cloudRestoreAttempted=false;
        registrationMessage="Cloud-Referenz: erneuter Versuch in "+(delay/1000)+" s · manuell fortsetzen möglich";
        if(cloudRestoreFailures>=3)offerRecoveryPlan();
    }
    private volatile String cloudStatus="";
    private volatile String cloudLastFailure="";
    private volatile boolean cloudSavePending;
    private void requestArExit(){
        boolean needsCloudReference=false;
        if(cloudEnabled()&&!draftBlocked){
            try{
                needsCloudReference=controller.measurement().hasObservations()&&draftStore.loadCloudReference()==null;
            }catch(Exception e){needsCloudReference=true;}
        }
        if(!cloudEnabled()&&!draftBlocked&&controller.measurement().hasObservations()&&sessionProject!=null
                &&!new LocalReferenceStore(this,visualMapKey()).exists()){
            new android.app.AlertDialog.Builder(this).setTitle("OpenCV-Referenz noch nicht gespeichert")
                .setMessage("Die Trasse wird gespeichert, aber die automatische Wiederherstellung ist noch nicht möglich. Erfassen Sie weitere Blickwinkel, bis die Referenz gespeichert ist.")
                .setNegativeButton("Weiter erfassen",null).setPositiveButton("Trotzdem verlassen",(d,w)->finish()).show();return;
        }
        if(!cloudSavePending&&!needsCloudReference){finish();return;}
        new android.app.AlertDialog.Builder(this).setTitle("AR-Position noch nicht gesichert")
            .setMessage("Die Messdaten bleiben lokal gespeichert. Scannen Sie die feste Umgebung weiter, bis AR-Position gesichert angezeigt wird. Ohne Cloud-Referenz ist eine manuelle Wiederherstellung erforderlich.")
            .setNegativeButton("Weiter warten",null).setPositiveButton("Trotzdem verlassen",(d,w)->finish()).show();
    }
    @Override public void onBackPressed(){requestArExit();}
    private volatile boolean cloudProbePending;
    private boolean cloudProbeHost,cloudProbeScanning;
    private long cloudProbeStarted,cloudProbeDeadline,nextCloudProbePoll;
    private volatile String cloudProbeResult="Noch kein Cloud-Test";
    private android.content.SharedPreferences cloudProbeSettings(){return getSharedPreferences("arCloudProbe",MODE_PRIVATE);}
    private void cloudProbeMenu(){
        if(!active)return;
        new android.app.AlertDialog.Builder(this).setTitle("Cloud-Diagnose")
            .setMessage(cloudProbeResult+"\n\nTest sichern: zuerst eine strukturierte, feste Stelle anvisieren. Dann langsam seitlich bewegen und denselben Bereich im Bild halten. Der Test sendet Umgebungsmerkmale an Google ARCore und verändert keine Trasse.")
            .setNegativeButton("Schließen",null)
            .setNeutralButton("Test wiederfinden",(d,w)->startCloudProbe(false))
            .setPositiveButton("Test sichern",(d,w)->startCloudProbe(true)).show();
    }
    private void startCloudProbe(boolean host){
        if(!ArSessionController.CLOUD_ANCHORS_ENABLED){showCloudProbeResult("Google Cloud Anchors vorübergehend deaktiviert");return;}
        if(!active)return;
        surface.queueEvent(()->{
            if(active&&!cloudProbePending&&!cloudSavePending&&controller.productionCloudScanning())controller.cancelCloudHost();
            if(!active||cloudProbePending||cloudSavePending||controller.cloudOperationPending()){showCloudProbeResult("Andere Cloud-Operation läuft · später erneut versuchen");return;}
            String id=cloudProbeSettings().getString("test_id","");
            if(!host&&id.isEmpty()){showCloudProbeResult("Noch keine Testreferenz gespeichert");return;}
            long now=android.os.SystemClock.elapsedRealtime();
            refreshCloudNetwork(now);
            if(!cloudNetworkAvailable){showCloudProbeResult("Kein Internet");return;}
            boolean started=host?controller.prepareCloudProbe():controller.resolveCloudProbe(id);
            if(!started){showCloudProbeResult(controller.cloudHostDiagnostic());return;}
            cloudProbePending=true;cloudProbeHost=host;cloudProbeScanning=host;cloudProbeStarted=now;nextCloudProbePoll=now;
            cloudProbeDeadline=now+(host?60000L:180000L);
            cloudProbeResult=host?controller.cloudHostDiagnostic():"Resolve läuft";
        });
    }
    private void updateCloudProbe(long now){
        if(!cloudProbePending||now<nextCloudProbePoll)return;
        nextCloudProbePoll=now+1000L;
        String operation=cloudProbeHost?"Hosting":"Resolve";
        try{
            if(cloudProbeScanning){
                boolean ready=controller.scanCloudProbe();
                cloudProbeResult=controller.cloudHostDiagnostic();
                if(ready){
                    if(!controller.hostCloudProbe()){
                        controller.cancelCloudProbe();cloudProbePending=false;cloudProbeScanning=false;
                        showCloudProbeResult(controller.cloudHostDiagnostic());return;
                    }
                    cloudProbeScanning=false;cloudProbeStarted=now;cloudProbeDeadline=now+120000L;cloudProbeResult="Hosting läuft";
                }else if(now>=cloudProbeDeadline){
                    controller.cancelCloudProbe();cloudProbePending=false;cloudProbeScanning=false;
                    showCloudProbeResult("Scan nicht ausreichend · "+cloudProbeResult+" · bisherige Test-ID bleibt erhalten");
                }
                return;
            }
            ArSessionController.CloudProbeOutcome outcome=controller.pollCloudProbe(cloudProbeHost);
            if(outcome!=null){
                cloudProbePending=false;
                String result=outcome.result;
                if(cloudProbeHost&&outcome.id!=null&&!outcome.id.isEmpty()){
                    boolean saved=cloudProbeSettings().edit().putString("test_id",outcome.id).commit();
                    result+=saved?" · Test-ID gespeichert":" · lokale Speicherung fehlgeschlagen";
                }
                showCloudProbeResult(result+" · "+((now-cloudProbeStarted)/1000)+" s");return;
            }
            if(now>=cloudProbeDeadline){
                controller.cancelCloudProbe();cloudProbePending=false;
                showCloudProbeResult(operation+": Future PENDING · Zeitüberschreitung ("+((now-cloudProbeStarted)/1000)+" s)");return;
            }
            refreshCloudNetwork(now);
            cloudProbeResult=operation+": PENDING · "+((now-cloudProbeStarted)/1000)+" s · "+(cloudNetworkAvailable?"Netz verbunden":"Kein Internet");
        }catch(RuntimeException e){
            controller.cancelCloudProbe();cloudProbePending=false;showCloudProbeResult(operation+": "+e.getClass().getSimpleName());
        }
    }
    private void showCloudProbeResult(String result){
        cloudProbeResult=result;
        runOnUiThread(()->{if(active&&!isFinishing())new android.app.AlertDialog.Builder(this).setTitle("Cloud-Diagnose").setMessage(result).setPositiveButton("OK",null).show();});
    }
    private boolean cloudConsentPrompted;
    private long nextCloudHostAttempt;
    private long nextScanQualityUpdate;
    private long insufficientScanSince;
    private static final long SCAN_GUIDANCE_TIMEOUT_MS=15000L;
    private String liveScanQuality="";
    private android.content.SharedPreferences cloudSettings(){
        return getSharedPreferences("arCloudSettings",MODE_PRIVATE);
    }
    private boolean cloudEnabled(){return ArSessionController.CLOUD_ANCHORS_ENABLED && cloudSettings().getBoolean("enabled",false);}
    private void confirmCloudHosting(){
        if(!ArSessionController.CLOUD_ANCHORS_ENABLED){new android.app.AlertDialog.Builder(this).setMessage("Google Cloud Anchors vorübergehend deaktiviert").setPositiveButton("OK",null).show();return;}
        if(!active)return;
        new android.app.AlertDialog.Builder(this).setTitle("Automatische AR-Positionssicherung")
            .setMessage("Google ARCore verarbeitet Kameradaten der Umgebung zur räumlichen Wiedererkennung. Internet erforderlich. Lokale Messdaten bleiben erhalten. Die Einstellung kann jederzeit geändert werden.")
            .setNegativeButton("Nur lokal",(d,w)->cloudSettings().edit().putBoolean("enabled",false).apply())
            .setPositiveButton("Aktivieren",(d,w)->cloudSettings().edit().putBoolean("enabled",true).apply()).show();
    }
    private String cloudCoverageStatus() throws org.json.JSONException{
        int count=draftStore.cloudCoverage(controller.measurement());
        return count>=2?"AR-Position gesichert · 2/2 Cloud-Referenzen":
            count==1?"AR-Position gesichert · 1/2 · weiteren festen Referenzpunkt (mind. 1 m Abstand) setzen":
            "Cloud-Referenz noch nicht gesichert";
    }
    private void maybeHostCloud(){
        if(!active)return;
        if(!ArSessionController.CLOUD_ANCHORS_ENABLED){cloudStatus="Lokale AR-Messung";return;}
        if(!cloudSettings().contains("enabled")){
            if(!cloudConsentPrompted){cloudConsentPrompted=true;runOnUiThread(()->{if(active&&!isFinishing())confirmCloudHosting();});}
            return;
        }
        if(!cloudEnabled()){if(cloudSavePending||controller.productionCloudScanning()){controller.cancelCloudProbe();cloudSavePending=false;}cloudStatus="Cloud deaktiviert · nur lokal gespeichert";return;}
        if(draftBlocked||!controller.measurement().hasObservations()){if(controller.productionCloudScanning())controller.cancelCloudHost();return;}
        long now=android.os.SystemClock.elapsedRealtime();
        if(cloudSavePending){
            if(!controller.pollProductionHost()){
                cloudSavePending=false;cloudLastFailure=controller.productionHostFailure();
                cloudStatus="Cloud-Referenz nicht bestätigt · "+cloudLastFailure;nextCloudHostAttempt=now+15000L;return;
            }
            cloudStatus="Cloud aktiv · "+controller.productionCheckStatus();
            if(now<nextCloudHostAttempt)return;
            controller.cancelCloudProbe();cloudSavePending=false;
            cloudStatus="Cloud-Referenz: Zeitüberschreitung – neuer Versuch";
            nextCloudHostAttempt=now+2000L;return;
        }
        if(now<nextCloudHostAttempt)return;
        nextCloudHostAttempt=now+1000L;
        ArMeasure.Point pendingReference=null;
        try{
            for(ArMeasure.Point ref:controller.measurement().references()){
                if(draftStore.loadPointCloudReference(ref.id)==null){pendingReference=ref;break;}
            }
            if(pendingReference==null&&draftStore.loadCloudReference()!=null){if(controller.productionCloudScanning())controller.cancelCloudHost();cloudStatus=cloudCoverageStatus();cloudLastFailure="";nextCloudHostAttempt=now+5000L;return;}
        }catch(Exception e){cloudStatus="Cloud-Referenz nicht lesbar";return;}
        final ArMeasure.Point hostingReference=pendingReference;
        refreshCloudNetwork(now);
        if(!cloudNetworkAvailable){cloudStatus="Cloud aktiv · wartet auf Internet";return;}
        final int generation=registrationGeneration;
        boolean started=controller.hostReferenceAnchor(hostingReference,(id,pose,state)->surface.queueEvent(()->{
            if(!active||draftBlocked||generation!=registrationGeneration||!cloudEnabled()){cloudSavePending=false;nextCloudHostAttempt=0;return;}
            boolean ok=false;
            try{
                if(state==Anchor.CloudAnchorState.SUCCESS){
                    long expiry=System.currentTimeMillis()+365L*86400000L;
                    if(hostingReference!=null){
                        ok=draftStore.savePointCloudReference(controller.measurement(),hostingReference.id,id,pose.getTranslation(),pose.getRotationQuaternion(),expiry);
                        if(ok&&draftStore.loadCloudReference()==null)ok=draftStore.saveCloudReference(controller.measurement(),id,pose.getTranslation(),pose.getRotationQuaternion(),expiry);
                    }else ok=draftStore.saveCloudReference(controller.measurement(),id,pose.getTranslation(),pose.getRotationQuaternion(),expiry);
                }
            }catch(Exception ignored){}
            try{cloudStatus=ok?cloudCoverageStatus():(state==Anchor.CloudAnchorState.SUCCESS?"AR-Referenz konnte lokal nicht gespeichert werden":"AR-Referenz: "+state);}catch(Exception e){cloudStatus="Cloud-Referenz gespeichert · Status nicht lesbar";}
            cloudSavePending=false;
            cloudLastFailure=ok?"":cloudStatus;
            nextCloudHostAttempt=android.os.SystemClock.elapsedRealtime()+(ok?1000:5000);
        }));
        cloudStatus=started?"Cloud aktiv · AR-Position wird gesichert …":"Cloud aktiv · "+controller.cloudHostDiagnostic()+" · Umgebung weiter scannen";
        if(!cloudLastFailure.isEmpty())cloudStatus+=" | Letzter Fehler: "+cloudLastFailure;
        if(started){insufficientScanSince=0;cloudSavePending=true;nextCloudHostAttempt=now+120000L;}
        else if(controller.productionCloudScanning()){insufficientScanSince=0;nextCloudHostAttempt=now+1000L;}
        else if(cloudStatus.startsWith("Cloud aktiv · Scanqualität: unzureichend")){
            if(insufficientScanSince==0)insufficientScanSince=now;
            if(now-insufficientScanSince>=SCAN_GUIDANCE_TIMEOUT_MS){
                cloudStatus="Cloud aktiv · Scanqualität: unzureichend · Lokal weiterarbeiten oder Umgebung weiter scannen";
                nextCloudHostAttempt=now+15000L;
            }
        }else insufficientScanSince=0;
    }
    private void showArInventory(){
        arMenu("Bestand",new String[]{"Bestandsansicht ein-/ausblenden","Archiv","Absteckung","Überdeckung – Verlauf"},
            ()->{if(!draftBlocked){showExistingUtilities=!showExistingUtilities;markerOverlay.invalidate();}else Toast.makeText(this,"Zuerst Referenzpunkte registrieren.",Toast.LENGTH_SHORT).show();},()->showInventoryArchive(),()->chooseStakeTarget(),()->showCoverHistory());
    }
    private void showReplayControls(){
        new android.app.AlertDialog.Builder(this).setTitle("OpenCV · Replay-Test")
            .setMessage("Nur auf ausdrücklichen Wunsch: bis zu 120 Suchversuche mit visuellen Merkmalen, lokaler 3D-Geometrie und Kameraparametern. Keine Fotos oder GPS-Daten. Datei bleibt lokal, bis Sie sie teilen. Neue Aufnahme ersetzt die alte.")
            .setNeutralButton("Schließen",null)
            .setNegativeButton("Aufnahme starten",(d,w)->replayAction(true))
            .setPositiveButton("Stoppen / Teilen",(d,w)->replayAction(false)).show();
    }
    private void replayAction(boolean start){
        if(!active)return;
        surface.queueEvent(()->{
            if(!active||isFinishing())return;
            try{
                if(visualSearch==null){
                    if(!org.opencv.android.OpenCVLoader.initLocal())throw new IllegalStateException("OpenCV nicht verfügbar");
                    visualSearch=new LocalReferenceAsyncRecovery(this,visualMapKey(),visualPerformance);
                }
                visualSearch.traceAction(start,file->runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(start){Toast.makeText(this,"Replay-Aufnahme aktiv · automatische Positionssuche ausführen",Toast.LENGTH_LONG).show();return;}
                    if(!file.isFile()||file.length()==0){Toast.makeText(this,"Keine Replay-Suchversuche aufgezeichnet",Toast.LENGTH_LONG).show();return;}
                    try{
                        android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".photos",file);
                        Intent send=new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send,"OpenCV-Replay teilen"));
                    }catch(Exception e){Toast.makeText(this,"Replay teilen fehlgeschlagen: "+e.getMessage(),Toast.LENGTH_LONG).show();}
                }),e->runOnUiThread(()->Toast.makeText(this,"Replay: "+e.getMessage(),Toast.LENGTH_LONG).show()));
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Replay: "+e.getMessage(),Toast.LENGTH_LONG).show());}
        });
    }
    private String historicalMapDiagnostic(){
        try{
            ArMapRelationRecord r=draftStore.loadVisualRelation();
            if(r!=null)return String.format(Locale.GERMANY,"Letzter gespeicherter Kartenvergleich: %.1f cm · Streuung %.1f cm · %s · historische Beobachtung, erneute Prüfung nötig",r.displacementMetres*100,r.spreadMetres*100,r.decision.label);
        }catch(Exception e){android.util.Log.w("Feldaufmass","Historical comparison invalid",e);}
        return "";
    }
    private void exportTrainingDataset(){
        new android.app.AlertDialog.Builder(this).setTitle("AR-Lerndaten exportieren")
            .setMessage("Nur zusammengefasste Suchstatistik dieses Projekts: keine Fotos, GPS-Daten, Koordinaten, Projektnamen oder Geräte-IDs. Eine zufällige Exportserien-ID ermöglicht die Erkennung überlappender Exporte. Visuelle Treffer sind keine unabhängige Genauigkeitsprüfung. Die Datei wird nur über Ihre Auswahl geteilt.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Exportieren",(dialog,which)->{
                try{
                    String json=trainingDataset.exportJson();
                    if(trainingDataset.total()==0){Toast.makeText(this,"Noch keine Lerndaten vorhanden",Toast.LENGTH_SHORT).show();return;}
                    java.io.File dir=new java.io.File(getFilesDir(),"ar_training");
                    if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Exportordner fehlt");
                    java.io.File file=new java.io.File(dir,"ar_training_"+java.util.UUID.randomUUID()+".json");
                    try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){
                        out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".photos",file);
                    Intent send=new Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(android.content.ClipData.newRawUri("AR-Lerndaten",uri));
                    startActivity(Intent.createChooser(send,"AR-Lerndaten teilen"));
                }catch(Exception e){Toast.makeText(this,"Export fehlgeschlagen: "+e.getMessage(),Toast.LENGTH_LONG).show();}
            }).show();
    }
    private void showOpenCvPerformance(){
        String report=controller.cameraDiagnostic()+"\n"+monitorDiagnostic+"\n"+trackingRiskReport+"\n"+visualCoverageReport+"\n"+originalMapDiagnostic+"\n"+historicalMapDiagnostic()+"\n\n"+lastVisualRegistrationDiagnostic+"\n"+visualConfirmationDiagnostic+"\n\n"+visualPerformance.report()+"\n"+visualLoad.searchPressureReport(android.os.SystemClock.elapsedRealtime())+"\n"+visualMemoryPressure.report()+"\n"+frameLoadDiagnostics.report()+"\n\n"+learningHistory.report();
        new android.app.AlertDialog.Builder(this).setTitle("OpenCV-Diagnose").setMessage(report)
            .setNeutralButton("Kopieren",(d,w)->{
                android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(clipboard!=null){clipboard.setPrimaryClip(android.content.ClipData.newPlainText("OpenCV-Diagnose",report));Toast.makeText(this,"Diagnose kopiert",Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("Teilen",(d,w)->{
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report);
                startActivity(Intent.createChooser(send,"OpenCV-Diagnose teilen"));
            }).setPositiveButton("Schließen",null).show();
    }
    private int requestedCpuResolution(){
        android.content.SharedPreferences prefs=getSharedPreferences("app_settings",MODE_PRIVATE);
        int height=prefs.getInt("ar_cpu_resolution",prefs.getBoolean("ar_cpu_720_experimental",false)?720:0);
        return height==720||height==1080?height:0;
    }
    private void showCpuCameraResolution(){
        android.content.SharedPreferences prefs=getSharedPreferences("app_settings",MODE_PRIVATE);
        int selected=requestedCpuResolution();
        new android.app.AlertDialog.Builder(this).setTitle("OpenCV · Kameraauflösung (Beta)")
            .setSingleChoiceItems(new String[]{"Standard (ARCore)","1280 × 720 (HD)","1920 × 1080 (Full HD)"},
                selected==1080?2:selected==720?1:0,(d,w)->{
                    int height=w==2?1080:w==1?720:0;
                    prefs.edit().putInt("ar_cpu_resolution",height).apply();
                    d.dismiss();
                    Toast.makeText(this,"Auflösung beim nächsten AR-Start aktiv",Toast.LENGTH_SHORT).show();
                })
            .setTitle("Aktiv: "+controller.cpuResolution()+" · CPU")
            .setNegativeButton("Schließen",null).show();
    }
    private void showCameraStabilization(){
        android.content.SharedPreferences prefs=getSharedPreferences("app_settings",MODE_PRIVATE);
        boolean requested=prefs.getBoolean("ar_eis_experimental",false);
        new android.app.AlertDialog.Builder(this).setTitle("Kamerastabilisierung (Beta)")
            .setMessage("EIS glättet das Kamerabild auf unterstützten Geräten.\n\n"
                +"Aktuelle AR-Sitzung: "+(controller.eisEnabled()?"EIS aktiv":controller.eisSupported()?"EIS aus":"EIS nicht unterstützt")
                +"\nEinstellung für nächsten AR-Start: "+(requested?"Ein":"Aus")
                +"\n\nExperimentell: Messgenauigkeit mit Kontrollmaß prüfen. Änderung gilt nach erneutem Öffnen des AR-Aufmaßes.")
            .setNeutralButton("Schließen",null)
            .setNegativeButton("Aus",(d,w)->{
                prefs.edit().putBoolean("ar_eis_experimental",false).apply();
                Toast.makeText(this,"EIS aus beim nächsten AR-Start",Toast.LENGTH_SHORT).show();
            })
            .setPositiveButton("Ein",(d,w)->{
                if(!controller.eisSupported()){
                    Toast.makeText(this,"EIS wird von dieser Kamerakonfiguration nicht unterstützt",Toast.LENGTH_LONG).show();
                    return;
                }
                prefs.edit().putBoolean("ar_eis_experimental",true).apply();
                Toast.makeText(this,"EIS ein beim nächsten AR-Start",Toast.LENGTH_SHORT).show();
            }).show();
    }
    private void showArAiContext(){
        if(!active||draftBlocked||pointDecisionPending||alignmentMode||surface==null)return;
        long age=android.os.SystemClock.elapsedRealtime()-aiProjectionTime;
        final java.util.List<String> aimed=new java.util.ArrayList<>();
        if(aiProjectionTime>0&&age>=0&&age<=500&&showExistingUtilities&&markerOverlay!=null){
            double w=markerOverlay.getWidth(),h=markerOverlay.getHeight();
            for(UtilityOverlay line:utilityOverlays){
                if("Rohr".equals(line.kind)?!showPipeLayer:!showCableLayer)continue;
                if(ArAiObjectContext.distance(line.points,w/2,h/2,w,h)<=dpAr(28))aimed.add(line.id);
            }
        }
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(!active||draftBlocked||pointDecisionPending||alignmentMode||m.isInterrupted()||!controller.spatialReady())return;
            ArMeasure.UtilityLine remembered=aiObjectContext.resolve(m);
            java.util.List<ArMeasure.UtilityLine> lines=m.utilities();
            java.util.List<ArMeasure.UtilityLine> ordered=new java.util.ArrayList<>();
            for(ArMeasure.UtilityLine line:lines)if(aimed.contains(line.id))ordered.add(line);
            for(ArMeasure.UtilityLine line:lines)if(!aimed.contains(line.id))ordered.add(line);
            String[] labels=new String[ordered.size()];
            for(int i=0;i<labels.length;i++){
                ArMeasure.UtilityLine line=ordered.get(i);
                labels[i]=(aimed.contains(line.id)?"◎ ":"")+(line==remembered?"AI · ":"")+line.name+" · "+line.id.substring(0,Math.min(8,line.id.length()));
            }
            final int generation=registrationGeneration;
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked||generation!=registrationGeneration)return;
                if(ordered.isEmpty()){Toast.makeText(this,"Zuerst eine Leitung erfassen.",Toast.LENGTH_SHORT).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle(aimed.size()>1?"AI · Mehrere Leitungen am Fadenkreuz":"AI · Leitung auswählen")
                    .setItems(labels,(d,i)->{
                        String id=ordered.get(i).id;
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(!active||draftBlocked||pointDecisionPending||alignmentMode||generation!=registrationGeneration||current.isInterrupted()||!controller.spatialReady())return;
                            for(ArMeasure.UtilityLine line:current.utilities())if(id.equals(line.id)){
                                aiObjectContext.select(id);
                                runOnUiThread(()->{markerOverlay.invalidate();Toast.makeText(this,"AI-Kontext: "+line.name,Toast.LENGTH_SHORT).show();});
                                return;
                            }
                        });
                    }).setNeutralButton("Auswahl löschen",(d,w)->{aiObjectContext.clear();markerOverlay.invalidate();})
                    .setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private boolean aiDiameterUnlinked(ArMeasure.UtilityLine line){
        try{
            for(ProfileUtility item:profileUtilities)if(line.id.equals(item.source.optString("utilityId","")))return false;
            if(sessionProject==null)return false;
            android.content.SharedPreferences prefs=getSharedPreferences("legacy".equals(sessionProject)?"MainActivity":"project_"+sessionProject,MODE_PRIVATE);
            org.json.JSONArray route=new org.json.JSONArray(prefs.getString("routeSketch","[]"));
            for(int i=0;i<route.length();i++){
                org.json.JSONObject row=route.optJSONObject(i);if(row==null)continue;
                if(!row.has("arUtilitySketch"))continue;
                org.json.JSONArray lines=row.getJSONArray("arUtilitySketch");
                for(int j=0;j<lines.length();j++)if(line.id.equals(lines.getJSONObject(j).optString("id","")))return false;
            }
            return true;
        }catch(Exception e){return false;}
    }
    private android.speech.SpeechRecognizer arAiSpeech;
    private final ArAiResourceGate.Recovery arAiRecovery=new ArAiResourceGate.Recovery();
    private final Runnable arAiRecoveryWatch=new Runnable(){
        @Override public void run(){
            if(!active)return;
            if(!arAiRecovery.allow(arAiResourceDecision(),android.os.SystemClock.elapsedRealtime())){
                arAiResourceHandler.postDelayed(this,1000);return;
            }
            Toast.makeText(ArMeasureActivity.this,"AI wieder bereit · Spracheingabe bei Bedarf starten.",Toast.LENGTH_SHORT).show();
        }
    };
    private void scheduleArAiRecovery(){
        arAiResourceHandler.removeCallbacks(arAiRecoveryWatch);
        if(active)arAiResourceHandler.postDelayed(arAiRecoveryWatch,1000);
    }
    private final android.os.Handler arAiResourceHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable arAiResourceWatch=new Runnable(){
        @Override public void run(){
            if(arAiSpeech==null)return;
            ArAiResourceGate.Decision decision=arAiResourceDecision();
            if(!active||!arAiRecovery.allow(decision,android.os.SystemClock.elapsedRealtime())){
                stopArAiSpeech();scheduleArAiRecovery();
                Toast.makeText(ArMeasureActivity.this,"AI pausiert · AR hat Vorrang ("+decision+").",Toast.LENGTH_LONG).show();
                return;
            }
            arAiResourceHandler.postDelayed(this,1000);
        }
    };
    private ArAiResourceGate.Decision arAiResourceDecision(){
        try{
            android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);
            android.app.ActivityManager manager=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            if(power==null||manager==null||android.os.Build.VERSION.SDK_INT<29)return ArAiResourceGate.Decision.UNKNOWN;
            android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            Runtime runtime=Runtime.getRuntime();
            long stamp=arAiFpsSampleAt;
            return ArAiResourceGate.evaluate(visualRenderFps,stamp==0?-1:android.os.SystemClock.elapsedRealtime()-stamp,
                power.getCurrentThermalStatus(),power.isPowerSaveMode(),info.lowMemory,info.availMem,info.threshold,
                runtime.totalMemory()-runtime.freeMemory(),runtime.maxMemory());
        }catch(RuntimeException ex){return ArAiResourceGate.Decision.UNKNOWN;}
    }
    private void stopArAiSpeech(){
        arAiResourceHandler.removeCallbacks(arAiResourceWatch);
        android.speech.SpeechRecognizer old=arAiSpeech;
        arAiSpeech=null;
        if(old!=null){
            try{old.cancel();}catch(RuntimeException e){
                android.util.Log.w("Feldaufmass","AI speech cancellation failed",e);
            }
            try{old.destroy();}catch(RuntimeException e){
                android.util.Log.w("Feldaufmass","AI speech cleanup failed",e);
            }
        }
    }
    private void startArAiSpeech(EditText input,String language,int generation){
        if(!active||!input.isAttachedToWindow()||generation!=registrationGeneration)return;
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},7422);
            Toast.makeText(this,"Mikrofon erlauben und Spracheingabe erneut starten.",Toast.LENGTH_LONG).show();
            return;
        }
        stopArAiSpeech();
        if(android.os.Build.VERSION.SDK_INT<31||!android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){
            Toast.makeText(this,"Lokale Spracherkennung nicht verfügbar. Tastatur verwenden.",Toast.LENGTH_LONG).show();
            input.requestFocus();return;
        }
        ArAiResourceGate.Decision decision=arAiResourceDecision();
        if(!arAiRecovery.allow(decision,android.os.SystemClock.elapsedRealtime())){
            scheduleArAiRecovery();
            Toast.makeText(this,"AI pausiert · AR hat Vorrang ("+decision+"). Text eingeben oder später erneut versuchen.",Toast.LENGTH_LONG).show();
            input.requestFocus();return;
        }
        try{
            final android.speech.SpeechRecognizer recognizer=android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            arAiSpeech=recognizer;
            recognizer.setRecognitionListener(new android.speech.RecognitionListener(){
                public void onReadyForSpeech(Bundle b){}
                public void onBeginningOfSpeech(){}
                public void onRmsChanged(float rms){}
                public void onBufferReceived(byte[] bytes){}
                public void onEndOfSpeech(){}
                public void onPartialResults(Bundle b){}
                public void onEvent(int type,Bundle b){}
                public void onError(int error){
                    if(arAiSpeech!=recognizer)return;
                    stopArAiSpeech();
                    Toast.makeText(ArMeasureActivity.this,"Spracheingabe fehlgeschlagen ("+error+"). Text eingeben oder erneut versuchen.",Toast.LENGTH_LONG).show();
                }
                public void onResults(Bundle b){
                    if(arAiSpeech!=recognizer)return;
                    java.util.ArrayList<String> values=b==null?null:b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    ArAiResourceGate.Decision decision=arAiResourceDecision();
                    stopArAiSpeech();
                    if(!active||generation!=registrationGeneration||!input.isAttachedToWindow())return;
                    if(!arAiRecovery.allow(decision,android.os.SystemClock.elapsedRealtime())){scheduleArAiRecovery();return;}
                    if(values!=null&&!values.isEmpty()&&values.get(0)!=null){
                        input.setText(values.get(0));input.setSelection(input.length());
                    }
                }
            });
            Intent speechIntent=new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            speechIntent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            speechIntent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,language);
            speechIntent.putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
            speechIntent.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS,false);
            arAiResourceHandler.removeCallbacks(arAiRecoveryWatch);
            recognizer.startListening(speechIntent);
            arAiResourceHandler.postDelayed(arAiResourceWatch,1000);
            Toast.makeText(this,"Jetzt sprechen. Ergebnis anschließend prüfen.",Toast.LENGTH_SHORT).show();
        }catch(RuntimeException e){
            stopArAiSpeech();
            Toast.makeText(this,"Lokale Spracheingabe nicht verfügbar. Text eingeben.",Toast.LENGTH_LONG).show();
        }
    }
    private void showArAiDiameter(){
        if(!active||draftBlocked||pointDecisionPending||alignmentMode||surface==null)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(!active||draftBlocked||m.isInterrupted()||!controller.spatialReady())return;
            ArMeasure.UtilityLine selected=aiObjectContext.resolve(m);
            if(selected==null||!"Rohr".equals(selected.kind)){
                runOnUiThread(()->Toast.makeText(this,"Zuerst ein Rohr im AI-Kontext auswählen.",Toast.LENGTH_SHORT).show());return;
            }
            final int generation=registrationGeneration;
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked||generation!=registrationGeneration)return;
                EditText input=new EditText(this);
                input.setSingleLine(true);input.setHint("z. B. 160 mm / нет, 160 мм");
                android.widget.LinearLayout commandView=new android.widget.LinearLayout(this);
                commandView.setOrientation(android.widget.LinearLayout.VERTICAL);
                commandView.addView(input);
                for(String language:new String[]{"de-DE","ru-RU"}){
                    android.widget.Button speech=new android.widget.Button(this);
                    speech.setText("ru-RU".equals(language)?"Русский · Spracheingabe":"Deutsch · Spracheingabe");
                    speech.setOnClickListener(v->{
                        if(!active||generation!=registrationGeneration)return;
                        startArAiSpeech(input,language,generation);
                    });
                    commandView.addView(speech);
                }
                android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("AI · "+selected.name)
                    .setMessage("Außendurchmesser korrigieren. Material, Medium, SDR und gemessene Punkte bleiben unverändert. Nur AR-Entwurf; bereits verknüpfte Leitungen separat bearbeiten.")
                    .setView(commandView).setNegativeButton("Abbrechen",null).setPositiveButton("Prüfen",null).create();
                dialog.setOnDismissListener(d->stopArAiSpeech());
                dialog.show();dialog.getButton(-1).setOnClickListener(v->{
                    String phrase=input.getText().toString();
                    if(ArAiDiameterCommand.asksDiameter(phrase)){
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(!active||draftBlocked||generation!=registrationGeneration||current.isInterrupted()
                                ||aiObjectContext.resolve(current)!=selected){
                                runOnUiThread(()->input.setError(ArAiDiameterCommand.russian(phrase)?"Труба больше не выбрана.":"Rohr nicht mehr ausgewählt."));return;
                            }
                            String answer=ArAiDiameterCommand.diameterAnswer(phrase,ArAiDiameterCommand.currentEntry(selected.catalogKey));
                            runOnUiThread(()->{if(dialog.isShowing())dialog.setMessage(answer);});
                        });
                        return;
                    }
                    int mm=ArAiDiameterCommand.dialogMillimetres(phrase);
                    PipeCatalog.Entry replacement=ArAiDiameterCommand.replacement(selected.catalogKey,mm);
                    if(replacement==null){input.setError(ArAiDiameterCommand.russian(phrase)?"Укажи однозначный наружный диаметр из той же серии труб, например 160 мм.":"Eindeutigen Außendurchmesser aus derselben Katalogserie eingeben, z. B. 160 mm.");return;}
                    if(selected.catalogKey.equals(replacement.key())){input.setError("Durchmesser bereits vorhanden.");return;}
                    dialog.dismiss();
                    new android.app.AlertDialog.Builder(this).setTitle("Rohrdurchmesser ändern?")
                        .setMessage(selected.name+" → "+replacement.label()+"\n\n"+(ArAiDiameterCommand.russian(phrase)?"Новый наружный диаметр: "+mm+" мм. Точки замера и исходные координаты сохраняются. Расчётная ось трубы может измениться.":"Neuer Außendurchmesser: "+mm+" mm. Messpunkte und Rohkoordinaten bleiben unverändert. Die aus dem Scheitel abgeleitete Achse kann sich ändern."))
                        .setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(d,w)->surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(!active||draftBlocked||pointDecisionPending||alignmentMode||generation!=registrationGeneration||current.isInterrupted()
                                ||!controller.spatialReady()||aiObjectContext.resolve(current)!=selected||!aiDiameterUnlinked(selected)){
                                runOnUiThread(()->Toast.makeText(this,"Rohr geändert, AR-Bezug fehlt oder Leitung bereits verknüpft.",Toast.LENGTH_LONG).show());return;
                            }
                            if(!current.correctPipeCatalog(selected,replacement)){
                                runOnUiThread(()->Toast.makeText(this,"Änderung nicht möglich: Profil oder Formstücke prüfen.",Toast.LENGTH_LONG).show());return;
                            }
                            confirmedAxisLine=null;axisProjected=new float[0];
                            saveDraftIfChanged(current);
                            boolean saved=!draftSaveFailed;
                            FeldaufmassApplication.record(saved?AiDiagnosticHistory.Event.AI_PIPE_DIAMETER_SAVED:AiDiagnosticHistory.Event.AI_PIPE_DIAMETER_FAILED);
                            runOnUiThread(()->{markerOverlay.invalidate();Toast.makeText(this,saved?"Durchmesser gespeichert · Querschnitt aktualisiert":"Durchmesser geändert, Speichern fehlgeschlagen.",Toast.LENGTH_LONG).show();});
                        })).show();
                });
            });
        });
    }
    private void showArAiUtilityInfo(){
        if(!active||draftBlocked||surface==null)return;
        final int generation=registrationGeneration;
        final String selectedId=aiObjectContext.selected();
        if(selectedId==null){
            Toast.makeText(this,"Zuerst eine Leitung im AI-Kontext auswählen.",Toast.LENGTH_LONG).show();return;
        }
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        EditText phrase=new EditText(this);phrase.setHint("Wie lang ist das Kabel? / Какая длина?");panel.addView(phrase);
        for(String language:new String[]{"de-DE","ru-RU"}){
            Button speech=new Button(this);speech.setText("ru-RU".equals(language)?"Русский":"Deutsch");panel.addView(speech);
            speech.setOnClickListener(v->startArAiSpeech(phrase,language,generation));
        }
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("AI · Leitungsdaten")
            .setMessage("Typ, Durchmesser, Spannung, Länge, Material · nur Projektdaten.")
            .setView(panel).setNegativeButton("Schließen",null).setPositiveButton("Antwort",null).create();
        dialog.setOnDismissListener(d->stopArAiSpeech());dialog.show();
        final java.util.concurrent.atomic.AtomicInteger query=new java.util.concurrent.atomic.AtomicInteger();
        dialog.getButton(-1).setOnClickListener(v->{
            final String question=phrase.getText().toString();
            final int request=query.incrementAndGet();
            surface.queueEvent(()->{
                ArMeasure current=controller.measurement();
                boolean valid=active&&!draftBlocked&&generation==registrationGeneration&&selectedId.equals(aiObjectContext.selected());
                ArMeasure.UtilityLine line=valid?aiObjectContext.resolve(current):null;
                if(line!=null&&!selectedId.equals(line.id))line=null;
                double scale=current.isInterrupted()?Double.NaN:current.scale();
                String answer=AiUtilityKnowledge.answer(question,line,scale);
                AiQuestionHistory.Reason gap=AiUtilityKnowledge.gap(question,line,scale);
                runOnUiThread(()->{
                    if(active&&generation==registrationGeneration&&dialog.isShowing()&&query.get()==request&&selectedId.equals(aiObjectContext.selected())){
                        if(gap!=null)AiQuestionFeedback.record(this,gap,question);
                        dialog.setMessage(answer);
                        if(AiOnlineResearch.mayOffer(gap)&&!question.trim().isEmpty()){
                            AiOnlineResearchDialog.launch(this,question,()->active&&!draftBlocked&&generation==registrationGeneration&&dialog.isShowing()&&query.get()==request&&selectedId.equals(aiObjectContext.selected()));
                        }
                    }
                });
            });
        });
    }
    private void showArAiSkills(){
        java.util.List<AiSkillRegistry.Skill> skills=AiSkillRegistry.skills();
        String[] labels=new String[skills.size()];
        for(int i=0;i<skills.size();i++)labels[i]=skills.get(i).de+"\n"+skills.get(i).ru;
        new android.app.AlertDialog.Builder(this).setTitle("Feldaufmaß AI · Fähigkeiten")
            .setItems(labels,(d,i)->{
                switch(skills.get(i)){
                    case SELECT_UTILITY: showArAiContext();break;
                    case UTILITY_INFO: showArAiUtilityInfo();break;
                    case OFFLINE_REFERENCES: AiOnlineResearchDialog.showLibrary(this,0);break;
                    case PIPE_DIAMETER: showArAiDiameter();break;
                    case PROFILE_POSITION: chooseArAiProfileSection();break;
                }
            }).setNeutralButton("Lernbeispiele",(d,w)->AiQuestionFeedback.show(this)).setNegativeButton("Schließen",null).show();
    }
    private void showArMore(){
        if(!cloudEnabled()){
            arMenu("Mehr",new String[]{"Neues AR-Aufmaß","Manuell ausrichten","Kontrollmaß","Toleranz",showRoutePoints?"Trassenpunkte ausblenden":"Trassenpunkte anzeigen","Messstatus","OpenCV-Diagnose","Feldaufmaß AI · Leitung wählen","AI · Rohrdurchmesser ändern","AI · Rohrposition im Profil","Feldaufmaß AI · Fähigkeiten","Feldaufmaß AI · Diagnose","AR-Lerndaten exportieren","Replay-Test","Kamerastabilisierung (Beta)","Kameraauflösung (Beta)","Schließen"},()->newArDraft(),()->beginRegistration(),()->controlDialog(),()->insertionToleranceDialog(),()->{showRoutePoints=!showRoutePoints;markerOverlay.invalidate();},()->new android.app.AlertDialog.Builder(this).setTitle("Messstatus").setMessage(status.getText()).setPositiveButton("OK",null).show(),()->showOpenCvPerformance(),()->showArAiContext(),()->showArAiDiameter(),()->chooseArAiProfileSection(),()->showArAiSkills(),()->AiDiagnosticExport.show(this),()->exportTrainingDataset(),()->showReplayControls(),()->showCameraStabilization(),()->showCpuCameraResolution(),()->requestArExit());return;
        }
        arMenu("Mehr",new String[]{"Neues AR-Aufmaß","Fortsetzen","Kontrollmaß","Toleranz","Cloud-Scan erneut starten","Cloud-Diagnose",showRoutePoints?"Trassenpunkte ausblenden":"Trassenpunkte anzeigen","Messstatus","Schließen"},
            ()->newArDraft(),()->beginRegistration(),()->controlDialog(),()->insertionToleranceDialog(),()->surface.queueEvent(()->{if(!cloudSavePending&&!cloudProbePending){controller.cancelCloudHost();insufficientScanSince=0;nextCloudHostAttempt=0;nextScanQualityUpdate=0;liveScanQuality="";}}),()->cloudProbeMenu(),()->{showRoutePoints=!showRoutePoints;markerOverlay.invalidate();},()->new android.app.AlertDialog.Builder(this).setTitle("Messstatus").setMessage(status.getText()).setPositiveButton("OK",null).show(),()->requestArExit());
    }
    private void newArDraft(){
        new android.app.AlertDialog.Builder(this).setTitle("Neues AR-Aufmaß?").setMessage("Der gespeicherte AR-Entwurf wird gelöscht. Die Projektzeichnung bleibt unverändert.").setNegativeButton("Abbrechen",null).setPositiveButton("Neu",(d,w)->{if(draftStore.clear()){aiObjectContext.clear();draftBlocked=false;lastSavedDraft="";reset=true;}else Toast.makeText(this,"Entwurf konnte nicht gelöscht werden.",Toast.LENGTH_LONG).show();}).show();
    }
    private void showReferenceOverview(){
        if(!active)return;
        surface.queueEvent(()->{
            try{
                ArMeasure m=draftBlocked?draftStore.load():controller.measurement();
                if(m==null)return;
                java.util.List<ArMeasure.Point> route=m.points(),refs=m.references();
                java.util.ArrayList<ArMeasure.Point> all=new java.util.ArrayList<>(route);all.addAll(refs);
                String[] names=new String[refs.size()];
                for(int i=0;i<refs.size();i++)names[i]=m.name(refs.get(i),"R"+(i+1));
                runOnUiThread(()->{
                    if(!active||isFinishing())return;
                    LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
                    android.view.View plan=new android.view.View(this){
                        final android.graphics.Paint paint=new android.graphics.Paint(3);
                        @Override protected void onDraw(android.graphics.Canvas canvas){
                            super.onDraw(canvas);canvas.drawColor(0xff080b0c);
                            if(all.isEmpty())return;
                            double minX=all.get(0).x,maxX=minX,minZ=all.get(0).z,maxZ=minZ;
                            for(ArMeasure.Point p:all){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);}
                            double scale=Math.min(Math.max(1,getWidth()-dpAr(64))/Math.max(.1,maxX-minX),Math.max(1,getHeight()-dpAr(64))/Math.max(.1,maxZ-minZ));
                            double cx=(minX+maxX)/2,cz=(minZ+maxZ)/2;
                            paint.setColor(teal);paint.setStrokeWidth(dpAr(2));
                            for(int i=1;i<route.size();i++){ArMeasure.Point a=route.get(i-1),b=route.get(i);canvas.drawLine((float)(getWidth()/2.0+(a.x-cx)*scale),(float)(getHeight()/2.0+(a.z-cz)*scale),(float)(getWidth()/2.0+(b.x-cx)*scale),(float)(getHeight()/2.0+(b.z-cz)*scale),paint);}
                            for(ArMeasure.Point p:route)canvas.drawCircle((float)(getWidth()/2.0+(p.x-cx)*scale),(float)(getHeight()/2.0+(p.z-cz)*scale),dpAr(3),paint);
                            paint.setColor(0xffffb74d);paint.setTextSize(dpAr(12));
                            for(int i=0;i<refs.size();i++){ArMeasure.Point p=refs.get(i);float x=(float)(getWidth()/2.0+(p.x-cx)*scale),y=(float)(getHeight()/2.0+(p.z-cz)*scale);canvas.drawCircle(x,y,dpAr(5),paint);canvas.drawText(names[i],x+dpAr(7),y-dpAr(7),paint);}
                        }
                    };
                    panel.addView(plan,new LinearLayout.LayoutParams(-1,dpAr(240)));
                    TextView hint=new TextView(this);hint.setText("Draufsicht · Türkis: Trasse · Orange: Referenzpunkte. Keine Live-Position.");panel.addView(hint);
                    new android.app.AlertDialog.Builder(this).setTitle("Referenzübersicht").setView(panel).setNegativeButton("Schließen",null).setPositiveButton("Referenzpunkte",(d,w)->showReferenceList()).show();
                });
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Referenzübersicht nicht verfügbar.",Toast.LENGTH_SHORT).show());}
        });
    }
    private void showReferenceList(){
        if(!active)return;
        surface.queueEvent(()->{
            try{
                ArMeasure m=draftBlocked?draftStore.load():controller.measurement();
                if(m==null)return;
                java.util.List<ArMeasure.Point> refs=m.references();
                String[] labels=new String[refs.size()];
                for(int i=0;i<refs.size();i++){Integer tag=m.referenceMarker(refs.get(i));labels[i]=m.name(refs.get(i),"R"+(i+1))+(tag==null?"":String.format(Locale.GERMANY," · TAG-%03d",tag))+(draftStore.loadPointCloudReference(refs.get(i).id)==null?" · Cloud offen":" · Cloud gesichert");}
                runOnUiThread(()->{
                    if(!active||isFinishing())return;
                    android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this).setTitle("Referenzpunkte")
                        .setNeutralButton(showReferences?"Ausblenden":"Einblenden",(d,w)->{showReferences=!showReferences;markerOverlay.invalidate();})
                        .setNegativeButton("Schließen",null);
                    if(!draftBlocked)dialog.setPositiveButton(referenceMode?"Punktmodus beenden":"Referenzpunkt setzen",(d,w)->{if(active&&!pointDecisionPending&&!draftBlocked){selectReferenceMode(!referenceMode);}});
                    if(labels.length==0)dialog.setMessage("Punktmodus starten, danach festen Punkt mit dem Fadenkreuz anvisieren und + drücken. Zum Beenden Referenzpunkte erneut öffnen.");
                    else dialog.setItems(labels,(d,w)->{
                        if(draftBlocked){showReferencePhoto(refs.get(w),labels[w]);return;}
                        editReference(refs.get(w),labels[w]);
                    });
                    dialog.show();
                });
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Referenzpunkte nicht lesbar.",Toast.LENGTH_SHORT).show());}
        });
    }
    private void editReference(ArMeasure.Point ref,String name){
        new android.app.AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"Umbenennen","Referenzpunkt löschen","Foto aufnehmen / ersetzen","Foto anzeigen","Marker zuordnen","Marker lösen"},(d,w)->{
            if(w==4){editReferenceMarker(ref);return;}
            if(w==5){new android.app.AlertDialog.Builder(this).setTitle("Marker lösen?").setMessage("Der Referenzpunkt bleibt erhalten.").setNegativeButton("Abbrechen",null).setPositiveButton("Lösen",(a,b)->saveReferenceMarker(ref,null)).show();return;}
            if(w==2){captureReferencePhoto(ref,name);return;}
            if(w==3){showReferencePhoto(ref,name);return;}
            if(w==0){
                EditText input=new EditText(this);input.setSingleLine(true);input.setText(name);
                new android.app.AlertDialog.Builder(this).setTitle("Referenzpunkt umbenennen").setView(input).setNegativeButton("Abbrechen",null)
                    .setPositiveButton("Speichern",(a,b)->{String value=input.getText().toString();surface.queueEvent(()->{
                        ArMeasure m=controller.measurement();if(!draftBlocked&&!m.isInterrupted())m.rename(ArMeasure.PointType.REFERENZPUNKT,m.references().indexOf(ref),value);
                    });}).show();
            }else new android.app.AlertDialog.Builder(this).setTitle("Referenzpunkt löschen?").setMessage("Die Trassengeometrie bleibt unverändert.").setNegativeButton("Abbrechen",null)
                .setPositiveButton("Löschen",(a,b)->surface.queueEvent(()->{ArMeasure m=controller.measurement();if(!draftBlocked&&!m.isInterrupted())m.removePoint(ArMeasure.PointType.REFERENZPUNKT,m.references().indexOf(ref));})).show();
        }).setNegativeButton("Schließen",null).show();
    }
    private void editReferenceMarker(ArMeasure.Point ref){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted()||!m.references().contains(ref))return;
            Integer existing=m.referenceMarker(ref);
            runOnUiThread(()->{
                if(!active||draftBlocked||isFinishing())return;
                EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                input.setHint("0–586");if(existing!=null)input.setText(String.valueOf(existing));
                android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("AprilTag zuordnen").setMessage("ID des physischen Markers (Familie tag36h11). Den Mittelpunkt als Referenzpunkt verwenden.").setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
                dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
                    try{int id=Integer.parseInt(input.getText().toString().trim());if(id<0||id>586)throw new NumberFormatException();saveReferenceMarker(ref,id);dialog.dismiss();}
                    catch(NumberFormatException e){input.setError("ID von 0 bis 586 eingeben");}
                }));dialog.show();
            });
        });
    }
    private void saveReferenceMarker(ArMeasure.Point ref,Integer id){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(draftBlocked||m.isInterrupted())return;
            boolean ok=m.assignReferenceMarker(ref,id);
            if(ok)saveDraftIfChanged(m);
            runOnUiThread(()->{if(active&&!isFinishing())Toast.makeText(this,ok?(id==null?"Marker gelöst":"Marker zugeordnet"):"Marker-ID bereits vergeben oder Referenzpunkt nicht verfügbar",Toast.LENGTH_LONG).show();});
        });
    }
    private void saveAutomaticReferencePhoto(Frame frame,ArMeasure.Point ref,int width,int height){
        try(android.media.Image image=frame.acquireCameraImage()){
            int w=image.getWidth(),h=image.getHeight();
            android.media.Image.Plane[] planes=image.getPlanes();
            byte[] nv21=new byte[w*h*3/2];
            for(int plane=0;plane<3;plane++){
                java.nio.ByteBuffer buffer=planes[plane].getBuffer();
                int start=buffer.position(),row=planes[plane].getRowStride(),pixel=planes[plane].getPixelStride();
                int pw=plane==0?w:w/2,ph=plane==0?h:h/2;
                for(int y=0;y<ph;y++)for(int x=0;x<pw;x++){
                    int dest=plane==0?y*w+x:w*h+y*w+2*x+(plane==1?1:0);
                    nv21[dest]=buffer.get(start+y*row+x*pixel);
                }
            }
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            if(!new android.graphics.YuvImage(nv21,android.graphics.ImageFormat.NV21,w,h,null).compressToJpeg(new android.graphics.Rect(0,0,w,h),85,raw))throw new IllegalStateException();
            byte[] data=raw.toByteArray();
            android.graphics.Bitmap decoded=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
            if(decoded==null)throw new IllegalStateException();
            android.graphics.Bitmap bitmap=decoded.copy(android.graphics.Bitmap.Config.ARGB_8888,true);
            decoded.recycle();
            try{
                float[] target=new float[2];
                frame.transformCoordinates2d(Coordinates2d.VIEW,new float[]{width/2f,height/2f},Coordinates2d.IMAGE_PIXELS,target);
                android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);
                android.graphics.Paint paint=new android.graphics.Paint(3);
                paint.setColor(0xffffb74d);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(Math.max(3,w/240f));
                float radius=Math.max(14,w/45f);
                canvas.drawCircle(target[0],target[1],radius,paint);
                canvas.drawLine(target[0]-radius*1.5f,target[1],target[0]+radius*1.5f,target[1],paint);
                canvas.drawLine(target[0],target[1]-radius*1.5f,target[0],target[1]+radius*1.5f,paint);
                java.io.ByteArrayOutputStream marked=new java.io.ByteArrayOutputStream();
                if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,marked)||!draftStore.savePhoto(ref.id,marked.toByteArray()))throw new IllegalStateException();
            }finally{bitmap.recycle();}
        }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Referenzpunkt gespeichert, Foto nicht verfügbar.",Toast.LENGTH_SHORT).show());}
    }
    private void captureReferencePhoto(ArMeasure.Point ref,String name){
        if(!active||draftBlocked||pendingPhotoId!=null)return;
        new android.app.AlertDialog.Builder(this).setTitle("Fotoreferenz – "+name)
            .setMessage("Beim Wechsel zur Kamera wird das AR-Tracking unterbrochen. Zum Fortsetzen ist danach eine erneute Registrierung erforderlich.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Foto aufnehmen",(d,w)->surface.queueEvent(()->{
                ArMeasure m=controller.measurement();
                if(!m.references().contains(ref)||m.isInterrupted())return;
                saveDraftIfChanged(m);
                if(draftSaveFailed){runOnUiThread(()->Toast.makeText(this,"Zuerst Entwurf speichern.",Toast.LENGTH_LONG).show());return;}
                runOnUiThread(()->{
                    if(!active||isFinishing()||pendingPhotoId!=null)return;
                    pendingPhotoId=ref.id;
                    try{startActivityForResult(new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE),REFERENCE_PHOTO_REQUEST);}
                    catch(Exception e){pendingPhotoId=null;Toast.makeText(this,"Kamera nicht verfügbar.",Toast.LENGTH_LONG).show();}
                });
            })).show();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putString("pendingReferencePhoto",pendingPhotoId);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=REFERENCE_PHOTO_REQUEST)return;
        String id=pendingPhotoId;pendingPhotoId=null;
        if(result!=RESULT_OK||id==null||data==null||data.getExtras()==null)return;
        try{
            ArMeasure saved=draftStore.load();
            if(saved==null||saved.references().stream().noneMatch(p->p.id.equals(id)))return;
            Object raw=data.getExtras().get("data");
            if(!(raw instanceof android.graphics.Bitmap))throw new IllegalStateException("Foto fehlt");
            android.graphics.Bitmap bitmap=(android.graphics.Bitmap)raw;
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,bytes)||!draftStore.savePhoto(id,bytes.toByteArray()))throw new IllegalStateException("Speichern fehlgeschlagen");
            Toast.makeText(this,"Fotoreferenz gespeichert.",Toast.LENGTH_SHORT).show();
        }catch(Exception e){Toast.makeText(this,"Fotoreferenz konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show();}
    }
    private void showReferencePhoto(ArMeasure.Point ref,String name){
        try{
            byte[] photo=draftStore.loadPhoto(ref.id);
            if(photo==null){Toast.makeText(this,"Kein Referenzfoto vorhanden.",Toast.LENGTH_SHORT).show();return;}
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(photo,0,photo.length);
            if(bitmap==null)throw new IllegalStateException("Foto nicht lesbar");
            ImageView image=new ImageView(this);image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            new android.app.AlertDialog.Builder(this).setTitle(name+" – Fotoreferenz").setView(image).setPositiveButton("Schließen",null).show();
        }catch(Exception e){Toast.makeText(this,"Referenzfoto nicht lesbar.",Toast.LENGTH_LONG).show();}
    }
    private void chooseStakeTarget(){
        if(!active||draftBlocked){Toast.makeText(this,"Zuerst Referenzpunkte registrieren.",Toast.LENGTH_LONG).show();return;}
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> points=new java.util.ArrayList<>();
            java.util.ArrayList<String> names=new java.util.ArrayList<>();
            for(ArMeasure.PointType type:ArMeasure.PointType.values()){
                java.util.List<ArMeasure.Point> group=pointList(m,type);
                for(int i=0;i<group.size();i++){ArMeasure.Point p=group.get(i);points.add(p);names.add(m.name(p,type.name()+" "+(i+1)));}
            }
            for(ArMeasure.UtilityLine line:m.utilities()){
                for(int i=0;i<line.vertices.size();i++){
                    points.add(line.vertices.get(i));
                    names.add(line.name+" · Messpunkt "+(i+1)+" (Oberfläche)");
                }
            }
            for(ArMeasure.UtilityFitting fitting:m.fittings()){
                points.add(fitting.position);
                names.add(fitting.label+" · "+fitting.quality.name()+" (Lage geschätzt)");
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                new android.app.AlertDialog.Builder(this).setTitle("AR-Absteckung (Beta)")
                    .setItems(names.toArray(new String[0]),(d,w)->{coverTarget=null;stakeTarget=points.get(w);stakeProjected=new float[0];stakeGuidance=new double[0];})
                    .setNeutralButton("Ziel entfernen",(d,w)->{coverTarget=null;stakeTarget=null;stakeProjected=new float[0];stakeGuidance=new double[0];})
                    .setPositiveButton("Überdeckung messen",(d,w)->{
                        ArMeasure.Point selected=stakeTarget;
                        if(selected==null){Toast.makeText(this,"Zuerst Leitungs- oder Verbindungspunkt auswählen.",Toast.LENGTH_LONG).show();return;}
                        coverTarget=selected;
                        Toast.makeText(this,"Gelände direkt über dem Ziel anvisieren, dann Punkt setzen.",Toast.LENGTH_LONG).show();
                    })
                    .setNegativeButton("Schließen",null).show();
            });
        });
    }
    private void showCoverHistory(){
        try{
            org.json.JSONArray rows=draftStore.loadCoverObservations();
            StringBuilder report=new StringBuilder();
            java.text.DateFormat format=java.text.DateFormat.getDateTimeInstance();
            for(int i=rows.length()-1;i>=0;i--){
                org.json.JSONObject row=rows.getJSONObject(i);
                report.append(String.format(Locale.GERMANY,"%s\nPunkt-ID: %s\nHöhenabstand: %.2f m · Versatz: %.2f m\n\n",format.format(new java.util.Date(row.getLong("time"))),row.getString("targetId"),row.getDouble("verticalSeparation"),row.getDouble("horizontalOffset")));
            }
            if(rows.length()==0)report.append("Keine Messungen vorhanden.\n");
            report.append("Nur AR-Schätzungen, keine bestätigte Überdeckung.");
            new android.app.AlertDialog.Builder(this).setTitle("Überdeckung – Verlauf").setMessage(report.toString()).setPositiveButton("Schließen",null).show();
        }catch(Exception e){Toast.makeText(this,"Verlauf nicht lesbar.",Toast.LENGTH_LONG).show();}
    }
    private void showInventoryArchive(){
        try{
            org.json.JSONArray snapshots=draftStore.loadInventory();
            String[] labels=new String[snapshots.length()];
            java.text.DateFormat format=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT,Locale.GERMANY);
            for(int i=0;i<labels.length;i++){
                org.json.JSONObject row=snapshots.getJSONObject(labels.length-1-i);
                ArMeasure archived=new ArMeasure();archived.restoreDraft(row.getJSONObject("draft"));
                labels[i]=format.format(new java.util.Date(row.getLong("time")))+" · "+archived.points().size()+" Punkte · "+archived.utilities().size()+" Leitungen";
            }
            android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this).setTitle("AR-Bestand – Archiv").setPositiveButton("Schließen",null);
            if(labels.length==0)dialog.setMessage("Noch kein übernommenes AR-Aufmaß.");
            else dialog.setItems(labels,(d,w)->{
                try{
                    org.json.JSONObject row=snapshots.getJSONObject(labels.length-1-w);
                    ArMeasure archived=new ArMeasure();archived.restoreDraft(row.getJSONObject("draft"));
                    org.json.JSONArray sections=row.optJSONArray("trenchSections"), controls=row.optJSONArray("controlHistory");
                    org.json.JSONObject corrections=row.optJSONObject("sectionCorrections"), photos=row.optJSONObject("referencePhotos");
                    String details=String.format(Locale.GERMANY,"Trassenlänge: %.3f m\nReferenzpunkte: %d\nFormstücke: %d\nGrabenquerschnitte: %s\nManuelle Korrekturen: %s\nKontrollmessungen: %s\nReferenzfotos: %s\n\nKameraansicht erfordert erneute Registrierung.",archived.horizontalLength(),archived.references().size(),archived.fittings().size(),sections==null?"Nicht archiviert":String.valueOf(sections.length()),corrections==null?"Nicht archiviert":String.valueOf(corrections.length()),controls==null?"Nicht archiviert":String.valueOf(controls.length()),photos==null?"Nicht archiviert":String.valueOf(photos.length()));
                    new android.app.AlertDialog.Builder(this).setTitle(labels[w]).setMessage(details).setNegativeButton("Schließen",null)
                            .setPositiveButton("Aufmaß wiederherstellen",(a,b)->confirmArchiveRestore(labels.length-1-w)).show();
                }catch(Exception e){Toast.makeText(this,"Archiv nicht lesbar.",Toast.LENGTH_LONG).show();}
            });
            dialog.show();
        }catch(Exception e){Toast.makeText(this,"Archiv nicht lesbar.",Toast.LENGTH_LONG).show();}
    }
    private void confirmArchiveRestore(int index){
        if(!active||isFinishing())return;
        new android.app.AlertDialog.Builder(this).setTitle("Aufmaß wiederherstellen?")
            .setMessage("Das Archiv bleibt unverändert. Ein vorhandener Entwurf wird nicht überschrieben. Vor der Kameraansicht müssen drei bekannte Punkte erneut registriert werden.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Wiederherstellen",(d,w)->{
                surface.queueEvent(()->{
                    if(!active)return;
                    try{
                        if(draftBlocked||pointDecisionPending||pendingPhotoId!=null||controller.measurement().hasObservations()||draftStore.exists()){
                            runOnUiThread(()->Toast.makeText(this,"Aktuellen Entwurf zuerst abschließen oder verwerfen.",Toast.LENGTH_LONG).show());return;
                        }
                        if(!draftStore.restoreInventory(index))throw new IllegalStateException("Archiv konnte nicht wiederhergestellt werden");
                        draftBlocked=true;
                        routeMenuGeneration++;
        capture=undo=reset=accept=helperCapture=referenceCapture=false;
        // Preserve the selected reference mode across a temporary lifecycle pause.
                        pendingFitting=null;activeUtilityId=null;lastSavedDraft="";
                        runOnUiThread(()->{if(active&&!isFinishing())beginRegistration();});
                    }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Archiv konnte nicht wiederhergestellt werden.",Toast.LENGTH_LONG).show());}
                });
            }).show();
    }
    private void showSavedRouteRecovery(){
        if(!draftBlocked)return;
        final ArMeasure saved=savedForRegistration;
        if(saved==null){new android.app.AlertDialog.Builder(this).setTitle("Gespeicherte Trasse").setMessage("Entwurf konnte nicht gelesen werden. Gespeicherte Daten werden nicht überschrieben.").setPositiveButton("Schließen",null).show();return;}
        java.util.List<ArMeasure.Point> points=saved.points();
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(16),dpAr(10),dpAr(16),dpAr(8));
        TextView info=new TextView(this);info.setText(String.format(Locale.GERMANY,"%d Trassenpunkte · %.2f m\nDraufsicht der gespeicherten Trasse – noch nicht mit der Kamera ausgerichtet.",points.size(),saved.correctedHorizontalLength()));panel.addView(info);
        View plan=new View(this){
            final android.graphics.Paint ink=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c){
                c.drawColor(0xff080b0c);
                if(points.isEmpty())return;
                double minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,minZ=Double.POSITIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY;
                for(ArMeasure.Point p:points){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);}
                float pad=dpAr(28);double fit=Math.min(Math.max(1,getWidth()-2*pad)/Math.max(.05,maxX-minX),Math.max(1,getHeight()-2*pad)/Math.max(.05,maxZ-minZ));
                float lastX=0,lastY=0;
                for(int i=0;i<points.size();i++){
                    ArMeasure.Point p=points.get(i);
                    float x=getWidth()/2f+(float)((p.x-(minX+maxX)/2)*fit),y=getHeight()/2f+(float)((p.z-(minZ+maxZ)/2)*fit);
                    ink.setColor(teal);ink.setStrokeWidth(dpAr(2));if(i>0)c.drawLine(lastX,lastY,x,y,ink);
                    c.drawCircle(x,y,dpAr(4),ink);ink.setTextSize(dpAr(11));c.drawText("P"+(i+1),x+dpAr(6),y-dpAr(6),ink);lastX=x;lastY=y;
                }
            }
        };
        panel.addView(plan,new LinearLayout.LayoutParams(-1,dpAr(180)));
        int count=points.size()+saved.helpers().size()+saved.objects().size()+saved.references().size();
        TextView hint=new TextView(this);hint.setText(count==0?"Keine gespeicherten Bezugspunkte.":count==1?"Einzelpunkt vor Ort erneut messen. Richtung bleibt unbestimmt.":count==2?"Zwei bekannte Punkte vor Ort erneut messen (mindestens 0,30 m Abstand).":"Drei bekannte, nicht auf einer Geraden liegende Punkte vor Ort erneut messen.");panel.addView(hint);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Trasse wiederfinden").setView(panel).setNegativeButton("Schließen",null).setPositiveButton("Position wiederherstellen",(d,w)->beginRegistration()).create();
        dialog.setOnDismissListener(d->recoveryPlanShown=false);
        dialog.show();dialog.getButton(-1).setEnabled(count>=1&&active);
    }
    private int registrationTarget(){
        if(markerRegistration||savedForRegistration==null)return 3;
        return 2;
    }
    private void beginRegistration(){beginRegistration(false);}
    private volatile boolean alignmentMode,alignmentHeld,alignmentRelease,alignmentCancel,alignmentFixHeight;
    private boolean alignmentGestureFixHeight;
    private volatile double lastAlignmentHeightDifference=Double.NaN;
    private volatile int alignmentAxisMode;
    private int alignmentGestureAxisMode;
    private ArRegistration alignmentBase;
    private ArMeasure.Point alignmentOrigin,alignmentPivot;
    private void updateHeldAlignment(Frame frame,int width,int height){
        if(!alignmentHeld&&!alignmentRelease&&!alignmentCancel)return;
        if(alignmentCancel||draftBlocked||!controller.spatialReady()||frame.getCamera().getTrackingState()!=TrackingState.TRACKING){
            if(alignmentOrigin!=null)controller.setRouteCorrection(alignmentBase);
            if(alignmentOrigin!=null&&!alignmentCancel)runOnUiThread(()->Toast.makeText(this,"Tracking verloren – Ausrichtung verworfen.",Toast.LENGTH_SHORT).show());
            alignmentOrigin=null;alignmentHeld=false;alignmentRelease=false;alignmentCancel=false;return;
        }
        ArMeasure.Point live=controller.previewHit(frame,width/2f,height/2f);
        if(live==null){
            if(alignmentRelease){
                if(alignmentOrigin!=null){
                    controller.setRouteCorrection(alignmentBase);
                    runOnUiThread(()->Toast.makeText(this,"Kein gültiger Zielpunkt – Ausrichtung verworfen.",Toast.LENGTH_SHORT).show());
                }
                alignmentOrigin=null;alignmentPivot=null;alignmentRelease=false;
            }
            return;
        }
        if(alignmentOrigin==null){
            if(!alignmentHeld){alignmentRelease=false;return;}
            java.util.List<ArMeasure.Point> points=controller.measurement().points();
            if(points.isEmpty())return;
            alignmentBase=controller.routeCorrection();
            ArMeasure.Point hit=controller.projectPoint(live);
            alignmentPivot=null;
            // Select by plan position: a surface hit can be above a surveyed sole point.
            double nearest=0.50;
            for(ArMeasure.Point point:points){
                ArMeasure.Point displayed=alignmentBase==null?point:alignmentBase.map(point);
                double distance=Math.hypot(displayed.x-hit.x,displayed.z-hit.z);
                if(distance<nearest){nearest=distance;alignmentPivot=point;}
            }
            if(alignmentPivot==null){
                alignmentHeld=false;
                alignmentRelease=false;
                runOnUiThread(()->Toast.makeText(this,"Vorhandenen Trassenpunkt anvisieren und + erneut halten.",Toast.LENGTH_SHORT).show());
                return;
            }
            alignmentGestureAxisMode=alignmentAxisMode;
            alignmentGestureFixHeight=alignmentGestureAxisMode==1||(alignmentGestureAxisMode==0&&alignmentFixHeight);
            ArMeasure.Point savedHeightPoint=alignmentBase==null?alignmentPivot:alignmentBase.map(alignmentPivot);
            double heightDifference=(hit.y-savedHeightPoint.y)*controller.measurement().scale();
            lastAlignmentHeightDifference=heightDifference*100;
            final String heightReport=String.format(Locale.GERMANY,"Höhenabweichung: %+.1f cm (gleicher Bezugspunkt erforderlich)",heightDifference*100);
            runOnUiThread(()->Toast.makeText(this,heightReport,Toast.LENGTH_LONG).show());
            alignmentOrigin=hit;
            runOnUiThread(()->{
                // Use view haptics, which respect the user's system settings.
                if(surface!=null)surface.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            });
            return;
        }
        // Convert the live hit into the unchanged project frame, not the moving preview.
        controller.setRouteCorrection(alignmentBase);
        ArMeasure.Point target=controller.projectPoint(live);
        ArMeasure.Point base=alignmentBase==null?alignmentPivot:alignmentBase.map(alignmentPivot);
        double yaw=alignmentBase==null?0:Math.atan2(alignmentBase.sin,alignmentBase.cos);
        double dx=base.x-alignmentPivot.x+(alignmentGestureAxisMode==2?0:target.x-alignmentOrigin.x);
        double dy=base.y-alignmentPivot.y+(alignmentGestureFixHeight?0:target.y-alignmentOrigin.y);
        double dz=base.z-alignmentPivot.z+(alignmentGestureAxisMode==2?0:target.z-alignmentOrigin.z);
        controller.setRouteCorrection(ArRegistration.projectCorrection(dx,dy,dz,yaw,alignmentPivot.x,alignmentPivot.z));
        if(alignmentRelease)lastAlignmentHeightDifference=Double.NaN;
        if(alignmentRelease){
            if(Math.hypot(Math.hypot(dx-(base.x-alignmentPivot.x),dz-(base.z-alignmentPivot.z)),dy-(base.y-alignmentPivot.y))<0.005){
                controller.setRouteCorrection(alignmentBase);
                alignmentOrigin=null;alignmentRelease=false;return;
            }
            try{if(!draftStore.saveRouteCorrection(dx,dy,dz,yaw,alignmentPivot.x,alignmentPivot.z))throw new IllegalStateException();
                runOnUiThread(()->Toast.makeText(this,"Trassenposition gespeichert.",Toast.LENGTH_SHORT).show());}
            catch(Exception e){controller.setRouteCorrection(alignmentBase);runOnUiThread(()->Toast.makeText(this,"Korrektur nicht gespeichert.",Toast.LENGTH_LONG).show());}
            alignmentOrigin=null;alignmentRelease=false;
        }
    }
    private void showNumericHeightCorrection(){
        EditText input=new EditText(this);
        input.setSingleLine(true);input.setInputType(8194|4096);input.setHint("+ / − cm");input.setText("0");
        if(Double.isFinite(lastAlignmentHeightDifference))input.setText(String.format(Locale.GERMANY,"%.1f",lastAlignmentHeightDifference));
        LinearLayout controls=new LinearLayout(this);
        controls.setGravity(android.view.Gravity.CENTER_VERTICAL);
        java.util.function.IntConsumer step=delta->{
            try{
                double value=Double.parseDouble(input.getText().toString().trim().replace(',','.'));
                if(!Double.isFinite(value))throw new NumberFormatException();
                input.setText(String.format(Locale.GERMANY,"%.1f",value+delta));
            }catch(NumberFormatException ex){input.setError("Gültigen Wert eingeben");}
        };
        controls.addView(arButton("−1","Einen Zentimeter absenken",()->step.accept(-1),false));
        controls.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(arButton("+1","Einen Zentimeter anheben",()->step.accept(1),false));
        new android.app.AlertDialog.Builder(this).setTitle("Höhenkorrektur (cm)")
            .setMessage("Positive Werte heben die Trasse an, negative senken sie ab. Messvorschlag nur bei identischem Bezugspunkt übernehmen.")
            .setView(controls).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(d,w)->{
                final double cm;
                try{cm=Double.parseDouble(input.getText().toString().trim().replace(',','.'));if(!Double.isFinite(cm))throw new NumberFormatException();}
                catch(NumberFormatException ex){Toast.makeText(this,"Ungültige Höhenkorrektur.",Toast.LENGTH_SHORT).show();return;}
                surface.queueEvent(()->{
                    if(draftBlocked||!controller.spatialReady()||alignmentHeld||alignmentRelease){
                        runOnUiThread(()->Toast.makeText(this,"AR-Position nicht bereit. Bitte erneut versuchen.",Toast.LENGTH_LONG).show());return;
                    }
                    ArMeasure m=controller.measurement();
                    if(m.points().isEmpty()||!Double.isFinite(m.scale())||m.scale()<=0){
                        runOnUiThread(()->Toast.makeText(this,"Keine gültige Trasse vorhanden.",Toast.LENGTH_LONG).show());return;
                    }
                    ArMeasure.Point pivot=m.points().get(0);
                    ArRegistration old=controller.routeCorrection();
                    ArMeasure.Point base=old==null?pivot:old.map(pivot);
                    double dx=base.x-pivot.x,dy=base.y-pivot.y+cm/(100*m.scale()),dz=base.z-pivot.z;
                    double yaw=old==null?0:Math.atan2(old.sin,old.cos);
                    try{
                        ArRegistration next=ArRegistration.projectCorrection(dx,dy,dz,yaw,pivot.x,pivot.z);
                        if(!draftStore.saveRouteCorrection(dx,dy,dz,yaw,pivot.x,pivot.z))throw new IllegalStateException();
                        controller.setRouteCorrection(next);
                        lastAlignmentHeightDifference=Double.NaN;
                        runOnUiThread(()->Toast.makeText(this,"Höhenkorrektur gespeichert.",Toast.LENGTH_SHORT).show());
                    }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Korrektur nicht gespeichert.",Toast.LENGTH_LONG).show());}
                });
            }).show();
    }
    private void confirmManualAlignment(){
        if(draftBlocked){beginRegistration();return;}
        if(controller.spatialReady()&&!controller.measurement().points().isEmpty()){
            if(alignmentMode){alignmentMode=false;alignmentCancel=true;Toast.makeText(this,"Ausrichten beendet.",Toast.LENGTH_SHORT).show();return;}
            new android.app.AlertDialog.Builder(this).setTitle("Manuell ausrichten")
                .setItems(new String[]{"Frei verschieben","Nur horizontal","Nur Höhe","Höhenkorrektur (cm)"},(dialog,index)->{
                    if(index==3){showNumericHeightCorrection();return;}
                    alignmentAxisMode=index;
                    alignmentMode=true;
                    Toast.makeText(this,"Punkt anvisieren, + halten und verschieben",Toast.LENGTH_LONG).show();
                }).setNegativeButton("Abbrechen",null).show();
            return;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Manuell ausrichten")
            .setMessage("Das aktuelle Aufmaß wird lokal gespeichert. Anschließend wird die Position anhand der Referenzpunkte neu ausgerichtet.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Ausrichten",(d,w)->beginRegistration(false,true)).show();
    }
    private void beginRegistration(boolean markers){beginRegistration(markers,false);}
    private void beginRegistration(boolean markers,boolean force){
        if(!active)return;
        surface.queueEvent(()->{
            try{
                ArMeasure current=controller.measurement();
                if(!draftBlocked&&!current.isInterrupted()){
                    if((!force&&!controller.workspaceTrackingPaused())||!current.hasSpatialObservations()){
                        runOnUiThread(()->Toast.makeText(this,"Kein unterbrochenes Aufmaß vorhanden.",Toast.LENGTH_SHORT).show());return;
                    }
                    // A persistent anchor conflict also needs explicit re-registration.
                    // Preserve the draft before abandoning the current spatial frame.
                    saveDraftIfChanged(current);
                    if(draftSaveFailed){runOnUiThread(()->Toast.makeText(this,"Entwurf konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show());return;}
                    current.trackingLost();
                }
                controller.cancelCloudHost();cloudSavePending=false;nextCloudHostAttempt=0;insufficientScanSince=0;
                controller.cancelCloudResolve();cloudResolveTicket++;cloudResolveDeadline=0;cloudRestoreStopped=true;cloudRestoreAttempted=true;
                draftBlocked=true;registrationGeneration++;
                manualRecoveryGeneration=registrationGeneration;recoveryPreview=null;
                visualRecoveryTrigger="Manuelle Registrierung";
                requestedReference=null;registrationPending=false;registrationRefs.clear();registrationHits.clear();
                accept=false;capture=false;helperCapture=false;referenceCapture=false;referenceMode=false;undo=false;
                savedForRegistration=draftStore.load();
                if(savedForRegistration==null)throw new IllegalStateException("Kein Entwurf");
                markerRegistration=false;
                if(markers){
                    int count=0;for(ArMeasure.Point p:savedForRegistration.references())if(savedForRegistration.referenceMarker(p)!=null)count++;
                    if(count<3){registrationMessage="Mindestens drei zugeordnete Marker erforderlich – manuell fortsetzen";return;}
                    if(!markerDetector.initialize()){registrationMessage="Marker-Erkennung nicht verfügbar – manuell fortsetzen";return;}
                    markerRegistration=true;registrationMessage="Marker 1/3 anvisieren und + drücken";
                }else{registrationMessage="Referenzpunkt und Richtungspunkt auswählen (mind. 0,30 m Abstand)";runOnUiThread(this::chooseRegistrationReference);}
            }catch(Exception e){registrationMessage="Entwurf nicht lesbar – Daten bleiben geschützt";}
        });
    }
    private void cancelManualRegistration(int generation){
        surface.queueEvent(()->{
            if(!active||!draftBlocked||generation!=registrationGeneration)return;
            registrationGeneration++;requestedReference=null;registrationPending=false;
            markerRegistration=false;registrationRefs.clear();registrationHits.clear();
            resetCloudRestoreBudget();cloudRestoreAttempted=false;nextCloudRestoreAttempt=0;cloudRestoreFailures=0;
            recoveryPreview=null;
            registrationMessage="Registrierung abgebrochen – Entwurf geschützt";
        });
    }
    private void chooseRegistrationReference(){
        if(!active||isFinishing()||!draftBlocked||savedForRegistration==null)return;
        final int generation=registrationGeneration;
        java.util.ArrayList<ArMeasure.Point> options=new java.util.ArrayList<>();
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.List<java.util.List<ArMeasure.Point>> groups=java.util.Arrays.asList(savedForRegistration.points(),savedForRegistration.helpers(),savedForRegistration.objects(),savedForRegistration.references());
        String[] prefixes={"P","H","O","R"};
        for(int g=0;g<groups.size();g++)for(int i=0;i<groups.get(g).size();i++){
            ArMeasure.Point p=groups.get(g).get(i);
            if(!registrationRefs.contains(p)&&(markerRegistration||registrationRefs.isEmpty()||registrationRefs.get(0).horizontalTo(p)>=ArRegistration.MIN_BASELINE)){options.add(p);String label=savedForRegistration.name(p,prefixes[g]+(i+1));
                 if(g==0)label+=i==0?" · Trassenstart · Bezugspunkt":" · Trassenpunkt · Bezugspunkt";
                if(!registrationRefs.isEmpty()){double distance=registrationRefs.get(0).horizontalTo(p);label+=String.format(Locale.GERMANY," · %.2f m%s",distance,distance<2.0?" · kurze Basis":"");}
                try{if(draftStore.loadPhoto(p.id)!=null)label+=" · Foto";}catch(Exception ignored){}
                labels.add(label);}
        }
        if(!registrationRefs.isEmpty()&&!options.isEmpty()){
            ArMeasure.Point origin=registrationRefs.get(0);
            for(int i=0;i<options.size();i++){
                int best=i;
                for(int j=i+1;j<options.size();j++)if(origin.horizontalTo(options.get(j))>origin.horizontalTo(options.get(best)))best=j;
                java.util.Collections.swap(options,i,best);
                java.util.Collections.swap(labels,i,best);
            }
            labels.set(0,labels.get(0)+" · empfohlen");
        }
        boolean singleAvailable=ArRecoveryAssistant.canUseSingleControl(markerRegistration,registrationRefs.size(),registrationHits.size());
        if(options.isEmpty()&&singleAvailable){reviewSingleControl(generation);return;}
        if(options.isEmpty()){
            registrationMessage="Keine weiteren geeigneten Bezugspunkte – Registrierung neu starten";
            cancelManualRegistration(generation);return;
        }
        android.app.AlertDialog.Builder chooser=new android.app.AlertDialog.Builder(this)
            .setTitle(registrationRefs.isEmpty()?"Referenzpunkt auswählen":"Richtungspunkt auswählen (mind. 0,30 m Abstand)")
            .setItems(labels.toArray(new String[0]),(d,w)->{
                if(generation!=registrationGeneration||!draftBlocked||!active)return;
                confirmRegistrationReference(options.get(w),labels.get(w),generation);
            }).setNegativeButton("Abbrechen",(d,w)->cancelManualRegistration(generation))
            .setOnCancelListener(d->cancelManualRegistration(generation));
        if(singleAvailable)chooser.setNeutralButton("Nur 1 Punkt",(d,w)->reviewSingleControl(generation));
        chooser.show();
    }
    private void reviewSingleControl(int generation){
        surface.queueEvent(()->{
            if(!active||!draftBlocked||generation!=registrationGeneration||!manualRecoveryActive()
                    ||registrationPending||requestedReference!=null
                    ||!ArRecoveryAssistant.canUseSingleControl(markerRegistration,registrationRefs.size(),registrationHits.size()))return;
            reviewRegistrationHits();
        });
    }
    private void confirmRegistrationReference(ArMeasure.Point ref,String name,int generation){
        Runnable arm=()->{
            if(!active||!draftBlocked||generation!=registrationGeneration)return;
            requestedReference=ref;registrationMessage=name+" anvisieren – Punkt setzen";
        };
        android.graphics.Bitmap bitmap=null;
        try{
            byte[] photo=draftStore.loadPhoto(ref.id);
            if(photo!=null)bitmap=android.graphics.BitmapFactory.decodeByteArray(photo,0,photo.length);
        }catch(Exception ignored){}
        if(bitmap==null){arm.run();return;}
        ImageView image=new ImageView(this);image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        new android.app.AlertDialog.Builder(this).setTitle("Fotoreferenz – "+name).setView(image)
            .setPositiveButton("Punkt anvisieren",(d,w)->arm.run())
            .setNegativeButton("Andere wählen",(d,w)->{if(generation==registrationGeneration)chooseRegistrationReference();})
            .setOnCancelListener(d->cancelManualRegistration(generation)).show();
    }
    private final java.util.ArrayList<ArMeasure.Point> registrationSamples=new java.util.ArrayList<>();
    private int registrationSampleGeneration=-1;
    private ArMeasure.Point registrationSampleReference;
    private long registrationSampleStart,registrationSampleLast;
    private int registrationSampleWidth,registrationSampleHeight;
    private void captureRegistration(Frame frame,int width,int height){
        if(markerRegistration){captureMarkerRegistration(frame,width,height);return;}
        ArMeasure.Point reference=requestedReference;
        if(reference==null||registrationPending)return;
        long elapsed=android.os.SystemClock.elapsedRealtime();
        if(registrationSampleGeneration!=registrationGeneration||registrationSampleReference!=reference){
            registrationSamples.clear();registrationSampleGeneration=registrationGeneration;registrationSampleReference=reference;
            registrationSampleStart=elapsed;registrationSampleLast=0;
            registrationSampleWidth=width;registrationSampleHeight=height;
        }
        long now=frame.getTimestamp();
        if(elapsed-registrationSampleStart>1500L){registrationSamples.clear();registrationSampleReference=null;registrationMessage="Messung instabil – erneut + drücken";return;}
        boolean changed=width!=registrationSampleWidth||height!=registrationSampleHeight;
        registrationSampleWidth=width;registrationSampleHeight=height;
        // Never combine observations across motion, tracking loss or camera stalls.
        if(changed||now<=0||controller.cameraMoving()||frame.getCamera().getTrackingState()!=TrackingState.TRACKING
                ||(registrationSampleLast>0&&(now<registrationSampleLast||now-registrationSampleLast>200000000L))){
            registrationSamples.clear();registrationSampleLast=0;
        }else if(registrationSampleLast==0||now-registrationSampleLast>=60000000L){
            ArMeasure.Point hit=controller.previewHit(frame,width/2f,height/2f);
            if(hit!=null&&Double.isFinite(hit.x)&&Double.isFinite(hit.y)&&Double.isFinite(hit.z)){
                registrationSamples.add(hit);registrationSampleLast=now;
            }else {registrationSamples.clear();registrationSampleLast=0;}
        }
        if(registrationSamples.size()<5){registrationMessage="Stillhalten – Referenzmessung "+registrationSamples.size()+"/5";capture=true;return;}
        double x=0,y=0,z=0;
        for(ArMeasure.Point p:registrationSamples){x+=p.x;y+=p.y;z+=p.z;}
        ArMeasure.Point mean=new ArMeasure.Point(x/5,y/5,z/5);
        double spread=0;for(ArMeasure.Point p:registrationSamples)spread=Math.max(spread,p.spatialTo(mean));
        registrationSamples.clear();registrationSampleReference=null;
        if(!Double.isFinite(spread)||spread>.03){registrationMessage="Messung instabil – erneut + drücken";return;}
        requestedReference=null;recordRegistrationHit(reference,mean);
    }
    private void captureMarkerRegistration(Frame frame,int width,int height){
        if(registrationPending||savedForRegistration==null||registrationRefs.size()>=3||frame.getCamera().getTrackingState()!=TrackingState.TRACKING||controller.cameraMoving())return;
        try(android.media.Image image=frame.acquireCameraImage()){
            ArAprilTagDetector.Detection selected=null;ArMeasure.Point ref=null;float[] target=null;double best=Double.POSITIVE_INFINITY;
            for(ArAprilTagDetector.Detection detection:markerDetector.detect(image)){
                ArMeasure.Point known=null;for(ArMeasure.Point p:savedForRegistration.references())if(!registrationRefs.contains(p)&&Integer.valueOf(detection.id).equals(savedForRegistration.referenceMarker(p))){known=p;break;}
                if(known==null)continue;
                float[] view=new float[2];frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,new float[]{(float)detection.x,(float)detection.y},Coordinates2d.VIEW,view);
                if(!Float.isFinite(view[0])||!Float.isFinite(view[1])||view[0]<0||view[0]>=width||view[1]<0||view[1]>=height)continue;
                double d=Math.hypot(view[0]-width/2.0,view[1]-height/2.0);if(d<best){best=d;selected=detection;ref=known;target=view;}
            }
            if(selected==null||best>Math.min(width,height)*0.20){registrationMessage="Bekannten Marker mittig anvisieren – erneut + drücken";return;}
            ArMeasure.Point hit=controller.observe(frame,target[0],target[1]);
            if(hit==null){registrationMessage="Marker erkannt, aber keine Messfläche – erneut versuchen";return;}
            recordRegistrationHit(ref,hit);
        }catch(com.google.ar.core.exceptions.NotYetAvailableException e){registrationMessage="Kamerabild noch nicht verfügbar – erneut versuchen";}
        catch(RuntimeException|LinkageError e){registrationMessage="Marker-Erkennung fehlgeschlagen – manuell fortsetzen";}
    }
    private void recordRegistrationHit(ArMeasure.Point reference,ArMeasure.Point hit){
        registrationRefs.add(reference);registrationHits.add(hit);
        if(registrationRefs.size()==1&&!markerRegistration)recoveryPreview=ArRegistration.single(reference,hit);
        if(registrationRefs.size()<registrationTarget()){if(markerRegistration){registrationMessage="Marker "+(registrationRefs.size()+1)+"/3 anvisieren und + drücken";}else{final int generation=registrationGeneration;runOnUiThread(()->{if(generation==registrationGeneration)chooseRegistrationReference();});}return;}
        reviewRegistrationHits();
    }
    private void reviewRegistrationHits(){
        try{
            ArMeasure.Point[] refs=registrationRefs.toArray(new ArMeasure.Point[0]),hits=registrationHits.toArray(new ArMeasure.Point[0]);
            ArRegistration result=refs.length==1?ArRegistration.single(refs[0],hits[0]):ArRegistration.fit(refs,hits);
            if(!result.within(.30)){
                registrationPending=true;
                final int retryGeneration=registrationGeneration;
                registrationMessage=String.format(Locale.GERMANY,"Referenzabweichung %.2f m – zu groß (max. 0,30 m)",result.maxError);
                runOnUiThread(()->{
                    if(!active||isFinishing()||retryGeneration!=registrationGeneration)return;
                    CharSequence[] choices=new CharSequence[refs.length];
                    double[] errors=new double[refs.length];int worst=0;
                    for(int i=0;i<refs.length;i++){errors[i]=result.map(hits[i]).spatialTo(refs[i]);if(errors[i]>errors[worst])worst=i;}
                    for(int i=0;i<refs.length;i++){
                        String label=String.format(Locale.GERMANY,"Referenz %d · %.1f cm%s – erneut messen",i+1,errors[i]*100,i==worst?" · größte Abweichung":"");
                        android.text.SpannableString styled=new android.text.SpannableString(label);
                        int color=errors[i]<=.03?0xff66bb6a:errors[i]<=.10?0xffffb74d:0xffff5252;
                        styled.setSpan(new android.text.style.ForegroundColorSpan(color),0,label.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        choices[i]=styled;
                    }
                    android.app.AlertDialog.Builder retryDialog=new android.app.AlertDialog.Builder(this).setTitle("Referenzmessung korrigieren")
                        .setItems(choices,(d,index)->surface.queueEvent(()->{
                            if(retryGeneration!=registrationGeneration||!active)return;
                            registrationRefs.remove(index);registrationHits.remove(index);
                            registrationPending=false;
                            requestedReference=refs[index];
                            registrationMessage="Gewählten Referenzpunkt erneut anvisieren und + drücken";
                        }))
                        .setNeutralButton("Weiterer Punkt",(d,w)->surface.queueEvent(()->{
                            if(retryGeneration!=registrationGeneration||!active)return;
                            registrationPending=false;
                            runOnUiThread(()->{if(retryGeneration==registrationGeneration)chooseRegistrationReference();});
                        }))
                        .setNegativeButton("Neu beginnen",(d,w)->cancelManualRegistration(retryGeneration))
                        .setOnCancelListener(d->cancelManualRegistration(retryGeneration));
                    boolean extra=false;
                    if(!markerRegistration&&refs.length<4)for(ArMeasure.Point p:savedForRegistration.references())if(!registrationRefs.contains(p)&&refs[0].horizontalTo(p)>=ArRegistration.MIN_BASELINE){extra=true;break;}
                    if(!extra)retryDialog.setNeutralButton(null,null);
                    retryDialog.show();
                });
                return;
            }
            registrationPending=true;
            recoveryPreview=result;final int generation=registrationGeneration;
            runOnUiThread(()->{
                if(!active||isFinishing()||generation!=registrationGeneration)return;
                final android.widget.SeekBar yawSlider=new android.widget.SeekBar(this);
                yawSlider.setMax(360);yawSlider.setProgress(180);
                final android.widget.EditText yawInput=new android.widget.EditText(this);
                yawInput.setSingleLine(true);yawInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                yawInput.setText("0");
                if(refs.length==1)yawInput.addTextChangedListener(new android.text.TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                    public void onTextChanged(CharSequence s,int start,int before,int count){try{double d=Double.parseDouble(s.toString().trim().replace(',','.'));if(Double.isFinite(d)&&Math.abs(d)<=180&&generation==registrationGeneration)recoveryPreview=ArRegistration.single(refs[0],hits[0],-Math.toRadians(d));}catch(NumberFormatException ignored){}}
                    public void afterTextChanged(android.text.Editable e){}
                });
                final android.widget.LinearLayout yawPanel=new android.widget.LinearLayout(this);
                yawPanel.setOrientation(android.widget.LinearLayout.VERTICAL);
                yawPanel.setPadding(dpAr(20),0,dpAr(20),0);
                android.widget.TextView yawLabel=new android.widget.TextView(this);yawLabel.setText("Drehwinkel (°)");
                yawPanel.addView(yawLabel);yawPanel.addView(yawSlider);yawPanel.addView(yawInput);
                yawSlider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean fromUser){if(fromUser)yawInput.setText(Integer.toString(progress-180));}
                    public void onStartTrackingTouch(android.widget.SeekBar bar){}
                    public void onStopTrackingTouch(android.widget.SeekBar bar){}
                });
                android.app.AlertDialog.Builder registrationDialog=new android.app.AlertDialog.Builder(this).setTitle("Registrierung prüfen");
                if(refs.length==1)registrationDialog.setView(yawPanel);
                if(refs.length>=2&&refs.length<4&&!markerRegistration){
                    boolean thirdAvailable=false;
                    for(ArMeasure.Point p:savedForRegistration.references())if(!registrationRefs.contains(p)&&refs[0].horizontalTo(p)>=ArRegistration.MIN_BASELINE){thirdAvailable=true;break;}
                    if(thirdAvailable)registrationDialog.setNeutralButton((refs.length+1)+". Punkt messen",(d,w)->{
                        surface.queueEvent(()->{
                            if(generation!=registrationGeneration||!draftBlocked||!active)return;
                            registrationPending=false;
                            registrationMessage="Weiteren Referenzpunkt auswählen";
                            runOnUiThread(()->{if(generation==registrationGeneration)chooseRegistrationReference();});
                        });
                    });
                }
                final android.widget.LinearLayout[] reviewHolder=new android.widget.LinearLayout[1];
                if(refs.length>=2&&!markerRegistration){
                    android.widget.LinearLayout reviewPanel=new android.widget.LinearLayout(this);
                    reviewPanel.setOrientation(android.widget.LinearLayout.VERTICAL);
                    reviewPanel.setPadding(dpAr(20),dpAr(8),dpAr(20),dpAr(8));
                    android.widget.TextView summary=new android.widget.TextView(this);
                    summary.setText(String.format(Locale.GERMANY,"%d Referenzpunkte gemessen · Max. Abweichung %.1f cm",refs.length,result.maxError*100));
                    reviewPanel.addView(summary);
                    android.widget.Button retry=new android.widget.Button(this);
                    retry.setText("Punkt erneut messen");
                    reviewPanel.addView(retry);
                    registrationDialog.setView(reviewPanel);
                    retry.setOnClickListener(v->{
                        android.content.DialogInterface current=(android.content.DialogInterface)reviewPanel.getTag();
                        String[] labels=new String[refs.length];
                        for(int i=0;i<refs.length;i++)labels[i]=String.format(Locale.GERMANY,"Referenz %d · %.1f cm",i+1,result.map(hits[i]).spatialTo(refs[i])*100);
                        new android.app.AlertDialog.Builder(this).setTitle("Punkt erneut messen").setItems(labels,(d,index)->{
                            current.dismiss();
                            surface.queueEvent(()->{
                                if(generation!=registrationGeneration||!active)return;
                                registrationRefs.remove(index);registrationHits.remove(index);
                                registrationPending=false;requestedReference=refs[index];
                                registrationMessage="Gewählten Referenzpunkt erneut anvisieren und + drücken";
                            });
                        }).setNegativeButton("Zurück",null).show();
                    });
                    reviewHolder[0]=reviewPanel;
                }
                android.app.AlertDialog review=registrationDialog
                    .setMessage((refs.length>=2&&refs[0].horizontalTo(refs[1])<2.0?"Kurze Referenzbasis: erhöhte Richtungsunsicherheit. Kontrollmessung erforderlich.\n\n":"")+String.format(Locale.GERMANY,refs.length==1?"Einzelpunkt: Nur die Position wird angepasst. Die Richtung ist nicht überprüft; die Trasse kann verdreht sein. Nur als vorläufige Orientierung übernehmen.":refs.length==2?"Zwei Punkte: Restabweichung %.2f m. Keine unabhängige Kontrolle. Kontrollmessung empfohlen.":"Max. Abweichung: %.2f m. Nur bei eindeutig wiedergefundenen Punkten übernehmen. AR bleibt eine Schätzung.",result.maxError))
                    .setNegativeButton("Abbrechen",(d,w)->cancelManualRegistration(generation))
                    .setPositiveButton(refs.length==1?"Vorläufig übernehmen":"Registrierung abschließen",(d,w)->{
                        double degrees=0;
                        if(refs.length==1){try{degrees=Double.parseDouble(yawInput.getText().toString().trim().replace(',','.'));if(!Double.isFinite(degrees)||Math.abs(degrees)>180)throw new NumberFormatException();}catch(NumberFormatException e){cancelManualRegistration(generation);Toast.makeText(this,"Drehwinkel zwischen -180 und 180 Grad eingeben.",Toast.LENGTH_LONG).show();return;}}
                        final double yawRadians=-Math.toRadians(degrees);
                        surface.queueEvent(()->{
                        try{
                            if(generation!=registrationGeneration||!active)return;
                            String previousVisualScope=visualMapScope;
                            if(!cloudEnabled()&&!startIsolatedVisualMap()){
                                registrationMessage="Neue Referenzkarte konnte nicht gesichert werden – Entwurf geschützt";return;
                            }
                            if(controller.restoreRegistered(savedForRegistration,refs,hits,.30,yawRadians)){
                                controller.cancelCloudHost();cloudSavePending=false;nextCloudHostAttempt=0;
                                if(!draftStore.clearCloudReference())android.util.Log.w("Feldaufmass","Could not invalidate previous cloud reference");
                                cloudStatus=cloudEnabled()?"AR-Referenz wird neu gesichert":refs.length==1?"OpenCV · Einzelpunkt · Richtung ungeprüft · Kontrollmaß erforderlich":"OpenCV · manuell ausgerichtet · Kontrollmaß erforderlich";
                                restoreTrenchSections(controller.measurement());
                                routeDepth=savedForRegistration.nextRouteDepth;segmentDepths.clear();segmentDepths.addAll(savedForRegistration.routeDepths);routeWidth=savedForRegistration.nextRouteWidth;segmentWidths.clear();segmentWidths.addAll(savedForRegistration.routeWidths);
                                draftBlocked=false;markerRegistration=false;registrationMessage="";registrationError=refs.length==1?Double.NaN:result.maxError;lastSavedDraft="";accept=false;
                                applyPendingSelectedProfile(controller.measurement());
                                saveDraftIfChanged(controller.measurement());
                            }else{
                                if(!visualMapScope.equals(previousVisualScope)&&draftStore.restoreVisualMapScope(visualMapScope,previousVisualScope)){visualMapScope=previousVisualScope;reloadOriginalBaseline();}
                                registrationMessage="Registrierung abgelehnt – Geometrie oder Abweichung prüfen";
                            }
                        }catch(Exception e){registrationMessage="Registrierung fehlgeschlagen";}
                        finally{registrationPending=false;}
                    });}).setOnCancelListener(d->cancelManualRegistration(generation)).show();
                if(reviewHolder[0]!=null)reviewHolder[0].setTag(review);
            });
        }catch(Exception e){registrationMessage="Referenzgeometrie ungültig – Fortsetzen erneut wählen";}
    }
    private void saveDraftIfChanged(ArMeasure m){
        try{
            String json=m.draft().toString();
            if(json.equals(lastSavedDraft)&&!draftSaveFailed&&draftStore.exists())return;
            if(draftStore.save(m)){lastSavedDraft=json;draftSaveFailed=false;}
            else throw new java.io.IOException("Speichern fehlgeschlagen");
        }catch(Exception e){draftSaveFailed=true;android.util.Log.w("Feldaufmass","AR-Entwurf konnte nicht gespeichert werden",e);}
    }
    private void insertionToleranceDialog(){
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(String.format(Locale.GERMANY,"%.2f",insertionTolerance));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Einfügetoleranz (m)")
            .setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{double value=Double.parseDouble(input.getText().toString().replace(',','.'));
                if(!Double.isFinite(value)||value<0.05||value>2)throw new NumberFormatException();
                insertionTolerance=value;dialog.dismiss();
            }catch(NumberFormatException e){input.setError("0,05 bis 2,00 m eingeben");}
        }));dialog.show();
    }
    private volatile ArConstructionState.State nextConstructionState=ArConstructionState.State.UNKNOWN;
    private volatile double nextConstructionHeight;
    private void chooseNextConstructionState(){
        String[] names={"Nicht erfasst","Offen","Teilverfüllt","Geschlossen"};
        new android.app.AlertDialog.Builder(this).setTitle("Bauzustand neuer Trassenmeter")
            .setItems(names,(d,i)->{
                if(i==2){
                    EditText input=new EditText(this);input.setInputType(8194);input.setText("0,40");
                    android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Verfüllhöhe ab Sohle (m)").setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
                    dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{
                        try{double h=Double.parseDouble(input.getText().toString().replace(',','.'));if(!Double.isFinite(h)||h<0||h>100)throw new IllegalArgumentException();nextConstructionHeight=h;nextConstructionState=ArConstructionState.State.PARTIAL;dialog.dismiss();}
                        catch(RuntimeException ex){input.setError("Gültige Höhe eingeben");}
                    }));dialog.show();
                }else{nextConstructionHeight=0;nextConstructionState=i==1?ArConstructionState.State.OPEN:i==3?ArConstructionState.State.CLOSED:ArConstructionState.State.UNKNOWN;}
            }).setNegativeButton("Abbrechen",null).show();
    }
    private void applyAppendedConstruction(ArMeasure m,java.util.List<ArMeasure.Point> old){
        ArConstructionState.State state=nextConstructionState;
        if(state==ArConstructionState.State.UNKNOWN||old.isEmpty()||m.points().size()!=old.size()+1)return;
        double from=0;for(int i=1;i<old.size();i++)from+=old.get(i-1).horizontalTo(old.get(i))*m.scale();
        double to=from+old.get(old.size()-1).horizontalTo(m.points().get(old.size()))*m.scale();
        if(to>from+1e-8)m.constructionState.set(from,to,state,nextConstructionHeight,to);
    }
    private void offerInsertion(ArMeasure m,ArMeasure.Point point,java.util.List<ArMeasure.Point> route){
        java.util.ArrayList<Integer> positions=new java.util.ArrayList<>();
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        for(int i=1;i<route.size();i++){
            ArMeasure.Point a=route.get(i-1),b=route.get(i);
            double dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
            if(len<=0)continue;
            double t=((point.x-a.x)*dx+(point.z-a.z)*dz)/(len*len);
            if(t<=0||t>=1)continue;
            double distance=Math.hypot(point.x-a.x-t*dx,point.z-a.z-t*dz)*m.scale();
            if(distance<=insertionTolerance && point.horizontalTo(a)>0.001 && point.horizontalTo(b)>0.001){
                positions.add(i);labels.add(String.format(Locale.GERMANY,"Punkt einfügen – P%d / P%d (%.2f m Abstand)",i,i+1,distance));
            }
        }
        if(positions.isEmpty()){m.resolveCapturedPoint(point,ArMeasure.PointType.TRASSENPUNKT,route.size());applyAppendedConstruction(m,route);return;}
        int count=positions.size();
        labels.add("Trasse fortsetzen");labels.add("Hilfspunkt");labels.add("Objektpunkt");
        pointDecisionPending=true;
        runOnUiThread(()->{
            if(!active||isFinishing()){surface.queueEvent(()->{m.cancelCapturedPoint(point);pointDecisionPending=false;});return;}
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Punkt nahe bestehender Trasse")
                .setItems(labels.toArray(new String[0]),(d,which)->surface.queueEvent(()->{
                    ArMeasure current=controller.measurement();
                    try{
                        int index=current.helpers().indexOf(point);
                        if(current.isInterrupted()||index<0||!current.points().equals(route))return;
                        if(which<count){
                            int insertion=positions.get(which);
                            int split=insertion-1;
                            if(split<0||split>=segmentWidths.size()||split>=segmentDepths.size())return;
                            double inheritedWidth=segmentWidths.get(split),inheritedDepth=segmentDepths.get(split);
                            if(current.resolveCapturedPoint(point,ArMeasure.PointType.TRASSENPUNKT,insertion)){
                                segmentWidths.add(insertion,inheritedWidth);
                                segmentDepths.add(insertion,inheritedDepth);
                                current.routeWidths.clear();current.routeWidths.addAll(segmentWidths);
                                current.routeDepths.clear();current.routeDepths.addAll(segmentDepths);
                                saveDraftIfChanged(current);
                            }
                        }
                        else if(which==count){current.resolveCapturedPoint(point,ArMeasure.PointType.TRASSENPUNKT,route.size());applyAppendedConstruction(current,route);}
                        else if(which==count+2)current.resolveCapturedPoint(point,ArMeasure.PointType.OBJEKTPUNKT,current.objects().size());
                    }finally{pointDecisionPending=false;}
                })).setNegativeButton("Abbrechen",(d,w)->cancelCapturedPoint(point)).create();
            dialog.setOnCancelListener(d->cancelCapturedPoint(point));dialog.show();
        });
    }
    private void cancelCapturedPoint(ArMeasure.Point point){
        surface.queueEvent(()->{try{controller.measurement().cancelCapturedPoint(point);}finally{pointDecisionPending=false;}});
    }

    private volatile int constructionCaptureStep;
    private double constructionStart;
    private double constructionStation(ArMeasure m,ArMeasure.Point hit){
        double station=0,best=Double.POSITIVE_INFINITY,result=Double.NaN;
        java.util.List<ArMeasure.Point> points=m.points();
        for(int i=1;i<points.size();i++){
            ArMeasure.Point a=points.get(i-1),b=points.get(i);
            double dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
            if(len<1e-8)continue;
            double t=Math.max(0,Math.min(1,((hit.x-a.x)*dx+(hit.z-a.z)*dz)/(len*len)));
            double dist=Math.hypot(hit.x-a.x-t*dx,hit.z-a.z-t*dz)*m.scale();
            double corridor=i-1<segmentWidths.size()?segmentWidths.get(i-1):routeWidth;
            if(dist<best&&dist<=Math.max(.15,corridor/2+.15)){best=dist;result=station+t*len*m.scale();}
            station+=len*m.scale();
        }
        return result;
    }
    private void beginConstructionCapture(){
        if(!active||draftBlocked||pointDecisionPending)return;
        setArWorkMode(false);
        surface.queueEvent(()->{
            if(!active||draftBlocked||pointDecisionPending)return;
            constructionCaptureStep=1;
        });
        Toast.makeText(this,"Anfang des Bereichs anvisieren und + drücken.",Toast.LENGTH_LONG).show();
    }
    private boolean captureConstructionBoundary(Frame frame,ArMeasure m,float x,float y){
        if(m.isInterrupted())return false;
        ArMeasure.Point hit=controller.stableUtilityPoint(frame,x,y);
        if(hit==null)return false;
        double station=constructionStation(m,hit);
        if(!Double.isFinite(station))return false;
        if(constructionCaptureStep==1){
            constructionStart=station;constructionCaptureStep=2;
            runOnUiThread(()->Toast.makeText(this,"Ende des Bereichs anvisieren und + drücken.",Toast.LENGTH_LONG).show());
        }else{
            if(Math.abs(station-constructionStart)<.01)return false;
            double from=Math.min(station,constructionStart),to=Math.max(station,constructionStart),total=0;
            java.util.List<ArMeasure.Point> points=m.points();
            for(int i=1;i<points.size();i++)total+=points.get(i-1).horizontalTo(points.get(i))*m.scale();
            final double length=total;constructionCaptureStep=0;
            runOnUiThread(()->{if(active&&!isFinishing())constructionDialog(from,to,length);});
        }
        return true;
    }
    private void constructionDialog(double start,double end,double total){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        EditText from=new EditText(this),to=new EditText(this),height=new EditText(this);
        String[] labels={"Von Station (m)","Bis Station (m)","Verfüllhöhe ab Sohle (m)"};
        EditText[] fields={from,to,height};
        for(int i=0;i<fields.length;i++){TextView label=new TextView(this);label.setText(labels[i]);panel.addView(label);fields[i].setInputType(8194);panel.addView(fields[i]);}
        from.setText(String.format(Locale.GERMANY,"%.3f",start));to.setText(String.format(Locale.GERMANY,"%.3f",end));height.setText("0,40");
        android.widget.Spinner states=new android.widget.Spinner(this);
        states.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Offen","Teilverfüllt","Geschlossen","Nicht erfasst"}));panel.addView(states);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Bauzustand · Station").setView(panel).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                double a=Double.parseDouble(from.getText().toString().replace(',','.')),b=Double.parseDouble(to.getText().toString().replace(',','.'));
                ArConstructionState.State state=new ArConstructionState.State[]{ArConstructionState.State.OPEN,ArConstructionState.State.PARTIAL,ArConstructionState.State.CLOSED,ArConstructionState.State.UNKNOWN}[states.getSelectedItemPosition()];
                double h=state==ArConstructionState.State.PARTIAL?Double.parseDouble(height.getText().toString().replace(',','.')):0;
                if(!Double.isFinite(a)||!Double.isFinite(b)||!Double.isFinite(h)||a<0||b<=a||b>total+1e-8||h<0)throw new IllegalArgumentException();
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();
                    try{
                        if(draftBlocked||m.isInterrupted())throw new IllegalArgumentException();
                        m.setConstructionState(a,b,state,h);
                        saveDraftIfChanged(m);
                        runOnUiThread(()->markerOverlay.invalidate());
                    }catch(RuntimeException ex){runOnUiThread(()->Toast.makeText(this,"Bauzustand konnte nicht übernommen werden.",Toast.LENGTH_LONG).show());}
                });
                dialog.dismiss();
            }catch(RuntimeException ex){to.setError("Gültigen Stationsbereich und Verfüllhöhe eingeben");}
        }));dialog.show();
    }
    private void editArSegmentCut(int index,String startId,String endId,double left,double right,String currentSurface){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        EditText l=new EditText(this),r=new EditText(this);
        String[] surfaces={"Asphalt","Pflaster","Rasen","Unbekannt"};
        android.widget.Spinner selector=new android.widget.Spinner(this);
        selector.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,surfaces));
        panel.addView(selector);
        int initial=java.util.Arrays.asList(surfaces).indexOf(currentSurface);selector.setSelection(Math.max(0,initial));
        String[] labels={"Mehrbreite links (m)","Mehrbreite rechts (m)"};
        EditText[] fields={l,r};
        for(int i=0;i<fields.length;i++){TextView label=new TextView(this);label.setText(labels[i]);panel.addView(label);fields[i].setInputType(8194);panel.addView(fields[i]);}
        l.setText(String.format(Locale.GERMANY,"%.3f",left));r.setText(String.format(Locale.GERMANY,"%.3f",right));
        final String[] last={currentSurface};
        selector.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                String selected=surfaces[position];boolean changed=!selected.equals(last[0]);last[0]=selected;
                boolean enabled=position<2;l.setEnabled(enabled);r.setEnabled(enabled);
                if(changed){String value=position==1?"0,10":"0,00";l.setText(value);r.setText(value);}
            }
        });
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Oberfläche · Segment "+(index+1)).setMessage("Nur zusätzliche Belagsbreite. Die Grabenbreite bleibt unverändert.").setView(panel).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                String selectedSurface=surfaces[selector.getSelectedItemPosition()];
                boolean paved="Asphalt".equals(selectedSurface)||"Pflaster".equals(selectedSurface);
                double a=paved?Double.parseDouble(l.getText().toString().replace(',','.')):0,b=paved?Double.parseDouble(r.getText().toString().replace(',','.')):0;
                if(!Double.isFinite(a)||!Double.isFinite(b)||a<0||b<0||a>100||b>100)throw new IllegalArgumentException();
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();java.util.List<ArMeasure.Point> points=m.points();
                    if(draftBlocked||m.isInterrupted()||index+1>=points.size()||!points.get(index).id.equals(startId)||!points.get(index+1).id.equals(endId)){
                        runOnUiThread(()->Toast.makeText(this,"Trassenabschnitt wurde geändert.",Toast.LENGTH_LONG).show());return;
                    }
                    m.setSegmentSurface(index,selectedSurface,a,b);saveDraftIfChanged(m);
                    runOnUiThread(()->markerOverlay.invalidate());
                });dialog.dismiss();
            }catch(RuntimeException ex){r.setError("Gültige Mehrbreite eingeben");}
        }));dialog.show();
    }
    private void chooseArCrossSection(){
        if(!active||draftBlocked||pointDecisionPending)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.List<ArMeasure.Point> points=m.points();
            int count=Math.min(points.size()-1,Math.min(segmentWidths.size(),segmentDepths.size()));
            if(count<=0){runOnUiThread(()->Toast.makeText(this,"Zuerst zwei Trassenpunkte setzen.",Toast.LENGTH_SHORT).show());return;}
            String[] labels=new String[count],starts=new String[count],ends=new String[count];
            for(int i=0;i<count;i++){
                starts[i]=points.get(i).id;ends[i]=points.get(i+1).id;
                labels[i]=String.format(Locale.GERMANY,"A%d · %.2f m · %.2f × %.2f m",i+1,points.get(i).horizontalTo(points.get(i+1))*m.scale(),segmentWidths.get(i),segmentDepths.get(i));
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                new android.app.AlertDialog.Builder(this).setTitle("Querschnitt · Abschnitt").setItems(labels,(d,i)->openArCrossSection(i,starts[i],ends[i])).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void chooseArAiProfileSection(){
        if(!active||draftBlocked||pointDecisionPending)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.List<ArMeasure.Point> points=m.points();
            int count=Math.min(points.size()-1,Math.min(segmentWidths.size(),segmentDepths.size()));
            if(count<=0){runOnUiThread(()->Toast.makeText(this,"Zuerst zwei Trassenpunkte setzen.",Toast.LENGTH_SHORT).show());return;}
            String[] labels=new String[count],starts=new String[count],ends=new String[count];
            for(int i=0;i<count;i++){
                starts[i]=points.get(i).id;ends[i]=points.get(i+1).id;
                labels[i]=String.format(Locale.GERMANY,"A%d · %.2f m · %.2f × %.2f m",i+1,points.get(i).horizontalTo(points.get(i+1))*m.scale(),segmentWidths.get(i),segmentDepths.get(i));
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                new android.app.AlertDialog.Builder(this).setTitle("AI · Abschnitt auswählen").setItems(labels,(d,i)->openArAiProfileSection(i,starts[i],ends[i])).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void openArAiProfileSection(int index,String startId,String endId){
        if(!active||draftBlocked||pointDecisionPending||alignmentMode||surface==null)return;
        final int generation=registrationGeneration;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            java.util.List<ArMeasure.Point> points=m.points();
            if(!active||draftBlocked||m.isInterrupted()||!controller.spatialReady()||generation!=registrationGeneration||
                index<0||index+1>=points.size()||index>=segmentWidths.size()||index>=segmentDepths.size()||
                !startId.equals(points.get(index).id)||!endId.equals(points.get(index+1).id))return;
            double w=segmentWidths.get(index),h=segmentDepths.get(index);
            if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0)return;
            String baseline=m.segmentProfile(index);
            java.util.List<ProfileUtility> original=new java.util.ArrayList<>(segmentUtilities(m,index));
            java.util.List<MeasuredCrossUtility> measured=measuredCrossUtilities(m,index,w,h,original);
            SteppedTrenchGeometry geometry=arSegmentGeometry(m,index,w,h);
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked||generation!=registrationGeneration)return;
                java.util.List<Integer> choices=new java.util.ArrayList<>();
                java.util.List<String> labels=new java.util.ArrayList<>();
                for(int i=0;i<original.size();i++){
                    ProfileUtility p=original.get(i);
                    if(p.cable||p.source.optBoolean("fixed",false)||!p.source.optString("utilityId","").isEmpty())continue;
                    choices.add(i);
                    labels.add(String.format(Locale.GERMANY,"%d · %s · Ø %.0f mm · x %.2f m",i+1,p.name,p.radius*2000,p.offset));
                }
                if(choices.isEmpty()){Toast.makeText(this,"Keine freie geplante Rohrposition in diesem Abschnitt.",Toast.LENGTH_LONG).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle("AI · A"+(index+1)+" · Rohr wählen")
                    .setItems(labels.toArray(new String[0]),(d,n)->{
                        final int k=choices.get(n);
                        ProfileUtility selected=original.get(k);
                        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
                        EditText phrase=new EditText(this);phrase.setHint("Achsoffset -10 cm, Bettung 15 cm");panel.addView(phrase);
                        for(String language:new String[]{"de-DE","ru-RU"}){
                            Button speech=new Button(this);speech.setText("ru-RU".equals(language)?"Русский":"Deutsch");panel.addView(speech);
                            speech.setOnClickListener(v->startArAiSpeech(phrase,language,generation));
                        }
                        PipeLayoutView cross=new PipeLayoutView(this);
                        panel.addView(cross,new LinearLayout.LayoutParams(-1,dpAr(220)));
                        cross.setLayoutData(crossSectionPipes(original,measured,0),w,h);cross.setSteppedProfile(geometry);
                        android.app.AlertDialog ai=new android.app.AlertDialog.Builder(this).setTitle("AI · "+selected.name)
                            .setMessage("Nur geplante Position. Achsoffset ab Grabenmitte, Bettung ab Profilsohle.")
                            .setView(panel).setNegativeButton("Abbrechen",null).setPositiveButton("Prüfen",null).create();
                        ai.setOnDismissListener(x->stopArAiSpeech());ai.show();
                        ai.getButton(-1).setOnClickListener(v->{
                            try{
                                if(!active||generation!=registrationGeneration)throw new IllegalArgumentException("AR-Bezug geändert.");
                                ArAiProfilePositionCommand parsed=ArAiProfilePositionCommand.parse(phrase.getText().toString());
                                if(parsed==null)throw new IllegalArgumentException("Achsoffset und Bettung mit Einheiten angeben.");
                                ProfileUtility next=assignArUtilitySole(new ProfileUtility(selected.at(parsed.offset,parsed.bedding)),geometry);
                                java.util.List<ProfileUtility> all=new java.util.ArrayList<>(original);
                                for(MeasuredCrossUtility observed:measured)if(observed.profile!=null)all.add(observed.profile);
                                validateArUtilityPosition(cross,all,k,next);
                                ai.dismiss();
                                new android.app.AlertDialog.Builder(this).setTitle("Profilposition bestätigen")
                                    .setMessage(String.format(Locale.GERMANY,"A%d · %s\nAchsoffset %.3f m → %.3f m\nBettung %.3f m → %.3f m\nKeine Änderung gemessener Punkte.",index+1,selected.name,selected.offset,next.offset,selected.axisHeight-selected.radius,next.axisHeight-next.radius))
                                    .setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(dd,nn)->surface.queueEvent(()->{
                                        ArMeasure current=controller.measurement();
                                        java.util.List<ArMeasure.Point> p=current.points();
                                        if(!active||draftBlocked||pointDecisionPending||alignmentMode||current.isInterrupted()||!controller.spatialReady()||generation!=registrationGeneration||
                                            index+1>=p.size()||index>=segmentWidths.size()||index>=segmentDepths.size()||
                                            !startId.equals(p.get(index).id)||!endId.equals(p.get(index+1).id)||
                                            !java.util.Objects.equals(baseline,current.segmentProfile(index))||
                                            Math.abs(w-segmentWidths.get(index))>1e-8||Math.abs(h-segmentDepths.get(index))>1e-8){
                                            runOnUiThread(()->Toast.makeText(this,"Abschnitt geändert. Erneut wählen.",Toast.LENGTH_LONG).show());return;
                                        }
                                        try{
                                            java.util.List<ProfileUtility> fresh=segmentUtilities(current,index);
                                            if(fresh.size()!=original.size())throw new IllegalStateException();
                                            for(int j=0;j<fresh.size();j++)if(!fresh.get(j).source.toString().equals(original.get(j).source.toString()))throw new IllegalStateException();
                                            java.util.List<MeasuredCrossUtility> observed=measuredCrossUtilities(current,index,w,h,fresh);
                                            for(MeasuredCrossUtility row:observed){
                                                if(row.profile==null||PipeLayout.pairClearance(next.asPipe(),row.profile.asPipe())< -1e-9)throw new IllegalStateException();
                                            }
                                            org.json.JSONArray utilities=new org.json.JSONArray();
                                            for(int j=0;j<fresh.size();j++)utilities.put(j==k?next.source:fresh.get(j).source);
                                            org.json.JSONObject profile=baseline==null?new org.json.JSONObject():new org.json.JSONObject(baseline);
                                            profile.put("width",w).put("depth",h).put("utilities",utilities);
                                            current.setSegmentProfile(index,profile);saveDraftIfChanged(current);
                                            final boolean saved=!draftSaveFailed;
                                            runOnUiThread(()->{markerOverlay.invalidate();Toast.makeText(this,saved?"Profilposition gespeichert.":"Speicherung fehlgeschlagen.",Toast.LENGTH_LONG).show();});
                                        }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Profil oder gemessene Leitungen geändert. Erneut prüfen.",Toast.LENGTH_LONG).show());}
                                    })).show();
                            }catch(Exception ex){phrase.setError(ex.getMessage()==null?"Position prüfen.":ex.getMessage());}
                        });
                    }).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void chooseMeasuredUtilityCorrection(int index,String startId,String endId){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(draftBlocked||m.isInterrupted()||index<0||index+1>=m.points().size()||!m.points().get(index).id.equals(startId)||!m.points().get(index+1).id.equals(endId))return;
            java.util.List<ArMeasure.UtilityLine> lines=new java.util.ArrayList<>();
            if(index>=segmentWidths.size())return;
            ArMeasure.Point start=m.points().get(index),end=m.points().get(index+1);
            for(ArMeasure.UtilityLine line:m.utilities()){
                if(line.vertices.size()>=2&&ArUtilitySection.project(start,end,line,segmentWidths.get(index),utilityDiameterMetres(line),m.scale())!=null)
                    lines.add(line);
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                if(lines.isEmpty()){Toast.makeText(this,"Keine gemessenen Leitungen in diesem Abschnitt.",Toast.LENGTH_SHORT).show();return;}
                String[] labels=new String[lines.size()];
                for(int i=0;i<labels.length;i++)labels[i]=lines.get(i).name+" · "+(i+1);
                new android.app.AlertDialog.Builder(this).setTitle("Leitung auswählen").setItems(labels,(d,k)->{
                    ArMeasure.UtilityLine line=lines.get(k);
                    LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
                    EditText lateral=new EditText(this),depth=new EditText(this);
                    lateral.setInputType(12290);depth.setInputType(12290);
                    lateral.setHint("Seitlich (m): + rechts");depth.setHint("Tiefe (m): + tiefer");
                    lateral.setText("0");depth.setText("0");form.addView(lateral);form.addView(depth);
                    android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(line.name).setMessage("Die gesamte gemessene Leitung wird relativ zum gewählten Grabenabschnitt verschoben.").setView(form).setNegativeButton("Abbrechen",null).setPositiveButton("Verschieben",null).create();
                    dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{
                        try{
                            double x=Double.parseDouble(lateral.getText().toString().replace(',','.')),y=Double.parseDouble(depth.getText().toString().replace(',','.'));
                            if(!Double.isFinite(x)||!Double.isFinite(y))throw new IllegalArgumentException();
                            dialog.dismiss();
                            surface.queueEvent(()->{
                                ArMeasure current=controller.measurement();
                                boolean ok=!draftBlocked&&current.offsetUtility(line.id,index,startId,endId,x,y);
                                if(ok)saveDraftIfChanged(current);
                                runOnUiThread(()->Toast.makeText(this,ok?"Leitung verschoben.":"Verschiebung nicht möglich. Leitung oder Formstücke prüfen.",Toast.LENGTH_LONG).show());
                            });
                        }catch(Exception ex){lateral.setError("Gültige Verschiebung eingeben");}
                    }));dialog.show();
                }).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void openArCrossSection(int index,String startId,String endId){
        if(!active||draftBlocked||pointDecisionPending)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            java.util.List<ArMeasure.Point> points=m.points();
            if(m.isInterrupted()||index<0||index+1>=points.size()||index>=segmentWidths.size()||index>=segmentDepths.size()||!points.get(index).id.equals(startId)||!points.get(index+1).id.equals(endId))return;
            double w=segmentWidths.get(index),h=segmentDepths.get(index);
            if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0){runOnUiThread(()->Toast.makeText(this,"Zuerst gültige Grabenmaße festlegen.",Toast.LENGTH_SHORT).show());return;}
            java.util.List<ProfileFill> fill=new java.util.ArrayList<>(segmentFill(m,index));
            java.util.List<ProfileUtility> utilities=new java.util.ArrayList<>(segmentUtilities(m,index));
            java.util.List<MeasuredCrossUtility> measured=measuredCrossUtilities(m,index,w,h,utilities);
            SteppedTrenchGeometry geometry=arSegmentGeometry(m,index,w,h);
            double[] cut=m.segmentCut(index,cutLeft,cutRight);
            String type=m.segmentSurface(index,pavingSurface?"Pflaster":"Asphalt");
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                arMenu("Querschnitt · A"+(index+1),new String[]{"Grabenmaße","Grabensohlen","Verfüllung","Leitungen","Oberfläche","Leitung verschieben"},
                    ()->editArSegmentDimensions(index,w,h,startId,endId,fill,utilities,geometry,measured),
                    ()->editArSoles(index,startId,endId,geometry,!fill.isEmpty()||!utilities.isEmpty(),utilities,measured),
                    ()->chooseArFillSole(index,startId,endId,geometry,fill),
                    ()->editArProfileUtilities(index,startId,endId,w,h,utilities,geometry,measured),
                    ()->editArSegmentCut(index,startId,endId,cut[0],cut[1],type),
                    ()->chooseMeasuredUtilityCorrection(index,startId,endId));
            });
        });
    }
    private void selectRouteContext(float x,float y,float[] downProjection){
        if(!active||draftBlocked||pointDecisionPending||!showRoutePoints)return;
        float[] p=downProjection==null?projected:downProjection;
        int selected=-1;double best=dpAr(48);
        for(int i=2;i+1<p.length;i+=2){
            double ax=p[i-2]*markerOverlay.getWidth(),ay=p[i-1]*markerOverlay.getHeight();
            double bx=p[i]*markerOverlay.getWidth(),by=p[i+1]*markerOverlay.getHeight();
            if(!Double.isFinite(ax+ay+bx+by))continue;
            double dx=bx-ax,dy=by-ay,len=dx*dx+dy*dy;
            if(len<1e-8)continue;
            double t=Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/len));
            double distance=Math.hypot(x-ax-t*dx,y-ay-t*dy);
            if(distance<best){best=distance;selected=i/2-1;}
        }
        if(selected<0){selectMarker(x,y);return;}
        final int request=++routeMenuGeneration;
        final int index=selected;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted()||index+1>=m.points().size()||index>=segmentWidths.size()||index>=segmentDepths.size())return;
            double w=segmentWidths.get(index),h=segmentDepths.get(index);
            double[] cut=m.segmentCut(index,cutLeft,cutRight);
            String currentSurface=m.segmentSurface(index,pavingSurface?"Pflaster":"Asphalt");
            String startId=m.points().get(index).id,endId=m.points().get(index+1).id;
            java.util.List<ProfileFill> currentFill=new java.util.ArrayList<>(segmentFill(m,index));
            java.util.List<ProfileUtility> currentUtilities=new java.util.ArrayList<>(segmentUtilities(m,index));
            java.util.List<MeasuredCrossUtility> measured=measuredCrossUtilities(m,index,w,h,currentUtilities);
            SteppedTrenchGeometry currentGeometry=arSegmentGeometry(m,index,w,h);
            double[] stations=new double[m.points().size()];
            for(int k=1;k<stations.length;k++)stations[k]=stations[k-1]+m.points().get(k-1).horizontalTo(m.points().get(k))*m.scale();
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked||request!=routeMenuGeneration)return;
                markerOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                RadialMenu.showWithSymbol(markerOverlay,new android.graphics.PointF(x,y),"⊔",
                    new RadialMenu.Action("⊔","Querschnitt",()->openArCrossSection(index,startId,endId)),
                    new RadialMenu.Action("↔","Sohlen",()->editArSoles(index,startId,endId,currentGeometry,!currentFill.isEmpty()||!currentUtilities.isEmpty(),currentUtilities,measured)),
                    new RadialMenu.Action("▧","Verfüllung",()->chooseArFillSole(index,startId,endId,currentGeometry,currentFill)),
                    new RadialMenu.Action("═","Leitungen",()->editArProfileUtilities(index,startId,endId,w,h,currentUtilities,currentGeometry,measured)),
                    new RadialMenu.Action("↔","Oberfläche",()->editArSegmentCut(index,startId,endId,cut[0],cut[1],currentSurface)),
                    new RadialMenu.Action("▧","Bauzustand",()->arMenu("Bauzustand",new String[]{"Grenzen mit AR erfassen","Stationen manuell eingeben","AR-Auswahl abbrechen","Bauzustand neuer Trassenmeter"},()->beginConstructionCapture(),()->{constructionCaptureStep=0;constructionDialog(stations[index],stations[index+1],stations[stations.length-1]);},()->{constructionCaptureStep=0;},()->chooseNextConstructionState())),
                    new RadialMenu.Action("×","Abbrechen",()->{}),
                    new RadialMenu.Action("◎","Punkt",()->selectMarker(x,y)));
            });
        });
    }
    private void editArSoles(int index,String startId,String endId,SteppedTrenchGeometry original,boolean populated,java.util.List<ProfileUtility> utilities,java.util.List<MeasuredCrossUtility> measured){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        PipeLayoutView preview=new PipeLayoutView(this);preview.setEnabled(false);panel.addView(preview,new LinearLayout.LayoutParams(-1,dpAr(200)));
        LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);panel.addView(rows);
        java.util.List<SteppedTrenchGeometry.Sole> soles=new java.util.ArrayList<>(original.soles);
        java.util.List<Double> transitions=new java.util.ArrayList<>(original.transitionAngles);
        java.util.List<EditText[]> fields=new java.util.ArrayList<>();
        EditText left=new EditText(this),right=new EditText(this);
        left.setInputType(8194);right.setInputType(8194);left.setText(String.valueOf(original.leftAngle));right.setText(String.valueOf(original.rightAngle));
        TextView angles=new TextView(this);angles.setText("Böschungswinkel links / rechts (°)");panel.addView(angles);panel.addView(left);panel.addView(right);
        java.util.function.Function<EditText,Double> number=f->Double.parseDouble(f.getText().toString().replace(',','.'));
        java.util.function.Supplier<SteppedTrenchGeometry> read=()->{
            java.util.List<SteppedTrenchGeometry.Sole> proposed=new java.util.ArrayList<>();
            java.util.List<Double> slopes=new java.util.ArrayList<>();
            for(int i=0;i<fields.size();i++){EditText[] f=fields.get(i);proposed.add(new SteppedTrenchGeometry.Sole(soles.get(i).id,number.apply(f[0]),number.apply(f[1]),number.apply(f[2])));if(i+1<fields.size())slopes.add(number.apply(f[3]));}
            return new SteppedTrenchGeometry(proposed,number.apply(left),number.apply(right),slopes);
        };
        final Runnable[] refresh={null};
        Runnable draw=()->{try{SteppedTrenchGeometry g=read.get();preview.setLayoutData(crossSectionPipes(utilities,measured,g.maxDepth()-original.maxDepth()),g.bottomWidth(),g.maxDepth());preview.setSteppedProfile(g);}catch(RuntimeException ignored){}};
        android.text.TextWatcher watcher=new android.text.TextWatcher(){public void beforeTextChanged(CharSequence t,int a,int c,int f){}public void onTextChanged(CharSequence t,int a,int b,int c){draw.run();}public void afterTextChanged(android.text.Editable e){}};
        refresh[0]=()->{
            rows.removeAllViews();fields.clear();
            for(int i=0;i<soles.size();i++){
                final int k=i;SteppedTrenchGeometry.Sole sole=soles.get(i);TextView title=new TextView(this);title.setText("Grabensohle "+(i+1));rows.addView(title);
                EditText[] f=new EditText[4];String[] labels={"Breite (m)","Tiefe (m)","Bettung (m)","Übergangswinkel (°)"};
                double[] values={sole.width,sole.depth,sole.bedding,i<transitions.size()?transitions.get(i):90};
                for(int n=0;n<4;n++){f[n]=new EditText(this);f[n].setInputType(8194);f[n].setText(String.valueOf(values[n]));if(n==3&&i==soles.size()-1)continue;TextView label=new TextView(this);label.setText(labels[n]);rows.addView(label);rows.addView(f[n]);}
                fields.add(f);
                if(soles.size()>1){Button remove=new Button(this);remove.setText("Grabensohle entfernen");rows.addView(remove);remove.setOnClickListener(v->{try{SteppedTrenchGeometry g=read.get();soles.clear();soles.addAll(g.soles);transitions.clear();transitions.addAll(g.transitionAngles);soles.remove(k);transitions.remove(Math.min(k,transitions.size()-1));refresh[0].run();}catch(RuntimeException ex){Toast.makeText(this,"Sohlenmaße prüfen.",Toast.LENGTH_SHORT).show();}});}
            }
            for(EditText[] f:fields)for(EditText field:f)field.addTextChangedListener(watcher);
            draw.run();
        };
        refresh[0].run();left.addTextChangedListener(watcher);right.addTextChangedListener(watcher);
        Button add=new Button(this);add.setText("Grabensohle ergänzen");panel.addView(add);add.setOnClickListener(v->{try{SteppedTrenchGeometry g=read.get();soles.clear();soles.addAll(g.soles);transitions.clear();transitions.addAll(g.transitionAngles);soles.add(new SteppedTrenchGeometry.Sole(.4,1,.1));transitions.add(90.0);refresh[0].run();}catch(RuntimeException ex){Toast.makeText(this,"Sohlenmaße prüfen.",Toast.LENGTH_SHORT).show();}});
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Grabensohlen · Segment "+(index+1)).setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                SteppedTrenchGeometry g=read.get();
                if(g.bottomWidth()>100||g.maxDepth()>100)throw new IllegalArgumentException();
                boolean changed=g.soles.size()!=original.soles.size()||Math.abs(g.bottomWidth()-original.bottomWidth())>1e-8||Math.abs(g.maxDepth()-original.maxDepth())>1e-8;
                if(!changed)for(int k=0;k<g.soles.size();k++){SteppedTrenchGeometry.Sole a=g.soles.get(k),b=original.soles.get(k);if(!a.id.equals(b.id)||Math.abs(a.width-b.width)>1e-8||Math.abs(a.depth-b.depth)>1e-8||Math.abs(a.bedding-b.bedding)>1e-8)changed=true;}
                if(populated&&changed){Toast.makeText(this,"Vorhandene Verfüllung und Leitungen zuerst im Projektprofil anpassen.",Toast.LENGTH_LONG).show();return;}
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();java.util.List<ArMeasure.Point> points=m.points();
                    if(draftBlocked||m.isInterrupted()||index+1>=points.size()||index>=segmentWidths.size()||index>=segmentDepths.size()||!points.get(index).id.equals(startId)||!points.get(index+1).id.equals(endId))return;
                    try{
                        String raw=m.segmentProfile(index);org.json.JSONObject profile=raw==null?new org.json.JSONObject():new org.json.JSONObject(raw);
                        SteppedProfileCodec.write(profile,g);m.setSegmentProfile(index,profile);
                        segmentWidths.set(index,g.bottomWidth());segmentDepths.set(index,g.maxDepth());m.routeWidths.clear();m.routeWidths.addAll(segmentWidths);m.routeDepths.clear();m.routeDepths.addAll(segmentDepths);saveDraftIfChanged(m);
                    }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Sohlenprofil konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show());}
                });dialog.dismiss();
            }catch(RuntimeException ex){Toast.makeText(this,"Sohlenmaße und Winkel prüfen.",Toast.LENGTH_LONG).show();}
        }));dialog.show();
    }
    private SteppedTrenchGeometry arSegmentGeometry(ArMeasure m,int index,double width,double depth){
        String[] candidates={m.segmentProfile(index),getIntent().getStringExtra("ar_planning_profile")};
        for(String raw:candidates){
            if(raw==null)continue;
            try{
                org.json.JSONObject row=new org.json.JSONObject(raw);
                if(!row.has(SteppedProfileCodec.KEY))row.put("width",width).put("depth",depth);
                SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
                if(Math.abs(g.bottomWidth()-width)<1e-6&&Math.abs(g.maxDepth()-depth)<1e-6)return g;
            }catch(Exception ignored){}
        }
        return new SteppedTrenchGeometry(java.util.Collections.singletonList(new SteppedTrenchGeometry.Sole(width,depth)),90,90);
    }
    private java.util.List<ProfileUtility> segmentUtilities(ArMeasure m,int index){
        String raw=m.segmentProfile(index);if(raw==null)return profileUtilities;
        try{
            org.json.JSONArray rows=new org.json.JSONObject(raw).optJSONArray("utilities");if(rows==null)return profileUtilities;
            java.util.List<ProfileUtility> list=new java.util.ArrayList<>();
            for(int i=0;i<rows.length();i++)list.add(new ProfileUtility(rows.getJSONObject(i)));
            return list;
        }catch(org.json.JSONException ex){return profileUtilities;}
    }
    private void validateArUtilityPosition(PipeLayoutView cross,java.util.List<ProfileUtility> items,int index,ProfileUtility next) {
        PipeLayout.Pipe pipe=next.asPipe();
        if(!cross.containsProfileCircle(pipe.offset,pipe.centerHeight(),pipe.diameter/2))
            throw new IllegalArgumentException("Leitung muss im Profil liegen.");
        for(int i=0;i<items.size();i++){
            if(i!=index&&PipeLayout.pairClearance(pipe,items.get(i).asPipe())< -1e-9)
                throw new IllegalArgumentException("Leitung überschneidet eine vorhandene Leitung.");
        }
    }
    private ProfileUtility assignArUtilitySole(ProfileUtility utility,SteppedTrenchGeometry geometry) throws org.json.JSONException {
        double x=utility.offset,r=utility.radius,y=utility.axisHeight;
        for(int i=0;i<geometry.soles.size();i++){
            SteppedTrenchGeometry.Sole sole=geometry.soles.get(i);
            double left=geometry.soleStart(i)-geometry.bottomWidth()/2;
            if(x-r>=left-1e-8&&x+r<=left+sole.width+1e-8&&
                y-r>=geometry.maxDepth()-sole.depth-1e-8&&y+r<=geometry.maxDepth()+1e-8){
                return new ProfileUtility(utility.at(x,y-r).put("soleId",sole.id));
            }
        }
        throw new IllegalArgumentException("Leitung muss vollständig in einer Grabensohle liegen.");
    }
    // Measured paths remain the source of truth; these are transient cross-section views.
    private static final class MeasuredCrossUtility {
        final String label;
        final ProfileUtility profile;
        MeasuredCrossUtility(String label,ProfileUtility profile){this.label=label;this.profile=profile;}
    }
    private static java.util.List<PipeLayout.Pipe> crossSectionPipes(java.util.List<ProfileUtility> planned,java.util.List<MeasuredCrossUtility> measured,double depthChange){
        java.util.List<PipeLayout.Pipe> pipes=new java.util.ArrayList<>();
        for(ProfileUtility item:planned)pipes.add(item.asPipe());
        for(MeasuredCrossUtility item:measured){
            if(item.profile==null)continue;
            PipeLayout.Pipe pipe=item.profile.asPipe();
            // The measured crown is relative to ground level, even when previewing a deeper sole.
            double bedding=pipe.bedding+depthChange;
            if(bedding>=0)pipes.add(depthChange==0?pipe:pipe.withPosition(pipe.offset,bedding));
        }
        return pipes;
    }
    private java.util.List<MeasuredCrossUtility> measuredCrossUtilities(ArMeasure m,int index,double width,double depth,java.util.List<ProfileUtility> planned){
        java.util.List<MeasuredCrossUtility> result=new java.util.ArrayList<>();
        java.util.List<ArMeasure.Point> route=m.points();
        if(index<0||index+1>=route.size()||!Double.isFinite(m.scale())||m.scale()<=0)return result;
        ArMeasure.Point a=route.get(index),b=route.get(index+1);
        double scale=m.scale();
        java.util.Set<String> linked=new java.util.HashSet<>();
        for(ProfileUtility p:planned){String id=p.source.optString("utilityId","");if(!id.isEmpty())linked.add(id);}
        for(ArMeasure.UtilityLine line:m.utilities()){
            if(linked.contains(line.id)||line.vertices.isEmpty())continue;
            double dia=utilityDiameterMetres(line);
            boolean knownDiameter=Double.isFinite(dia)&&dia>0;
            ArUtilitySection section=ArUtilitySection.project(a,b,line,width,dia,scale);
            if(section==null)continue;
            double bedding=depth+section.crown-dia;
            String label=String.format(Locale.GERMANY,"%s · AR · Station +%.2f m · Tiefe %.2f m",line.name,section.station,-section.crown);
            ProfileUtility preview=null;
            if(knownDiameter&&bedding>=-1e-8)try{
                double wall=0;
                if("Rohr".equals(line.kind))for(PipeCatalog.Entry entry:PipeCatalog.entries())if(entry.key().equals(line.catalogKey)){wall=entry.wallMetres();break;}
                preview=new ProfileUtility(new org.json.JSONObject().put("name",line.name+" (AR)").put("catalogKey",line.catalogKey).put("utilityId",line.id).put("cable","Kabel".equals(line.kind)).put("diameter",dia).put("wall",wall).put("offset",section.offset).put("bedding",Math.max(0,bedding)).put("fixed",line.vertices.size()<2));
            }catch(org.json.JSONException ignored){}
            if(!knownDiameter)label+=" · Außendurchmesser fehlt";
            else if(preview==null)label+=" · unterhalb der Sohle / Profil prüfen";
            result.add(new MeasuredCrossUtility(label,preview));
        }
        return result;
    }
    private void editArProfileUtilities(int index,String startId,String endId,double width,double depth,java.util.List<ProfileUtility> original,SteppedTrenchGeometry geometry,java.util.List<MeasuredCrossUtility> measured){
        java.util.List<ProfileUtility> items=new java.util.ArrayList<>(original);
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);panel.addView(rows);
        PipeLayoutView cross=new PipeLayoutView(this);
        cross.enableViewport();
        panel.addView(cross,0,new LinearLayout.LayoutParams(-1,dpAr(260)));
        final Runnable[] refreshRows={null};
        final boolean[] movingMeasured={false};
        final java.util.List<MeasuredCrossUtility> measuredRows=new java.util.ArrayList<>(measured);
        Runnable refresh=refreshRows[0]=()->{
            cross.setLayoutData(crossSectionPipes(items,measuredRows,0),width,depth);
            cross.setSteppedProfile(geometry);
            rows.removeAllViews();
            for(MeasuredCrossUtility u:measuredRows){
                TextView observed=new TextView(this);observed.setText(u.label);observed.setTextColor(teal);observed.setPadding(dpAr(8),dpAr(6),dpAr(8),dpAr(6));rows.addView(observed);
            }
            for(int i=0;i<items.size();i++){
                final int k=i;ProfileUtility u=items.get(i);
                Button entry=new Button(this);entry.setAllCaps(false);entry.setText(String.format(Locale.GERMANY,"%s · Ø %.1f mm · Bettung %.2f m",u.name,u.radius*2000,u.axisHeight-u.radius));rows.addView(entry);
                entry.setOnClickListener(v->{
                    LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
                    EditText offset=new EditText(this),bed=new EditText(this);offset.setInputType(12290);bed.setInputType(8194);
                    offset.setHint("Achsoffset (m)");bed.setHint("Bettung (m)");offset.setText(String.valueOf(u.offset));bed.setText(String.valueOf(u.axisHeight-u.radius));form.addView(offset);form.addView(bed);
                    CheckBox fixed=new CheckBox(this);fixed.setText("Position fixieren");fixed.setChecked(u.source.optBoolean("fixed",false));form.addView(fixed);
                    if(!u.cable&&u.source.optString("utilityId","").isEmpty()){
                        Button aiPosition=new Button(this);aiPosition.setText("AI · Rohrposition");form.addView(aiPosition);
                        aiPosition.setOnClickListener(vv->{
                            final int generation=registrationGeneration;
                            LinearLayout command=new LinearLayout(this);command.setOrientation(LinearLayout.VERTICAL);
                            EditText phrase=new EditText(this);phrase.setHint("Achsoffset -10 cm, Bettung 15 cm");command.addView(phrase);
                            for(String language:new String[]{"de-DE","ru-RU"}){
                                Button speech=new Button(this);speech.setText("ru-RU".equals(language)?"Русский":"Deutsch");command.addView(speech);
                                speech.setOnClickListener(b->startArAiSpeech(phrase,language,generation));
                            }
                            android.app.AlertDialog ai=new android.app.AlertDialog.Builder(this).setTitle("AI · "+u.name)
                                .setMessage("Nur geplante Profilposition. Achsoffset ab Grabenmitte (links negativ), Bettung ab Profilsohle. Messpunkte bleiben unverändert.")
                                .setView(command).setNegativeButton("Abbrechen",null).setPositiveButton("Prüfen",null).create();
                            ai.setOnDismissListener(d->stopArAiSpeech());
                            ai.show();ai.getButton(-1).setOnClickListener(b->{
                                try{
                                    if(!active||generation!=registrationGeneration||k>=items.size()||items.get(k)!=u)throw new IllegalArgumentException("Profil geändert.");
                                    if(u.source.optBoolean("fixed",false))throw new IllegalArgumentException("Position zuerst entsperren.");
                                    ArAiProfilePositionCommand parsed=ArAiProfilePositionCommand.parse(phrase.getText().toString());
                                    if(parsed==null)throw new IllegalArgumentException("Achsoffset und Bettung mit Einheiten angeben.");
                                    ProfileUtility next=assignArUtilitySole(new ProfileUtility(u.at(parsed.offset,parsed.bedding)),geometry);
                                    java.util.List<ProfileUtility> all=new java.util.ArrayList<>(items);
                                    for(MeasuredCrossUtility observed:measuredRows)if(observed.profile!=null)all.add(observed.profile);
                                    validateArUtilityPosition(cross,all,k,next);
                                    offset.setText(String.valueOf(parsed.offset));bed.setText(String.valueOf(parsed.bedding));
                                    ai.dismiss();
                                    Toast.makeText(this,"Vorschlag prüfen und mit Übernehmen bestätigen.",Toast.LENGTH_LONG).show();
                                }catch(Exception ex){phrase.setError(ex.getMessage()==null?"Position prüfen.":ex.getMessage());}
                            });
                        });
                    }
                    android.app.AlertDialog edit=new android.app.AlertDialog.Builder(this).setTitle(u.name).setView(form).setNeutralButton("Entfernen",(d,b)->{items.remove(k);refreshRows[0].run();}).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
                    edit.setOnShowListener(d->edit.getButton(-1).setOnClickListener(b->{
                        try{
                            double x=Double.parseDouble(offset.getText().toString().replace(',','.')),y=Double.parseDouble(bed.getText().toString().replace(',','.'));
                            if(u.source.optBoolean("fixed",false)&&fixed.isChecked()&&(Math.abs(x-u.offset)>1e-8||Math.abs(y-u.axisHeight+u.radius)>1e-8))throw new IllegalArgumentException("Position zuerst entsperren.");
                            ProfileUtility next=assignArUtilitySole(new ProfileUtility(u.at(x,y).put("fixed",fixed.isChecked())),geometry);
                            java.util.List<ProfileUtility> all=new java.util.ArrayList<>(items);
                            for(MeasuredCrossUtility observed:measuredRows)if(observed.profile!=null)all.add(observed.profile);
                            validateArUtilityPosition(cross,all,k,next);
                            items.set(k,next);
                            refreshRows[0].run();edit.dismiss();
                        }catch(Exception ex){bed.setError(ex.getMessage()==null?"Leitungslage prüfen":ex.getMessage());}
                    }));edit.show();
                });
            }
        };
        cross.setSelection(cross::setSelectedPipe);
        cross.setMove((k,x,y)->{
            if(k<0||movingMeasured[0]){refreshRows[0].run();return;}
            if(k>=items.size()){
                int measuredIndex=k-items.size();
                MeasuredCrossUtility selected=null;
                for(MeasuredCrossUtility row:measuredRows)if(row.profile!=null&&measuredIndex--==0){selected=row;break;}
                if(selected==null){refreshRows[0].run();return;}
                final ProfileUtility old=selected.profile;
                final String id=old.source.optString("utilityId","");
                final double dx=x-old.offset,dy=y-(old.axisHeight-old.radius);
                refreshRows[0].run();
                if(id.isEmpty()||old.source.optBoolean("fixed",false)||Math.hypot(dx,dy)<1e-6)return;
                try{
                    ProfileUtility next=assignArUtilitySole(new ProfileUtility(old.at(x,y)),geometry);
                    java.util.List<ProfileUtility> all=new java.util.ArrayList<>(items);
                    for(MeasuredCrossUtility row:measuredRows)if(row.profile!=null&&!id.equals(row.profile.source.optString("utilityId","")))all.add(row.profile);
                    validateArUtilityPosition(cross,all,-1,next);
                }catch(Exception ex){Toast.makeText(this,"Leitungslage prüfen.",Toast.LENGTH_SHORT).show();return;}
                movingMeasured[0]=true;
                android.app.AlertDialog confirm=new android.app.AlertDialog.Builder(this).setTitle(old.name)
                    .setMessage("Die gesamte gemessene Leitung wird verschoben. Die Änderung wird sofort im AR-Aufmaß gespeichert.")
                    .setNegativeButton("Abbrechen",(d,v)->movingMeasured[0]=false)
                    .setPositiveButton("Verschieben",(d,v)->surface.queueEvent(()->{
                        ArMeasure m=controller.measurement();
                        boolean ok=false;
                        java.util.List<ArMeasure.Point> route=m.points();
                        if(!draftBlocked&&!m.isInterrupted()&&index>=0&&index+1<route.size()&&startId.equals(route.get(index).id)&&endId.equals(route.get(index+1).id)){
                            java.util.List<MeasuredCrossUtility> fresh=measuredCrossUtilities(m,index,width,depth,segmentUtilities(m,index));
                            for(MeasuredCrossUtility row:fresh)if(row.profile!=null&&id.equals(row.profile.source.optString("utilityId",""))
                                    &&Math.abs(row.profile.offset-old.offset)<1e-6&&Math.abs(row.profile.axisHeight-old.axisHeight)<1e-6){
                                ok=m.offsetUtility(id,index,startId,endId,dx,-dy/m.scale());break;
                            }
                            if(ok)saveDraftIfChanged(m);
                        }
                        final boolean changed=ok,saved=ok&&!draftSaveFailed;
                        final java.util.List<MeasuredCrossUtility> refreshed=measuredCrossUtilities(m,index,width,depth,segmentUtilities(m,index));
                        runOnUiThread(()->{
                            movingMeasured[0]=false;measuredRows.clear();measuredRows.addAll(refreshed);refreshRows[0].run();
                            Toast.makeText(this,saved?"Leitung verschoben und gespeichert.":changed?"Leitung verschoben – Speicherung fehlgeschlagen.":"Verschiebung nicht möglich. Leitung oder Formstücke prüfen.",Toast.LENGTH_LONG).show();
                        });
                    })).create();
                confirm.setOnCancelListener(d->movingMeasured[0]=false);confirm.show();
                return;
            }
            ProfileUtility u=items.get(k);
            try{
                if(u.source.optBoolean("fixed",false))throw new IllegalArgumentException("Position zuerst entsperren.");
                ProfileUtility next=assignArUtilitySole(new ProfileUtility(u.at(x,y)),geometry);
                validateArUtilityPosition(cross,items,k,next);
                items.set(k,next);
                refreshRows[0].run();cross.setSelectedPipe(k);
            }catch(Exception ex){refreshRows[0].run();Toast.makeText(this,ex.getMessage()==null?"Leitungslage prüfen":ex.getMessage(),Toast.LENGTH_SHORT).show();}
        });
        refresh.run();
        Button add=new Button(this);add.setText("Leitung ergänzen");panel.addView(add);
        add.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("Leitungstyp").setItems(new String[]{"Rohr","Kabel"},(d,type)->{
            java.util.List<String> labels=new java.util.ArrayList<>(),keys=new java.util.ArrayList<>();java.util.List<Double> diameters=new java.util.ArrayList<>(),walls=new java.util.ArrayList<>();
            if(type==0){for(PipeCatalog.Entry e:PipeCatalog.entries()){labels.add(e.label());keys.add(e.key());diameters.add(e.diameterMetres());walls.add(e.wallMetres());}}
            else{for(CableCatalog.Entry e:CableCatalog.selectableEntries())if(e.hasCatalogDiameter()){labels.add(e.label());keys.add(e.key());diameters.add(e.outerDiameterMm/1000.0);walls.add(0.0);}}
            new android.app.AlertDialog.Builder(this).setTitle("Katalog").setItems(labels.toArray(new String[0]),(dd,k)->{
                try{
                    double dia=diameters.get(k);if(dia>width||dia>depth)throw new IllegalArgumentException();
                    ProfileUtility next=null;
                    for(int i=0;i<geometry.soles.size()&&next==null;i++){
                        SteppedTrenchGeometry.Sole sole=geometry.soles.get(i);
                        double bedding=geometry.maxDepth()-sole.depth+sole.bedding;
                        if(dia>sole.width+1e-8||bedding+dia>depth+1e-8)continue;
                        double left=geometry.soleStart(i)-geometry.bottomWidth()/2;
                        // Try the centre first, then free positions along the sole.
                        int steps=Math.min(500,Math.max(1,(int)Math.ceil((sole.width-dia)/.01)));
                        for(int j=-1;j<=steps;j++){
                            double x=j<0?left+sole.width/2:left+dia/2+(sole.width-dia)*j/steps;
                            try{
                                ProfileUtility candidate=new ProfileUtility(new org.json.JSONObject().put("name",labels.get(k)).put("catalogKey",keys.get(k)).put("cable",type==1).put("diameter",dia).put("wall",walls.get(k)).put("offset",x).put("bedding",bedding));
                                candidate=assignArUtilitySole(candidate,geometry);
                                validateArUtilityPosition(cross,items,-1,candidate);
                                next=candidate;break;
                            }catch(IllegalArgumentException ignored){}
                        }
                    }
                    if(next==null)throw new IllegalArgumentException("Kein freier Platz auf der Grabensohle.");
                    items.add(next);refresh.run();
                }catch(Exception ex){Toast.makeText(this,"Leitung passt nicht ins Profil.",Toast.LENGTH_LONG).show();}
            }).show();
        }).show());
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        new android.app.AlertDialog.Builder(this).setTitle("Leitungen · Segment "+(index+1)).setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(d,b)->{
            try{
                org.json.JSONArray utilities=new org.json.JSONArray();
                for(ProfileUtility u:items)utilities.put(u.at(u.offset,u.axisHeight-u.radius));
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();java.util.List<ArMeasure.Point> p=m.points();
                    if(draftBlocked||m.isInterrupted()||index+1>=p.size()||!p.get(index).id.equals(startId)||!p.get(index+1).id.equals(endId))return;
                    try{String raw=m.segmentProfile(index);org.json.JSONObject profile=raw==null?new org.json.JSONObject():new org.json.JSONObject(raw);profile.put("width",width).put("depth",depth).put("utilities",utilities);m.setSegmentProfile(index,profile);saveDraftIfChanged(m);}
                    catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Leitungen konnten nicht gespeichert werden.",Toast.LENGTH_LONG).show());}
                });
            }catch(Exception ex){Toast.makeText(this,"Leitungsprofil prüfen.",Toast.LENGTH_LONG).show();}
        }).show();
    }
    private java.util.List<ProfileFill> segmentFill(ArMeasure m,int index){
        String raw=m.segmentProfile(index);if(raw==null)return profileFill;
        try{
            org.json.JSONArray rows=new org.json.JSONObject(raw).optJSONArray("fill");
            if(rows==null)return profileFill;
            java.util.List<ProfileFill> result=new java.util.ArrayList<>();
            for(int i=0;i<rows.length();i++)result.add(new ProfileFill(rows.getJSONObject(i)));
            return result;
        }catch(org.json.JSONException ex){return profileFill;}
    }
    private void chooseArFillSole(int index,String startId,String endId,SteppedTrenchGeometry geometry,java.util.List<ProfileFill> existing){
        String[] labels=new String[geometry.soles.size()];
        for(int i=0;i<labels.length;i++){SteppedTrenchGeometry.Sole sole=geometry.soles.get(i);labels[i]=String.format(Locale.GERMANY,"Sohle %d · %.2f × %.2f m",i+1,sole.width,sole.depth);}
        if(labels.length==1){editArFill(index,startId,endId,geometry,0,existing);return;}
        new android.app.AlertDialog.Builder(this).setTitle("Grabensohle auswählen").setItems(labels,(d,i)->editArFill(index,startId,endId,geometry,i,existing)).setNegativeButton("Abbrechen",null).show();
    }
    private void editArFill(int index,String startId,String endId,SteppedTrenchGeometry geometry,int soleIndex,java.util.List<ProfileFill> existing){
        SteppedTrenchGeometry.Sole sole=geometry.soles.get(soleIndex);
        double width=sole.width,depth=sole.depth,left=geometry.soleStart(soleIndex)-geometry.bottomWidth()/2;
        java.util.List<ProfileFill> selected=new java.util.ArrayList<>(),otherLayers=new java.util.ArrayList<>();
        for(ProfileFill layer:existing){
            if(!layer.soleId.isEmpty()?sole.id.equals(layer.soleId):Math.abs(layer.left-left)<1e-6&&Math.abs(layer.width-width)<1e-6)selected.add(layer);else otherLayers.add(layer);
        }
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        java.util.ArrayList<String> materials=new java.util.ArrayList<>();
        java.util.ArrayList<EditText> fields=new java.util.ArrayList<>();
        java.util.ArrayList<android.widget.CheckBox> automatic=new java.util.ArrayList<>();
        java.util.List<ProfileFill> ordered=new java.util.ArrayList<>(selected);ordered.sort(java.util.Comparator.comparingDouble(layer->layer.bottom));
        LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);panel.addView(rows);
        java.util.function.BiConsumer<String,Double> add=(material,thickness)->{
            materials.add(material);
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);rows.addView(row);
            LinearLayout header=new LinearLayout(this);row.addView(header);
            TextView label=new TextView(this);label.setText(material+" (m)");header.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            Button up=new Button(this),down=new Button(this);up.setText("↑");down.setText("↓");header.addView(up);header.addView(down);
            EditText field=new EditText(this);field.setSingleLine(true);field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);field.setShowSoftInputOnFocus(true);field.setFocusableInTouchMode(true);field.setText(String.format(Locale.GERMANY,"%.3f",thickness));row.addView(field);fields.add(field);
            field.setOnClickListener(v->{field.requestFocus();field.post(()->{android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(ime!=null)ime.showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);});});
            android.widget.CheckBox auto=new android.widget.CheckBox(this);auto.setText("Automatische Resthöhe");row.addView(auto);automatic.add(auto);
            auto.setChecked(false);auto.setOnCheckedChangeListener((button,checked)->{
                if(checked)for(android.widget.CheckBox other:automatic)if(other!=auto)other.setChecked(false);
                field.setEnabled(!checked);
            });
            java.util.function.IntConsumer move=direction->{
                int from=rows.indexOfChild(row),to=from+direction;
                if(from<0||to<0||to>=rows.getChildCount())return;
                java.util.Collections.swap(materials,from,to);java.util.Collections.swap(fields,from,to);java.util.Collections.swap(automatic,from,to);
                rows.removeViewAt(from);rows.addView(row,to);
            };
            up.setOnClickListener(v->move.accept(-1));down.setOnClickListener(v->move.accept(1));
        };
        for(ProfileFill layer:ordered){add.accept(layer.materialName,layer.thickness);if(layer.automatic)automatic.get(automatic.size()-1).setChecked(true);}
        Button append=new Button(this);append.setText("Schicht ergänzen");panel.addView(append);
        append.setOnClickListener(v->{String[] names={"Sand","Verfüllboden","Schotter","Frostschutz","Asphalt","Pflaster","Mutterboden"};new android.app.AlertDialog.Builder(this).setTitle("Material").setItems(names,(d,i)->add.accept(names[i],0.10)).show();});
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Verfüllung · Segment "+(index+1)+" · Sohle "+(soleIndex+1)).setMessage("Schichten von unten nach oben. 0 m entfernt eine Schicht.").setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                org.json.JSONArray fill=new org.json.JSONArray();double bottom=geometry.maxDepth()-depth;
                for(ProfileFill layer:otherLayers){
                    org.json.JSONObject item=new org.json.JSONObject().put("material",layer.materialName).put("bottom",layer.bottom).put("thickness",layer.thickness).put("automatic",layer.automatic).put("left",layer.left).put("width",layer.width);
                    if(!layer.soleId.isEmpty())item.put("soleId",layer.soleId);
                    fill.put(item);
                }
                java.util.List<FillLayerOrder.Layer> input=new java.util.ArrayList<>();
                for(int i=0;i<fields.size();i++){
                    boolean auto=automatic.get(i).isChecked();
                    double t=auto?0:Double.parseDouble(fields.get(i).getText().toString().replace(',','.'));
                    if(auto||t!=0)input.add(new FillLayerOrder.Layer("ar-"+i,materials.get(i),t,auto));
                }
                for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(input,depth)){
                    if(layer.thickness>0||layer.automatic){fill.put(new org.json.JSONObject().put("material",layer.material).put("bottom",bottom).put("thickness",layer.thickness).put("automatic",layer.automatic).put("left",left).put("width",width).put("soleId",sole.id));bottom+=layer.thickness;}
                }
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();java.util.List<ArMeasure.Point> points=m.points();
                    if(draftBlocked||m.isInterrupted()||index+1>=points.size()||!points.get(index).id.equals(startId)||!points.get(index+1).id.equals(endId))return;
                    try{
                        String raw=m.segmentProfile(index);org.json.JSONObject profile=raw==null?new org.json.JSONObject():new org.json.JSONObject(raw);
                        SteppedProfileCodec.write(profile,geometry);profile.put("fill",fill);m.setSegmentProfile(index,profile);saveDraftIfChanged(m);
                    }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Verfüllung konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show());}
                });dialog.dismiss();
            }catch(Exception ex){Toast.makeText(this,"Schichtdicken prüfen: Summe darf Grabentiefe nicht überschreiten.",Toast.LENGTH_LONG).show();}
        }));dialog.show();
        // The scroll container may hide text editors from AlertDialog's input detection.
        if(dialog.getWindow()!=null){dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM|android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}

    }
    private org.json.JSONArray resizeArFill(java.util.List<ProfileFill> existing,double oldWidth,double newWidth,double newDepth)throws org.json.JSONException{
        java.util.List<ProfileFill> ordered=new java.util.ArrayList<>(existing);
        ordered.sort(java.util.Comparator.comparingDouble(layer->layer.bottom));
        java.util.List<FillLayerOrder.Layer> input=new java.util.ArrayList<>();
        for(ProfileFill layer:ordered){
            if(Math.abs(layer.left+oldWidth/2)>1e-6||Math.abs(layer.width-oldWidth)>1e-6)throw new IllegalArgumentException("Mehrsohlenprofil separat bearbeiten");
            input.add(new FillLayerOrder.Layer("ar-"+input.size(),layer.materialName,layer.thickness,layer.automatic));
        }
        org.json.JSONArray result=new org.json.JSONArray();double bottom=0;
        for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(input,newDepth)){
            result.put(new org.json.JSONObject().put("material",layer.material).put("bottom",bottom).put("thickness",layer.thickness).put("automatic",layer.automatic).put("left",-newWidth/2).put("width",newWidth));bottom+=layer.thickness;
        }
        return result;
    }
    private void editArSegmentDimensions(int index,double w,double h,String startId,String endId,java.util.List<ProfileFill> existing,java.util.List<ProfileUtility> utilities,SteppedTrenchGeometry geometry,java.util.List<MeasuredCrossUtility> measured){
        if(geometry.soles.size()>1){Toast.makeText(this,"Mehrere Grabensohlen – bitte Grabensohlen bearbeiten.",Toast.LENGTH_LONG).show();return;}
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        PipeLayoutView cross=new PipeLayoutView(this);
        cross.setEnabled(false);
        panel.addView(cross,new LinearLayout.LayoutParams(-1,dpAr(220)));
        EditText breadth=new EditText(this),depth=new EditText(this);
        String[] labels={"Breite (m)","Tiefe (m)"};EditText[] fields={breadth,depth};
        for(int i=0;i<2;i++){TextView label=new TextView(this);label.setText(labels[i]);panel.addView(label);fields[i].setInputType(8194);panel.addView(fields[i]);}
        breadth.setText(String.format(Locale.GERMANY,"%.3f",w));depth.setText(String.format(Locale.GERMANY,"%.3f",h));
        Runnable refresh=()->{
            try{
                double width=Double.parseDouble(breadth.getText().toString().replace(',','.')),height=Double.parseDouble(depth.getText().toString().replace(',','.'));
                if(Double.isFinite(width)&&Double.isFinite(height)&&width>0&&height>0&&width<=100&&height<=100){
                    SteppedTrenchGeometry.Sole old=geometry.soles.get(0);
                    SteppedTrenchGeometry resized=new SteppedTrenchGeometry(java.util.Collections.singletonList(new SteppedTrenchGeometry.Sole(old.id,width,height,old.bedding)),geometry.leftAngle,geometry.rightAngle);
                    cross.setLayoutData(crossSectionPipes(utilities,measured,height-h),width,height);cross.setSteppedProfile(resized);
                    org.json.JSONArray fill=resizeArFill(existing,w,width,height);
                    java.util.List<FillLayerOrder.Layer> layers=new java.util.ArrayList<>();
                    for(int i=0;i<fill.length();i++){org.json.JSONObject row=fill.getJSONObject(i);layers.add(new FillLayerOrder.Layer("ar-"+i,row.getString("material"),row.getDouble("thickness"),row.optBoolean("automatic")));}
                    cross.setFillLayers(layers);
                }
            }catch(Exception ignored){}
        };
        android.text.TextWatcher watcher=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){refresh.run();}
            public void afterTextChanged(android.text.Editable e){}
        };
        breadth.addTextChangedListener(watcher);depth.addTextChangedListener(watcher);refresh.run();
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Querschnitt · Segment "+(index+1)).setView(scroll).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                double width=Double.parseDouble(breadth.getText().toString().replace(',','.')),height=Double.parseDouble(depth.getText().toString().replace(',','.'));
                if(!Double.isFinite(width)||!Double.isFinite(height)||width<=0||width>100||height<=0||height>100)throw new IllegalArgumentException();
                for(ProfileUtility u:utilities)if(Math.abs(u.offset)+u.radius>width/2+1e-8||u.axisHeight+u.radius>height+1e-8)throw new IllegalArgumentException("Leitung außerhalb des Profils");
                SteppedTrenchGeometry.Sole old=geometry.soles.get(0);
                SteppedTrenchGeometry resized=new SteppedTrenchGeometry(java.util.Collections.singletonList(new SteppedTrenchGeometry.Sole(old.id,width,height,old.bedding)),geometry.leftAngle,geometry.rightAngle);
                org.json.JSONArray fill=resizeArFill(existing,w,width,height);
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();
                    if(draftBlocked||m.isInterrupted()||index+1>=m.points().size()||index>=segmentWidths.size()||index>=segmentDepths.size())return;
                    if(!m.points().get(index).id.equals(startId)||!m.points().get(index+1).id.equals(endId))return;
                    try{String raw=m.segmentProfile(index);org.json.JSONObject profile=raw==null?new org.json.JSONObject():new org.json.JSONObject(raw);SteppedProfileCodec.write(profile,resized);profile.put("fill",fill);m.setSegmentProfile(index,profile);}catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Profil konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show());return;}
                    segmentWidths.set(index,width);segmentDepths.set(index,height);
                    m.routeWidths.clear();m.routeWidths.addAll(segmentWidths);m.routeDepths.clear();m.routeDepths.addAll(segmentDepths);
                    saveDraftIfChanged(m);
                });dialog.dismiss();
            }catch(Exception ex){depth.setError("Maße und Schichtaufbau prüfen");}
        }));dialog.show();
    }
    private void selectMarker(float x,float y){
        if(!active||draftBlocked||pointDecisionPending)return;
        float[][] arrays={projected,helperProjected,objectProjected,referenceProjected};
        ArMeasure.PointType[] types=ArMeasure.PointType.values();
        int group=-1,index=-1;
        double best=32*getResources().getDisplayMetrics().density;
        for(int g=0;g<arrays.length;g++){
            if(g==0&&!showRoutePoints||g==1&&!showHelpers||g==3&&!showReferences)continue;
            float[] a=arrays[g];
            for(int i=0;i<a.length;i+=2){
                double d=Math.hypot(x-a[i]*markerOverlay.getWidth(),y-a[i+1]*markerOverlay.getHeight());
                if(d<best||(g==3&&d<=best)){best=d;group=g;index=i/2;}
            }
        }
        if(group<0)return;
        final ArMeasure.PointType from=types[group];final int selected=index;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            java.util.List<ArMeasure.Point> list=pointList(m,from);
            if(selected>=list.size())return;
            ArMeasure.Point point=list.get(selected);
            if(from==ArMeasure.PointType.REFERENZPUNKT){String name=m.name(point,"R"+(selected+1));runOnUiThread(()->{if(active&&!draftBlocked&&!isFinishing())editReference(point,name);});return;}
            runOnUiThread(()->{
                if(!active||isFinishing())return;
                String[] actions={"Als Trassenpunkt festlegen","Als Hilfspunkt festlegen","Als Objektpunkt festlegen","Punkt löschen","Umbenennen","Abstand messen","Als Referenzpunkt speichern"};
                if(from==ArMeasure.PointType.OBJEKTPUNKT){actions=java.util.Arrays.copyOf(actions,8);actions[7]="Objektmaße bearbeiten";}
                new android.app.AlertDialog.Builder(this).setTitle("Punkt bearbeiten")
                    .setItems(actions,(dialog,which)->{
                        if(which==7){objectDimensionsDialog(point,m.objectDimensions(point));return;}
                        if(!active)return;
                        if(which==5){chooseDistanceTarget(point);return;}
                        if(which==6){surface.queueEvent(()->controller.measurement().markReference(point));return;}
                        if(which==4){
                            EditText input=new EditText(this);
                            input.setSingleLine(true);input.setHint("Punktname");
                            new android.app.AlertDialog.Builder(this).setTitle("Punkt umbenennen").setView(input)
                                .setPositiveButton("Speichern",(d,w)->{
                                    String name=input.getText().toString();
                                    if(active)surface.queueEvent(()->{
                                        ArMeasure current=controller.measurement();
                                        current.rename(from,pointList(current,from).indexOf(point),name);
                                    });
                                }).setNegativeButton("Abbrechen",null).show();return;
                        }
                        if(which==0 && from!=ArMeasure.PointType.TRASSENPUNKT){chooseRoutePosition(from,point);return;}
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            int i=pointList(current,from).indexOf(point);
                            if(i<0)return;
                            int previousCount=current.points().size();
                            if(which==3)current.removePoint(from,i);
                            else {ArMeasure.PointType to=types[which];current.convertPoint(from,i,to,pointList(current,to).size());}
                            if(from==ArMeasure.PointType.TRASSENPUNKT&&current.points().size()==previousCount-1){
                                // Retain the preceding section when merging two sections.
                                int removedSection=Math.min(i,previousCount-2);
                                if(removedSection>=0){
                                    if(removedSection<segmentWidths.size())segmentWidths.remove(removedSection);
                                    if(removedSection<segmentDepths.size())segmentDepths.remove(removedSection);
                                }
                                current.routeWidths.clear();current.routeWidths.addAll(segmentWidths);
                                current.routeDepths.clear();current.routeDepths.addAll(segmentDepths);
                                saveDraftIfChanged(current);
                            }
                        });
                    }).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void objectDimensionsDialog(ArMeasure.Point point,ArMeasure.ObjectDimensions old){objectDimensionsDialog(point,old,null);}
    private void objectDimensionsDialog(ArMeasure.Point point,ArMeasure.ObjectDimensions old,ArMeasure.Point center){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dpAr(20),dpAr(8),dpAr(20),0);
        android.widget.RadioGroup geometry=new android.widget.RadioGroup(this);geometry.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.RadioButton rectangular=new android.widget.RadioButton(this),round=new android.widget.RadioButton(this);
        rectangular.setId(View.generateViewId());round.setId(View.generateViewId());rectangular.setText("Rechteckig");round.setText("Rund");geometry.addView(rectangular);geometry.addView(round);panel.addView(geometry);
        String[] labels={"Länge (m)","Breite (m)","Tiefe (m)","Drehwinkel (°)"};
        double[] values=old==null?new double[]{1,.4,0,0}:new double[]{old.length,old.width,old.depth,old.rotation};
        EditText[] fields=new EditText[4];TextView[] captions=new TextView[4];
        for(int i=0;i<4;i++){captions[i]=new TextView(this);captions[i].setText(labels[i]);panel.addView(captions[i]);fields[i]=new EditText(this);fields[i].setSingleLine(true);fields[i].setInputType(8194|4096);fields[i].setText(String.format(java.util.Locale.GERMANY,"%.2f",values[i]));panel.addView(fields[i]);}
        geometry.setOnCheckedChangeListener((g,id)->{
            boolean circular=id==round.getId();captions[0].setText(circular?"Durchmesser (m)":labels[0]);
            for(int i:new int[]{1,3}){captions[i].setVisibility(circular?View.GONE:View.VISIBLE);fields[i].setVisibility(circular?View.GONE:View.VISIBLE);}
        });
        geometry.check(old!=null&&old.round?round.getId():rectangular.getId());
        Button depthMeasure=new Button(this);depthMeasure.setText("Tiefe mit AR messen");panel.addView(depthMeasure);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Objektmaße bearbeiten").setView(panel).setNeutralButton("Mit AR messen",(d,w)->{boolean rect=geometry.getCheckedRadioButtonId()!=round.getId();surface.queueEvent(()->{diameterFirst=null;rectangleSecond=null;rectangleMeasurement=rect;objectDepthMeasurement=false;diameterTarget=point;});}).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",null).create();
        depthMeasure.setOnClickListener(v->{
            try{boolean circular=geometry.getCheckedRadioButtonId()==round.getId();
                double length=Double.parseDouble(fields[0].getText().toString().replace(',','.'));
                double breadth=circular?length:Double.parseDouble(fields[1].getText().toString().replace(',','.'));
                double rotation=circular?0:Double.parseDouble(fields[3].getText().toString().replace(',','.'));
                ArMeasure.ObjectDimensions dims=new ArMeasure.ObjectDimensions(length,breadth,0,rotation,circular);
                surface.queueEvent(()->{diameterFirst=null;rectangleSecond=null;rectangleMeasurement=false;objectDepthMeasurement=true;depthMeasurementDimensions=dims;diameterTarget=point;});dialog.dismiss();
            }catch(IllegalArgumentException ex){Toast.makeText(this,"Bitte gültige Maße eingeben.",Toast.LENGTH_SHORT).show();}
        });
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{boolean circular=geometry.getCheckedRadioButtonId()==round.getId();double[] a=new double[4];for(int i=0;i<4;i++){if(circular&&(i==1||i==3))continue;a[i]=Double.parseDouble(fields[i].getText().toString().replace(',','.'));}
                ArMeasure.ObjectDimensions dim=new ArMeasure.ObjectDimensions(a[0],circular?a[0]:a[1],a[2],a[3],circular);
                surface.queueEvent(()->{ArMeasure current=controller.measurement();if(!current.isInterrupted()&&current.setObjectGeometry(point,dim,center))saveDraftIfChanged(current);});dialog.dismiss();
            }catch(IllegalArgumentException ex){Toast.makeText(this,"Bitte gültige Maße eingeben.",Toast.LENGTH_SHORT).show();}
        }));dialog.show();
    }
    private void chooseDistanceTarget(ArMeasure.Point source){
        if(!active)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> targets=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            String[] prefixes={"P","H","O","R"};
            ArMeasure.PointType[] types=ArMeasure.PointType.values();
            for(int g=0;g<types.length;g++){
                java.util.List<ArMeasure.Point> list=pointList(m,types[g]);
                for(int i=0;i<list.size();i++){
                    ArMeasure.Point p=list.get(i);
                    if(p==source)continue;
                    targets.add(p);labels.add(m.name(p,prefixes[g]+(i+1)));
                }
            }
            runOnUiThread(()->{
                if(!active||isFinishing())return;
                if(targets.isEmpty()){
                    new android.app.AlertDialog.Builder(this).setMessage("Mindestens zwei Punkte erforderlich.").setPositiveButton("OK",null).show();return;
                }
                new android.app.AlertDialog.Builder(this).setTitle("Zielpunkt auswählen")
                    .setItems(labels.toArray(new String[0]),(d,index)->{
                        if(!active)return;
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            ArMeasure.Point target=targets.get(index);
                            if(current.isInterrupted()||!containsPoint(current,source)||!containsPoint(current,target))return;
                            double horizontal=source.horizontalTo(target), height=source.elevationTo(target);
                            String raw=String.format(Locale.GERMANY,"Horizontal (roh): %.3f m\nRäumlich (roh): %.3f m\nHöhenunterschied: %+.3f m",horizontal,source.spatialTo(target),height);
                            String correction=current.scale()==1?"":String.format(Locale.GERMANY,"\nHorizontal (korr.): %.3f m\nRäumlich (korr.): %.3f m",horizontal*current.scale(),Math.hypot(horizontal*current.scale(),height));
                            String result=raw+correction+"\n\nAR-Schätzung – nicht geprüft.";
                            runOnUiThread(()->{if(active&&!isFinishing())new android.app.AlertDialog.Builder(this).setTitle("Abstand messen").setMessage(result).setPositiveButton("OK",null).show();});
                        });
                    }).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private final java.util.ArrayList<ArMeasure.Point[]> trenchSections=new java.util.ArrayList<>();
    private final java.util.ArrayList<ArMeasure.Point> guidedTrenchPoints=new java.util.ArrayList<>();
    private volatile int guidedTrenchStep=-1;
    private long hitWarningUntil;
    private static final String[] TRENCH_STEPS={"Geländekante links","Geländekante rechts","Grabensohle links","Grabensohle rechts"};
    private void startGuidedTrench(){
        if(!active||draftBlocked||pointDecisionPending){Toast.makeText(this,"Zuerst AR starten oder Entwurf registrieren.",Toast.LENGTH_LONG).show();return;}
        new android.app.AlertDialog.Builder(this).setTitle("Grabenprofil messen")
            .setMessage("Vier Punkte im selben Querschnitt erfassen: obere Kante links und rechts, dann Sohle links und rechts. Kamera auf den jeweiligen Punkt richten und + drücken.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Start",(d,w)->{
                if(!active||draftBlocked||pointDecisionPending)return;
                // Switch the visible work mode and clear area/reference capture before
                // arming the profile. The queued cancellation precedes the new start.
                setArWorkMode(false);
                surface.queueEvent(()->{
                    if(!active||draftBlocked||pointDecisionPending||controller.measurement().isInterrupted())return;
                    activeUtilityId=null;pendingFitting=null;coverTarget=null;stakeTarget=null;
                    helperCapture=false;referenceCapture=false;areaCapture=false;capture=false;
                    constructionCaptureStep=0;widthStep=0;widthFirst=null;
                    diameterTarget=null;diameterFirst=null;rectangleSecond=null;
                    selectedObjectKind=null;
                    guidedTrenchPoints.clear();guidedTrenchStep=0;
                });
            }).show();
    }
    private void cancelGuidedTrench(){
        surface.queueEvent(()->{guidedTrenchStep=-1;guidedTrenchPoints.clear();capture=false;});
    }
    private void captureGuidedTrench(Frame frame,int width,int height,ArMeasure m){
        if(m.isInterrupted()||guidedTrenchStep<0||guidedTrenchStep>=4)return;
        if(!controller.capture(frame,width/2f,height/2f,true)){hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;return;}
        java.util.List<ArMeasure.Point> helpers=m.helpers();
        if(helpers.isEmpty())return;
        guidedTrenchPoints.add(helpers.get(helpers.size()-1));
        guidedTrenchStep++;
        if(guidedTrenchStep==4){
            java.util.ArrayList<ArMeasure.Point> measured=new java.util.ArrayList<>(guidedTrenchPoints);
            guidedTrenchStep=-1;guidedTrenchPoints.clear();
            runOnUiThread(()->chooseTrenchPoint(measured,java.util.Arrays.asList(TRENCH_STEPS),new java.util.ArrayList<>(java.util.Arrays.asList(0,1,2,3))));
        }
    }

    private boolean persistTrenchSections(){
        try{
            org.json.JSONArray rows=new org.json.JSONArray();
            for(ArMeasure.Point[] p:trenchSections){
                org.json.JSONArray row=new org.json.JSONArray();for(ArMeasure.Point point:p)row.put(point.id);rows.put(row);
            }
            return draftStore.saveSections(rows.toString());
        }catch(Exception e){return false;}
    }
    private void restoreTrenchSections(ArMeasure m){
        trenchSections.clear();
        try{
            java.util.HashMap<String,ArMeasure.Point> byId=new java.util.HashMap<>();
            for(ArMeasure.PointType type:ArMeasure.PointType.values())for(ArMeasure.Point p:pointList(m,type))byId.put(p.id,p);
            org.json.JSONArray rows=new org.json.JSONArray(draftStore.loadSections());
            int skipped=0;
            for(int i=0;i<rows.length();i++){
                org.json.JSONArray row=rows.optJSONArray(i);if(row==null||row.length()!=4){skipped++;continue;}
                ArMeasure.Point[] p=new ArMeasure.Point[4];boolean valid=true;
                for(int j=0;j<4;j++){p[j]=byId.get(row.getString(j));if(p[j]==null)valid=false;}
                if(valid)trenchSections.add(p);else skipped++;
            }
            if(skipped>0){final int count=skipped;runOnUiThread(()->Toast.makeText(this,count+" Querschnitte konnten nicht zugeordnet werden. Archiv bleibt erhalten.",Toast.LENGTH_LONG).show());}
        }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Querschnitte konnten nicht vollständig geladen werden.",Toast.LENGTH_LONG).show());}
    }
    private void trenchVolumeDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<double[]> sections=new java.util.ArrayList<>();
            for(ArMeasure.Point[] p:trenchSections){
                boolean valid=true;for(ArMeasure.Point point:p)if(!containsPoint(m,point)){valid=false;break;}
                if(!valid){sections.clear();break;}
                double dx=p[1].x-p[0].x,dz=p[1].z-p[0].z,n=Math.hypot(dx,dz);
                if(n<0.01){sections.clear();break;}
                double scale=m.scale(),top=n*scale;
                double a=((p[2].x-p[0].x)*dx+(p[2].z-p[0].z)*dz)/n*scale;
                double b=((p[3].x-p[0].x)*dx+(p[3].z-p[0].z)*dz)/n*scale;
                double[] x={0,top,b,a},y={p[0].y,p[1].y,p[3].y,p[2].y};
                double selectedArea=ArTrenchMath.area(x,y);
                double source=0;
                try{
                    String key=p[0].id+"_"+p[1].id+"_"+p[2].id+"_"+p[3].id;
                    org.json.JSONObject correction=draftStore.loadSectionCorrection(key);
                    if(correction!=null){
                        double corrected=correction.optDouble("estimatedArea",Double.NaN);
                        if(Double.compare(correction.optDouble("scale",Double.NaN),scale)==0&&Double.isFinite(corrected)&&corrected>0&&"MANUELL".equals(correction.optString("source"))&&"LEVEL_SOLE_LINEAR_SIDES".equals(correction.optString("areaModel"))){
                            selectedArea=corrected;source=1;
                        }else source=2;
                    }
                }catch(Exception e){source=2;}
                if(!Double.isFinite(selectedArea)||selectedArea<=0||source==2){sections.clear();break;}
                sections.add(new double[]{(p[0].x+p[1].x)/2,(p[0].z+p[1].z)/2,selectedArea,source});
            }
            StringBuilder report=new StringBuilder("Querschnitte in Erfassungsreihenfolge:\n\n");
            double total=0,length=0;
            for(int i=0;i<sections.size();i++){
                double[] current=sections.get(i);
                report.append(String.format(Locale.GERMANY,"Q%d: %.3f m² · %s\n",i+1,current[2],current[3]==1?"Manuell":current[3]==2?"AR – Korrektur erneut prüfen":"AR"));
                if(i>0){
                    double[] previous=sections.get(i-1);
                    double distance=Math.hypot(current[0]-previous[0],current[1]-previous[1])*m.scale();
                    double volume=ArTrenchMath.volume(distance,current[2],previous[2]);
                    length+=distance;total+=volume;
                    report.append(String.format(Locale.GERMANY,"  Q%d–Q%d: %.3f m | %.3f m³\n",i,i+1,distance,volume));
                }
            }
            if(sections.size()!=trenchSections.size())report.append("\nQuerschnitte oder manuelle Korrekturen prüfen – keine Volumenberechnung.");
            else if(sections.size()<2||!Double.isFinite(total)||length<=0)report.append("\nMindestens zwei getrennte gültige Querschnitte erforderlich.");
            else report.append(String.format(Locale.GERMANY,"\nLänge: %.3f m\nAushub (Schätzung): %.3f m³",length,total));
            report.append("\n\nGerade Abstände zwischen Querschnittsmitten; Reihenfolge entlang der Trasse prüfen. Keine Abrechnungsfreigabe. Querschnitte werden projektbezogen gespeichert.");
            String message=report.toString();
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                new android.app.AlertDialog.Builder(this).setTitle("Aushubvolumen (Beta)").setMessage(message)
                    .setNeutralButton("Querschnitte leeren",(d,w)->surface.queueEvent(()->{if(draftStore.saveSections("[]"))trenchSections.clear();else runOnUiThread(()->Toast.makeText(this,"Speichern fehlgeschlagen.",Toast.LENGTH_LONG).show());}))
                    .setPositiveButton("Schließen",null).show();
            });
        });
    }
    private void startPlannedProfileRoute(){
        if(draftBlocked||pointDecisionPending)return;
        setArWorkMode(false);
        activeUtilityId=null;pendingFitting=null;coverTarget=null;stakeTarget=null;
        showCableLayer=true;showPipeLayer=true;
        Toast.makeText(this,"Profiltrasse aktiv – Punkte setzen. Alle Profilleitungen folgen der Trasse.",Toast.LENGTH_LONG).show();
    }
    private void utilityDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(m.isInterrupted())return;
            java.util.List<ArMeasure.UtilityLine> lines=m.utilities();
            String[] labels=new String[lines.size()+1];labels[0]="Neue Leitung";
            for(int i=0;i<lines.size();i++){ArMeasure.UtilityLine line=lines.get(i);labels[i+1]=String.format(Locale.GERMANY,"%s · %.2f m · %d Punkte%s",line.name,line.spatialLength(m.scale()),line.vertices.size(),line.id.equals(activeUtilityId)?" · aktiv":"");}
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                new android.app.AlertDialog.Builder(this).setTitle("AR-Leitungsaufmaß")
                    .setItems(labels,(d,w)->{if(w==0)chooseUtilityCatalog();else selectUtility(lines.get(w-1));})
                    .setNeutralButton(profileUtilities.isEmpty()?"Trassenmodus":"Profiltrasse verlegen",(d,w)->startPlannedProfileRoute()).setNegativeButton("Schließen",null).show();
            });
        });
    }
    private void chooseUtilityCatalog(){
        new android.app.AlertDialog.Builder(this).setTitle("Leitungstyp").setItems(new String[]{"Rohr","Kabel"},(d,w)->{
            String kind=w==0?"Rohr":"Kabel";
            java.util.ArrayList<String> labels=new java.util.ArrayList<>(),keys=new java.util.ArrayList<>();
            if(w==0)for(PipeCatalog.Entry e:PipeCatalog.entries()){labels.add(e.label());keys.add(e.key());}
            else for(CableCatalog.Entry e:CableCatalog.selectableEntries()){labels.add(e.label());keys.add(e.key());}
            new android.app.AlertDialog.Builder(this).setTitle(kind+" auswählen").setItems(labels.toArray(new String[0]),(a,index)->{
                if(!active||draftBlocked)return;
                surface.queueEvent(()->{
                    ArMeasure m=controller.measurement();if(m.isInterrupted()||draftBlocked)return;
                    activeUtilityId=m.createUtility(kind,keys.get(index),labels.get(index));
                    saveDraftIfChanged(m);
                    runOnUiThread(()->Toast.makeText(this,"Leitung aktiv – sichtbare Leitungsoberfläche anvisieren und Punkt setzen. Keine bestätigte Achslage.",Toast.LENGTH_LONG).show());
                });
            }).setNegativeButton("Abbrechen",null).show();
        }).setNegativeButton("Abbrechen",null).show();
    }
    private volatile boolean snapUtilityToRoute=true;
    private final java.util.concurrent.ConcurrentHashMap<String,Double> utilityOffsets=new java.util.concurrent.ConcurrentHashMap<>();
    private void chooseUtilityOffset(ArMeasure.UtilityLine line){
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.format(Locale.GERMANY,"%.3f",utilityOffsets.getOrDefault(line.id,0.0)));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Seitlicher Versatz (m)")
            .setMessage("0 = Trassenachse. Minus = links, Plus = rechts in Richtung der Trassenpunkte.")
            .setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            try{
                double offset=Double.parseDouble(input.getText().toString().trim().replace(',','.'));
                if(!Double.isFinite(offset)||Math.abs(offset)>50)throw new IllegalArgumentException();
                utilityOffsets.put(line.id,offset);snapUtilityToRoute=true;activeUtilityId=line.id;pendingFitting=null;dialog.dismiss();
            }catch(IllegalArgumentException ex){input.setError("Gültigen Versatz eingeben");}
        }));dialog.show();
    }
    // Snap only horizontally and only inside the measured corridor; retain observed elevation.
    private boolean captureUtilityAlongRoute(Frame frame,ArMeasure m,String id,float x,float y){
        if(!snapUtilityToRoute||m.points().size()<2)return controller.captureUtility(frame,x,y,id);
        if(m.isInterrupted())return false;
        ArMeasure.Point hit=controller.stableUtilityPoint(frame,x,y);
        if(hit==null)return false;
        java.util.List<ArMeasure.Point> route=m.points();
        double best=Double.POSITIVE_INFINITY,bx=hit.x,bz=hit.z;
        int targetSegment=-1; double targetT=0;
        for(int i=1;i<route.size();i++){
            ArMeasure.Point a=route.get(i-1),b=route.get(i);
            double dx=b.x-a.x,dz=b.z-a.z,n=dx*dx+dz*dz;
            if(n<1e-10)continue;
            double t=((hit.x-a.x)*dx+(hit.z-a.z)*dz)/n;
            // Include the corridor end caps and bends in the nearest-point test.
            t=Math.max(0,Math.min(1,t));
            double px=a.x+t*dx,pz=a.z+t*dz,dist=Math.hypot(hit.x-px,hit.z-pz)*m.scale();
            double corridor=i-1<segmentWidths.size()?segmentWidths.get(i-1):routeWidth;
            double offset=utilityOffsets.getOrDefault(id,0.0);
            double radius=0;
            for(ArMeasure.UtilityLine line:m.utilities())if(line.id.equals(id)){
                double diameter=utilityDiameterMetres(line);
                if(Double.isFinite(diameter)&&diameter>0)radius=diameter/2;
                break;
            }
            if(Double.isFinite(corridor)&&dist<=corridor/2&&Math.abs(offset)+radius<=corridor/2+1e-8&&dist<best){
                best=dist;targetSegment=i;targetT=t;
                double shift=offset/m.scale(),len=Math.sqrt(n);
                bx=px-dz/len*shift;bz=pz+dx/len*shift;
            }
        }
        if(!Double.isFinite(best)){
            runOnUiThread(()->Toast.makeText(this,"Punkt außerhalb der Trasse – freie Verlegung wählen oder innerhalb der Trasse anvisieren.",Toast.LENGTH_SHORT).show());
            return false;
        }
        ArMeasure.Point endpoint=new ArMeasure.Point(bx,hit.y,bz);
        ArMeasure.UtilityLine selected=null;
        for(ArMeasure.UtilityLine line:m.utilities())if(line.id.equals(id)){selected=line;break;}
        if(selected==null||selected.vertices.isEmpty())return m.appendUtilityPoint(id,endpoint);
        ArMeasure.Point previous=selected.vertices.get(selected.vertices.size()-1);
        double shift=utilityOffsets.getOrDefault(id,0.0)/m.scale();
        double nearest=Double.POSITIVE_INFINITY,previousT=0;
        int previousSegment=-1;
        double[] stations=new double[route.size()];
        for(int i=1;i<route.size();i++){
            ArMeasure.Point a=route.get(i-1),b=route.get(i);
            double dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
            stations[i]=stations[i-1]+len;
            if(len<1e-8)continue;
            double ax=a.x-dz/len*shift,az=a.z+dx/len*shift;
            double t=Math.max(0,Math.min(1,((previous.x-ax)*dx+(previous.z-az)*dz)/(len*len)));
            double dist=Math.hypot(previous.x-ax-t*dx,previous.z-az-t*dz);
            if(dist<nearest){nearest=dist;previousSegment=i;previousT=t;}
        }
        if(previousSegment<0||nearest*m.scale()>0.02)return false;
        double from=stations[previousSegment-1]+previousT*(stations[previousSegment]-stations[previousSegment-1]);
        double to=stations[targetSegment-1]+targetT*(stations[targetSegment]-stations[targetSegment-1]);
        java.util.List<ArMeasure.Point> additions=new java.util.ArrayList<>();
        if(Math.abs(to-from)>1e-8){
            int direction=to>from?1:-1;
            double radius=utilityDiameterMetres(selected)/2;
            if(!Double.isFinite(radius))radius=0;
            for(int i=Math.min(previousSegment,targetSegment);i<=Math.max(previousSegment,targetSegment);i++){
                double corridor=i-1<segmentWidths.size()?segmentWidths.get(i-1):routeWidth;
                if(!Double.isFinite(corridor)||Math.abs(shift*m.scale())+radius>corridor/2+1e-8)return false;
            }
            for(int k=direction>0?1:route.size()-2;k>0&&k<route.size()-1;k+=direction){
                if(stations[k]<=Math.min(from,to)+1e-8||stations[k]>=Math.max(from,to)-1e-8)continue;
                ArMeasure.Point a=route.get(k-1),p=route.get(k),b=route.get(k+1);
                double l1=a.horizontalTo(p),l2=p.horizontalTo(b);
                if(l1<1e-8||l2<1e-8)continue;
                double n1x=-(p.z-a.z)/l1,n1z=(p.x-a.x)/l1;
                double n2x=-(b.z-p.z)/l2,n2z=(b.x-p.x)/l2;
                double den=1+n1x*n2x+n1z*n2z;
                if(den<0.25&&Math.abs(shift)>1e-8)return false;
                double mx=Math.abs(shift)<1e-8?0:shift*(n1x+n2x)/den;
                double mz=Math.abs(shift)<1e-8?0:shift*(n1z+n2z)/den;
                double f=(stations[k]-from)/(to-from);
                additions.add(new ArMeasure.Point(p.x+mx,previous.y+f*(hit.y-previous.y),p.z+mz));
            }
        }
        additions.add(endpoint);
        return m.appendUtilityPath(id,additions);
    }
    private void selectUtility(ArMeasure.UtilityLine line){
        new android.app.AlertDialog.Builder(this).setTitle(line.name)
            .setItems(new String[]{"Weiter messen","Formstück / Verbindung setzen","Verbindungen anzeigen","Leitung löschen","Leitungsachse schätzen","Verlegeart wählen"},(d,w)->{
                if(w==5){new android.app.AlertDialog.Builder(this).setTitle("Verlegeart").setItems(new String[]{"Innerhalb der Trasse (Achse)","Innerhalb der Trasse (Versatz)","Freie Verlegung"},(choice,index)->{if(index==1){chooseUtilityOffset(line);return;}snapUtilityToRoute=index==0;if(index==0)utilityOffsets.put(line.id,0.0);activeUtilityId=line.id;pendingFitting=null;}).setNegativeButton("Abbrechen",null).show();return;}
                if(w==4){showEstimatedPipeAxis(line);return;}
                if(w==1){chooseFitting(line);return;}
                if(w==2){showUtilityFittings(line);return;}
                if(w==0){pendingFitting=null;activeUtilityId=line.id;return;}
                new android.app.AlertDialog.Builder(this).setTitle("Leitung löschen?").setMessage("Die Trasse bleibt unverändert.").setNegativeButton("Abbrechen",null)
                    .setPositiveButton("Löschen",(a,b)->surface.queueEvent(()->{
                        if(!draftBlocked&&controller.measurement().removeUtility(line.id)&&line.id.equals(activeUtilityId))activeUtilityId=null;
                    })).show();
            }).setNegativeButton("Schließen",null).show();
    }
    private volatile int effectiveArQuality=2;
    private int requestedArQuality(){
        return Math.max(0,Math.min(3,getSharedPreferences("app_settings",MODE_PRIVATE).getInt("ar_quality",2)));
    }
    private int arQuality(){return effectiveArQuality;}

    private static double utilityDiameterMetres(ArMeasure.UtilityLine line){
        if("Rohr".equals(line.kind)){
            for(PipeCatalog.Entry entry:PipeCatalog.entries())if(entry.key().equals(line.catalogKey))return entry.diameterMetres();
        }else{
            for(CableCatalog.Entry entry:CableCatalog.entries())if(entry.key().equals(line.catalogKey)&&entry.hasCatalogDiameter())return entry.outerDiameterMm/1000.0;
        }
        return Double.NaN;
    }
    private void showEstimatedPipeAxis(ArMeasure.UtilityLine line){
        final double diameter=utilityDiameterMetres(line);
        if(!Double.isFinite(diameter)||diameter<=0){Toast.makeText(this,"Kein bestätigter Außendurchmesser vorhanden.",Toast.LENGTH_LONG).show();return;}
        new android.app.AlertDialog.Builder(this).setTitle("Leitungsachse schätzen")
            .setMessage("Nur bestätigen, wenn alle Punkte am oberen Leitungsscheitel gemessen wurden. Ergebnis ist eine Näherung, keine bestätigte Achslage.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Scheitel bestätigen",(d,w)->{
                try{
                    java.util.List<ArMeasure.Point> axis=line.estimatedAxisFromCrown(diameter);
                    confirmedAxisLine=line;
                    new android.app.AlertDialog.Builder(this).setTitle("Vorläufige Leitungsachse")
                        .setMessage(String.format(Locale.GERMANY,"Außendurchmesser: %.0f mm\\nVertikaler Versatz: %.1f mm\\nAchspunkte: %d\\nAR-Vorschau aktiv; Messpunkte bleiben unverändert.",diameter*1000,diameter*500,axis.size()))
                        .setNeutralButton("Achse ausblenden",(a,b)->{confirmedAxisLine=null;axisProjected=new float[0];}).setPositiveButton("Schließen",null).show();
                }catch(IllegalArgumentException|IllegalStateException ex){Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();}
            }).show();
    }
    private void chooseFitting(ArMeasure.UtilityLine line){
        if(!active||draftBlocked)return;
        java.util.ArrayList<String> keys=new java.util.ArrayList<>(),labels=new java.util.ArrayList<>();
        if("Rohr".equals(line.kind)){
            for(MontageCatalog.Fitting f:MontageCatalog.Fitting.values()){keys.add("fitting:"+f.name());labels.add(f.label);}
            for(String type:new String[]{"Schweißverbindung","Steckverbindung","Flanschverbindung"}){keys.add("connection:"+type);labels.add(type);}
        }else{
            try{
                String group=null;
                for(CableCatalog.Entry e:CableCatalog.entries())if(e.key().equals(line.catalogKey)){group=e.group;break;}
                if(group==null){Toast.makeText(this,"Kabelgruppe nicht gefunden.",Toast.LENGTH_SHORT).show();return;}
                for(CableConnectionCatalog.Entry e:new CableConnectionCatalog(this).search(group,"",false)){keys.add(e.id);labels.add(e.name);}
            }catch(Exception e){Toast.makeText(this,"Verbindungskatalog nicht lesbar.",Toast.LENGTH_LONG).show();return;}
        }
        if(labels.isEmpty()){Toast.makeText(this,"Keine Katalogelemente vorhanden.",Toast.LENGTH_SHORT).show();return;}
        new android.app.AlertDialog.Builder(this).setTitle("Formstück / Verbindung")
            .setItems(labels.toArray(new String[0]),(d,w)->{
                if(!active||draftBlocked)return;
                chooseFittingPosition(line,keys.get(w),labels.get(w));
            }).setNegativeButton("Abbrechen",null).show();
    }
    private void chooseFittingPosition(ArMeasure.UtilityLine line,String key,String label){
        new android.app.AlertDialog.Builder(this).setTitle(label+" – Position")
            .setItems(new String[]{"Sichtbar – AR messen","Verdeckt – Abstand entlang Leitung","Verdeckt – Oberfläche und Tiefe","Verdeckt – Leitungsskizze","Verdeckt – Bestandsplan (Station)"},(d,w)->{
                if(!active||draftBlocked)return;
                if(w==0){activeUtilityId=line.id;pendingFitting=new PendingFitting(line.id,key,label);Toast.makeText(this,"Sichtbare Verbindung anvisieren und Punkt setzen.",Toast.LENGTH_LONG).show();}
                else if(w==1)stationFittingDialog(line,key,label);
                else if(w==2)surfaceFittingDialog(line,key,label);
                else if(w==3)sketchFittingDialog(line,key,label);
                else planFittingDialog(line,key,label);
            }).setNegativeButton("Abbrechen",null).show();
    }
    private void sketchFittingDialog(ArMeasure.UtilityLine line,String key,String label){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted()||!m.utilities().contains(line))return;
            double scale=m.scale();
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                if(line.vertices.size()<2){Toast.makeText(this,"Zuerst Leitung messen.",Toast.LENGTH_SHORT).show();return;}
                final double[] fraction={Double.NaN};final int[] segment={-1};
                View sketch=new View(this){
                    final android.graphics.Paint paint=new android.graphics.Paint(3);
                    float[] coords(){
                        double minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,minZ=minX,maxZ=maxX;
                        for(ArMeasure.Point p:line.vertices){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);}
                        double span=Math.max(maxX-minX,maxZ-minZ);
                        float[] out=new float[line.vertices.size()*2];
                        double f=Math.max(1,Math.min(getWidth(),getHeight())-60)/Math.max(span,0.001);
                        for(int i=0;i<line.vertices.size();i++){ArMeasure.Point p=line.vertices.get(i);out[2*i]=(float)(getWidth()/2.0+(p.x-(minX+maxX)/2)*f);out[2*i+1]=(float)(getHeight()/2.0+(p.z-(minZ+maxZ)/2)*f);}
                        return out;
                    }
                    @Override protected void onDraw(android.graphics.Canvas c){
                        c.drawColor(0xff080b0c);float[] p=coords();paint.setColor(0xff32d8ca);paint.setStrokeWidth(3);
                        for(int i=2;i<p.length;i+=2)c.drawLine(p[i-2],p[i-1],p[i],p[i+1],paint);
                        for(int i=0;i<p.length;i+=2)c.drawCircle(p[i],p[i+1],4,paint);
                        if(segment[0]>=0){int i=segment[0]*2;float x=(float)(p[i]+(p[i+2]-p[i])*fraction[0]),y=(float)(p[i+1]+(p[i+3]-p[i+1])*fraction[0]);paint.setColor(0xff929292);c.drawRect(x-9,y-9,x+9,y+9,paint);}
                    }
                    @Override public boolean onTouchEvent(android.view.MotionEvent e){
                        if(e.getAction()!=android.view.MotionEvent.ACTION_DOWN&&e.getAction()!=android.view.MotionEvent.ACTION_MOVE&&e.getAction()!=android.view.MotionEvent.ACTION_UP)return true;
                        float[] p=coords();double best=Double.POSITIVE_INFINITY;
                        for(int i=0;i+3<p.length;i+=2){double dx=p[i+2]-p[i],dy=p[i+3]-p[i+1],n=dx*dx+dy*dy;if(n<1e-8)continue;double f=Math.max(0,Math.min(1,((e.getX()-p[i])*dx+(e.getY()-p[i+1])*dy)/n));double d=Math.hypot(e.getX()-p[i]-f*dx,e.getY()-p[i+1]-f*dy);if(d<best){best=d;segment[0]=i/2;fraction[0]=f;}}
                        invalidate();return true;
                    }
                };
                LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.addView(sketch,new LinearLayout.LayoutParams(-1,(int)(260*getResources().getDisplayMetrics().density)));
                new android.app.AlertDialog.Builder(this).setTitle("Leitungsskizze – "+label).setMessage("Position auf der gemessenen Linie antippen. Höhe wird aus der Linie abgeleitet; Lage bleibt vermutet.").setView(form).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",(d,w)->{
                    if(segment[0]<0)return;
                    ArMeasure.Point a=line.vertices.get(segment[0]),b=line.vertices.get(segment[0]+1);double f=fraction[0];
                    saveDerivedFitting(line,key,label,scale,new ArMeasure.Point(a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f,a.z+(b.z-a.z)*f),ArMeasure.LocationQuality.VERMUTET,"Manuelle Position in AR-Leitungsskizze");
                }).show();
            });
        });
    }
    private void planFittingDialog(ArMeasure.UtilityLine line,String key,String label){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted()||!m.utilities().contains(line))return;double scale=m.scale();
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                LinearLayout form=new LinearLayout(this);form.setOrientation(1);
                EditText station=new EditText(this);station.setInputType(8194);station.setHint("3D-Abstand ab Leitungsanfang (m)");form.addView(station);
                EditText source=new EditText(this);source.setHint("Planbezeichnung / Blatt / Datum");form.addView(source);
                android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Bestandsplan – "+label).setMessage("Bekannten Abstand manuell aus dem Plan übertragen. Kein automatischer Planimport.").setView(form).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
                dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    if(source.getText().toString().trim().isEmpty()){source.setError("Quelle erforderlich");return;}
                    try{double distance=Double.parseDouble(station.getText().toString().replace(',','.'));ArMeasure.Point p=line.atStation(distance,scale);dialog.dismiss();saveDerivedFitting(line,key,label,scale,p,ArMeasure.LocationQuality.ABGELEITET,"Bestandsplan: "+source.getText().toString().trim()+"; 3D-Abstand "+distance+" m");}
                    catch(IllegalArgumentException ex){station.setError("Gültigen Abstand innerhalb der Leitung eingeben");}
                }));dialog.show();
            });
        });
    }
    private void saveDerivedFitting(ArMeasure.UtilityLine line,String key,String label,double scale,ArMeasure.Point p,ArMeasure.LocationQuality quality,String source){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted()||m.scale()!=scale||!m.utilities().contains(line))return;
            m.addFitting(line.id,key,label,quality,p,source);saveDraftIfChanged(m);
            runOnUiThread(()->Toast.makeText(this,draftSaveFailed?"Speichern fehlgeschlagen.":"Verbindung gespeichert.",Toast.LENGTH_SHORT).show());
        });
    }
    private void surfaceFittingDialog(ArMeasure.UtilityLine line,String key,String label){
        EditText input=new EditText(this);input.setInputType(8194);input.setHint("Tiefe in m");
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Verdeckte Verbindung – "+label)
            .setMessage("Geschätzte vertikale Tiefe bis zur Verbindung eingeben. Danach Geländeoberfläche direkt darüber anvisieren. Keine Ortung unter der Erde.")
            .setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Weiter",null).create();
        dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            double depth;
            try{depth=Double.parseDouble(input.getText().toString().trim().replace(',','.'));if(!Double.isFinite(depth)||depth<=0)throw new IllegalArgumentException();}
            catch(IllegalArgumentException ex){input.setError("Positive Tiefe eingeben");return;}
            if(!active||draftBlocked){dialog.dismiss();return;}
            activeUtilityId=line.id;pendingFitting=new PendingFitting(line.id,key,label,depth);dialog.dismiss();
            Toast.makeText(this,"Geländeoberfläche anvisieren und Punkt setzen.",Toast.LENGTH_LONG).show();
        }));dialog.show();
    }
    private void stationFittingDialog(ArMeasure.UtilityLine line,String key,String label){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(draftBlocked||m.isInterrupted()||!m.utilities().contains(line))return;
            double scale=m.scale(),length=line.spatialLength(scale);
            runOnUiThread(()->{
                if(!active||draftBlocked||isFinishing())return;
                if(length<=0){Toast.makeText(this,"Zuerst mindestens zwei Leitungspunkte messen.",Toast.LENGTH_SHORT).show();return;}
                EditText input=new EditText(this);input.setInputType(8194);input.setHint("Abstand in m");
                android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Verdeckte Verbindung – "+label)
                    .setMessage(String.format(Locale.GERMANY,"Abstand ab erstem Leitungspunkt entlang der gemessenen 3D-Linie: 0 bis %.3f m. Lage wird abgeleitet, nicht unterirdisch gemessen.",length))
                    .setView(input).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
                dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    double station;ArMeasure.Point position;
                    try{station=Double.parseDouble(input.getText().toString().trim().replace(',','.'));position=line.atStation(station,scale);}
                    catch(IllegalArgumentException ex){input.setError("Gültigen Abstand innerhalb der Leitung eingeben");return;}
                    dialog.dismiss();
                    surface.queueEvent(()->{
                        ArMeasure current=controller.measurement();
                        if(draftBlocked||current.isInterrupted()||current.scale()!=scale||!current.utilities().contains(line)){runOnUiThread(()->Toast.makeText(this,"Leitung geändert – erneut auswählen.",Toast.LENGTH_LONG).show());return;}
                        current.addFitting(line.id,key,label,ArMeasure.LocationQuality.ABGELEITET,position,String.format(Locale.GERMANY,"Station ab Leitungsanfang: %.3f m (3D)",station));
                        saveDraftIfChanged(current);
                        runOnUiThread(()->Toast.makeText(this,draftSaveFailed?"Speichern fehlgeschlagen.":"Verdeckte Verbindung gespeichert.",Toast.LENGTH_SHORT).show());
                    });
                }));dialog.show();
            });
        });
    }
    private void showUtilityFittings(ArMeasure.UtilityLine line){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            java.util.ArrayList<ArMeasure.UtilityFitting> rows=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            for(ArMeasure.UtilityFitting f:controller.measurement().fittings())if(f.lineId.equals(line.id)){rows.add(f);labels.add(f.label+" · "+f.quality.name());}
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this).setTitle("Verbindungen · "+line.name).setNegativeButton("Schließen",null);
                if(rows.isEmpty())dialog.setMessage("Noch keine Verbindungen vorhanden.");
                else dialog.setItems(labels.toArray(new String[0]),(d,w)->{
                    ArMeasure.UtilityFitting f=rows.get(w);
                    new android.app.AlertDialog.Builder(this).setTitle(f.label)
                        .setMessage(f.quality.name()+"\\nQuelle: "+f.source+"\\nAR-Position, Genauigkeit ungeprüft.".replace("\\n","\n"))
                        .setNegativeButton("Schließen",null).setPositiveButton("Löschen",(a,b)->new android.app.AlertDialog.Builder(this).setTitle("Verbindung löschen?").setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(x,y)->surface.queueEvent(()->{if(!draftBlocked)controller.measurement().removeFitting(f.id);})).show()).show();
                });
                dialog.show();
            });
        });
    }
    private void correctSavedTrenchSections(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point[]> rows=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            for(ArMeasure.Point[] p:trenchSections){
                boolean valid=true;for(ArMeasure.Point pt:p)if(!containsPoint(m,pt))valid=false;
                if(!valid)continue;
                rows.add(p.clone());labels.add("Querschnitt "+(labels.size()+1));
            }
            final double scale=m.scale();
            runOnUiThread(()->{
                if(!active||draftBlocked||isFinishing())return;
                if(rows.isEmpty()){Toast.makeText(this,"Zuerst Querschnitt speichern.",Toast.LENGTH_SHORT).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle("Manuelle Korrektur")
                    .setItems(labels.toArray(new String[0]),(d,w)->editTrenchCorrection(rows.get(w),scale))
                    .setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void editTrenchCorrection(ArMeasure.Point[] p,double scale){
        double dx=p[1].x-p[0].x,dz=p[1].z-p[0].z,n=Math.hypot(dx,dz);
        if(n<=0)return;
        double a=((p[2].x-p[0].x)*dx+(p[2].z-p[0].z)*dz)/n*scale;
        double b=((p[3].x-p[0].x)*dx+(p[3].z-p[0].z)*dz)/n*scale;
        double left=p[0].y-p[2].y,right=p[1].y-p[3].y;
        double[] raw={b-a,left,right,Math.toDegrees(Math.atan2(left,a)),Math.toDegrees(Math.atan2(right,n*scale-b))};
        String key=p[0].id+"_"+p[1].id+"_"+p[2].id+"_"+p[3].id;
        String[] keys={"width","leftDepth","rightDepth","leftSlope","rightSlope"};
        String[] names={"Sohlbreite (m)","Tiefe links (m)","Tiefe rechts (m)","Böschungswinkel links (°)","Böschungswinkel rechts (°)"};
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        EditText[] fields=new EditText[5];
        org.json.JSONObject saved=null;try{saved=draftStore.loadSectionCorrection(key);}catch(Exception ex){Toast.makeText(this,"Korrektur nicht lesbar.",Toast.LENGTH_SHORT).show();return;}
        if(saved!=null&&Double.compare(saved.optDouble("scale",Double.NaN),scale)!=0){
            Toast.makeText(this,"Maßstab geändert. Gespeicherte manuelle Werte bleiben erhalten – vor erneutem Speichern prüfen.",Toast.LENGTH_LONG).show();
        }
        for(int i=0;i<5;i++){
            TextView label=new TextView(this);label.setText(names[i]+" · AR: "+String.format(Locale.GERMANY,"%.3f",raw[i]));form.addView(label);
            fields[i]=new EditText(this);fields[i].setInputType(8194);
            fields[i].setText(String.format(Locale.GERMANY,"%.3f",saved==null?raw[i]:saved.optDouble(keys[i],raw[i])));form.addView(fields[i]);
        }
        TextView calculated=new TextView(this);form.addView(calculated);
        Runnable recalculate=()->{
            try{
                double[] v=new double[5];
                for(int i=0;i<5;i++){v[i]=Double.parseDouble(fields[i].getText().toString().trim().replace(',','.'));if(!Double.isFinite(v[i])||v[i]<=0||(i>=3&&v[i]>90))throw new IllegalArgumentException();}
                if(v[0]<0.1||v[0]>6||(v[1]+v[2])/2<0.1||(v[1]+v[2])/2>8)throw new IllegalArgumentException();
                double runLeft=v[1]/Math.tan(Math.toRadians(v[3])),runRight=v[2]/Math.tan(Math.toRadians(v[4]));
                double top=v[0]+runLeft+runRight;
                double area=v[0]*(v[1]+v[2])/2+(runLeft*v[1]+runRight*v[2])/2;
                if(!Double.isFinite(top)||!Double.isFinite(area))throw new IllegalArgumentException();
                calculated.setText(String.format(Locale.GERMANY,"Berechnete obere Breite: %.3f m\\nMittlere Tiefe: %.3f m\\nQuerschnitt (vereinfachtes Modell): %.3f m²\\nAnnahme: waagerechte Sohle, gerade Böschungen.",top,(v[1]+v[2])/2,area));
            }catch(Exception ex){calculated.setText("Berechnung: gültige Maße und Winkel eingeben.");}
        };
        android.text.TextWatcher watcher=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){recalculate.run();}
            public void afterTextChanged(android.text.Editable e){}
        };
        for(EditText field:fields)field.addTextChangedListener(watcher);
        recalculate.run();
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(form);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("AR-Werte manuell korrigieren").setView(scroll)
            .setMessage("Nur Korrekturentwurf. Originalmessung bleibt unverändert.")
            .setNegativeButton("Abbrechen",null).setNeutralButton("Originalwerte",null).setPositiveButton("Speichern",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(-3).setOnClickListener(button->{
                new android.app.AlertDialog.Builder(this).setTitle("Originalwerte wiederherstellen?")
                    .setMessage("Die gespeicherte manuelle Korrektur dieses AR-Querschnitts wird entfernt. Bereits gespeicherte Regelprofile bleiben unverändert.")
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Wiederherstellen",(confirm,which)->{
                        if(!draftStore.removeSectionCorrection(key)){
                            Toast.makeText(this,"Korrektur konnte nicht entfernt werden.",Toast.LENGTH_LONG).show();return;
                        }
                        dialog.dismiss();
                        Toast.makeText(this,"AR-Originalwerte wiederhergestellt.",Toast.LENGTH_SHORT).show();
                    }).show();
            });
            dialog.getButton(-1).setOnClickListener(button->{
                try{
                    org.json.JSONObject correction=new org.json.JSONObject();org.json.JSONObject original=new org.json.JSONObject();
                    for(int i=0;i<5;i++){
                        double value=Double.parseDouble(fields[i].getText().toString().trim().replace(',','.'));
                        if(!Double.isFinite(value)||value<=0||(i>=3&&value>90)){fields[i].setError("Ungültiger Wert");return;}
                        correction.put(keys[i],value);original.put(keys[i],raw[i]);
                    }
                    double width=correction.getDouble("width"),dl=correction.getDouble("leftDepth"),dr=correction.getDouble("rightDepth");
                    if(width<0.1||width>6||(dl+dr)/2<0.1||(dl+dr)/2>8){
                        Toast.makeText(this,"Sohlbreite 0,10–6 m; mittlere Tiefe 0,10–8 m.",Toast.LENGTH_LONG).show();return;
                    }
                    double rl=dl/Math.tan(Math.toRadians(correction.getDouble("leftSlope"))),rr=dr/Math.tan(Math.toRadians(correction.getDouble("rightSlope")));
                    double upper=width+rl+rr,area=width*(dl+dr)/2+(rl*dl+rr*dr)/2;
                    if(!Double.isFinite(upper)||!Double.isFinite(area))throw new IllegalArgumentException();
                    correction.put("upperWidth",upper).put("meanDepth",(dl+dr)/2).put("estimatedArea",area).put("areaModel","LEVEL_SOLE_LINEAR_SIDES");
                    correction.put("original",original).put("scale",scale).put("source","MANUELL");
                    if(!draftStore.saveSectionCorrection(key,correction)){Toast.makeText(this,"Speichern fehlgeschlagen.",Toast.LENGTH_LONG).show();return;}
                    dialog.dismiss();Toast.makeText(this,"Korrekturentwurf gespeichert.",Toast.LENGTH_SHORT).show();
                }catch(Exception ex){Toast.makeText(this,"Gültige Zahlen eingeben.",Toast.LENGTH_SHORT).show();}
            });
        });dialog.show();
    }
    private void showTrenchModeMenu(){
        arMenu("Grabenprofil",new String[]{"Geführte Kameramessung","Vorhandene Punkte auswählen","Manuelle Korrektur","Messmodus beenden"},()->startGuidedTrench(),()->trenchDialog(),()->correctSavedTrenchSections(),()->cancelGuidedTrench());
    }
    private void trenchDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> pts=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            String[] prefixes={"P","H","O","R"};
            for(ArMeasure.PointType type:ArMeasure.PointType.values()){
                java.util.List<ArMeasure.Point> list=pointList(m,type);
                for(int i=0;i<list.size();i++){pts.add(list.get(i));labels.add(m.name(list.get(i),prefixes[type.ordinal()]+(i+1)));}
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                if(pts.size()<4){Toast.makeText(this,"Vier Punkte im selben Grabenquerschnitt messen.",Toast.LENGTH_LONG).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle("Grabenquerschnitt erfassen")
                    .setItems(new String[]{"Vier Punkte auswählen","Letzte vier Hilfspunkte verwenden"},(dialog,which)->{
                        if(which==0){chooseTrenchPoint(pts,labels,new java.util.ArrayList<Integer>());return;}
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(current.isInterrupted()||draftBlocked)return;
                            java.util.List<ArMeasure.Point> helpers=current.helpers();
                            if(helpers.size()<4){runOnUiThread(()->Toast.makeText(this,"Mindestens vier Hilfspunkte erforderlich.",Toast.LENGTH_LONG).show());return;}
                            java.util.ArrayList<Integer> selected=new java.util.ArrayList<>();
                            for(int i=helpers.size()-4;i<helpers.size();i++){
                                int index=pts.indexOf(helpers.get(i));if(index<0)return;selected.add(index);
                            }
                            runOnUiThread(()->{
                                if(!active||isFinishing()||draftBlocked)return;
                                new android.app.AlertDialog.Builder(this).setTitle("Punktreihenfolge bestätigen")
                                    .setMessage("Geländekante links: "+labels.get(selected.get(0))+"\nGeländekante rechts: "+labels.get(selected.get(1))+"\nGrabensohle links: "+labels.get(selected.get(2))+"\nGrabensohle rechts: "+labels.get(selected.get(3)))
                                    .setNegativeButton("Abbrechen",null).setPositiveButton("Berechnen",(d,w)->chooseTrenchPoint(pts,labels,selected)).show();
                            });
                        });
                    }).setNeutralButton("Manuelle Korrektur",(d,w)->correctSavedTrenchSections()).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void chooseTrenchPoint(java.util.List<ArMeasure.Point> pts,java.util.List<String> labels,java.util.ArrayList<Integer> selected){
        if(!active||draftBlocked||isFinishing())return;
        String[] steps={"Geländekante links","Geländekante rechts","Grabensohle links","Grabensohle rechts"};
        if(selected.size()==4){
            surface.queueEvent(()->{
                ArMeasure m=controller.measurement();
                if(m.isInterrupted()||draftBlocked)return;
                ArMeasure.Point[] p=new ArMeasure.Point[4];
                for(int i=0;i<4;i++){p[i]=pts.get(selected.get(i));if(!containsPoint(m,p[i]))return;}
                double top=p[0].horizontalTo(p[1])*m.scale(),bottom=p[2].horizontalTo(p[3])*m.scale();
                double left=p[2].elevationTo(p[0]),right=p[3].elevationTo(p[1]);
                double dx=p[1].x-p[0].x,dz=p[1].z-p[0].z,n=Math.hypot(dx,dz);
                String report;
                if(top<0.01||bottom<0.01||left<=0||right<=0||n<=0)report="Ungültiger Querschnitt. Kanten und Sohle prüfen.";
                else{
                    double a=((p[2].x-p[0].x)*dx+(p[2].z-p[0].z)*dz)/n*m.scale();
                    double b=((p[3].x-p[0].x)*dx+(p[3].z-p[0].z)*dz)/n*m.scale();
                    double off1=Math.abs((p[2].x-p[0].x)*dz-(p[2].z-p[0].z)*dx)/n*m.scale();
                    double off2=Math.abs((p[3].x-p[0].x)*dz-(p[3].z-p[0].z)*dx)/n*m.scale();
                    if(b<=a||Math.max(off1,off2)>0.15||a<0||b>top||Math.max(p[2].y,p[3].y)>=Math.min(p[0].y,p[1].y))report="Punkte liegen nicht im gleichen Querschnitt oder Seiten sind vertauscht. Erneut messen.";
                    else{
                        double[] x={0,top,b,a},y={p[0].y,p[1].y,p[3].y,p[2].y};
                        double area=0;for(int i=0;i<4;i++){int j=(i+1)%4;area+=x[i]*(y[j]-y[0])-x[j]*(y[i]-y[0]);}area=Math.abs(area)/2;
                        report=String.format(Locale.GERMANY,"Breite oben: %.3f m\nSohlbreite: %.3f m\nTiefe links: %.3f m\nTiefe rechts: %.3f m\nMittlere Tiefe: %.3f m\nSohlhöhenunterschied: %.3f m\nBöschungswinkel links: %.1f°\nBöschungswinkel rechts: %.1f°\nQuerschnitt: %.3f m²\n\nAR-Schätzung – Böschungswinkel zur Horizontalen, keine Standsicherheitsbewertung. Querschnitt vor Ort prüfen. Keine automatische Übernahme in Regelprofil.",top,b-a,left,right,(left+right)/2,Math.abs(p[2].elevationTo(p[3])),Math.toDegrees(Math.atan2(left,a)),Math.toDegrees(Math.atan2(right,top-b)),area);
                    }
                }
                final String message=report;
                final boolean valid=report.startsWith("Breite oben:");
                runOnUiThread(()->{if(active&&!isFinishing()&&!draftBlocked){
                    android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this).setTitle("Grabenvermessung (Beta)").setMessage(message).setNegativeButton("Schließen",null);
                    if(valid)dialog.setPositiveButton("Querschnitt hinzufügen",(d,w)->surface.queueEvent(()->{
                        ArMeasure current=controller.measurement();if(draftBlocked||current.isInterrupted())return;
                        for(ArMeasure.Point point:p)if(!containsPoint(current,point))return;
                        for(ArMeasure.Point[] existing:trenchSections)if(java.util.Arrays.equals(existing,p))return;
                        saveDraftIfChanged(current);if(draftSaveFailed)return;
                        trenchSections.add(p.clone());boolean stored=persistTrenchSections();if(!stored)trenchSections.remove(trenchSections.size()-1);
                        runOnUiThread(()->Toast.makeText(this,stored?"Querschnitt gespeichert.":"Speichern fehlgeschlagen.",Toast.LENGTH_SHORT).show());
                    }));dialog.show();
                }});
            });return;
        }
        java.util.ArrayList<Integer> indices=new java.util.ArrayList<>();
        java.util.ArrayList<String> options=new java.util.ArrayList<>();
        for(int i=0;i<pts.size();i++)if(!selected.contains(i)){indices.add(i);options.add(labels.get(i));}
        android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this).setTitle(steps[selected.size()])
            .setItems(options.toArray(new String[0]),(d,w)->{selected.add(indices.get(w));chooseTrenchPoint(pts,labels,selected);})
            .setNegativeButton("Abbrechen",null);
        if(!selected.isEmpty())dialog.setNeutralButton("Zurück",(d,w)->{selected.remove(selected.size()-1);chooseTrenchPoint(pts,labels,selected);});
        dialog.show();
    }
    private void refreshAreaActions(){
        boolean capturing=areaMode&&!controller.measurement().areaClosed&&!draftBlocked;
        if(areaFinishButton!=null)areaFinishButton.setVisibility(capturing?View.VISIBLE:View.GONE);
        if(takeMeasurementButton!=null)takeMeasurementButton.setVisibility(capturing?View.GONE:View.VISIBLE);
    }
    private void finishAreaPreview(){
        if(!active||!areaMode||controller.measurement().areaClosed||draftBlocked||pointDecisionPending)return;
        final long generation=areaModeGeneration;
        surface.queueEvent(()->{try{
            if(generation!=areaModeGeneration||!areaMode||controller.measurement().areaClosed||draftBlocked||controller.measurement().isInterrupted()||pointDecisionPending)return;
            double[] values=ArArea.compute(controller.measurement().areaCorners,controller.measurement().scale());
            controller.measurement().areaClosed=true;areaCapture=false;areaMode=false;areaRedo.clear();
            saveDraftIfChanged(controller.measurement());
            runOnUiThread(()->{
                if(generation!=areaModeGeneration||!active||draftBlocked)return;
                setArWorkMode(false);
                refreshAreaActions();
                if(modePicker!=null)modePicker.setText("Trasse messen ▾");
                if(captureLabel!=null)captureLabel.setText(captureAtSole?"Sohlpunkt setzen":"GOK-Punkt setzen");
                if(markerOverlay!=null)markerOverlay.invalidate();
                showAreaDepthPreview(values[0],values[1]);
            });
        }catch(IllegalArgumentException ex){runOnUiThread(()->Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show());}});
    }
    private void showAreaDepthPreview(double area,double perimeter){
        if(!active||isFinishing()||draftBlocked)return;
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dpAr(20),dpAr(12),dpAr(20),dpAr(12));
        TextView summary=new TextView(this);
        summary.setText(String.format(Locale.GERMANY,"Grundfläche: %.3f m² · Umfang: %.3f m",area,perimeter));
        panel.addView(summary);
        LinearLayout layers=new LinearLayout(this);layers.setOrientation(LinearLayout.VERTICAL);panel.addView(layers);
        java.util.ArrayList<EditText> depths=new java.util.ArrayList<>();
        java.util.ArrayList<android.widget.Spinner> materials=new java.util.ArrayList<>();
        Runnable addLayer=()->{
            android.widget.Spinner material=new android.widget.Spinner(this);
            String[] choices={"Material auswählen","Mutterboden","Verfüllboden","Sand","Sandbettung","Kies","Schotter","Frostschutzschicht","Schottertragschicht","Pflaster","Asphalt","Beton"};
            android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);material.setAdapter(adapter);layers.addView(material);materials.add(material);
            EditText depth=new EditText(this);depth.setHint("Schichtdicke (m)");depth.setInputType(8194);depth.setSingleLine(true);layers.addView(depth);depths.add(depth);
        };
        addLayer.run();
        Button add=arButton("+ Schicht","Weitere Schicht hinzufügen",addLayer,false);panel.addView(add);
        TextView result=new TextView(this);panel.addView(result);
        Button calculate=arButton("Volumen berechnen","Schichtvolumen berechnen",()->{
            double total=0;StringBuilder report=new StringBuilder();
            for(int i=0;i<depths.size();i++){
                double depth;
                try{depth=Double.parseDouble(depths.get(i).getText().toString().trim().replace(',','.'));}catch(NumberFormatException ex){depths.get(i).setError("Schichtdicke eingeben");return;}
                if(!Double.isFinite(depth)||depth<=0||!Double.isFinite(area*depth)){depths.get(i).setError("Ungültige Schichtdicke");return;}
                String material=materials.get(i).getSelectedItemPosition()==0?"":materials.get(i).getSelectedItem().toString();
                if(material.isEmpty()){Toast.makeText(this,"Material auswählen.",Toast.LENGTH_SHORT).show();return;}
                total+=area*depth;report.append(String.format(Locale.GERMANY,"%s: %.3f m³\n",material,area*depth));
            }
            result.setText(report.toString()+String.format(Locale.GERMANY,"Gesamt: %.3f m³\nVorschau – noch nicht gespeichert.",total));
        },true);panel.addView(calculate);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        new android.app.AlertDialog.Builder(this).setTitle("Fläche geschlossen").setView(scroll).setNeutralButton("Eckpunkte bearbeiten",(d,w)->resumeAreaEditing()).setPositiveButton("Fertig",null).show();
    }
    private void resumeAreaEditing(){
        if(!active||draftBlocked||pointDecisionPending)return;
        setArWorkMode(false);
        final long generation=areaModeGeneration;
        surface.queueEvent(()->{if(generation!=areaModeGeneration||!active||draftBlocked)return;
            controller.measurement().areaClosed=false;areaMode=true;showAreaLayer=true;
            if(controller.measurement().hasObservations())saveDraftIfChanged(controller.measurement());runOnUiThread(()->{
            if(generation!=areaModeGeneration||!areaMode||!active||draftBlocked)return;
            updateWorkTab(tiefbauTab,false);updateWorkTab(leitungenTab,false);updateWorkTab(objekteTab,false);updateWorkTab(flaechenTab,true);
            refreshReferenceModeButtons();refreshAreaActions();
            Toast.makeText(this,"Fläche: Eckpunkte mit + erfassen",Toast.LENGTH_SHORT).show();
        });});
    }
    private void startAreaCapture(){
        if(!active||pointDecisionPending)return;
        if(draftBlocked){Toast.makeText(this,"Zuerst die gespeicherte Position wiederherstellen.",Toast.LENGTH_LONG).show();return;}
        if(controller.measurement().areaClosed){
            surface.queueEvent(()->{try{
                double[] values=ArArea.compute(controller.measurement().areaCorners,controller.measurement().scale());
                runOnUiThread(()->showAreaDepthPreview(values[0],values[1]));
            }catch(IllegalArgumentException ex){runOnUiThread(()->Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show());}});
            return;
        }
        resumeAreaEditing();
    }
    private void areaDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> pts=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            String[] prefixes={"P","H","O","R"};
            for(ArMeasure.PointType type:ArMeasure.PointType.values()){
                java.util.List<ArMeasure.Point> list=pointList(m,type);
                for(int i=0;i<list.size();i++){pts.add(list.get(i));labels.add(m.name(list.get(i),prefixes[type.ordinal()]+(i+1)));}
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                if(pts.size()<3){Toast.makeText(this,"Mindestens drei Eckpunkte erforderlich.",Toast.LENGTH_SHORT).show();return;}
                chooseAreaCorner(pts,labels,new java.util.ArrayList<Integer>());
            });
        });
    }
    private void chooseAreaCorner(java.util.List<ArMeasure.Point> pts,java.util.List<String> labels,java.util.ArrayList<Integer> selected){
        if(!active||draftBlocked||isFinishing())return;
        java.util.ArrayList<Integer> indices=new java.util.ArrayList<>();
        java.util.ArrayList<String> options=new java.util.ArrayList<>();
        for(int i=0;i<pts.size();i++)if(!selected.contains(i)){indices.add(i);options.add(labels.get(i));}
        android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this)
            .setTitle("Fläche – Eckpunkt "+(selected.size()+1))
            .setItems(options.toArray(new String[0]),(d,w)->{selected.add(indices.get(w));chooseAreaCorner(pts,labels,selected);})
            .setNegativeButton("Abbrechen",null);
        if(!selected.isEmpty())dialog.setNeutralButton("Letzten zurück",(d,w)->{selected.remove(selected.size()-1);chooseAreaCorner(pts,labels,selected);});
        if(selected.size()>=3)dialog.setPositiveButton("Fläche schließen",(d,w)->surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted()||draftBlocked)return;
            java.util.ArrayList<ArMeasure.Point> polygon=new java.util.ArrayList<>();
            for(int index:selected){ArMeasure.Point p=pts.get(index);if(!containsPoint(m,p))return;polygon.add(p);}
            try{
                double[] result=ArArea.compute(polygon,m.scale());
                String report=String.format(Locale.GERMANY,"Eckpunkte: %d\nGrundfläche: %.3f m²\nUmfang: %.3f m\n\nHorizontale Projektion, keine geneigte Oberfläche. AR-Schätzung – Genauigkeit ungeprüft.",polygon.size(),result[0],result[1]);
                runOnUiThread(()->{if(active&&!isFinishing()&&!draftBlocked)new android.app.AlertDialog.Builder(this).setTitle("Flächenmessung (Beta)").setMessage(report).setPositiveButton("Schließen",null).show();});
            }catch(IllegalArgumentException ex){runOnUiThread(()->{if(active) new android.app.AlertDialog.Builder(this).setMessage(ex.getMessage()).setPositiveButton("Eckpunkte prüfen",(a,b)->chooseAreaCorner(pts,labels,selected)).show();});}
        }));
        dialog.show();
    }
    private void heightDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> pts=new java.util.ArrayList<>();
            java.util.ArrayList<String> names=new java.util.ArrayList<>();
            String[] prefixes={"P","H","O","R"};
            for(ArMeasure.PointType type:ArMeasure.PointType.values()){
                java.util.List<ArMeasure.Point> list=pointList(m,type);
                for(int i=0;i<list.size();i++){pts.add(list.get(i));names.add(m.name(list.get(i),prefixes[type.ordinal()]+(i+1)));}
            }
            runOnUiThread(()->{
                if(!active||isFinishing()||draftBlocked)return;
                if(pts.size()<2){Toast.makeText(this,"Mindestens zwei Messpunkte erforderlich.",Toast.LENGTH_SHORT).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle("Höhenbezug auswählen (z. B. Geländeoberkante)")
                    .setItems(names.toArray(new String[0]),(d,start)->surface.queueEvent(()->{
                        ArMeasure current=controller.measurement();
                        ArMeasure.Point base=pts.get(start);
                        if(current.isInterrupted()||draftBlocked||!containsPoint(current,base))return;
                        StringBuilder report=new StringBuilder("Bezug: "+names.get(start)+" = 0,000 m\n\n");
                        for(int i=0;i<pts.size();i++){
                            ArMeasure.Point p=pts.get(i);
                            if(i==start||!containsPoint(current,p))continue;
                            double delta=base.elevationTo(p),horizontal=base.horizontalTo(p)*current.scale();
                            report.append(String.format(Locale.GERMANY,"%s: %+.3f m\n",names.get(i),delta));
                            if(delta<0)report.append(String.format(Locale.GERMANY,"Tiefe unter Bezug: %.3f m\n",-delta));
                            if(horizontal>0.01)report.append(String.format(Locale.GERMANY,"Horizontal: %.3f m | Neigung: %+.2f %%\n",horizontal,100*delta/horizontal));
                            report.append("\n");
                        }
                        report.append("Relative AR-Höhen, keine amtlichen Höhen. Tiefe nur bei passendem Oberflächenbezug; Genauigkeit ungeprüft.");
                        String result=report.toString();
                        runOnUiThread(()->{if(active&&!isFinishing()&&!draftBlocked)new android.app.AlertDialog.Builder(this).setTitle("Höhenmessung (Beta)").setMessage(result).setPositiveButton("Schließen",null).show();});
                    })).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void controlDialog(){
        if(!active||draftBlocked)return;
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            if(m.isInterrupted())return;
            java.util.ArrayList<ArMeasure.Point> points=new java.util.ArrayList<>();
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            String[] prefixes={"P","H","O","R"};
            for(ArMeasure.PointType type:ArMeasure.PointType.values()){
                java.util.List<ArMeasure.Point> list=pointList(m,type);
                for(int i=0;i<list.size();i++){ArMeasure.Point p=list.get(i);points.add(p);labels.add(m.name(p,prefixes[type.ordinal()]+(i+1)));}
            }
            runOnUiThread(()->{
                if(!active||isFinishing())return;
                if(points.size()<2){new android.app.AlertDialog.Builder(this).setTitle("Kontrollmessung").setMessage("Mindestens zwei Messpunkte erforderlich.").setNeutralButton("Verlauf",(d,w)->showControlHistory()).setPositiveButton("Schließen",null).show();return;}
                new android.app.AlertDialog.Builder(this).setTitle("Kontrollmessung – Startpunkt")
                    .setItems(labels.toArray(new String[0]),(d,start)->{
                        String[] targets=labels.toArray(new String[0]);
                        new android.app.AlertDialog.Builder(this).setTitle("Kontrollmessung – Zielpunkt")
                            .setItems(targets,(a,end)->{
                                if(start==end){Toast.makeText(this,"Zwei verschiedene Punkte wählen.",Toast.LENGTH_SHORT).show();return;}
                                ArMeasure.Point p=points.get(start),q=points.get(end);
                                double measured=p.horizontalTo(q);
                                if(measured<=0){Toast.makeText(this,"Horizontaler Abstand fehlt.",Toast.LENGTH_SHORT).show();return;}
                                controlValueDialog(p,q,labels.get(start),labels.get(end),measured);
                            }).setNegativeButton("Abbrechen",null).show();
                    }).setNeutralButton("Korrektur entfernen",(d,w)->surface.queueEvent(()->{ArMeasure current=controller.measurement();if(!current.isInterrupted()&&!draftBlocked)current.clearControl();})).setPositiveButton("Verlauf",(d,w)->showControlHistory())
                    .setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private void showControlHistory(){
        try{
            org.json.JSONArray rows=draftStore.loadControlHistory();
            StringBuilder report=new StringBuilder();
            java.text.DateFormat format=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT,Locale.GERMANY);
            for(int i=rows.length()-1;i>=0;i--){
                org.json.JSONObject row=rows.getJSONObject(i);
                report.append(String.format(Locale.GERMANY,"%s\nAR: %.3f m · Kontrollmaß: %.3f m\nFaktor: %.5f\n\n",format.format(new java.util.Date(row.getLong("time"))),row.getDouble("measured"),row.getDouble("reference"),row.getDouble("factor")));
            }
            new android.app.AlertDialog.Builder(this).setTitle("Kontrollmessungen – Verlauf").setMessage(report.length()==0?"Noch keine bestätigten Kontrollmessungen.":report.toString()).setPositiveButton("Schließen",null).show();
        }catch(Exception e){Toast.makeText(this,"Verlauf nicht lesbar.",Toast.LENGTH_LONG).show();}
    }
    private BleMeasure controlBle;
    private void controlValueDialog(ArMeasure.Point p,ArMeasure.Point q,String start,String end,double measured){
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("Horizontales Kontrollmaß in m");form.addView(input);
        Button laser=new Button(this);laser.setText("Bluetooth-Laser (Test)");form.addView(laser);
        laser.setOnClickListener(v->{
            String[] permissions=android.os.Build.VERSION.SDK_INT>=31?new String[]{android.Manifest.permission.BLUETOOTH_SCAN,android.Manifest.permission.BLUETOOTH_CONNECT}:new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION};
            for(String permission:permissions)if(checkSelfPermission(permission)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                Toast.makeText(this,"Bluetooth-Berechtigung zuerst in den App-Einstellungen erteilen.",Toast.LENGTH_LONG).show();return;
            }
            if(controlBle!=null)controlBle.close();
            controlBle=new BleMeasure(this,value->input.setText(java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.',',')));
            controlBle.show();
        });
        new android.app.AlertDialog.Builder(this).setTitle("Kontrollmaß – "+start+" / "+end)
            .setMessage(String.format(Locale.GERMANY,"AR-Rohlänge horizontal: %.3f m. Maßband oder Laser nur horizontal verwenden.",measured))
            .setView(form).setPositiveButton("Vergleichen",(d,w)->{
                try{
                    double reference=Double.parseDouble(input.getText().toString().replace(',','.'));
                    double factor=ArMeasure.controlScale(measured,reference);
                    if(Math.min(measured,reference)<2.0){Toast.makeText(this,"Kontrollstrecke mindestens 2 m; empfohlen 5–10 m.",Toast.LENGTH_LONG).show();return;}
                    if(Math.abs(factor-1)>0.100000001){Toast.makeText(this,"Abweichung über 10 % – globale Korrektur gesperrt. Messung wiederholen.",Toast.LENGTH_LONG).show();return;}
                    final String warning=Math.abs(factor-1)>0.03?"\nWarnung: Abweichung über 3 %. Kontrollmaß erneut prüfen.":"";
                    new android.app.AlertDialog.Builder(this).setTitle("Kontrollmessung prüfen")
                        .setMessage(String.format(Locale.GERMANY,"AR: %.3f m\\nKontrollmaß: %.3f m\\nAbweichung: %+.3f m (%+.2f %%)\\nFaktor: %.5f\\nKorrektur betrifft alle horizontalen AR-Maße. Höhen bleiben unverändert.",measured,reference,reference-measured,(factor-1)*100,factor).replace("\\n","\n")+warning)
                        .setPositiveButton("Korrektur übernehmen",(a,b)->surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(!draftBlocked&&!current.isInterrupted()&&containsPoint(current,p)&&containsPoint(current,q)){
                                if(draftStore.appendControlHistory(current,measured,reference,p.id,q.id))current.setControl(measured,reference);
                                else runOnUiThread(()->Toast.makeText(this,"Kontrollmessung konnte nicht gespeichert werden.",Toast.LENGTH_LONG).show());
                            }
                        })).setNegativeButton("Schließen",null).show();
                }catch(IllegalArgumentException ex){Toast.makeText(this,"Ungültiges Kontrollmaß.",Toast.LENGTH_LONG).show();}
            }).setNegativeButton("Abbrechen",null).show();
    }
    private boolean containsStakePoint(ArMeasure m,ArMeasure.Point p){
        if(containsPoint(m,p))return true;
        for(ArMeasure.UtilityLine line:m.utilities())if(line.vertices.contains(p))return true;
        for(ArMeasure.UtilityFitting fitting:m.fittings())if(fitting.position==p)return true;
        return false;
    }
    private boolean containsPoint(ArMeasure m,ArMeasure.Point p){
        return m.points().contains(p)||m.helpers().contains(p)||m.objects().contains(p)||m.references().contains(p);
    }
    private void chooseRoutePosition(ArMeasure.PointType from,ArMeasure.Point point){
        surface.queueEvent(()->{
            ArMeasure m=controller.measurement();
            java.util.List<ArMeasure.Point> route=m.points();
            String[] labels=new String[route.size()+1];
            for(int i=0;i<labels.length;i++) labels[i]=route.isEmpty()?"Erster Trassenpunkt":i==0?"Vor P1":i==route.size()?"Nach P"+i:"Zwischen P"+i+" und P"+(i+1);
            runOnUiThread(()->{
                if(!active||isFinishing())return;
                new android.app.AlertDialog.Builder(this).setTitle("Position in der Trasse")
                    .setItems(labels,(d,pos)->{
                        if(!active)return;
                        surface.queueEvent(()->{
                            ArMeasure current=controller.measurement();
                            if(!current.points().equals(route))return;
                            int index=pointList(current,from).indexOf(point);
                            if(index>=0){
                                int count=current.points().size();
                                int split=pos-1;
                                boolean interior=pos>0&&pos<count;
                                if(interior&&(split>=segmentWidths.size()||split>=segmentDepths.size()))return;
                                double w=interior?segmentWidths.get(split):routeWidth;
                                double h=interior?segmentDepths.get(split):routeDepth;
                                current.convertPoint(from,index,ArMeasure.PointType.TRASSENPUNKT,pos);
                                if(current.points().size()==count+1&&count>0){
                                    int section=Math.min(pos,count-1);
                                    segmentWidths.add(section,w);
                                    segmentDepths.add(section,h);
                                    current.routeWidths.clear();current.routeWidths.addAll(segmentWidths);
                                    current.routeDepths.clear();current.routeDepths.addAll(segmentDepths);
                                    saveDraftIfChanged(current);
                                }
                            }
                        });
                    }).setNegativeButton("Abbrechen",null).show();
            });
        });
    }
    private java.util.List<ArMeasure.Point> pointList(ArMeasure m,ArMeasure.PointType type){
        switch(type){case HILFSPUNKT:return m.helpers();case OBJEKTPUNKT:return m.objects();case REFERENZPUNKT:return m.references();default:return m.points();}
    }
    private void addButton(LinearLayout row,String label,Runnable action) {
        Button b=arButton(label,label,action,false);b.setTextSize(11);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setCompoundDrawables(null,new android.graphics.drawable.Drawable(){
            final android.graphics.Paint p=new android.graphics.Paint(3);
            @Override public void draw(android.graphics.Canvas c){
                c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
                p.setColor(b.getCurrentTextColor());p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(1.6f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                switch(label){
                    case "Aufmaß":c.drawRect(2,7,22,17,p);for(int x=6;x<22;x+=4)c.drawLine(x,7,x,11,p);break;
                    case "Leitungen":c.drawRect(3,8,21,16,p);c.drawLine(7,5,7,19,p);c.drawLine(17,5,17,19,p);break;
                    case "Referenz":c.drawCircle(12,10,5,p);c.drawLine(12,2,12,5,p);c.drawLine(12,15,12,22,p);c.drawLine(4,10,7,10,p);c.drawLine(17,10,20,10,p);break;
                    case "Bestand":{android.graphics.Path q=new android.graphics.Path();q.moveTo(2,8);q.lineTo(12,3);q.lineTo(22,8);q.lineTo(12,13);q.close();c.drawPath(q,p);for(int y=5;y<=10;y+=5){c.drawLine(2,8+y,12,13+y,p);c.drawLine(12,13+y,22,8+y,p);}break;}
                    default:p.setStyle(android.graphics.Paint.Style.FILL);for(int x=5;x<=19;x+=7)c.drawCircle(x,12,1.8f,p);
                }c.restore();
            }
            @Override public void setAlpha(int a){p.setAlpha(a);}
            @Override public void setColorFilter(android.graphics.ColorFilter f){p.setColorFilter(f);}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        },null,null);
        b.getCompoundDrawables()[1].setBounds(0,0,dpAr(23),dpAr(23));b.setCompoundDrawablePadding(dpAr(2));b.setPadding(dpAr(2),dpAr(4),dpAr(2),dpAr(4));
        arTabs.add(b);
        row.addView(b,new LinearLayout.LayoutParams(0,dpAr(55),1));
    }
    @Override protected void onResume() {
        super.onResume();
        if(isFinishing()||surface==null)return;
        if (!ArSessionController.hasCameraPermission(this)) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},7); return;
        }
        startSession();
    }
    private boolean recoveryPlanShown;
    private void offerRecoveryPlan(){
        runOnUiThread(()->{
            if(!active||isFinishing()||recoveryPlanShown||!draftBlocked||manualRecoveryActive()||savedForRegistration==null)return;
            recoveryPlanShown=true;
            showSavedRouteRecovery();
        });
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
            controller.open(this,getSharedPreferences("app_settings",MODE_PRIVATE).getBoolean("ar_eis_experimental",false),requestedCpuResolution()); controller.resume();
            rotation=getWindowManager().getDefaultDisplay().getRotation();
            boolean showPlan=false;
            if(draftBlocked&&!recoveryPlanShown&&savedForRegistration!=null){
                try{showPlan=cloudEnabled()?draftStore.loadCloudReference()==null:!new LocalReferenceStore(this,visualMapKey()).exists();}
                catch(org.json.JSONException e){showPlan=true;}
            }
            active=true; surface.onResume();
            if(controller.measurement().areaClosed){areaMode=false;areaCapture=false;}
            refreshAreaActions();
            refreshReferenceModeButtons();
            if(showPlan){recoveryPlanShown=true;showSavedRouteRecovery();}
        } catch(Exception e) { status.setText("AR nicht verfügbar: "+e.getClass().getSimpleName()); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==7 && results.length>0 && results[0]==0) startSession();
        else if(code==7) status.setText("Kamerazugriff erforderlich");
    }
    private android.content.SharedPreferences arVisibility;
    @Override protected void onPause() {
        stopArAiSpeech();
        arAiResourceHandler.removeCallbacks(arAiRecoveryWatch);
        aiProjectionTime=0;
        if(arVisibility!=null)arVisibility.edit().putBoolean("depth",showDepth).putBoolean("utilities",showExistingUtilities).putBoolean("pipes",showPipeLayer).putBoolean("cables",showCableLayer).putBoolean("areas",showAreaLayer).apply();
        if(controlBle!=null){controlBle.close();controlBle=null;}
        if(active) {
            active=false;
            aimFeedbackReady=false;
            surface.onPause();
            flushLearningHistory();
            anchorRecheckProjected=new float[0];
            cancelOriginalMapCheck();cancelVisualMonitor();trackingRisk.reset();monitorNext=0;
            visualPerformance.spatial.resetSequence();
            recoveryPhotoPriority.clear();
            FeldaufmassApplication.collectSpatial(visualPerformance.spatial);nextSpatialDiagnosticFlush=0;
            visualLocalCoverage=null;visualCoverageAssessedAt=-1;visualHistoricalRecoveryPriority=0;visualCoverageReport="Spatial AI · Lokale Abdeckung: noch keine Prüfung";
            aimFeedback.reset();
            invalidateVisualSearch();
            // The GL thread is paused. Transfer any remaining valid batch to
            // the serial worker; no full map write is performed in onPause.
            // An unfinished first map can survive a temporary backgrounding
            // of this activity, but never a new workspace or changed frame.
            pausedCaptureTransform=null;pausedCaptureGeneration=-1;pausedCaptureDeadline=0;
            if(visualCaptureWorker!=null){
                if(!isFinishing()&&!isChangingConfigurations()&&!draftBlocked&&visualCaptureTracking
                        &&visualSavedLandmarks==0&&!pointDecisionPending&&alignmentOrigin==null){
                    pausedCaptureTransform=controller.localReferenceCaptureTransform();
                    if(pausedCaptureTransform!=null)pausedCaptureGeneration=registrationGeneration+1;
                }
                visualCaptureWorker.pause(!draftBlocked,pausedCaptureTransform!=null);
            }
            visualPerformance.spatial.resetSequence();
            visualStability.reset();
            pausedAnchorRecovery.reset();
            visualSurfaceFallback=false;visualCaptureTracking=false;visualCaptureGeneration=-1;visualRenderFps=30;arAiFpsSampleAt=0;visualPowerNext=0;frameLoadDiagnostics.resetSequence();observedThermal=-1;observedSaver=false;
            visualReportUntil=0;visualNextAttempt=0;visualCaptureNext=0;visualSlowCaptureUntil=0;visualSamplePosition=null;visualQualityCell=null;visualQualityPosition=null;visualGeneration=-1;visualSavedLandmarks=-1;visualSavedQuality="unzureichend";visualChainWarning="";

            // A paused activity must never persist an unconfirmed alignment preview.
            if(alignmentOrigin!=null)controller.setRouteCorrection(alignmentBase);
            alignmentOrigin=null;
            alignmentPivot=null;
            alignmentHeld=false;
            alignmentRelease=false;
            alignmentCancel=false;
            ArMeasure current=controller.measurement();
            if(!draftBlocked&&!pointDecisionPending&&current.hasObservations())saveDraftIfChanged(current);
            if(cloudProbePending)controller.cancelCloudProbe();
            controller.cancelCloudResolve();
            controller.cancelCloudHost();
            resetCloudRestoreBudget();cloudRestoreAttempted=false;
            nextCloudRestoreAttempt=0;
            controller.pause();
        }
        // Invalidate queued requests from the previous foreground session.
        areaModeGeneration++;
        capture=undo=reset=accept=helperCapture=referenceCapture=referenceMode=false;
        widthStep=0;widthFirst=null;constructionCaptureStep=0;
        diameterTarget=null;diameterFirst=null;rectangleSecond=null;
        rectangleMeasurement=false;objectDepthMeasurement=false;depthMeasurementDimensions=null;
        guidedTrenchStep=-1;guidedTrenchPoints.clear();coverTarget=null;
        registrationSamples.clear();registrationSampleReference=null;registrationSampleLast=0;
        registrationGeneration++;requestedReference=null;registrationPending=false;
        markerRegistration=false;registrationRefs.clear();registrationHits.clear();
        // A pending registration dialog belongs to the previous foreground generation.
        if(draftBlocked)registrationMessage=cloudEnabled()?"Trasse gespeichert – Trasse wiederfinden antippen":"Trasse gespeichert – automatische Positionssuche";
        cloudSavePending=false;nextCloudHostAttempt=0;cloudProbePending=false;cloudProbeScanning=false;
        pendingFitting=null;areaCapture=false;
        // Permit the recovery chooser to reopen if a previous dialog was interrupted.
        recoveryPlanShown=false;
        super.onPause();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        rotation=getWindowManager().getDefaultDisplay().getRotation();
    }
    @Override protected void onDestroy() {
        stopArAiSpeech();
        arAiResourceHandler.removeCallbacks(arAiRecoveryWatch);
        cancelOriginalMapCheck();
        if(visualSearch!=null){visualSearch.close();visualSearch=null;}
        if(visualMonitor!=null){visualMonitor.close();visualMonitor=null;}
        if(visualCaptureWorker!=null){visualCaptureWorker.close();visualCaptureWorker=null;}
        if(controller!=null){
            ArMeasure current=controller.measurement();
            if((isFinishing()||isChangingConfigurations())&&!draftBlocked&&!draftSaveFailed&&!pointDecisionPending&&current.hasObservations()&&!current.isInterrupted()&&sessionProject!=null&&draftStore.exists()){
                try{saveDraftIfChanged(current); if(!draftSaveFailed&&current.draft().toString().equals(lastSavedDraft))park(sessionProject,controller,getIntent().getExtras()==null?new android.os.Bundle():new android.os.Bundle(getIntent().getExtras()));else {android.util.Log.w("Feldaufmass","AR session not parked: draft mismatch");controller.close();}}
                catch(Exception e){controller.close();}
            }else controller.close();
        }
        super.onDestroy();
    }
    private final class Renderer implements GLSurfaceView.Renderer {
        private final ArProfileTube tubes=new ArProfileTube();
        private final ArCameraBackground background=new ArCameraBackground();
        private int texture,width,height;

        private final float[] view=new float[16],projection=new float[16],vp=new float[16],world=new float[4],clip=new float[4];
        private String previous="";
        public void onSurfaceCreated(GL10 gl,EGLConfig config) { texture=background.create();tubes.create(); }
        public void onSurfaceChanged(GL10 gl,int w,int h) { width=w;height=h;GLES20.glViewport(0,0,w,h); }
        private String[] labels(ArMeasure m,java.util.List<ArMeasure.Point> points,String prefix){
            String[] out=new String[points.size()];
            for(int i=0;i<out.length;i++)out[i]=m.name(points.get(i),prefix+(i+1));
            return out;
        }
        private void updateWidthReticle(Frame frame,ArMeasure m){
            widthReticle=new float[0];cutReticle=new float[0];
            if(draftBlocked||!controller.spatialReady()||utilityWorkMode||selectedObjectKind!=null||activeUtilityId!=null||constructionCaptureStep>0||guidedTrenchStep>=0||widthStep>0||diameterTarget!=null||pendingFitting!=null||coverTarget!=null||stakeTarget!=null||!Double.isFinite(routeWidth)||routeWidth<=0)return;
            ArMeasure.Point live=controller.previewHit(frame,width/2f,height/2f);
            if(live==null)return;
            ArMeasure.Point center=controller.projectPoint(live);
            java.util.List<ArMeasure.Point> route=m.points();
            double dx=0,dz=0;
            if(!route.isEmpty()){
                ArMeasure.Point last=route.get(route.size()-1);dx=center.x-last.x;dz=center.z-last.z;
            }
            if(Math.hypot(dx,dz)<.05){
                if(route.size()>1){
                    ArMeasure.Point a=route.get(route.size()-2),b=route.get(route.size()-1);dx=b.x-a.x;dz=b.z-a.z;
                }else{
                    float[] forward=frame.getCamera().getPose().rotateVector(new float[]{0,0,-1});
                    ArMeasure.Point target=controller.projectPoint(new ArMeasure.Point(live.x+forward[0],live.y+forward[1],live.z+forward[2]));
                    dx=target.x-center.x;dz=target.z-center.z;
                    if(Math.hypot(dx,dz)<.05){
                        float[] right=frame.getCamera().getPose().rotateVector(new float[]{1,0,0});
                        ArMeasure.Point side=controller.projectPoint(new ArMeasure.Point(live.x+right[0],live.y+right[1],live.z+right[2]));
                        dx=side.z-center.z;dz=-(side.x-center.x);
                    }
                }
            }
            double len=Math.hypot(dx,dz);if(len<1e-8)return;
            dx/=len;dz/=len;
            double half=routeWidth/(2*m.scale()),tick=.12/m.scale();
            java.util.List<ArMeasure.Point> marks=new java.util.ArrayList<>();
            for(int sign:new int[]{-1,1}){
                double x=center.x-sign*dz*half,z=center.z+sign*dx*half;
                marks.add(new ArMeasure.Point(x-dx*tick,center.y,z-dz*tick));
                marks.add(new ArMeasure.Point(x+dx*tick,center.y,z+dz*tick));
            }
            widthReticleLabel=String.format(Locale.GERMANY,"%.2f m",routeWidth);
            widthReticle=projectPoints(frame,m,marks,false,true,false);
            if(cutVisible()&&!captureAtSole&&(cutLeft>0||cutRight>0)){
                java.util.List<ArMeasure.Point> outer=new java.util.ArrayList<>();
                for(int sign:new int[]{-1,1}){
                    double extra=(sign<0?cutLeft:cutRight)/m.scale();
                    if(extra<=0)continue;
                    double x=center.x-sign*dz*(half+extra),z=center.z+sign*dx*(half+extra);
                    outer.add(new ArMeasure.Point(x-dx*tick,center.y,z-dz*tick));outer.add(new ArMeasure.Point(x+dx*tick,center.y,z+dz*tick));
                }
                cutReticle=projectPoints(frame,m,outer,false,true,false);
            }
        }
        private float[] project(Frame frame,ArMeasure m,java.util.List<ArMeasure.Point> points) {
            return projectPoints(frame,m,points,false);
        }
        private float[] utilityScreenWidths(Frame frame,ArMeasure m,ArMeasure.UtilityLine line){
            float[] widths=new float[line.vertices.size()];
            if(arQuality()==0)return widths;
            double diameter=utilityDiameterMetres(line);
            if(!Double.isFinite(diameter)||diameter<=0)return widths;
            float[] cameraView=new float[16],cameraProjection=new float[16],cameraSpace=new float[4];
            frame.getCamera().getViewMatrix(cameraView,0);
            frame.getCamera().getProjectionMatrix(cameraProjection,0,.05f,200f);
            for(int i=0;i<widths.length;i++){
                ArMeasure.Point p=controller.renderPoint(line.vertices.get(i));
                android.opengl.Matrix.multiplyMV(cameraSpace,0,cameraView,0,new float[]{(float)p.x,(float)p.y,(float)p.z,1},0);
                if(cameraSpace[2]<-.05f)widths[i]=(float)(diameter*Math.abs(cameraProjection[5])/(2*-cameraSpace[2]));
            }
            return widths;
        }
        private float[] projectPoints(Frame frame,ArMeasure m,java.util.List<ArMeasure.Point> points,boolean liveCoordinates) {
            return projectPoints(frame,m,points,liveCoordinates,false);
        }
        private float[] projectPoints(Frame frame,ArMeasure m,java.util.List<ArMeasure.Point> points,boolean liveCoordinates,boolean allowOutside) {
            return projectPoints(frame,m,points,liveCoordinates,allowOutside,true);
        }
        private float[] projectPoints(Frame frame,ArMeasure m,java.util.List<ArMeasure.Point> points,boolean liveCoordinates,boolean allowOutside,boolean stabilize) {
            float[] out=new float[points.size()*2];
            java.util.Arrays.fill(out,Float.NaN);
            if((liveCoordinates||controller.spatialReady())&&frame.getCamera().getTrackingState()==TrackingState.TRACKING){
                frame.getCamera().getViewMatrix(view,0);
                frame.getCamera().getProjectionMatrix(projection,0,0.05f,200f);
                android.opengl.Matrix.multiplyMM(vp,0,projection,0,view,0);
                for(int i=0;i<points.size();i++){
                    ArMeasure.Point original=points.get(i);
                    ArMeasure.Point p=liveCoordinates?original:m.references().contains(original)
                        ?(stabilize?controller.renderReferencePoint(original):controller.referenceCameraPoint(original))
                        :(stabilize?controller.renderPoint(original):controller.cameraPoint(original));
                    world[0]=(float)p.x;world[1]=(float)p.y;world[2]=(float)p.z;world[3]=1;
                    android.opengl.Matrix.multiplyMV(clip,0,vp,0,world,0);
                    if(clip[3]>0.05f&&(allowOutside||(Math.abs(clip[0])<=clip[3]&&Math.abs(clip[1])<=clip[3]))&&Math.abs(clip[2])<=clip[3]){
                        out[i*2]=(1+clip[0]/clip[3])*0.5f;
                        out[i*2+1]=(1-clip[1]/clip[3])*0.5f;
                    }
                }
            }
            return out;
        }
        private java.util.List<float[]> clipCorridor(Frame frame,ArMeasure m,java.util.List<ArMeasure.Point> edges){
            java.util.List<float[]> result=new java.util.ArrayList<>();
            if(!controller.spatialReady()||frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return result;
            frame.getCamera().getViewMatrix(view,0);frame.getCamera().getProjectionMatrix(projection,0,.05f,200f);
            android.opengl.Matrix.multiplyMM(vp,0,projection,0,view,0);
            for(int i=0;i+3<edges.size();i+=4){
                java.util.List<float[]> poly=new java.util.ArrayList<>();
                for(int j=0;j<4;j++){ArMeasure.Point p=controller.renderPoint(edges.get(i+j));float[] q=new float[4];android.opengl.Matrix.multiplyMV(q,0,vp,0,new float[]{(float)p.x,(float)p.y,(float)p.z,1},0);poly.add(q);}
                for(int plane=0;plane<6&&!poly.isEmpty();plane++){
                    java.util.List<float[]> next=new java.util.ArrayList<>();
                    float[] a=poly.get(poly.size()-1);float da=clipDistance(a,plane);
                    for(float[] b:poly){float db=clipDistance(b,plane);
                        if((da>=0)!=(db>=0)){float t=da/(da-db);float[] q=new float[4];for(int k=0;k<4;k++)q[k]=a[k]+t*(b[k]-a[k]);next.add(q);}
                        if(db>=0)next.add(b);a=b;da=db;
                    }poly=next;
                }
                if(poly.size()<3)continue;
                float[] out=new float[poly.size()*2];boolean valid=true;
                for(int j=0;j<poly.size();j++){float[] q=poly.get(j);if(q[3]<=0){valid=false;break;}out[2*j]=(1+q[0]/q[3])*.5f;out[2*j+1]=(1-q[1]/q[3])*.5f;}
                if(valid)result.add(out);
            }return result;
        }
        private float clipDistance(float[] p,int plane){return p[3]+(plane%2==0?1:-1)*p[plane/2];}
        private long qualityWindowStart;
        private long lastOverlayRefreshNanos;
        private int qualityFrames, lastRequestedQuality=-1, slowWindows, fastWindows;
        private void updateRenderQuality(){
            int requested=requestedArQuality();
            long now=android.os.SystemClock.elapsedRealtime();
            if(requested!=lastRequestedQuality||qualityWindowStart==0||now-qualityWindowStart>5000){
                lastRequestedQuality=requested;effectiveArQuality=requested;
                qualityWindowStart=now;qualityFrames=0;slowWindows=0;fastWindows=0;
            }
            qualityFrames++;
            long elapsed=now-qualityWindowStart;
            if(elapsed<2000)return;
            double fps=qualityFrames*1000.0/elapsed;
            visualRenderFps=fps;arAiFpsSampleAt=now;visualPerformance.render(fps);
            int factors=0;
            if(observedThermal>=2)factors|=ArFrameLoadDiagnostics.HEAT;
            if(visualMemoryPressure.recentPressure(now))factors|=ArFrameLoadDiagnostics.HEAP;
            if(observedSaver)factors|=ArFrameLoadDiagnostics.SAVER;
            if(visualSearch!=null&&visualSearch.busy())factors|=ArFrameLoadDiagnostics.SEARCH;
            if(visualCaptureWorker!=null&&visualCaptureWorker.busy())factors|=ArFrameLoadDiagnostics.CAPTURE;
            if(originalMapBusy()||(visualMonitor!=null&&visualMonitor.busy()))factors|=ArFrameLoadDiagnostics.CHECK;
            frameLoadDiagnostics.observe(now,fps,factors);
            // Development-only telemetry, no camera frames, coordinates or project identifiers.
            if((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0){
                android.util.Log.i("FeldaufmassAiProbe",String.format(java.util.Locale.ROOT,
                    "fps=%.2f quality=%d blocked=%d",fps,effectiveArQuality,draftBlocked?1:0));
            }
            qualityWindowStart=now;qualityFrames=0;
            if(fps<24){
                fastWindows=0;
                if(++slowWindows>=2){effectiveArQuality=Math.max(0,effectiveArQuality-1);slowWindows=0;}
            }else if(fps>=29){
                slowWindows=0;
                if(++fastWindows>=5){effectiveArQuality=Math.min(requested,effectiveArQuality+1);fastWindows=0;}
            }else{slowWindows=0;fastWindows=0;}
        }
        private long nextDraftAutosave;
        private final java.util.ArrayList<ArMeasure.Point> footprints=new java.util.ArrayList<>(),faces=new java.util.ArrayList<>(),roundEdges=new java.util.ArrayList<>();
        private final java.util.ArrayList<String> dimensionLabels=new java.util.ArrayList<>();
        private final java.util.ArrayList<ArMeasure.Point> edges=new java.util.ArrayList<>(),routeDepthFaces=new java.util.ArrayList<>(),cutFaces=new java.util.ArrayList<>(),pavingFaces=new java.util.ArrayList<>();
        private final java.util.List<FillFace> fillFaces=new java.util.ArrayList<>();
        private double[] routeNormalX=new double[0],routeNormalZ=new double[0];
        private java.util.List<ArMeasure.Point> anchorRecheckWorld=java.util.Collections.emptyList();
        private int anchorRecheckGeneration=-1;
        private long anchorRecheckUntil;
        private void clearAnchorRecheckPreview(){anchorRecheckWorld=java.util.Collections.emptyList();anchorRecheckGeneration=-1;anchorRecheckUntil=0;anchorRecheckProjected=new float[0];}
        public void onDrawFrame(GL10 gl) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            if(!active || width<=0 || height<=0) return;
            try {
                Frame frame=controller.frame(texture,rotation,width,height);
                ArMeasure interrupted=controller.measurement();
                long recoveryNow=android.os.SystemClock.elapsedRealtime();
                visualPerformance.spatial.syncGeneration(FeldaufmassApplication.diagnosticGeneration());
                if(recoveryNow>=nextSpatialDiagnosticFlush){
                    nextSpatialDiagnosticFlush=recoveryNow+5000;
                    FeldaufmassApplication.collectSpatial(visualPerformance.spatial);
                }
                refreshVisualPower(recoveryNow);
                if(!draftBlocked&&!cloudEnabled()&&!cloudProbePending&&interrupted.hasSpatialObservations()
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING&&controller.visualBackgroundCheckAvailable()){
                    trackingRisk.observe(recoveryNow,registrationGeneration,controller.visualBackgroundAnchorIdentity(),
                        frame.getTimestamp(),frame.getCamera().getPose().getRotationQuaternion(),controller.anchorRangeWarning());
                }else trackingRisk.reset();
                boolean pausedFallbackEligible=!cloudProbePending&&!cloudEnabled()&&!draftBlocked
                        &&!pointDecisionPending&&alignmentOrigin==null
                        &&interrupted.hasSpatialObservations()&&!interrupted.isInterrupted()
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING
                        &&(controller.workspaceAnchorPaused()||controller.visualWorkspaceNeedsRecheck());
                boolean previewEligible=!cloudProbePending&&!cloudEnabled()&&!draftBlocked
                        &&!pointDecisionPending&&alignmentOrigin==null
                        &&interrupted.hasSpatialObservations()&&!interrupted.isInterrupted()
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING
                        &&controller.visualWorkspacePreviewNeeded();
                if(anchorRecheckGeneration!=registrationGeneration)clearAnchorRecheckPreview();
                if(!draftBlocked&&!previewEligible)clearAnchorRecheckPreview();
                if(previewEligible&&anchorRecheckGeneration<0){
                    java.util.ArrayList<ArMeasure.Point> previewPoints=new java.util.ArrayList<>();
                    for(ArMeasure.Point point:interrupted.points())previewPoints.add(controller.cameraPoint(point));
                    anchorRecheckWorld=previewPoints;anchorRecheckGeneration=registrationGeneration;anchorRecheckUntil=recoveryNow+15000;
                }
                if(pausedAnchorRecovery.observe(recoveryNow,pausedFallbackEligible)){
                    // Prefer recovery within the same ARCore session during the
                    // grace period. After it, use the existing verified OpenCV
                    // recovery path, but only with a durable draft and a map.
                    saveDraftIfChanged(interrupted);
                    if(!draftSaveFailed&&!visualInitFailed
                            &&new LocalReferenceStore(ArMeasureActivity.this,visualMapKey()).exists()){
                        if(visualCaptureWorker!=null)visualCaptureWorker.invalidateCapture();
                        cloudStatus=controller.visualWorkspaceNeedsRecheck()?"OpenCV · Ankerabweichung – automatische Neuregistrierung":"OpenCV · Referenzanker pausiert – automatische Positionssuche";
                        visualRecoveryTrigger=controller.visualWorkspaceNeedsRecheck()?"Ankerabweichung – OpenCV-Neuregistrierung":"Referenzanker pausiert";
                        capture=undo=accept=helperCapture=referenceCapture=false;
                        interrupted.trackingLost();
                    }
                }
                if(!draftBlocked&&interrupted.isInterrupted()&&interrupted.hasSpatialObservations()){
                    saveDraftIfChanged(interrupted);
                    if(!draftSaveFailed){
                        try{
                            ArMeasure saved=draftStore.load();
                            if(saved!=null&&saved.hasObservations()){
                                if(visualRecoveryTrigger.isEmpty())visualRecoveryTrigger="Tracking unterbrochen · "+controller.recoveryDiagnostic();
                                savedForRegistration=saved;draftBlocked=true;
                                areaCapture=false;capture=false;referenceCapture=false;helperCapture=false;
                                registrationGeneration++;
                                if(anchorRecheckGeneration==registrationGeneration-1)anchorRecheckGeneration=registrationGeneration;
                                controller.cancelCloudHost();cloudSavePending=false;
                                resetCloudRestoreBudget();cloudRestoreAttempted=false;nextCloudRestoreAttempt=0;cloudRestoreFailures=0;
                                registrationMessage="Trasse gespeichert – Position wird wiederhergestellt";
                                if(!cloudEnabled()&&!new LocalReferenceStore(ArMeasureActivity.this,visualMapKey()).exists())offerRecoveryPlan();
                            }
                        }catch(Exception e){android.util.Log.w("Feldaufmass","AR recovery draft load failed",e);}
                    }
                }
                updateCloudProbe(recoveryNow);
                if(!cloudProbePending&&draftBlocked&&savedForRegistration!=null&&cloudEnabled()&&!cloudRestoreStopped){
                    if(cloudRestoreStarted==0&&!cloudRestoreAttempted)cloudRestoreStarted=recoveryNow;
                    if(cloudRestoreStarted>0&&recoveryNow-cloudRestoreStarted>=CLOUD_RESTORE_BUDGET_MS)stopCloudRestore();
                }
                boolean captureTracking=!cloudProbePending&&!cloudEnabled()&&!draftBlocked
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING
                        &&controller.spatialReady();
                if(pausedCaptureTransform!=null){
                    if(pausedCaptureDeadline==0)pausedCaptureDeadline=recoveryNow+5000;
                    boolean abandoned=draftBlocked||registrationGeneration!=pausedCaptureGeneration
                            ||interrupted.isInterrupted()||recoveryNow>=pausedCaptureDeadline;
                    if(captureTracking||abandoned){
                        boolean retain=!abandoned&&LocalReferenceStability.sameCaptureFrame(pausedCaptureTransform,controller.localReferenceCaptureTransform());
                        if(!retain&&visualCaptureWorker!=null)visualCaptureWorker.invalidateCapture();
                        pausedCaptureTransform=null;pausedCaptureGeneration=-1;pausedCaptureDeadline=0;
                        visualCaptureGeneration=registrationGeneration;
                        visualCaptureTracking=captureTracking;
                    }else{
                        // Wait for the same session's anchor to stabilize before
                        // reusing its buffered points. No capture is allowed here.
                        visualCaptureGeneration=registrationGeneration;
                    }
                }
                if(pausedCaptureTransform==null&&((visualCaptureTracking&&!captureTracking)||visualCaptureGeneration!=registrationGeneration)){
                    if(visualCaptureWorker!=null)visualCaptureWorker.invalidateCapture();
                    clearVisualCaptureHint();
                    visualSurfaceFallback=false;
                    visualSamplePosition=null;visualSlowCaptureUntil=0;
                    if(!captureTracking&&!draftBlocked&&!cloudEnabled())cloudStatus="OpenCV · Erfassung pausiert – Referenzposition fehlt";
                }
                visualCaptureTracking=captureTracking;visualCaptureGeneration=registrationGeneration;
                if(cloudProbePending||cloudEnabled()||!draftBlocked||frame.getCamera().getTrackingState()!=TrackingState.TRACKING)
                    invalidateVisualSearch();
                if(frame.getCamera().getTrackingState()==TrackingState.TRACKING&&!draftBlocked&&!cloudEnabled()){
                    updateOriginalMapCheck(frame,recoveryNow);updateVisualMonitor(frame,recoveryNow);
                }else{cancelOriginalMapCheck();cancelVisualMonitor();}
                trackingRiskReport=trackingRisk.report();
                if(!cloudProbePending&&frame.getCamera().getTrackingState()==TrackingState.TRACKING){
                    if(cloudEnabled())tryCloudRestore();
                    else if(draftBlocked)updateVisualRecovery(frame,recoveryNow);
                    if(cloudEnabled())maybeHostCloud();
                    else if(!draftBlocked)updateVisualCapture(frame,recoveryNow);
                }
                background.draw(frame,controller.eisEnabled());
                updateHeldAlignment(frame,width,height);
                checkDimensionFrame();
                updateRenderQuality();
                ArMeasure m=controller.measurement();
                if(reset&&!pointDecisionPending){reset=false;constructionCaptureStep=0;nextConstructionState=ArConstructionState.State.UNKNOWN;nextConstructionHeight=0;segmentDepths.clear();segmentWidths.clear();widthStep=0;widthFirst=null;diameterTarget=null;diameterFirst=null;rectangleSecond=null;rectangleMeasurement=false;objectDepthMeasurement=false;depthMeasurementDimensions=null;registrationError=Double.NaN;registrationGeneration++;requestedReference=null;registrationPending=false;registrationMessage="";controller.resetMeasurement();areaModeGeneration++;areaRedo.clear();areaCapture=false;areaMode=false;draftStore.clearRouteCorrection();m.nextRouteWidth=routeWidth;m.nextRouteDepth=routeDepth;guidedTrenchStep=-1;guidedTrenchPoints.clear();coverTarget=null;stakeTarget=null;stakeProjected=new float[0];pendingFitting=null;activeUtilityId=null;trenchSections.clear();hitWarningUntil=0;}
                if(undo&&!pointDecisionPending){undo=false;if(!draftBlocked&&!m.isInterrupted()){if(m.undo()){double previousWidth=routeWidth,previousDepth=routeDepth;restoreRouteDimensions(m);if(m.points().isEmpty()){if(!Double.isFinite(routeWidth)&&Double.isFinite(previousWidth))routeWidth=previousWidth;if(routeDepth<=0&&previousDepth>0)routeDepth=previousDepth;m.nextRouteWidth=routeWidth;m.nextRouteDepth=routeDepth;}}}}
                boolean hitFailed=false;
                if(capture){capture=false;if(selectedObjectKind!=null&&!draftBlocked&&!pointDecisionPending){
                    String kind=selectedObjectKind;
                    if(controller.capture(frame,width/2f,height/2f,true)){
                        java.util.List<ArMeasure.Point> helpers=m.helpers();
                        if(!helpers.isEmpty()){
                            ArMeasure.Point point=helpers.get(helpers.size()-1);
                            int number=m.objects().size()+1;
                            if(m.resolveNamedObject(point,kind+" "+number)){
                                hitWarningUntil=0;
                                saveDraftIfChanged(m);
                                runOnUiThread(()->{if(!active||isFinishing())return;if("Hausanschluss".equals(kind))objectDimensionsDialog(point,null);else Toast.makeText(ArMeasureActivity.this,kind+" gespeichert",Toast.LENGTH_SHORT).show();});
                            }else {m.cancelCapturedPoint(point);hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;}
                        }
                    }else hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                }else if(constructionCaptureStep>0){hitFailed=!captureConstructionBoundary(frame,m,width/2f,height/2f);}else if(diameterTarget!=null&&!draftBlocked){
                    ArMeasure.Point hit=controller.stableUtilityPoint(frame,width/2f,height/2f);
                    if(hit==null||m.isInterrupted())hitFailed=true;
                    else if(diameterFirst==null)diameterFirst=hit;
                    else if(objectDepthMeasurement){
                        double depth=diameterFirst.y-hit.y;
                        ArMeasure.Point target=diameterTarget;ArMeasure.ObjectDimensions dims=depthMeasurementDimensions;
                        diameterTarget=null;diameterFirst=null;objectDepthMeasurement=false;depthMeasurementDimensions=null;
                        if(dims!=null&&Double.isFinite(depth)&&depth>=.01&&depth<=100){
                            ArMeasure.ObjectDimensions measured=new ArMeasure.ObjectDimensions(dims.length,dims.width,depth,dims.rotation,dims.round);
                            runOnUiThread(()->{if(active&&!isFinishing())objectDimensionsDialog(target,measured);});
                        }else {hitFailed=true;runOnUiThread(()->Toast.makeText(ArMeasureActivity.this,"Ungültige Tiefe – oberen Rand und Boden erneut messen.",Toast.LENGTH_LONG).show());}
                    }
                    else if(rectangleMeasurement&&rectangleSecond==null)rectangleSecond=hit;
                    else if(rectangleMeasurement){
                        ArMeasure.Point a=diameterFirst,b=rectangleSecond,c=hit;
                        double dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
                        double across=len>0?(-(c.x-b.x)*dz+(c.z-b.z)*dx)/len:0;
                        double along=len>0?((c.x-b.x)*dx+(c.z-b.z)*dz)/len:0;
                        ArMeasure.Point target=diameterTarget;
                        diameterTarget=null;diameterFirst=null;rectangleSecond=null;rectangleMeasurement=false;
                        if(len*m.scale()>=.01&&Math.abs(across)*m.scale()>=.01&&Math.abs(along)<=Math.max(.05,Math.abs(across)*.2)){
                            ArMeasure.Point center=new ArMeasure.Point((a.x+b.x)/2-dz/len*across/2,(a.y+b.y+c.y)/3,(a.z+b.z)/2+dx/len*across/2);
                            ArMeasure.ObjectDimensions old=m.objectDimensions(target);
                            ArMeasure.ObjectDimensions measured=new ArMeasure.ObjectDimensions(len*m.scale(),Math.abs(across)*m.scale(),old==null?0:old.depth,Math.toDegrees(Math.atan2(dz,dx)),false);
                            runOnUiThread(()->{if(active&&!isFinishing())objectDimensionsDialog(target,measured,center);});
                        }else {hitFailed=true;runOnUiThread(()->Toast.makeText(ArMeasureActivity.this,"Eckpunkte nicht rechtwinklig – erneut messen.",Toast.LENGTH_LONG).show());}
                    }
                    else{
                        double diameter=diameterFirst.horizontalTo(hit)*m.scale();
                        ArMeasure.Point center=new ArMeasure.Point((diameterFirst.x+hit.x)/2,(diameterFirst.y+hit.y)/2,(diameterFirst.z+hit.z)/2);
                        ArMeasure.Point target=diameterTarget;diameterTarget=null;diameterFirst=null;
                        if(Double.isFinite(diameter)&&diameter>=.01&&diameter<=100){
                            ArMeasure.ObjectDimensions old=m.objectDimensions(target);
                            ArMeasure.ObjectDimensions measured=new ArMeasure.ObjectDimensions(diameter,diameter,old==null?0:old.depth,0,true);
                            runOnUiThread(()->{if(active&&!isFinishing())objectDimensionsDialog(target,measured,center);});
                        }else hitFailed=true;
                    }
                }else if(widthStep>0&&!draftBlocked){
                    ArMeasure.Point hit=controller.stableUtilityPoint(frame,width/2f,height/2f);
                    if(hit==null||m.isInterrupted()){hitFailed=true;}
                    else if(widthStep==1){widthFirst=hit;widthStep=2;}
                    else if(widthFirst!=null){
                        double measured=widthFirst.horizontalTo(hit)*m.scale();
                        widthStep=0;widthFirst=null;
                        runOnUiThread(()->{
                            if(!active||isFinishing())return;
                            if(!Double.isFinite(measured)||measured<0.01||measured>100){Toast.makeText(ArMeasureActivity.this,"Ungültige Breite – erneut messen.",Toast.LENGTH_LONG).show();return;}
                            new android.app.AlertDialog.Builder(ArMeasureActivity.this).setTitle("Gemessene Trassenbreite").setMessage(String.format(Locale.GERMANY,"%.2f m",measured)).setNegativeButton("Verwerfen",null).setPositiveButton("Übernehmen",(d,w)->routeWidth=measured).show();
                        });
                    }
                }else if(draftBlocked){captureRegistration(frame,width,height);}else if(guidedTrenchStep>=0){captureGuidedTrench(frame,width,height,m);}else if(coverTarget!=null){
                    ArMeasure.Point selected=coverTarget;coverTarget=null;
                    boolean utility=false;
                    for(ArMeasure.UtilityLine line:m.utilities())if(line.vertices.contains(selected))utility=true;
                    for(ArMeasure.UtilityFitting fitting:m.fittings())if(fitting.position==selected)utility=true;
                    ArMeasure.Point hit=utility&&selected==stakeTarget&&!m.isInterrupted()?controller.stableUtilityPoint(frame,width/2f,height/2f):null;
                    String report;
                    if(hit==null)report="Kein gültiger Leitungspunkt oder kein stabiles Geländeziel. Kamera ruhig halten und erneut messen.";
                    else{
                        // Both points are in saved project coordinates; calibration is horizontal only.
                        double offset=hit.horizontalTo(selected)*m.scale(),depth=hit.y-selected.y;
                        if(!Double.isFinite(offset)||!Double.isFinite(depth)||offset>0.20||depth<=0)report="Geländepunkt nicht ausreichend senkrecht über dem Ziel oder Ziel liegt nicht darunter. Erneut messen.";
                        else{
                            boolean stored=draftStore.appendCoverObservation(m,selected.id,depth,offset,registrationError);
                            report=String.format(Locale.GERMANY,"Geschätzter Höhenabstand zum gespeicherten Leitungspunkt: %.2f m\nHorizontaler Versatz: %.2f m\n%s\n\nKeine bestätigte Rohrüberdeckung oder Freigabe für Erdarbeiten. Bezugspunkt und Gelände prüfen.",depth,offset,stored?"Im AR-Entwurf gespeichert.":"Speichern fehlgeschlagen – erneut messen.");
                        }
                    }
                    final String coverReport=report;
                    runOnUiThread(()->{if(active&&!isFinishing())new android.app.AlertDialog.Builder(ArMeasureActivity.this).setTitle("Überdeckung (Schätzung)").setMessage(coverReport).setPositiveButton("OK",null).show();});
                }else if(!pointDecisionPending&&pendingFitting!=null){
                    PendingFitting f=pendingFitting;
                    if(controller.captureFitting(frame,width/2f,height/2f,f.lineId,f.key,f.label,f.depth)){pendingFitting=null;runOnUiThread(()->Toast.makeText(ArMeasureActivity.this,Double.isFinite(f.depth)?"Vermutete Verbindung gespeichert.":"Verbindung gemessen.",Toast.LENGTH_SHORT).show());}else hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                }else if(!pointDecisionPending&&activeUtilityId!=null){
                    if(!captureUtilityAlongRoute(frame,m,activeUtilityId,width/2f,height/2f))hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                }else if(!pointDecisionPending){
                    java.util.List<ArMeasure.Point> route=m.points();
                    m.setCaptureAtSole(captureAtSole);
                    // Store the active profile before the first point creates its undo snapshot.
                    m.nextRouteWidth=routeWidth;
                    m.nextRouteDepth=routeDepth;
                    hitFailed=captureAtSole&&(!Double.isFinite(routeDepth)||routeDepth<=0)||!controller.capture(frame,width/2f,height/2f,true);
                    if(hitFailed)hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                    else{hitWarningUntil=0;java.util.List<ArMeasure.Point> helpers=m.helpers();offerInsertion(m,helpers.get(helpers.size()-1),route);}
                }}
                if(hitFailed)hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                if(referenceCapture&&!pointDecisionPending){
                    referenceCapture=false;
                    if(!draftBlocked&&!m.isInterrupted()&&controller.captureReference(frame,width/2f,height/2f)){
                        java.util.List<ArMeasure.Point> captured=m.helpers();
                        ArMeasure.Point ref=captured.get(captured.size()-1);
                        if(m.resolveCapturedPoint(ref,ArMeasure.PointType.REFERENZPUNKT,m.references().size())){
                            showReferences=true;saveDraftIfChanged(m);
                            saveAutomaticReferencePhoto(frame,ref,width,height);
                        }else m.cancelCapturedPoint(ref);
                    }else hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;
                }
                if(areaCapture){areaCapture=false;if(areaMode&&!controller.measurement().areaClosed&&!draftBlocked&&!pointDecisionPending){ArMeasure.Point corner=controller.captureAreaCorner(frame,width/2f,height/2f);if(corner!=null){controller.measurement().areaClosed=false;controller.measurement().areaCorners.add(corner);areaRedo.clear();saveDraftIfChanged(m);}else hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;}}
                if(helperCapture&&!pointDecisionPending){helperCapture=false;if(!draftBlocked&&!controller.capture(frame,width/2f,height/2f,true))hitWarningUntil=android.os.SystemClock.elapsedRealtime()+1800;}
                hitFailed=android.os.SystemClock.elapsedRealtime()<hitWarningUntil;
                if(controller.consumeReducedAimCapture()){
                    runOnUiThread(()->{if(active&&!isFinishing())Toast.makeText(ArMeasureActivity.this,
                            "Messqualität reduziert – Kontrollmaß empfohlen.",Toast.LENGTH_LONG).show();});
                }
                if(!draftBlocked&&!pointDecisionPending&&!m.isInterrupted()){
                    if(m.hasObservations()){
                        if(Double.isFinite(routeWidth)){
                            while(segmentWidths.size()>Math.max(0,m.points().size()-1))segmentWidths.remove(segmentWidths.size()-1);
                            while(segmentWidths.size()<m.points().size()-1)segmentWidths.add(routeWidth);
                        }
                        while(segmentDepths.size()>Math.max(0,m.points().size()-1))segmentDepths.remove(segmentDepths.size()-1);
                        while(segmentDepths.size()<m.points().size()-1)segmentDepths.add(routeDepth);
                        m.nextRouteDepth=routeDepth;
                        if(!m.routeDepths.equals(segmentDepths)){m.routeDepths.clear();m.routeDepths.addAll(segmentDepths);}
                        m.nextRouteWidth=routeWidth;
                        if(!m.routeWidths.equals(segmentWidths)){m.routeWidths.clear();m.routeWidths.addAll(segmentWidths);}
                        long saveNow=android.os.SystemClock.elapsedRealtime();
                        if(saveNow>=nextDraftAutosave){
                            nextDraftAutosave=saveNow+250L;
                            saveDraftIfChanged(m);
                        }
                    }
                    else if(!lastSavedDraft.isEmpty()){
                        if(draftStore.clear()){lastSavedDraft="";draftSaveFailed=false;}
                        else draftSaveFailed=true;
                    }
                }
                controller.beginRenderFrame(frame.getTimestamp(),!draftBlocked&&!alignmentMode
                        &&!alignmentHeld&&!alignmentRelease&&!alignmentCancel
                        &&stakeTarget==null&&coverTarget==null
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING);
                routeNames=labels(m,m.points(),"P");helperNames=labels(m,m.helpers(),"H");objectNames=labels(m,m.objects(),"O");
                registrationProjected=new float[0];
                if(draftBlocked&&savedForRegistration!=null&&!registrationHits.isEmpty()){
                    String[] names=new String[registrationRefs.size()];
                    for(int i=0;i<names.length;i++)names[i]=savedForRegistration.name(registrationRefs.get(i),"Referenz "+(i+1));
                    registrationLabels=names;
                    registrationProjected=projectPoints(frame,m,registrationHits,true);
                }
                updateWidthReticle(frame,m);
                projected=draftBlocked?new float[0]:project(frame,m,m.points());
                // The old live frame is advisory only, never used for capture,
                // persistence or registration. No preview after a cold start.
                if(anchorRecheckGeneration==registrationGeneration&&recoveryNow<anchorRecheckUntil
                        &&(draftBlocked||controller.visualWorkspacePreviewNeeded())&&!controller.spatialReady()){
                    anchorRecheckProjected=projectPoints(frame,m,anchorRecheckWorld,true,true,false);
                }else{anchorRecheckProjected=new float[0];
                    if(!draftBlocked&&controller.spatialReady())clearAnchorRecheckPreview();
                }
                ArRegistration ghostTransform=recoveryPreview;
                if(draftBlocked&&ghostTransform!=null&&savedForRegistration!=null&&!registrationHits.isEmpty()){
                    java.util.ArrayList<ArMeasure.Point> ghost=new java.util.ArrayList<>();
                    for(ArMeasure.Point p:savedForRegistration.points())ghost.add(ghostTransform.inverse(p));
                    recoveryProjected=projectPoints(frame,m,ghost,true,true);
                    java.util.ArrayList<float[]> details=new java.util.ArrayList<>();
                    ArMeasure saved=savedForRegistration;
                    java.util.ArrayList<ArMeasure.Point> ghostRefs=new java.util.ArrayList<>();
                    for(ArMeasure.Point p:saved.references())ghostRefs.add(ghostTransform.inverse(p));
                    recoveryReferenceProjected=projectPoints(frame,m,ghostRefs,true,true);
                    for(int i=1;i<saved.points().size();i++){
                        ArMeasure.Point a=saved.points().get(i-1),b=saved.points().get(i);
                        double dx=b.x-a.x,dz=b.z-a.z,len=Math.hypot(dx,dz);
                        double width=i-1<saved.routeWidths.size()?saved.routeWidths.get(i-1):saved.nextRouteWidth;
                        if(!Double.isFinite(len)||len<1e-6||!Double.isFinite(width)||width<=0||!Double.isFinite(saved.scale())||saved.scale()<=0)continue;
                        double x=-dz/len*width/(2*saved.scale()),z=dx/len*width/(2*saved.scale());
                        for(int side:new int[]{-1,1})details.add(projectPoints(frame,m,java.util.Arrays.asList(ghostTransform.inverse(new ArMeasure.Point(a.x+side*x,a.y,a.z+side*z)),ghostTransform.inverse(new ArMeasure.Point(b.x+side*x,b.y,b.z+side*z))),true,true));
                    }
                    for(ArMeasure.UtilityLine line:saved.utilities()){
                        java.util.ArrayList<ArMeasure.Point> vertices=new java.util.ArrayList<>();
                        for(ArMeasure.Point p:line.vertices)vertices.add(ghostTransform.inverse(p));
                        details.add(projectPoints(frame,m,vertices,true,true));
                    }
                    recoveryDetails=java.util.Collections.unmodifiableList(details);
                }else{recoveryProjected=new float[0];recoveryReferenceProjected=new float[0];recoveryDetails=java.util.Collections.emptyList();recoveryPreview=null;}
                java.util.Map<String,java.util.List<double[]>> positionedUtilitySections=new java.util.HashMap<>();
                java.util.List<ArMeasure.Point> routeForDisplay=m.points();
                edges.clear();routeDepthFaces.clear();fillFaces.clear();cutFaces.clear();pavingFaces.clear();
                if(!draftBlocked&&Double.isFinite(routeWidth)&&Double.isFinite(m.scale())&&m.scale()>0){
                    int count=routeForDisplay.size();
                    // Rendering is read-only: fallback dimensions are never written back to the draft.
                    java.util.List<Double> renderWidths=segmentWidths,renderDepths=segmentDepths;
                    if(segmentWidths.size()<count-1){
                        renderWidths=new java.util.ArrayList<>(segmentWidths);
                        while(renderWidths.size()<count-1)renderWidths.add(routeWidth);
                    }
                    if(segmentDepths.size()<count-1){
                        renderDepths=new java.util.ArrayList<>(segmentDepths);
                        while(renderDepths.size()<count-1)renderDepths.add(routeDepth);
                    }
                    if(routeNormalX.length<count){routeNormalX=new double[count];routeNormalZ=new double[count];}
                    double[] nx=routeNormalX,nz=routeNormalZ;
                    for(int j=0;j<count;j++){
                        if(count<2){nx[j]=0;nz[j]=0;continue;}
                        double before=renderWidths.get(Math.max(0,j-1));
                        double after=renderWidths.get(Math.min(j,count-2));
                        double half=Math.min(before,after)/(2*m.scale());
                        if(!Double.isFinite(half)||half<=0){nx[j]=0;nz[j]=0;continue;}
                        ArMeasure.Point p=routeForDisplay.get(j);
                        double ax=0,az=0,bx=0,bz=0;
                        if(j>0){ArMeasure.Point q=routeForDisplay.get(j-1);double dx=p.x-q.x,dz=p.z-q.z,l=Math.hypot(dx,dz);if(l>0.0001){ax=-dz/l;az=dx/l;}}
                        if(j+1<count){ArMeasure.Point q=routeForDisplay.get(j+1);double dx=q.x-p.x,dz=q.z-p.z,l=Math.hypot(dx,dz);if(l>0.0001){bx=-dz/l;bz=dx/l;}}
                        if(Math.hypot(ax,az)<0.5){ax=bx;az=bz;}
                        if(Math.hypot(bx,bz)<0.5){bx=ax;bz=az;}
                        double mx=ax+bx,mz=az+bz,l=Math.hypot(mx,mz);
                        if(!Double.isFinite(l)||l<0.0001){nx[j]=Double.isFinite(bx)?bx*half:0;nz[j]=Double.isFinite(bz)?bz*half:0;continue;}
                        mx/=l;mz/=l;
                        double dot=mx*bx+mz*bz;
                        double offset=half/Math.max(0.5,dot);
                        if(!Double.isFinite(offset)||half<=0){nx[j]=0;nz[j]=0;continue;}
                        // Limit longitudinal miter extension on short segments to prevent folded faces.
                        if(j>0&&j+1<count){
                            double shortest=Math.min(p.horizontalTo(routeForDisplay.get(j-1)),p.horizontalTo(routeForDisplay.get(j+1)));
                            double sine=Math.sqrt(Math.max(0,1-dot*dot));
                            double longitudinal=offset*sine;
                            double widthRatio=Math.max(before,after)/Math.min(before,after);
                            double limit=shortest*0.45/Math.max(1.0,widthRatio);
                            if(!Double.isFinite(limit)||limit<0)limit=0;
                            if(longitudinal>limit){
                                // Keep the joint on the angle bisector so both adjacent
                                // segments receive the same symmetric cross-section.
                                offset=Math.min(offset,limit/Math.max(sine,1e-8));
                            }
                        }
                        nx[j]=mx*offset;nz[j]=mz*offset;
                    }
                    boolean drawUtilities=controller.spatialReady()
                            &&frame.getCamera().getTrackingState()==TrackingState.TRACKING;
                    if(drawUtilities){
                        frame.getCamera().getViewMatrix(view,0);
                        frame.getCamera().getProjectionMatrix(projection,0,.05f,200f);
                        android.opengl.Matrix.multiplyMM(vp,0,projection,0,view,0);
                        tubes.begin(vp);
                    }
                    double station=0;
                    java.util.List<ArConstructionState.Range> constructionRanges=m.constructionState.snapshot();
                    for(int j=1;j<count;j++){
                        ArMeasure.Point a=routeForDisplay.get(j-1),b=routeForDisplay.get(j);
                        double segmentLength=a.horizontalTo(b);
                        if(!Double.isFinite(segmentLength)||segmentLength<=0)continue;
                        // Stationing follows the measured centerline, even when a section cannot be rendered.
                        double stationStart=station,stationEnd=station+segmentLength*m.scale();
                        if(!Double.isFinite(stationEnd))continue;
                        station=stationEnd;
                        if(segmentLength<0.0001||stationEnd<=stationStart)continue;
                        double w=renderWidths.get(j-1);
                        double startBase=j>1?Math.min(renderWidths.get(j-2),w):w;
                        double endBase=j<count-1?Math.min(w,renderWidths.get(j)):w;
                        if(!Double.isFinite(w)||w<=0||!Double.isFinite(startBase)||startBase<=0||!Double.isFinite(endBase)||endBase<=0)continue;
                        double f0=w/startBase,f1=w/endBase;
                        edges.add(new ArMeasure.Point(a.x+nx[j-1]*f0,a.y,a.z+nz[j-1]*f0));
                        edges.add(new ArMeasure.Point(b.x+nx[j]*f1,b.y,b.z+nz[j]*f1));
                        edges.add(new ArMeasure.Point(b.x-nx[j]*f1,b.y,b.z-nz[j]*f1));
                        edges.add(new ArMeasure.Point(a.x-nx[j-1]*f0,a.y,a.z-nz[j-1]*f0));
                        String segmentSurface=m.segmentSurface(j-1,pavingSurface?"Pflaster":"Asphalt");
                        boolean segmentPaving="Pflaster".equals(segmentSurface);
                        if((segmentPaving&&showPavingLayer)||("Asphalt".equals(segmentSurface)&&showCutLayer)){
                            double[] cut=m.segmentCut(j-1,cutLeft,cutRight);
                            for(int sign=-1;sign<=1;sign+=2){
                            java.util.ArrayList<ArMeasure.Point> surfaceFaces=segmentPaving?pavingFaces:cutFaces;
                            double extra=sign<0?cut[0]:cut[1];if(!Double.isFinite(extra)||extra<=0)continue;
                            double inner=w,outer=w+2*extra;
                            surfaceFaces.add(new ArMeasure.Point(a.x+sign*nx[j-1]*inner/startBase,a.y,a.z+sign*nz[j-1]*inner/startBase));
                            surfaceFaces.add(new ArMeasure.Point(b.x+sign*nx[j]*inner/endBase,b.y,b.z+sign*nz[j]*inner/endBase));
                            surfaceFaces.add(new ArMeasure.Point(b.x+sign*nx[j]*outer/endBase,b.y,b.z+sign*nz[j]*outer/endBase));
                            surfaceFaces.add(new ArMeasure.Point(a.x+sign*nx[j-1]*outer/startBase,a.y,a.z+sign*nz[j-1]*outer/startBase));
                        }}
                        double h=renderDepths.get(j-1)/m.scale();
                        if(!Double.isFinite(h)||h<0)h=0;
                        java.util.TreeSet<Double> boundaries=new java.util.TreeSet<>();
                        boundaries.add(stationStart);boundaries.add(stationEnd);
                        if(showConstructionState)for(ArConstructionState.Range range:constructionRanges){
                            if(range.from>stationStart&&range.from<stationEnd)boundaries.add(range.from);
                            if(range.to>stationStart&&range.to<stationEnd)boundaries.add(range.to);
                        }
                        java.util.List<Double> cuts=new java.util.ArrayList<>(boundaries);
                        if((showFillLayer||showSurfaceLayer)&&!m.isInterrupted())for(ProfileFill layer:segmentFill(m,j-1)){
                            if(layer.surface?!showSurfaceLayer:!showFillLayer)continue;
                            if(layer.bottom+layer.thickness>renderDepths.get(j-1)+1e-8||layer.left < -w/2-1e-8||layer.left+layer.width>w/2+1e-8)continue;
                            for(int part=1;part<cuts.size();part++){
                            double from=cuts.get(part-1),to=cuts.get(part);
                            double cap=renderDepths.get(j-1);
                            if(showConstructionState)for(ArConstructionState.Range range:constructionRanges){
                                double mid=(from+to)/2;
                                if(mid>=range.from&&mid<range.to){
                                    if(range.state==ArConstructionState.State.OPEN)cap=0;
                                    else if(range.state==ArConstructionState.State.PARTIAL)cap=Math.min(cap,range.fillHeight);
                                    break;
                                }
                            }
                            if(cap<=layer.bottom)continue;
                            double lo=layer.bottom/m.scale()-h,hi=Math.min(layer.bottom+layer.thickness,cap)/m.scale()-h;
                            double t0=(from-stationStart)/(stationEnd-stationStart),t1=(to-stationStart)/(stationEnd-stationStart);
                            double l=2*layer.left,r=2*(layer.left+layer.width);
                            ArMeasure.Point[] p=new ArMeasure.Point[8];
                            for(int k=0;k<8;k++){
                                boolean end=(k&1)!=0,right=(k&2)!=0,upper=(k&4)!=0;
                                double t=end?t1:t0,shift=right?r:l;
                                double ax=a.x+nx[j-1]*shift/startBase,az=a.z+nz[j-1]*shift/startBase;
                                double bx=b.x+nx[j]*shift/endBase,bz=b.z+nz[j]*shift/endBase;
                                p[k]=new ArMeasure.Point(ax+(bx-ax)*t,a.y+(b.y-a.y)*t+(upper?hi:lo),az+(bz-az)*t);
                            }
                            java.util.List<ArMeasure.Point> faces=new java.util.ArrayList<>();
                            int[][] indices={{0,1,5,4},{2,3,7,6},{4,5,7,6},{0,2,6,4},{1,3,7,5},{0,1,3,2}};
                            for(int[] face:indices)for(int k:face)faces.add(p[k]);
                            for(float[] polygon:clipCorridor(frame,m,faces))fillFaces.add(new FillFace(polygon,layer.color,layer.surface,layer.texture));
                            }
                        }
                        if(drawUtilities)for(ProfileUtility utility:segmentUtilities(m,j-1)){
                            if(utility.cable?!showCableLayer:!showPipeLayer)continue;
                            double y=utility.axisHeight/m.scale()-h;
                            double shift=utility.offset/m.scale();
                            double length=a.horizontalTo(b);
                            if(!Double.isFinite(length)||length<=0.0001||!Double.isFinite(y)||!Double.isFinite(shift)||!Double.isFinite(utility.radius)||utility.radius<=0)continue;
                            double ux=-(b.z-a.z)/length,uz=(b.x-a.x)/length;
                            double sx=ux,sz=uz,ex=ux,ez=uz;
                            // Use the same offset intersection at both sides of a shared bend.
                            if(j>1){
                                ArMeasure.Point prev=routeForDisplay.get(j-2);
                                double len=prev.horizontalTo(a);
                                if(len>0.0001){
                                    double px=-(a.z-prev.z)/len,pz=(a.x-prev.x)/len;
                                    double d=1+px*ux+pz*uz;
                                    if(d>0.25){sx=(px+ux)/d;sz=(pz+uz)/d;}
                                }
                            }
                            if(j+1<count){
                                ArMeasure.Point next=routeForDisplay.get(j+1);
                                double len=b.horizontalTo(next);
                                if(len>0.0001){
                                    double qx=-(next.z-b.z)/len,qz=(next.x-b.x)/len;
                                    double d=1+ux*qx+uz*qz;
                                    if(d>0.25){ex=(ux+qx)/d;ez=(uz+qz)/d;}
                                }
                            }
                            ArMeasure.Point start=new ArMeasure.Point(a.x+sx*shift,a.y+y,a.z+sz*shift);
                            ArMeasure.Point end=new ArMeasure.Point(b.x+ex*shift,b.y+y,b.z+ez*shift);
                            tubes.draw(controller.renderPoint(start),controller.renderPoint(end),utility.radius/m.scale(),utility.cable);
                            String id=utility.source.optString("utilityId","");
                            if(!id.isEmpty()&&Double.isFinite(w)&&w>0)
                                positionedUtilitySections.computeIfAbsent(id,key->new java.util.ArrayList<>()).add(new double[]{a.x,a.z,b.x,b.z,w/(2*m.scale())});
                        }
                        if(showDepth&&h>0){
                            SteppedTrenchGeometry geometry=arSegmentGeometry(m,j-1,w,renderDepths.get(j-1));
                            java.util.List<double[]> outline=geometry.outline();
                            for(int k=1;k<outline.size();k++){
                                double[] p=outline.get(k-1),q=outline.get(k);
                                if(arQuality()==0&&(Math.abs(p[1]-q[1])>1e-8||p[1]<=0))continue;
                                double x0=2*(p[0]-geometry.bottomWidth()/2),x1=2*(q[0]-geometry.bottomWidth()/2);
                                ArMeasure.Point a0=new ArMeasure.Point(a.x+nx[j-1]*x0/startBase,a.y-p[1]/m.scale(),a.z+nz[j-1]*x0/startBase);
                                ArMeasure.Point b0=new ArMeasure.Point(b.x+nx[j]*x0/endBase,b.y-p[1]/m.scale(),b.z+nz[j]*x0/endBase);
                                ArMeasure.Point b1=new ArMeasure.Point(b.x+nx[j]*x1/endBase,b.y-q[1]/m.scale(),b.z+nz[j]*x1/endBase);
                                ArMeasure.Point a1=new ArMeasure.Point(a.x+nx[j-1]*x1/startBase,a.y-q[1]/m.scale(),a.z+nz[j-1]*x1/startBase);
                                java.util.Collections.addAll(routeDepthFaces,a0,b0,b1,a1);
                            }
                        }
                    }
                    if(drawUtilities)tubes.end();
                }
                fillProjected=java.util.Collections.unmodifiableList(fillFaces);
                corridorProjected=clipCorridor(frame,m,edges);
                cutProjected=clipCorridor(frame,m,cutFaces);
                pavingProjected=clipCorridor(frame,m,pavingFaces);
                routeDepthProjected=clipCorridor(frame,m,routeDepthFaces);
                java.util.ArrayList<ArMeasure.Point> depthEdges=new java.util.ArrayList<>();
                if(showDepth&&!draftBlocked)for(ArMeasure.Point[] p:trenchSections){
                    boolean valid=true;for(ArMeasure.Point q:p)if(!containsPoint(m,q))valid=false;
                    if(valid){depthEdges.add(p[0]);depthEdges.add(p[1]);depthEdges.add(p[3]);depthEdges.add(p[2]);}
                }
                areaProjected=showAreaLayer&&!draftBlocked?projectPoints(frame,m,controller.measurement().areaCorners,false,true):new float[0];
                depthProjected=projectPoints(frame,m,depthEdges,false,true);
                String[] distances=new String[routeForDisplay.size()];
                if(distances.length>0)distances[0]="";
                for(int i=1;i<distances.length;i++)distances[i]=String.format(Locale.GERMANY,"%.2f m",routeForDisplay.get(i-1).horizontalTo(routeForDisplay.get(i))*m.scale());
                routeDistances=distances;
                String[] depthLabels=new String[routeForDisplay.size()];java.util.Arrays.fill(depthLabels,"");
                if(!draftBlocked)for(int j=1;j<depthLabels.length;j++){
                    double h=j-1<segmentDepths.size()?segmentDepths.get(j-1):routeDepth;
                    if(h>0)depthLabels[j]=String.format(Locale.GERMANY,"Tiefe %.2f m",h);
                }
                routeDepthLabels=depthLabels;
                routeDirection="";
                if(!draftBlocked&&!m.isInterrupted()&&frame.getCamera().getTrackingState()==TrackingState.TRACKING&&projected.length>=2&&!Float.isFinite(projected[projected.length-2])){
                    ArMeasure.Point last=controller.renderPoint(routeForDisplay.get(routeForDisplay.size()-1));
                    float[] local=frame.getCamera().getPose().inverse().transformPoint(new float[]{(float)last.x,(float)last.y,(float)last.z});
                    double bearing=Math.toDegrees(Math.atan2(local[0],-local[2]));
                    String arrow=Math.abs(bearing)>150?"↶ Umdrehen":bearing>12?"→ Rechts":bearing< -12?"← Links":local[1]>0?"↑ Oben":"↓ Unten";
                    routeDirection="Letzter Punkt: "+arrow;
                }
                helperProjected=draftBlocked?new float[0]:project(frame,m,m.helpers());
                objectProjected=draftBlocked?new float[0]:project(frame,m,m.objects());
                footprints.clear();faces.clear();roundEdges.clear();dimensionLabels.clear();
                java.util.ArrayList<Integer> fpColors=new java.util.ArrayList<>(),faceColors=new java.util.ArrayList<>(),ringColors=new java.util.ArrayList<>();
                if(!draftBlocked)for(ArMeasure.Point center:m.objects()){
                    ArMeasure.ObjectDimensions dim=m.objectDimensions(center);if(dim==null)continue;
                    int objectColor=m.name(center,"").startsWith("Hausanschluss")?0xffffb6c1:0xffffb547;fpColors.add(objectColor);
                    if(dim.round){
                        dimensionLabels.add(String.format(java.util.Locale.GERMANY,showDepth?"Ø %.2f m · T %.2f m":"Ø %.2f m",dim.length,dim.depth));
                        double radius=dim.length/(2*m.scale());
                        int qualityLevel=arQuality();
                        int segments=qualityLevel==0?8:qualityLevel==1?16:32;
                        boolean drawSides=showDepth&&dim.depth>0&&qualityLevel>0;
                        ArMeasure.Point[] ring=new ArMeasure.Point[segments],base=drawSides?new ArMeasure.Point[segments]:null;
                        for(int j=0;j<segments;j++){double a=2*Math.PI*j/segments;double x=center.x+radius*Math.cos(a),z=center.z+radius*Math.sin(a);ring[j]=new ArMeasure.Point(x,center.y,z);if(drawSides)base[j]=new ArMeasure.Point(x,center.y-dim.depth/m.scale(),z);}
                        footprints.add(ring[0]);footprints.add(ring[segments/4]);footprints.add(ring[segments/2]);footprints.add(ring[3*segments/4]);
                        for(int j=0;j<segments;j++){int k=(j+1)%segments;roundEdges.add(ring[j]);roundEdges.add(ring[k]);ringColors.add(objectColor);if(drawSides){faceColors.add(objectColor);faces.add(ring[j]);faces.add(ring[k]);faces.add(base[k]);faces.add(base[j]);}}
                        continue;
                    }
                    dimensionLabels.add(String.format(java.util.Locale.GERMANY,showDepth?"%.2f × %.2f m · T %.2f m":"%.2f × %.2f m",dim.length,dim.width,dim.depth));
                    double angle=Math.toRadians(dim.rotation),cs=Math.cos(angle),sn=Math.sin(angle);
                    ArMeasure.Point[] top=new ArMeasure.Point[4],bottom=new ArMeasure.Point[4];
                    for(int j=0;j<4;j++){
                        double u=(j==0||j==3?-1:1)*dim.length/(2*m.scale()),v=(j<2?-1:1)*dim.width/(2*m.scale());
                        double x=center.x+u*cs-v*sn,z=center.z+u*sn+v*cs;
                        top[j]=new ArMeasure.Point(x,center.y,z);bottom[j]=new ArMeasure.Point(x,center.y-dim.depth/m.scale(),z);footprints.add(top[j]);
                    }
                    if(showDepth&&dim.depth>0){
                        if(arQuality()>0){for(int j=0;j<4;j++){int k=(j+1)%4;faceColors.add(objectColor);faces.add(top[j]);faces.add(top[k]);faces.add(bottom[k]);faces.add(bottom[j]);}}
                        java.util.Collections.addAll(faces,bottom);faceColors.add(objectColor);
                    }
                }
                objectFootprintColors=fpColors.stream().mapToInt(Integer::intValue).toArray();objectFaceColors=faceColors.stream().mapToInt(Integer::intValue).toArray();objectRingColors=ringColors.stream().mapToInt(Integer::intValue).toArray();
                roundObjectEdges=projectPoints(frame,m,roundEdges,false,true);
                objectDimensionLabels=dimensionLabels.toArray(new String[0]);
                objectFootprints=projectPoints(frame,m,footprints,false,true);
                objectDepthFaces=projectPoints(frame,m,faces,false,true);
                referenceProjected=draftBlocked?new float[0]:project(frame,m,m.references());
                ArMeasure.Point cloudTarget=controller.productionCloudTarget();
                cloudTargetProjected=draftBlocked||cloudTarget==null?new float[0]:
                    projectPoints(frame,m,java.util.Collections.singletonList(cloudTarget),true);
                ArMeasure.Point target=stakeTarget;
                String stakeHint="";
                stakeGuidance=new double[0];
                if(draftBlocked||m.isInterrupted()||target==null||!containsStakePoint(m,target)||frame.getCamera().getTrackingState()!=TrackingState.TRACKING)stakeProjected=new float[0];
                else{
                    stakeProjected=project(frame,m,java.util.Collections.singletonList(target));
                    ArMeasure.Point live=controller.cameraPoint(target);
                    float[] local=frame.getCamera().getPose().inverse().transformPoint(new float[]{(float)live.x,(float)live.y,(float)live.z});
                    double distance=Math.sqrt((double)local[0]*local[0]+(double)local[1]*local[1]+(double)local[2]*local[2]);
                    double bearing=Math.toDegrees(Math.atan2(local[0],-local[2]));
                    if(Double.isFinite(distance)&&Double.isFinite(bearing)){
                        stakeGuidance=new double[]{distance,bearing,local[1]};
                        String direction=Math.abs(bearing)>150?"Umdrehen":bearing>12?"Nach rechts drehen":bearing< -12?"Nach links drehen":"Geradeaus ausrichten";
                        if(Float.isFinite(stakeProjected[0])&&Float.isFinite(stakeProjected[1]))direction="Ziel im Bild";
                        else if(Math.abs(bearing)<=12)direction=local[1]>0?"Kamera nach oben richten":"Kamera nach unten richten";
                        com.google.ar.core.Pose cameraPose=frame.getCamera().getPose();
                        double horizontal=Math.hypot(live.x-cameraPose.tx(),live.z-cameraPose.tz())*m.scale();
                        double vertical=live.y-cameraPose.ty();
                        stakeHint=String.format(Locale.GERMANY," | Absteckziel: ca. %.1f m horizontal · %+.2f m Höhe zur Kamera · %s",horizontal,vertical,direction);
                        if(m.scale()!=1)stakeHint+=" | Horizontalmaß korrigiert";
                        stakeHint+=" | Keine bestätigte Überdeckung";
                    }
                }
                // Direct utility measurements are crown observations, not surveyed axes.
                // Render a nominal cylinder beneath the observed crown without changing raw measurements.
                if(!draftBlocked&&controller.spatialReady()&&showExistingUtilities&&arQuality()>0
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING){
                    frame.getCamera().getViewMatrix(view,0);
                    frame.getCamera().getProjectionMatrix(projection,0,.05f,200f);
                    android.opengl.Matrix.multiplyMM(vp,0,projection,0,view,0);
                    tubes.begin(vp);
                    for(ArMeasure.UtilityLine line:m.utilities()){
                        boolean cable=!"Rohr".equals(line.kind);
                        if(cable?!showCableLayer:!showPipeLayer)continue;
                        double diameter=utilityDiameterMetres(line);
                        if(!Double.isFinite(diameter)||diameter<=0)continue;
                        if(line.vertices.size()<2)continue;
                        // The stored points describe the visible crown; the center is an estimate.
                        double radius=diameter/2;
                        for(int j=1;j<line.vertices.size();j++){
                            ArMeasure.Point a=line.vertices.get(j-1),b=line.vertices.get(j);
                            ArMeasure.Point start=new ArMeasure.Point(a.x,a.y-radius,a.z);
                            ArMeasure.Point end=new ArMeasure.Point(b.x,b.y-radius,b.z);
                            java.util.List<double[]> sections=positionedUtilitySections.get(line.id);
                            if(sections==null){
                                tubes.draw(controller.renderPoint(start),controller.renderPoint(end),radius/m.scale(),cable);
                                continue;
                            }
                            for(double[] interval:ArUtilityCoverage.uncovered(a.x,a.z,b.x,b.z,sections)){
                                tubes.draw(controller.renderPoint(interpolateUtility(start,end,interval[0])),controller.renderPoint(interpolateUtility(start,end,interval[1])),radius/m.scale(),cable);
                            }
                        }
                    }
                    tubes.end();
                }
                java.util.ArrayList<UtilityOverlay> lines=new java.util.ArrayList<>();
                if(!draftBlocked&&!m.isInterrupted())for(ArMeasure.UtilityLine line:m.utilities())lines.add(new UtilityOverlay(line,project(frame,m,line.vertices),utilityScreenWidths(frame,m,line)));
                utilityOverlays=java.util.Collections.unmodifiableList(lines);
                aiProjectionTime=!draftBlocked&&!m.isInterrupted()&&controller.spatialReady()&&frame.getCamera().getTrackingState()==TrackingState.TRACKING?android.os.SystemClock.elapsedRealtime():0;
                aiObjectContext.resolve(m);
                axisProjected=new float[0];
                ArMeasure.UtilityLine axisLine=confirmedAxisLine;
                if(axisLine!=null){
                    if(draftBlocked||m.isInterrupted()||!m.utilities().contains(axisLine))confirmedAxisLine=null;
                    else {
                        double diameter=utilityDiameterMetres(axisLine);
                        if(Double.isFinite(diameter)&&diameter>0)axisProjected=project(frame,m,axisLine.estimatedAxisFromCrown(diameter));
                    }
                }
                java.util.ArrayList<FittingOverlay> marks=new java.util.ArrayList<>();
                if(!draftBlocked&&!m.isInterrupted())for(ArMeasure.UtilityFitting f:m.fittings())
                    marks.add(new FittingOverlay(f,project(frame,m,java.util.Collections.singletonList(f.position))));
                fittingOverlays=java.util.Collections.unmodifiableList(marks);
                referenceNames=labels(m,m.references(),"R");
                boolean registering=draftBlocked&&(requestedReference!=null||markerRegistration)&&!registrationPending;
                boolean aimBlocked=(!registering&&(draftBlocked||!controller.spatialReady()))||frame.getCamera().getTrackingState()!=TrackingState.TRACKING;
                boolean aimReady=!aimBlocked&&controller.aimStable();
                boolean aimReduced=!aimBlocked&&!draftBlocked&&!referenceMode&&!alignmentMode
                        &&!aimReady&&controller.aimAcceptable();
                ArSessionController.AimState aimState=controller.aimState(aimReady);
                aimColor=aimReady?teal:aimReduced?0xffeeb64e:0xffef4444;
                // Signal only a stable measurement target, never a provisional
                // OpenCV pose or a manual registration target.
                boolean feedbackEligible=active&&!draftBlocked&&!pointDecisionPending
                        &&!alignmentMode&&!alignmentHeld&&!alignmentRelease&&!alignmentCancel
                        &&!m.isInterrupted()&&!registrationPending&&!markerRegistration
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING;
                aimFeedbackReady=feedbackEligible&&aimReady;
                if(aimFeedback.update(frame.getTimestamp(),feedbackEligible,aimReady)){
                    final long feedbackGeneration=areaModeGeneration;
                    final long feedbackTime=android.os.SystemClock.elapsedRealtime();
                    runOnUiThread(()->{
                        if(active&&!draftBlocked&&!pointDecisionPending&&!alignmentMode
                                &&feedbackGeneration==areaModeGeneration&&android.os.SystemClock.elapsedRealtime()-feedbackTime<250
                                &&aimFeedbackReady&&markerOverlay!=null&&markerOverlay.isAttachedToWindow()){
                            markerOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        }
                    });
                }
                // Limit only the overlay redraw; camera tracking and measurement still run each frame.
                long overlayNow=System.nanoTime();
                long overlayInterval=arQuality()<=1?33_333_333L:16_666_666L;
                if(lastOverlayRefreshNanos==0||overlayNow-lastOverlayRefreshNanos>=overlayInterval){
                    lastOverlayRefreshNanos=overlayNow;
                    markerOverlay.postInvalidateOnAnimation();
                }
                String quality;
                if(m.isInterrupted())quality="Tracking verloren – Fortsetzen";
                else if(controller.anchorDisagreement())quality="Ankerabweichung – Messung pausiert. Status antippen → Fortsetzen";
                else if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)
                    quality="Tracking pausiert – Kamera langsam auf bereits erfasste Umgebung richten";
                else if(!controller.spatialReady())quality=controller.recoveryDiagnostic()+" – bekannte Umgebung anvisieren · manuell ausrichten möglich";
                else if(controller.eisAimMismatch())quality="EIS: Zielprojektion abweichend – Kamera ruhig halten oder EIS ausschalten";
                else if(hitFailed)quality="Messung nicht übernommen – erneut anvisieren und + drücken";
                else if(aimReduced)quality="Ziel ausreichend – + möglich · Kontrollmaß empfohlen";
                else if(!aimReady){
                    switch(aimState){
                        case MOVING: quality="Kamera ruhig halten";break;
                        case NO_SURFACE: quality="Keine messbare Oberfläche – Ziel neu anvisieren";break;
                        case INCONSISTENT: quality="Messpunkte streuen – eindeutige Oberfläche anvisieren";break;
                        default: quality="Ziel wird geprüft – kurz ruhig halten";break;
                    }
                }
                else quality="Ziel stabil – Genauigkeit ungeprüft";
                String message=String.format(Locale.GERMANY,"AR-Aufmaß (Beta) | %d Punkte | %.2f m | %s",m.points().size(),m.horizontalLength(),quality);
                if(controller.anchorRangeWarning())message+=String.format(Locale.GERMANY," | %s: %.1f m zum Anker",controller.anchorRangeExceeded()?"Kontrollpunkt erforderlich":"Ankerabstand erhöht",controller.nearestAnchorDistance());
                if(m.scale()!=1)message+=String.format(Locale.GERMANY," | Korr.: %.2f m",m.correctedHorizontalLength());
                if(!draftBlocked&&!m.isInterrupted()&&Double.isFinite(registrationError))
                    message+=String.format(Locale.GERMANY," | Referenzabweichung: %.2f m – %s",registrationError,registrationError<=.03?"geringe Restabweichung; Kontrolle empfohlen":registrationError<=.10?"Kontrollmessung erforderlich":"ungenaue Registrierung; erneut prüfen");
                if(!draftBlocked&&activeUtilityId!=null){
                    ArMeasure.UtilityLine selected=null;for(ArMeasure.UtilityLine line:m.utilities())if(line.id.equals(activeUtilityId)){selected=line;break;}
                    if(selected==null)activeUtilityId=null;else message=String.format(Locale.GERMANY,"Leitung aktiv: %s | %d Punkte | %.2f m | %s",selected.name,selected.vertices.size(),selected.spatialLength(m.scale()),quality);
                }
                if(!draftBlocked&&pendingFitting!=null)message=(Double.isFinite(pendingFitting.depth)?"Gelände anvisieren (vermutet): ":"Verbindung setzen: ")+pendingFitting.label+" | "+quality;
                if(!draftBlocked&&(activeUtilityId!=null||pendingFitting!=null)&&!m.isInterrupted()&&Double.isFinite(registrationError))message+=String.format(Locale.GERMANY," | Referenzabweichung: %.2f m – %s",registrationError,registrationError<=.03?"geringe Restabweichung; Kontrolle empfohlen":registrationError<=.10?"Kontrollmessung erforderlich":"ungenaue Registrierung; erneut prüfen");
                if(draftBlocked)message=registrationMessage.isEmpty()?(cloudEnabled()?"Trasse gespeichert – Trasse wiederfinden antippen":"Trasse gespeichert – automatische Positionssuche"):registrationMessage;
                if(draftSaveFailed)message+=" | Speichern fehlgeschlagen";
                else if(!draftBlocked&&!lastSavedDraft.isEmpty())message+=" | Gespeichert";
                if(!draftBlocked)message+=stakeHint;
                if(!draftBlocked&&guidedTrenchStep>=0&&guidedTrenchStep<4)message="Grabenprofil "+(guidedTrenchStep+1)+"/4: "+TRENCH_STEPS[guidedTrenchStep]+" anvisieren und + drücken | "+quality;
                if(diameterTarget!=null&&!draftBlocked)message=(objectDepthMeasurement?(diameterFirst==null?"Tiefe 1/2: Oberkante anvisieren":"Tiefe 2/2: Boden anvisieren"):rectangleMeasurement?(diameterFirst==null?"Objekt 1/3: erste Ecke":rectangleSecond==null?"Objekt 2/3: zweite Ecke":"Objekt 3/3: benachbarte dritte Ecke"):(diameterFirst==null?"Durchmesser 1/2: ersten Rand anvisieren":"Durchmesser 2/2: gegenüberliegenden Rand anvisieren"))+" | "+quality;
                else if(widthStep>0&&!draftBlocked)message=(widthStep==1?"Breite 1/2: linken Grabenrand anvisieren":"Breite 2/2: rechten Grabenrand anvisieren")+" | "+quality;
                long scanNow=android.os.SystemClock.elapsedRealtime();
                if(cloudEnabled()&&!draftBlocked&&!cloudSavePending&&cloudStatus.startsWith("Cloud aktiv · Scanqualität")){
                    if(scanNow>=nextScanQualityUpdate){
                        nextScanQualityUpdate=scanNow+1000L;
                        liveScanQuality=controller.cloudFeatureQualityLabel();
                        if(liveScanQuality.startsWith("Scanqualität: gut")||liveScanQuality.startsWith("Scanqualität: ausreichend"))nextCloudHostAttempt=0;
                    }
                    cloudStatus="Cloud aktiv · "+liveScanQuality+(insufficientScanSince!=0&&scanNow-insufficientScanSince>=SCAN_GUIDANCE_TIMEOUT_MS&&liveScanQuality.startsWith("Scanqualität: unzureichend")?" · Lokal weiterarbeiten möglich":"");
                }else{nextScanQualityUpdate=0;liveScanQuality="";}
                String referenceStatus=!draftBlocked&&scanNow<visualReportUntil?visualReport:cloudStatus;
                if(scanNow>=visualCaptureHintUntil||!captureTracking||visualLoad.paused())clearVisualCaptureHint();
                if(captureTracking&&scanNow>=visualReportUntil&&!visualCaptureHint.isEmpty())
                    referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+visualCaptureHint;
                ArRecoveryAssistant.Stage recoveryAdvice=recoveryAssistant.assess(recoveryNow,registrationGeneration,
                    draftBlocked&&!cloudEnabled()&&!cloudProbePending&&savedForRegistration!=null,manualRecoveryActive(),
                    frame.getCamera().getTrackingState()==TrackingState.TRACKING,visualInitFailed,visualLoad.paused(),
                    cloudStatus.startsWith("OpenCV · keine lokale Referenz"));
                if(lastDiagnosticStage!=recoveryAdvice){
                    lastDiagnosticStage=recoveryAdvice;
                    FeldaufmassApplication.record(AiDiagnosticHistory.Event.valueOf("AR_"+recoveryAdvice.name()));
                }
                if(!recoveryAdvice.hint.isEmpty())referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+recoveryAdvice.hint;
                if(recoveryAdvice==ArRecoveryAssistant.Stage.MANUAL_RECOMMENDED
                        &&draftBlocked&&!cloudEnabled()&&!cloudProbePending&&visualSearching
                        &&savedForRegistration!=null&&!manualRecoveryActive()
                        &&frame.getCamera().getTrackingState()==TrackingState.TRACKING
                        &&!visualLoad.paused()&&!visualStability.awaitingParallax()
                        &&recoveryNow-visualSearchStarted>=15000){
                    ArSpatialDiagnostics.Advice advice=visualPerformance.spatial.recoveryAdvice();
                    if(advice!=ArSpatialDiagnostics.Advice.NONE)
                        referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+"Spatial AI · "+advice.hint;
                }
                if(captureTracking&&trackingRisk.reinforce(scanNow)&&visualLoad.allowReferenceReinforcement(visualRenderFps)
                        &&frameLoadDiagnostics.allowOptionalWork()
                        &&!visualMemoryPressure.recentPressure(scanNow)
                        &&!controller.visualBackgroundCorrectionNeeded()&&!controller.visualLocalAnchorCheckAdvised())
                    referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+"Spatial AI · Referenz gezielt ergänzen";
                if(captureTracking&&!trackingRisk.level().hint.isEmpty())
                    referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+trackingRisk.level().hint;
                if(!cloudEnabled()&&!visualLoad.warning().isEmpty())
                    referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+visualLoad.warning();
                if(!cloudEnabled()&&ArReferenceMapScope.provisional(visualMapScope))
                    referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+"Separate Referenzkarte · Lage vorläufig · Kontrollmaß erforderlich";
                if(!draftBlocked&&!originalMapDiagnostic.isEmpty())referenceStatus+=(referenceStatus.isEmpty()?"":" · ")+originalMapDiagnostic;
                if(captureTracking&&visualSavedLandmarks==0&&controller.measurement().hasObservations())
                    referenceStatus="Referenz noch nicht gespeichert"+(referenceStatus.isEmpty()?"":" · "+referenceStatus);
                final String displayMessage="CPU "+controller.cpuResolution()+" | "+(draftBlocked&&savedForRegistration!=null?"Entwurf gespeichert · "+message:message)+(cloudProbePending?" | Cloud-Test: "+cloudProbeResult:referenceStatus.isEmpty()?"":" | "+referenceStatus);
                String mode=draftBlocked?"Registrierung":areaMode?"Fläche":referenceMode?"Referenzpunkte":guidedTrenchStep>=0?"Grabenprofil":coverTarget!=null?"Überdeckung":pendingFitting!=null?"Formstück":activeUtilityId!=null?"Leitung":stakeTarget!=null?"Absteckung":"Trasse";
                ArMeasure metricModel=draftBlocked&&savedForRegistration!=null?savedForRegistration:m;
                java.util.List<ArMeasure.Point> metricPoints=metricModel.points();
                double total=metricModel.correctedHorizontalLength();
                final boolean areaMetrics="Fläche".equals(mode);
                if(areaMetrics){
                    metricPoints=m.areaCorners;total=0;
                    for(int i=1;i<metricPoints.size();i++)total+=metricPoints.get(i-1).horizontalTo(metricPoints.get(i))*m.scale();
                }else if(activeUtilityId!=null)for(ArMeasure.UtilityLine line:m.utilities())if(line.id.equals(activeUtilityId)){metricPoints=line.vertices;total=line.spatialLength(m.scale());break;}
                boolean metricValid=!metricPoints.isEmpty();
                String totalText=metricValid?String.format(Locale.GERMANY,"%.2f m",total):"—";
                String lastText="—";
                if(metricValid&&metricPoints.size()>=2){
                    ArMeasure.Point a=metricPoints.get(metricPoints.size()-2),b=metricPoints.get(metricPoints.size()-1);
                    double d=a.horizontalTo(b)*metricModel.scale();
                    if(!areaMetrics&&activeUtilityId!=null)d=Math.hypot(d,a.y-b.y);
                    lastText=String.format(Locale.GERMANY,"%.2f m",d);
                }
                final String activeMode=mode,activeTotal=totalText,activeLast=lastText;
                final int pointCount=metricPoints.size();
                final String captureHint=areaMode&&!draftBlocked?"Fläche · Eckpunkt "+(controller.measurement().areaCorners.size()+1)+" setzen":draftBlocked?"Referenzpunkt zur Registrierung setzen":referenceMode?"Referenzpunkt R"+(m.references().size()+1)+" setzen":selectedObjectKind!=null&&!draftBlocked?selectedObjectKind+" setzen":constructionCaptureStep==1?"Anfang erfassen":constructionCaptureStep==2?"Ende erfassen":diameterTarget!=null?(objectDepthMeasurement?"Höhenpunkt setzen":rectangleMeasurement?"Eckpunkt setzen":"Schachtrand setzen"):widthStep==1?"Linken Rand setzen":widthStep==2?"Rechten Rand setzen":draftBlocked?"Referenzpunkt setzen":guidedTrenchStep>=0&&guidedTrenchStep<4?TRENCH_STEPS[guidedTrenchStep]+" erfassen":pendingFitting!=null?"Verbindung setzen":coverTarget!=null?"Überdeckung messen":activeUtilityId!=null?"Leitungspunkt setzen":stakeTarget!=null?"Punkt erfassen":captureAtSole?"Sohlpunkt setzen":"GOK-Punkt setzen";
                final String dimensionText=(Double.isFinite(routeWidth)?String.format(Locale.GERMANY,"%.2f",routeWidth):"—")+" / "+String.format(Locale.GERMANY,"%.2f m",routeDepth);
                String signature=displayMessage+"|"+mode+"|"+totalText+"|"+lastText+"|"+captureHint+"|"+dimensionText+"|"+pointCount;
                if(!signature.equals(previous)){previous=signature;runOnUiThread(()->{
                    updateArText(status,displayMessage);
                    android.text.SpannableStringBuilder styledStatus=new android.text.SpannableStringBuilder(displayMessage);
                    for(String qualityLabel:new String[]{"Referenzqualität:","Scanqualität:"}){
                        int qualityIndex=styledStatus.toString().indexOf(qualityLabel);
                        if(qualityIndex<0)continue;
                        int end=styledStatus.toString().indexOf(" | ",qualityIndex);
                        if(end<0)end=styledStatus.length();
                        String qualityText=styledStatus.subSequence(qualityIndex,end).toString();
                        int lampColor=qualityText.contains("unzureichend")?0xffff5252:qualityText.contains("ausreichend")?0xffffd740:qualityText.contains("gut")?0xff69f08b:0xffb0bec5;
                        styledStatus.insert(qualityIndex,"● ");
                        styledStatus.setSpan(new android.text.style.ForegroundColorSpan(lampColor),qualityIndex,qualityIndex+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        styledStatus.setSpan(new android.text.style.RelativeSizeSpan(1.25f),qualityIndex,qualityIndex+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    status.setText(styledStatus);
                    updateArText(lengthCaption,areaMetrics?"Konturlänge":"Gesamtlänge");updateArText(segmentCaption,areaMetrics?"Letzte Kante":"Letzter Abschnitt");
                    updateArText(modeLabel,activeMode);updateArText(lengthLabel,activeTotal);updateArText(segmentLabel,activeLast);updateArText(dimensionsLabel,dimensionText);
                    updateArText(modePicker,draftBlocked?"Trasse wiederfinden ▾":("Referenzpunkte".equals(activeMode)?"Referenzpunkte":selectedObjectKind!=null?selectedObjectKind:"Trasse".equals(activeMode)?"Trasse messen":activeMode)+" ▾");updateArText(pointListButton,(draftBlocked?"Gespeichert: ":areaMetrics?"Eckpunkte: ":"Punkte: ")+pointCount+" · Liste");
                    if(routeModeButton!=null&&(routeModeButton.isSelected()!=(!referenceMode&&!areaMode)||referenceModeButton.isSelected()!=referenceMode))refreshReferenceModeButtons();
                    refreshAreaActions();
                    updateArText(captureLabel,captureHint);if(!android.text.TextUtils.equals(captureButton.getContentDescription(),captureHint))captureButton.setContentDescription(captureHint);
                    measureInputButton.setText("Registrierung".equals(activeMode)?"◎\nReferenz":"Grabenprofil".equals(activeMode)?"⊔\nGrabenprofil":"Leitung".equals(activeMode)||"Formstück".equals(activeMode)||"Überdeckung".equals(activeMode)?"═\nLeitung":"✎\nKontrollmaß");
                    int selected="Registrierung".equals(activeMode)?2:"Leitung".equals(activeMode)||"Formstück".equals(activeMode)?1:"Überdeckung".equals(activeMode)||"Absteckung".equals(activeMode)?3:0;
                    for(int i=0;i<arTabs.size();i++){Button tab=arTabs.get(i);tab.setTextColor(i==selected?teal:0xffeeeeee);tab.invalidate();}
                });}
                if(accept&&!pointDecisionPending&&!draftBlocked){
                    if(!controller.spatialReady()){accept=false;runOnUiThread(()->Toast.makeText(ArMeasureActivity.this,"Position noch nicht stabil – Aufmaß bleibt gespeichert.",Toast.LENGTH_SHORT).show());return;}
                    accept=false;
                    if(!m.isInterrupted() && m.points().size()>=2 && m.horizontalLength()>0){
                        double[] xyz=new double[m.points().size()*3]; int i=0;
                        for(ArMeasure.Point p:m.points()){xyz[i++]=p.x;xyz[i++]=p.y;xyz[i++]=p.z;}
                        double scale=m.scale();
                        String[] routeLabels=new String[m.points().size()];
                        for(int j=0;j<routeLabels.length;j++)routeLabels[j]=m.name(m.points().get(j),"");
                        double[] objectXyz=new double[m.objects().size()*3];
                        String[] objectLabels=new String[m.objects().size()];
                        final double[] objectDimensions=new double[m.objects().size()*5];java.util.Arrays.fill(objectDimensions,Double.NaN);
                        for(int j=0;j<m.objects().size();j++){ArMeasure.ObjectDimensions d=m.objectDimensions(m.objects().get(j));if(d!=null){int n=j*5;objectDimensions[n]=d.length;objectDimensions[n+1]=d.width;objectDimensions[n+2]=d.depth;objectDimensions[n+3]=d.rotation;objectDimensions[n+4]=d.round?1:0;}}
                        int k=0;
                        for(ArMeasure.Point p:m.objects()){objectLabels[k/3]=m.name(p,"Objektpunkt "+(k/3+1));objectXyz[k++]=p.x;objectXyz[k++]=p.y;objectXyz[k++]=p.z;}
                        boolean archived;
                        try{archived=draftStore.archiveInventory(m);}catch(org.json.JSONException ex){archived=false;}
                        if(!archived){
                            runOnUiThread(()->Toast.makeText(ArMeasureActivity.this,"AR-Bestand konnte nicht gespeichert werden. Bitte erneut versuchen.",Toast.LENGTH_LONG).show());
                            return;
                        }
                        final double[] importedWidths=new double[m.points().size()-1];
                        for(int j=0;j<importedWidths.length;j++)importedWidths[j]=j<segmentWidths.size()?segmentWidths.get(j):routeWidth;
                        final double[] importedDepths=new double[importedWidths.length];
                        for(int j=0;j<importedDepths.length;j++)importedDepths[j]=j<segmentDepths.size()?segmentDepths.get(j):routeDepth;
                        final double[] importedCutLeft=new double[importedWidths.length],importedCutRight=new double[importedWidths.length];
                        final String[] importedSurfaces=new String[importedWidths.length],importedProfiles=new String[importedWidths.length];
                        for(int j=0;j<importedProfiles.length;j++)importedProfiles[j]=m.segmentProfile(j);
                        for(int j=0;j<importedWidths.length;j++){double[] cut=m.segmentCut(j,cutLeft,cutRight);importedCutLeft[j]=cut[0];importedCutRight[j]=cut[1];importedSurfaces[j]=m.segmentSurface(j,pavingSurface?"Pflaster":(cutLeft>0||cutRight>0?"Asphalt":"Unbekannt"));}
                        runOnUiThread(()->{setResult(RESULT_OK,new Intent().putExtra("ar_segment_profiles",importedProfiles).putExtra("ar_surface_values",importedSurfaces).putExtra("ar_cut_left_values",importedCutLeft).putExtra("ar_cut_right_values",importedCutRight).putExtra("ar_planning_profile",getIntent().getStringExtra("ar_planning_profile")).putExtra("ar_depths",importedDepths).putExtra("ar_widths",importedWidths).putExtra("ar_points",xyz).putExtra("ar_scale",scale).putExtra("ar_names",routeLabels).putExtra("ar_objects",objectXyz).putExtra("ar_object_names",objectLabels).putExtra("ar_object_dimensions",objectDimensions));finish();});
                    }else{
                        runOnUiThread(()->{if(active&&!isFinishing())new android.app.AlertDialog.Builder(ArMeasureActivity.this).setTitle("Aufmaß nicht übernehmbar").setMessage(m.isInterrupted()?"Tracking verloren. Bitte eine neue Messung beginnen.":"Mindestens zwei Trassenpunkte mit positivem horizontalen Abstand erforderlich.").setPositiveButton("OK",null).show();});
                    }
                }
            } catch(Exception e) {
                if(e instanceof com.google.ar.core.exceptions.CameraNotAvailableException){
                    // An exception may bypass the normal tracking-state transition.
                    // Never carry a pending visual result or capture across it.
                    invalidateVisualSearch();
                    pausedCaptureTransform=null;pausedCaptureGeneration=-1;pausedCaptureDeadline=0;
                    if(visualCaptureWorker!=null)visualCaptureWorker.invalidateCapture();
                    visualCaptureTracking=false;
                    clearVisualCaptureHint();
                    visualSurfaceFallback=false;
                    aimFeedbackReady=false;
                    aimFeedback.reset();
                    if(controller.measurement().hasSpatialObservations())
                        controller.measurement().trackingLost();
                }
                String error="AR-Fehler: "+e.getClass().getSimpleName();
                if(!error.equals(previous)){android.util.Log.w("Feldaufmass","AR frame failed",e);previous=error;runOnUiThread(()->status.setText(error));}
            }
        }
    }
}
