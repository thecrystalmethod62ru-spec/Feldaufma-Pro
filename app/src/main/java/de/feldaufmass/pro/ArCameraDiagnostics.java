package de.feldaufmass.pro;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.util.SizeF;
import com.google.ar.core.CameraConfig;
import com.google.ar.core.CameraConfigFilter;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Frame;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Read-only inventory. Never opens a Camera2 device or changes an ARCore config. */
final class ArCameraDiagnostics {
    private volatile String inventory="AR-Kamera: noch nicht geprüft";
    private volatile String active="Aktiver Bildwinkel: noch nicht verfügbar";
    private long nextSample;
    String report(){return "AR-Kamera · Diagnose\n"+inventory+"\n"+active;}
    private static String angle(double value){
        return Double.isFinite(value)?String.format(Locale.GERMANY,"%.1f°",value):"–";
    }
    private static String config(CameraConfig c){
        return "ID "+c.getCameraId()+" · CPU "+c.getImageSize()+" · GPU "+c.getTextureSize()
                +" · FPS "+c.getFpsRange()+" · "+c.getFacingDirection()
                +" · Tiefe "+c.getDepthSensorUsage()+" · Stereo "+c.getStereoCameraUsage();
    }
    void inspect(Context context,Session session){
        StringBuilder out=new StringBuilder();
        Set<String> arIds=new LinkedHashSet<>();
        try{
            CameraConfig current=session.getCameraConfig();
            out.append("Aktive ARCore-Konfiguration: ").append(config(current));
            CameraConfigFilter filter=new CameraConfigFilter(session);
            filter.setFacingDirection(CameraConfig.FacingDirection.BACK);
            java.util.List<CameraConfig> available=session.getSupportedCameraConfigs(filter);
            out.append("\nARCore-Rückkamera-Konfigurationen: ").append(available.size());
            for(CameraConfig c:available){arIds.add(c.getCameraId());out.append("\n  ").append(config(c));}
            out.append("\nUnterschiedliche ARCore-Kamera-IDs: ").append(arIds.size());
        }catch(RuntimeException e){
            out.append("\nARCore-Inventar nicht vollständig: ").append(e.getClass().getSimpleName());
        }
        try{
            CameraManager manager=(CameraManager)context.getSystemService(Context.CAMERA_SERVICE);
            if(manager==null)throw new IllegalStateException("CameraManager fehlt");
            Set<String> ids=new LinkedHashSet<>(Arrays.asList(manager.getCameraIdList()));
            if(Build.VERSION.SDK_INT>=28){
                for(String id:new LinkedHashSet<>(ids)){
                    try{ids.addAll(manager.getCameraCharacteristics(id).getPhysicalCameraIds());}
                    catch(Exception ignored){}
                }
            }
            out.append("\nCamera2-Rückkameras (Sensor-Schätzung, kein Nachweis für ARCore-Auswahl):");
            for(String id:ids){
                try{
                    CameraCharacteristics c=manager.getCameraCharacteristics(id);
                    Integer facing=c.get(CameraCharacteristics.LENS_FACING);
                    if(facing==null||facing!=CameraCharacteristics.LENS_FACING_BACK)continue;
                    float[] focal=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                    SizeF sensor=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                    out.append("\n  ID ").append(id).append(arIds.contains(id)?" [ARCore]":" [nicht separat in ARCore gelistet]");
                    if(Build.VERSION.SDK_INT>=28&&!c.getPhysicalCameraIds().isEmpty())
                        out.append(" · physische IDs ").append(c.getPhysicalCameraIds());
                    if(sensor!=null&&focal!=null)for(float f:focal){
                        out.append(String.format(Locale.GERMANY," · %.2f mm: ",f))
                            .append(angle(ArCameraFieldOfView.degrees(sensor.getWidth(),f,sensor.getWidth()/2.0)))
                            .append(" × ").append(angle(ArCameraFieldOfView.degrees(sensor.getHeight(),f,sensor.getHeight()/2.0)));
                    }else out.append(" · optische Daten fehlen");
                }catch(Exception e){out.append("\n  ID ").append(id).append(" · Metadaten nicht verfügbar");}
            }
        }catch(Exception e){out.append("\nCamera2-Inventar nicht verfügbar: ").append(e.getClass().getSimpleName());}
        inventory=out.toString();
    }
    void observe(Frame frame){
        long now=android.os.SystemClock.elapsedRealtime();
        if(now<nextSample||frame.getTimestamp()<=0)return;
        nextSample=now+2000;
        try{
            if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return;
            CameraIntrinsics intrinsics=frame.getCamera().getImageIntrinsics();
            int[] size=intrinsics.getImageDimensions();
            float[] f=intrinsics.getFocalLength(),p=intrinsics.getPrincipalPoint();
            active=String.format(Locale.GERMANY,"Aktiver ARCore-CPU-Bildwinkel: %s × %s · %d × %d px · fx %.1f / fy %.1f px",
                    angle(ArCameraFieldOfView.degrees(size[0],f[0],p[0])),
                    angle(ArCameraFieldOfView.degrees(size[1],f[1],p[1])),
                    size[0],size[1],f[0],f[1]);
        }catch(RuntimeException e){active="Aktiver Bildwinkel nicht verfügbar: "+e.getClass().getSimpleName();}
    }
}
