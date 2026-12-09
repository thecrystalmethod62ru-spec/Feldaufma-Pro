package de.feldaufmass.pro;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import org.opencv.core.*;

final class LocalReferenceStore {
    private static final int MAGIC=0x4C524631, MAGIC_CRC=0x4C524632, MAGIC_ROUTE=0x4C524633, MAX=20000;
    private final AtomicFile file;
    private LocalReferenceStore(File path){file=new AtomicFile(path);}
    // Supplemental maps are isolated from the original reference and its fingerprint.
    LocalReferenceStore supplement(String baseFingerprint,int index){
        if(baseFingerprint==null||baseFingerprint.isEmpty()||index<0)throw new IllegalArgumentException("Invalid reference segment");
        try{
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(baseFingerprint.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder key=new StringBuilder();for(byte b:digest)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return new LocalReferenceStore(new File(file.getBaseFile().getPath()+".segment."+key+"."+index));
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    LocalReferenceStore(Context context){
        file=new AtomicFile(new File(context.getFilesDir(),"opencv_experiment_v1.bin"));
    }
    // Production references must never overwrite the isolated experiment or another project.
    LocalReferenceStore(Context context, String projectId){
        if(projectId==null||projectId.trim().isEmpty())throw new IllegalArgumentException("Project ID required");
        try{
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256")
                .digest(projectId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder key=new StringBuilder();
            for(byte b:digest)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            file=new AtomicFile(new File(context.getFilesDir(),"opencv_project_"+key+".bin"));
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    synchronized boolean deleteProjectMaps(){
        File base=file.getBaseFile();
        File[] entries=base.getParentFile().listFiles();if(entries==null)return false;
        boolean ok=true;
        for(File entry:entries){String name=entry.getName(),prefix=base.getName();
            if(name.equals(prefix)||name.equals(prefix+".bak")||name.equals(prefix+".new")||name.startsWith(prefix+".segment.")){
                if(!entry.isFile()||(!entry.delete()&&entry.exists()))ok=false;
            }
        }
        return ok;
    }
    synchronized boolean exists(){return file.getBaseFile().isFile();}
    synchronized void save(LocalReferenceLandmarks map) throws IOException {
        save(map,null);
    }
    synchronized void save(LocalReferenceLandmarks map, java.util.List<float[]> route) throws IOException {
        if(route!=null&&route.size()>100)throw new IOException("Invalid route size");
        int n=map.points.size();
        if(n<12||n>MAX||map.descriptors.rows()!=n||
           map.descriptors.cols()!=32||map.descriptors.type()!=CvType.CV_8UC1)
            throw new IOException("Invalid landmark map");
        FileOutputStream stream=file.startWrite();
        try {
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();
            DataOutputStream out=new DataOutputStream(new java.util.zip.CheckedOutputStream(stream,crc));
            out.writeInt(route==null?MAGIC_CRC:MAGIC_ROUTE);out.writeInt(n);
            byte[] row=new byte[32];
            for(int i=0;i<n;i++){
                Point3 p=map.points.get(i);
                if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))
                    throw new IOException("Invalid coordinates");
                out.writeDouble(p.x);out.writeDouble(p.y);out.writeDouble(p.z);
                map.descriptors.get(i,0,row);out.write(row);
            }
            if(route!=null){
                out.writeInt(route.size());
                for(float[] p:route){
                    if(p==null||p.length!=3||!Float.isFinite(p[0])||!Float.isFinite(p[1])||!Float.isFinite(p[2]))throw new IOException("Invalid route point");
                    for(float v:p)out.writeFloat(v);
                }
            }
            long checksum=crc.getValue();
            out.writeLong(checksum);
            out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
    }
    synchronized LocalReferenceLandmarks load() throws IOException {
        return load(null);
    }
    synchronized java.util.ArrayList<float[]> readRoute() throws IOException {
        try(DataInputStream in=new DataInputStream(file.openRead())){
            if(in.readInt()!=MAGIC_ROUTE)return null;
        }catch(FileNotFoundException e){return null;}
        java.util.ArrayList<float[]> route=new java.util.ArrayList<>();
        try(LocalReferenceLandmarks ignored=load(route)){return route;}
    }
    private LocalReferenceLandmarks load(java.util.List<float[]> route) throws IOException {
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        try(DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(file.openRead(),crc))){
            int version=in.readInt();
            if(version!=MAGIC && version!=MAGIC_CRC && version!=MAGIC_ROUTE)throw new IOException("Unknown map version");
            int n=in.readInt();
            if(n<12||n>MAX)throw new IOException("Invalid map size");
            map.descriptors.create(n,32,CvType.CV_8UC1);
            byte[] row=new byte[32];
            for(int i=0;i<n;i++){
                double x=in.readDouble(),y=in.readDouble(),z=in.readDouble();
                if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
                    throw new IOException("Invalid coordinates");
                in.readFully(row);map.descriptors.put(i,0,row);
                map.points.add(new Point3(x,y,z));
            }
            if(version==MAGIC_ROUTE){
                int count=in.readInt();if(count<0||count>100)throw new IOException("Invalid route size");
                for(int i=0;i<count;i++){
                    float[] p={in.readFloat(),in.readFloat(),in.readFloat()};
                    for(float v:p)if(!Float.isFinite(v))throw new IOException("Invalid route point");
                    if(route!=null)route.add(p);
                }
            }
            if(version==MAGIC_CRC||version==MAGIC_ROUTE){
                long expected=crc.getValue();
                if(in.readLong()!=expected)throw new IOException("Referenzdatei beschädigt");
            }
            if(in.read()!=-1)throw new IOException("Unexpected map data");
            ok=true;return map;
        }finally{if(!ok)map.close();}
    }
    // A draft journal must belong to exactly this saved reference, not a later rescan.
    synchronized String fingerprint() throws IOException {
        try {
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            try(InputStream in=file.openRead()){
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1)digest.update(buffer,0,count);
            }
            return android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP);
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }
    synchronized void clear(){file.delete();}
}
