package de.feldaufmass.pro;

import android.content.Context;
import android.util.Base64;
import com.google.ar.core.Pose;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.opencv.core.*;

/** Explicitly enabled diagnostic recording. No camera images, GPS or cloud uploads. */
final class LocalReferenceTrace {
    private final int limit;
    private final File file;
    private boolean active;
    private int frames, workspaceFrames;
    private JSONObject pending;
    LocalReferenceTrace(Context context){this(context,false);}
    LocalReferenceTrace(Context context,boolean production){
        file=new File(new File(context.getFilesDir(),"opencv_trace"),production?"opencv_production.jsonl":"opencv_test.jsonl");
        limit=production?120:24;
    }
    File file(){return file;}
    void start() throws IOException {
        File dir=file.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Testordner fehlt");
        try(FileOutputStream out=new FileOutputStream(file,false)){out.getFD().sync();}
        frames=0;workspaceFrames=0;pending=null;active=true;
    }
    void stop(){flushPending();active=false;}
    boolean detectorShadowPending(){return active&&limit==120&&pending!=null&&frames<12;}
    private static JSONArray numbers(double[] values) throws JSONException{
        JSONArray a=new JSONArray();for(double v:values)a.put(v);return a;
    }
    private static JSONArray numbers(float[] values) throws JSONException{
        JSONArray a=new JSONArray();for(float v:values)a.put((double)v);return a;
    }
    private static String descriptors(Mat mat){
        if(mat.empty())return "";
        if(mat.cols()!=32||mat.type()!=CvType.CV_8UC1||mat.rows()>20000)throw new IllegalArgumentException("Invalid descriptors");
        byte[] all=new byte[mat.rows()*32],row=new byte[32];
        for(int i=0;i<mat.rows();i++){mat.get(i,0,row);System.arraycopy(row,0,all,i*32,32);}
        return Base64.encodeToString(all,Base64.NO_WRAP);
    }
    void record(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,LocalReferenceExperiment.Result result,String diagnostic){
        record(map,sample,camera,result,diagnostic,null);
    }
    void record(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,LocalReferenceExperiment.Result result,String diagnostic,int[] globalReverse){
        record(map,sample,camera,result,diagnostic,globalReverse,sample.timestamp);
    }
    void record(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,LocalReferenceExperiment.Result result,String diagnostic,int[] globalReverse,long frameTimestamp){
        if(!active)return;
        flushPending();if(!active)return;
        try{
            JSONObject data=encode(map,sample,camera,result,diagnostic,globalReverse);data.put("frame",frames+1);data.put("frame_timestamp_ns",frameTimestamp);
            pending=data;
        }catch(Exception ex){active=false;android.util.Log.w("OpenCVTrace","Recording stopped",ex);}
    }
    void workspace(long timestamp,int generation,long revision,int anchor,Pose raw,Pose independent,float[][] points){
        if(!active||workspaceFrames>=limit)return;
        try{
            JSONObject row=new JSONObject();
            row.put("event","workspace");row.put("frame_timestamp_ns",timestamp);
            row.put("registration_generation",generation);row.put("map_revision",revision);
            row.put("anchor",anchor);row.put("raw_translation",numbers(raw.getTranslation()));
            row.put("raw_quaternion",numbers(raw.getRotationQuaternion()));
            if(independent!=null){
                row.put("visual_translation",numbers(independent.getTranslation()));
                row.put("visual_quaternion",numbers(independent.getRotationQuaternion()));
            }
            JSONArray route=new JSONArray();
            for(float[] point:points)route.put(numbers(point));
            row.put("route",route);
            try(FileOutputStream out=new FileOutputStream(file,true)){
                out.write((row.toString()+"\n").getBytes(StandardCharsets.UTF_8));
            }
            workspaceFrames++;
        }catch(Exception e){android.util.Log.w("OpenCVTrace","Workspace recording failed",e);}
    }
    void detectorShadow(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,LocalReferenceExperiment.Result result,String diagnostic,int[] globalReverse,long elapsedMs){
        if(!detectorShadowPending())return;
        try{
            JSONObject data=encode(map,sample,camera,result,diagnostic,globalReverse);
            data.put("fast_threshold",8);data.put("elapsed_ms",elapsedMs);
            pending.put("detector_shadow",data);
        }catch(Exception ex){android.util.Log.w("OpenCVTrace","Detector shadow unavailable",ex);}
    }
    void photoAdvisory(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,
            LocalReferenceExperiment.Result result,long timestamp){
        if(pending==null||pending.optLong("frame_timestamp_ns",-1)!=timestamp)return;
        try{pending.put("photo_advisory",encode(map,sample,camera,result,"",null));}
        catch(JSONException|RuntimeException e){android.util.Log.w("OpenCVTrace","Photo advisory unavailable",e);}
    }
    private static JSONObject encode(LocalReferenceLandmarks map,LocalReferenceFeatures.Sample sample,Pose camera,LocalReferenceExperiment.Result result,String diagnostic,int[] globalReverse) throws JSONException{
            JSONObject data=new JSONObject();data.put("schema",globalReverse==null?1:2);data.put("timestamp_ns",sample.timestamp);
            JSONArray xyz=new JSONArray();for(Point3 p:map.points)xyz.put(numbers(new double[]{p.x,p.y,p.z}));
            JSONArray uv=new JSONArray();for(Point p:sample.pixels)uv.put(numbers(new double[]{p.x,p.y}));
            data.put("landmarks",xyz);data.put("reference_descriptors",descriptors(map.descriptors));
            if(globalReverse!=null){JSONArray reverse=new JSONArray();for(int row:globalReverse)reverse.put(row);data.put("global_reverse",reverse);}
            data.put("pixels",uv);data.put("current_descriptors",descriptors(sample.descriptors));
            double[] intrinsics=new double[9];sample.intrinsics.get(0,0,intrinsics);data.put("intrinsics",numbers(intrinsics));
            data.put("camera_translation",numbers(camera.getTranslation()));data.put("camera_quaternion",numbers(camera.getRotationQuaternion()));
            data.put("diagnostic",result==null?diagnostic:"PnP accepted");data.put("accepted",result!=null);
            if(result!=null){data.put("inliers",result.inliers);data.put("matches",result.matches);data.put("rms_px",result.rmsPixels);data.put("rvec",numbers(result.rotationVector));data.put("tvec",numbers(result.translation));}
            return data;
    }
    void productionAlignment(long timestamp,int generation,long revision,java.util.List<float[]> points,
            int stable,int required,double shift,String diagnostic,boolean verified,boolean applied,String recoveryTrigger,String anchorDiagnostic){
        if(pending==null||pending.optLong("frame_timestamp_ns",-1)!=timestamp)return;
        try{
            pending.put("registration_generation",generation);
            pending.put("map_revision",revision);
            pending.put("gate_verified",verified);
            pending.put("recovery_trigger",recoveryTrigger);
            pending.put("anchor_diagnostic",anchorDiagnostic);
        }catch(JSONException ex){android.util.Log.w("OpenCVTrace","Gate diagnostic unavailable",ex);}
        alignment(points,stable,required,shift,Double.NaN,diagnostic,applied);
    }
    void alignment(java.util.List<float[]> route,int stable,int required,double shift,double angle,String reason,boolean applied){
        if(pending==null)return;
        try{
            JSONArray points=new JSONArray();for(float[] point:route)points.put(numbers(point));
            pending.put("route",points);
            pending.put("stable_frames",stable);pending.put("required_frames",required);
            pending.put("route_shift_m",Double.isFinite(shift)?shift:JSONObject.NULL);
            pending.put("alignment_angle_deg",Double.isFinite(angle)?Math.toDegrees(angle):JSONObject.NULL);
            pending.put("alignment_reason",reason);pending.put("route_restored",applied);
        }catch(JSONException ex){android.util.Log.w("OpenCVTrace","Alignment diagnostic unavailable",ex);}
        flushPending();
    }
    private void flushPending(){
        if(pending==null)return;
        JSONObject data=pending;pending=null;
        try{
            byte[] line=(data.toString()+"\n").getBytes(StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(file,true)){out.write(line);out.getFD().sync();}
            if(++frames>=limit)active=false;
        }catch(Exception ex){active=false;android.util.Log.w("OpenCVTrace","Recording stopped",ex);}
    }
}
