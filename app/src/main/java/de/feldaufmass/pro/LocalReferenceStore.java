package de.feldaufmass.pro;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import org.opencv.core.*;

final class LocalReferenceStore {
    private static final int MAGIC=0x4C524631, MAGIC_CRC=0x4C524632, MAGIC_ROUTE=0x4C524633, MAGIC_VIEWS=0x4C524634, MAGIC_SCORES=0x4C524635, MAGIC_ZONES=0x4C524636, MAGIC_LONG_ROUTE=0x4C524637, MAGIC_PAGES=0x4C524638, MAGIC_EXTENDED=0x4C524639, LEGACY_MAX=20000;
    private final AtomicFile file, previous;
    // Until page-at-a-time loading is implemented, reject allocations which
    // cannot safely fit in the current process. Never treat resource pressure
    // as corruption or roll the project back to its previous generation.
    static final class MapResourceException extends IOException {
        MapResourceException(){super("Nicht genug Arbeitsspeicher für Referenzkarte");}
    }
    static boolean validStoredCount(int count,int minimum,long fileBytes,int rowBytes){
        return count>=minimum&&rowBytes>0&&(long)count*rowBytes<=fileBytes;
    }
    private static void requireWorkingMemory(long estimatedBytes) throws MapResourceException {
        Runtime runtime=Runtime.getRuntime();
        long available=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory());
        if(estimatedBytes>available/2)throw new MapResourceException();
    }
    private static final java.util.concurrent.atomic.AtomicLong REVISION=new java.util.concurrent.atomic.AtomicLong();
    private static boolean present(AtomicFile source){
        File base=source.getBaseFile();
        return base.exists()||new File(base.getPath()+".bak").exists();
    }
    boolean exists(){return present(file)||present(previous);}
    long revision(){return REVISION.get();}
    LocalReferenceStore(Context context){this(context,null);}
    LocalReferenceStore(Context context,String projectId){
        String name="opencv_experiment_v1.bin";
        if(projectId!=null){
            if(projectId.isEmpty())throw new IllegalArgumentException("Projekt fehlt");
            try{
                byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(projectId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                StringBuilder key=new StringBuilder();
                for(byte b:hash)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                name="opencv_project_"+key+".bin";
            }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        }
        previous=new AtomicFile(new File(context.getFilesDir(),name+".previous"));
        file=new AtomicFile(new File(context.getFilesDir(),name));
    }
    synchronized void save(LocalReferenceLandmarks map) throws IOException {
        save(map,null);
    }
    synchronized void save(LocalReferenceLandmarks map, java.util.List<float[]> route) throws IOException {
        if(route!=null&&route.size()>100)throw new IOException("Invalid route size");
        int n=map.points.size();
        if(n<12||n>Integer.MAX_VALUE/32||map.descriptors.rows()!=n||
           map.descriptors.cols()!=32||map.descriptors.type()!=CvType.CV_8UC1)
            throw new IOException("Invalid landmark map");
        if(present(file)){
            // Rotate only a complete, readable generation.
            boolean valid;
            try(LocalReferenceLandmarks checked=read(file,null)){valid=true;}
            catch(MapResourceException resources){throw resources;}
            catch(IOException damaged){valid=false;}
            if(valid)copy(file,previous);
        }
        FileOutputStream stream=file.startWrite();
        try {
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();
            DataOutputStream out=new DataOutputStream(new java.util.zip.CheckedOutputStream(new BufferedOutputStream(stream),crc));
            out.writeInt(MAGIC_EXTENDED);out.writeInt(n);
            byte[] row=new byte[32];
            java.util.List<java.util.List<Integer>> pages=LocalReferenceSelection.spatialPages(map.points);
            out.writeInt(pages.size());
            for(java.util.List<Integer> page:pages){
                out.writeUTF(LocalReferenceSelection.cell(map.points.get(page.get(0)),4));
                out.writeInt(page.size());
                for(int i:page){
                    Point3 p=map.points.get(i);
                    if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))
                        throw new IOException("Invalid coordinates");
                    out.writeInt(i);
                    out.writeDouble(p.x);out.writeDouble(p.y);out.writeDouble(p.z);
                    map.descriptors.get(i,0,row);out.write(row);
                }
            }
            out.writeInt(route==null?-1:route.size());
            if(route!=null){
                for(float[] p:route){
                    if(p==null||p.length!=3||!Float.isFinite(p[0])||!Float.isFinite(p[1])||!Float.isFinite(p[2]))throw new IOException("Invalid route point");
                    for(float v:p)out.writeFloat(v);
                }
            }
            out.writeInt(map.viewpoints.size());
            for(float[] pose:map.viewpoints){
                if(pose==null||pose.length!=7)throw new IOException("Invalid viewpoint");
                for(float v:pose){if(!Float.isFinite(v))throw new IOException("Invalid viewpoint");out.writeFloat(v);}
            }
            out.writeInt(map.seedCount==0?n:map.seedCount);
            for(int i=0;i<n;i++)out.writeByte(map.support(i));
            for(int i=0;i<n;i++)out.writeInt(map.anchorLevel(i));
            long checksum=crc.getValue();
            out.writeLong(checksum);
            out.flush();file.finishWrite(stream);REVISION.incrementAndGet();
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
        if(!present(previous))copy(file,previous);
    }
    synchronized LocalReferenceLandmarks load() throws IOException {
        return load(null);
    }
    synchronized java.util.ArrayList<float[]> readRoute() throws IOException {
        if(!exists())return null;
        java.util.ArrayList<float[]> route=new java.util.ArrayList<>();
        try(LocalReferenceLandmarks ignored=load(route)){return route.isEmpty()?null:route;}
    }
    private static void copy(AtomicFile source,AtomicFile target) throws IOException {
        try(InputStream in=source.openRead()){
            FileOutputStream out=target.startWrite();
            try{
                byte[] buffer=new byte[8192];
                int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                target.finishWrite(out);
            }catch(IOException|RuntimeException e){target.failWrite(out);throw e;}
        }
    }
    synchronized LocalReferenceLandmarks load(java.util.List<float[]> route) throws IOException {
        java.util.ArrayList<float[]> staged=new java.util.ArrayList<>();
        LocalReferenceLandmarks result;
        try{result=read(file,staged);}
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            if(!present(previous))throw damaged;
            staged.clear();
            result=read(previous,staged);
            try{copy(previous,file);}catch(IOException e){result.close();throw e;}
        }
        if(route!=null)route.addAll(staged);
        return result;
    }
    private LocalReferenceLandmarks read(AtomicFile source,java.util.List<float[]> route) throws IOException {
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        try(FileInputStream raw=source.openRead();
            DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(new BufferedInputStream(raw),crc))){
            long fileBytes=raw.getChannel().size();
            int version=in.readInt();
            if(version<MAGIC||version>MAGIC_EXTENDED)throw new IOException("Unknown map version");
            int n=in.readInt();
            if(!validStoredCount(n,12,fileBytes,56)||(version<MAGIC_EXTENDED&&n>LEGACY_MAX))
                throw new IOException("Invalid map size");
            if(n>Integer.MAX_VALUE/32)throw new MapResourceException();
            requireWorkingMemory((long)n*192);
            map.descriptors.create(n,32,CvType.CV_8UC1);
            byte[] row=new byte[32];
            if(version>=MAGIC_PAGES){
                // Restore original indices so seed, support and descriptor rows
                // remain aligned even when spatial pages reorder their storage.
                for(int i=0;i<n;i++)map.points.add(null);
                int pageCount=in.readInt();
                if(pageCount<1||pageCount>n)throw new IOException("Invalid spatial page count");
                int loaded=0;
                for(int page=0;page<pageCount;page++){
                    String cell=in.readUTF();
                    int count=in.readInt();
                    if(count<1||count>LocalReferenceSelection.PAGE_ROWS||count>n-loaded)
                        throw new IOException("Invalid spatial page size");
                    for(int j=0;j<count;j++){
                        int i=in.readInt();
                        if(i<0||i>=n||map.points.get(i)!=null)
                            throw new IOException("Invalid spatial row index");
                        Point3 p=readPoint(in);
                        if(!cell.equals(LocalReferenceSelection.cell(p,4)))
                            throw new IOException("Invalid spatial page coordinates");
                        in.readFully(row);map.descriptors.put(i,0,row);
                        map.points.set(i,p);
                    }
                    loaded+=count;
                }
                if(loaded!=n)throw new IOException("Incomplete spatial map");
            }else{
                for(int i=0;i<n;i++){
                    Point3 p=readPoint(in);
                    in.readFully(row);map.descriptors.put(i,0,row);
                    map.points.add(p);
                }
            }
            if(version>=MAGIC_ROUTE){
                int count=in.readInt();if(count<(version!=MAGIC_ROUTE?-1:0)||count>100)throw new IOException("Invalid route size");
                for(int i=0;i<count;i++){
                    float[] p={in.readFloat(),in.readFloat(),in.readFloat()};
                    for(float v:p)if(!Float.isFinite(v))throw new IOException("Invalid route point");
                    if(route!=null)route.add(p);
                }
            }
            if(version>=MAGIC_VIEWS){
                int count=in.readInt();
                if(!validStoredCount(count,0,fileBytes,28)||(version<MAGIC_EXTENDED&&count>LEGACY_MAX))
                    throw new IOException("Invalid viewpoint count");
                requireWorkingMemory((long)count*64);
                for(int i=0;i<count;i++){
                    float[] pose=new float[7];
                    for(int j=0;j<7;j++){pose[j]=in.readFloat();if(!Float.isFinite(pose[j]))throw new IOException("Invalid viewpoint");}
                    map.viewpoints.add(pose);
                }
            }
            map.seedCount=n;
            if(version>=MAGIC_SCORES){
                map.seedCount=in.readInt();
                if(map.seedCount<12||map.seedCount>n)throw new IOException("Invalid seed size");
                for(int i=0;i<n;i++)map.support.add(in.readUnsignedByte());
            }
            if(version>=MAGIC_ZONES){
                for(int i=0;i<n;i++){
                    int level=version==MAGIC_ZONES?in.readUnsignedByte():
                            version<MAGIC_EXTENDED?in.readUnsignedShort():in.readInt();
                    if(version<MAGIC_EXTENDED&&level==65535)level=LocalReferenceSelection.UNKNOWN_LEVEL;
                    if(level<0||(version==MAGIC_ZONES&&level>4)||(level>n&&level!=LocalReferenceSelection.UNKNOWN_LEVEL)
                            ||(i<map.seedCount)!=(level==0))
                        throw new IOException("Ungültige Zonenverknüpfung");
                    map.anchorLevels.add(level);
                }
            }
            if(version>=MAGIC_CRC){
                long expected=crc.getValue();
                if(in.readLong()!=expected)throw new IOException("Referenzdatei beschädigt");
            }
            if(in.read()!=-1)throw new IOException("Unexpected map data");
            ok=true;return map;
        }finally{if(!ok)map.close();}
    }
    private static Point3 readPoint(DataInputStream in) throws IOException {
        double x=in.readDouble(),y=in.readDouble(),z=in.readDouble();
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
            throw new IOException("Invalid coordinates");
        return new Point3(x,y,z);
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
    synchronized void clear(){previous.delete();file.delete();REVISION.incrementAndGet();}
}
