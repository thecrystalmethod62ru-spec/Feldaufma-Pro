package de.feldaufmass.pro;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import org.opencv.core.*;

final class LocalReferenceStore {
    private static final int MAGIC=0x4C524631, MAGIC_CRC=0x4C524632, MAGIC_ROUTE=0x4C524633, MAGIC_VIEWS=0x4C524634, MAGIC_SCORES=0x4C524635, MAGIC_ZONES=0x4C524636, MAGIC_LONG_ROUTE=0x4C524637, MAGIC_PAGES=0x4C524638, MAGIC_EXTENDED=0x4C524639, MAGIC_RISK=0x4C52463A, LEGACY_MAX=20000;
    private final AtomicFile file, previous, indexFile;
    private final LocalReferenceChunks chunks;
    private final File photoDirectory,coverageDirectory;
    private final LocalReferencePhotoIndex photoIndex;
    private SpatialIndex spatialIndex;
    // Shared across store instances, including the project deletion path.
    private static final Object IO_LOCK=new Object();
    // Capture and recovery use different store instances for the same project.
    // Share invalidations, without retaining indexes of closed projects.
    private static final java.util.HashMap<String,java.lang.ref.WeakReference<LocalReferencePhotoIndex>> PHOTO_INDEXES=new java.util.HashMap<>();
    private static LocalReferencePhotoIndex sharedPhotoIndex(File directory){synchronized(IO_LOCK){
        PHOTO_INDEXES.entrySet().removeIf(e->e.getValue().get()==null);
        String key=directory.getAbsolutePath();
        java.lang.ref.WeakReference<LocalReferencePhotoIndex> ref=PHOTO_INDEXES.get(key);
        LocalReferencePhotoIndex index=ref==null?null:ref.get();
        if(index==null){index=new LocalReferencePhotoIndex();PHOTO_INDEXES.put(key,new java.lang.ref.WeakReference<>(index));}
        return index;
    }}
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
    boolean exists(){synchronized(IO_LOCK){return present(file)||present(previous);}}
    long revision(){return currentRevision();}
    static long currentRevision(){return REVISION.get();}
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
        indexFile=new AtomicFile(new File(context.getFilesDir(),name+".index"));
        chunks=new LocalReferenceChunks(new File(context.getFilesDir(),name+".blocks"));
        photoDirectory=new File(context.getNoBackupFilesDir(),name+".photos");
        coverageDirectory=new File(context.getNoBackupFilesDir(),name+".coverage");
        photoIndex=sharedPhotoIndex(photoDirectory);
    }
    void saveIfRevision(LocalReferenceLandmarks map,java.util.List<float[]> route,long expected) throws IOException {synchronized(IO_LOCK){
        if(revision()!=expected)throw new IOException("Referenzkarte wurde geändert");
        save(map,route);
    }}
    void save(LocalReferenceLandmarks map) throws IOException {synchronized(IO_LOCK){
        save(map,null);
    }}
    void save(LocalReferenceLandmarks map, java.util.List<float[]> route) throws IOException {synchronized(IO_LOCK){
        if(route!=null&&route.size()>100)throw new IOException("Invalid route size");
        int n=map.points.size();
        if(n<12||n>Integer.MAX_VALUE/32||map.descriptors.rows()!=n||
           map.descriptors.cols()!=32||map.descriptors.type()!=CvType.CV_8UC1)
            throw new IOException("Invalid landmark map");
        int seed=map.seedCount==0?n:map.seedCount;
        if(seed<12||seed>n)throw new IOException("Invalid seed");
        for(int i=0;i<n;i++){
            int support=map.support(i);
            LocalReferenceChainRisk risk=map.chainRisk(i);
            if(support<0||support>255||!validLevel(map.anchorLevel(i),i,seed,n)
                    ||!LocalReferenceChainRisk.valid(risk.metres,risk.radians))
                throw new IOException("Invalid landmark metadata");
        }
        if(present(file)){
            // Rotate only a complete, readable generation.
            boolean valid;
            try(SpatialSnapshot checked=readNear(file,new double[3],0,1)){valid=true;}
            catch(MapResourceException resources){throw resources;}
            catch(IOException damaged){valid=false;}
            if(valid)copy(file,previous);
        }
        try(LocalReferenceChunks.Writer stream=chunks.writer()) {
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();
            DataOutputStream out=new DataOutputStream(new java.util.zip.CheckedOutputStream(new BufferedOutputStream(stream),crc));
            out.writeInt(MAGIC_RISK);out.writeInt(n);
            byte[] row=new byte[32];
            java.util.List<java.util.List<Integer>> pages=LocalReferenceSelection.spatialPages(map.points);
            out.writeInt(pages.size());
            out.flush(); // keep changing header separate from immutable spatial pages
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
                out.flush(); // each page can be reused independently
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
            out.flush();
            for(int i=0;i<n;i++){
                LocalReferenceChainRisk risk=map.chainRisk(i);
                out.writeDouble(risk.metres);out.writeDouble(risk.radians);
            }
            long checksum=crc.getValue();
            out.writeLong(checksum);
            out.flush();stream.commit(file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();
        }
        if(!present(previous))copy(file,previous);
        try{chunks.prune(file,previous);}
        catch(IOException cleanup){android.util.Log.w("OpenCVStore","Reference cleanup deferred",cleanup);}
    }}
    // A sparse extension contains only new rows and metadata updates by
    // persistent row index. Old spatial pages are copied without a full Mat.
    static final class Extension {
        final long revision;
        final int total;
        final LocalReferenceLandmarks additions;
        final java.util.Set<Integer> confirmed=new java.util.HashSet<>();
        final java.util.Map<Integer,Integer> levels=new java.util.HashMap<>();
        final java.util.Map<Integer,LocalReferenceChainRisk> risks=new java.util.HashMap<>();
        Extension(long revision,int total,LocalReferenceLandmarks additions){
            this.revision=revision;this.total=total;this.additions=additions;
        }
    }

    void append(Extension delta) throws IOException {synchronized(IO_LOCK){
        if(delta.revision!=revision())throw new IOException("Referenzkarte wurde geändert");
        LocalReferenceLandmarks fresh=delta.additions;
        int added=fresh.points.size();
        if(added>0&&(fresh.descriptors.rows()!=added||fresh.descriptors.cols()!=32
                ||fresh.descriptors.type()!=CvType.CV_8UC1))throw new IOException("Invalid extension descriptors");
        if(delta.total<12||added>Integer.MAX_VALUE-delta.total)throw new IOException("Invalid extension size");
        int total=delta.total+added;
        for(int j:delta.confirmed)if(j<0||j>=delta.total)throw new IOException("Invalid support index");
        for(int j:delta.levels.keySet())if(j<0||j>=delta.total)throw new IOException("Invalid level index");
        for(int j:delta.risks.keySet())if(j<0||j>=delta.total)throw new IOException("Invalid risk index");
        java.util.List<java.util.List<Integer>> extra=LocalReferenceSelection.spatialPages(fresh.points);
        java.util.zip.CRC32 oldCrc=new java.util.zip.CRC32(),newCrc=new java.util.zip.CRC32();
        try(LocalReferenceChunks.SnapshotInput raw=chunks.open(file);
            DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(new BufferedInputStream(raw),oldCrc));
            LocalReferenceChunks.Writer stream=chunks.writer()){
            stream.reuseVerifiedFrom(raw);
            if(in.readInt()!=MAGIC_RISK||in.readInt()!=delta.total)throw new IOException("Reference version changed");
            int pages=in.readInt();
            if(pages<1||pages>delta.total||pages>Integer.MAX_VALUE-extra.size())throw new IOException("Invalid pages");
            requireWorkingMemory(((long)delta.total+7)/8+1024*1024);
            // Stage offsets for the next generation while the old generation
            // is fully verified. Never publish them before manifest commit.
            SpatialIndex nextIndex=null;
            try{
                requireWorkingMemory((long)(pages+extra.size())*256);
                nextIndex=new SpatialIndex(revision()+1,total,null);
            }catch(MapResourceException unavailable){/* optional index */}
            long offset=12;
            java.util.BitSet seen=new java.util.BitSet(delta.total);
            DataOutputStream out=new DataOutputStream(new java.util.zip.CheckedOutputStream(new BufferedOutputStream(stream),newCrc));
            out.writeInt(MAGIC_RISK);out.writeInt(total);out.writeInt(pages+extra.size());out.flush();
            byte[] row=new byte[32];
            byte[] pageBytes=new byte[LocalReferenceSelection.PAGE_ROWS*60];
            java.nio.ByteBuffer pageBuffer=java.nio.ByteBuffer.wrap(pageBytes);
            int loaded=0;
            for(int page=0;page<pages;page++){
                String key=in.readUTF();int count=in.readInt();
                if(count<1||count>LocalReferenceSelection.PAGE_ROWS||count>delta.total-loaded)
                    throw new IOException("Invalid spatial page");
                offset+=2L+key.length()+4;
                if(nextIndex!=null)nextIndex.pages.computeIfAbsent(key,k->new java.util.ArrayList<>()).add(new IndexedPage(offset,count));
                int size=count*60;offset+=size;
                in.readFully(pageBytes,0,size);
                pageBuffer.position(0);pageBuffer.limit(size);
                for(int j=0;j<count;j++){
                    int index=pageBuffer.getInt();
                    if(index<0||index>=delta.total||seen.get(index))throw new IOException("Invalid row index");
                    seen.set(index);
                    Point3 point=new Point3(pageBuffer.getDouble(),pageBuffer.getDouble(),pageBuffer.getDouble());
                    if(!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z)
                            ||!key.equals(LocalReferenceSelection.cell(point,4)))throw new IOException("Invalid spatial page coordinates");
                    pageBuffer.position(pageBuffer.position()+32);
                }
                // Copy verified payload bytes directly instead of serializing
                // every unchanged coordinate and descriptor again.
                out.writeUTF(key);out.writeInt(count);out.write(pageBytes,0,size);
                loaded+=count;out.flush();
            }
            if(loaded!=delta.total)throw new IOException("Incomplete spatial map");
            for(java.util.List<Integer> page:extra){
                String key=LocalReferenceSelection.cell(fresh.points.get(page.get(0)),4);
                out.writeUTF(key);out.writeInt(page.size());
                offset+=2L+key.length()+4;
                if(nextIndex!=null)nextIndex.pages.computeIfAbsent(key,k->new java.util.ArrayList<>()).add(new IndexedPage(offset,page.size()));
                offset+=60L*page.size();
                for(int j:page){
                    Point3 p=fresh.points.get(j);
                    if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))throw new IOException("Invalid coordinates");
                    out.writeInt(delta.total+j);out.writeDouble(p.x);out.writeDouble(p.y);out.writeDouble(p.z);
                    fresh.descriptors.get(j,0,row);out.write(row);
                }
                out.flush();
            }
            int routeCount=in.readInt();
            if(routeCount< -1||routeCount>100)throw new IOException("Invalid route size");
            out.writeInt(routeCount);
            if(nextIndex!=null)nextIndex.route=new java.util.ArrayList<>();
            for(int i=0;i<routeCount;i++){
                float[] p=new float[3];
                for(int j=0;j<3;j++){float v=in.readFloat();if(!Float.isFinite(v))throw new IOException("Invalid route");out.writeFloat(v);p[j]=v;}
                if(nextIndex!=null)nextIndex.route.add(p);
            }
            int views=in.readInt();
            if(!validStoredCount(views,0,raw.size,28)||fresh.viewpoints.size()>Integer.MAX_VALUE-views)throw new IOException("Invalid views");
            int totalViews=views+fresh.viewpoints.size();
            out.writeInt(totalViews);
            offset+=8L+Math.max(0,routeCount)*12L;
            if(nextIndex!=null){
                try{requireWorkingMemory((long)totalViews*12);}
                catch(MapResourceException unavailable){nextIndex=null;}
            }
            float[] pose=new float[7];
            for(int i=0;i<views;i++){
                for(int j=0;j<7;j++){float v=in.readFloat();if(!Float.isFinite(v))throw new IOException("Invalid viewpoint");out.writeFloat(v);pose[j]=v;}
                if(nextIndex!=null){
                    try{nextIndex.addView(LocalReferenceSelection.cell(new Point3(pose[0],pose[1],pose[2]),4),offset+28L*i);}
                    catch(MapResourceException unavailable){nextIndex=null;}
                }
            }
            for(int i=0;i<fresh.viewpoints.size();i++){
                float[] p=fresh.viewpoints.get(i);
                if(p==null||p.length!=7)throw new IOException("Invalid viewpoint");
                for(float v:p){if(!Float.isFinite(v))throw new IOException("Invalid viewpoint");out.writeFloat(v);}
                if(nextIndex!=null){
                    try{nextIndex.addView(LocalReferenceSelection.cell(new Point3(p[0],p[1],p[2]),4),offset+28L*(views+i));}
                    catch(MapResourceException unavailable){nextIndex=null;}
                }
            }
            int seed=in.readInt();if(seed<12||seed>delta.total)throw new IOException("Invalid seed");
            out.writeInt(seed);
            if(nextIndex!=null){
                nextIndex.seed=seed;
                nextIndex.supportOffset=offset+28L*totalViews+4;
                nextIndex.levelOffset=nextIndex.supportOffset+total;
                nextIndex.riskOffset=nextIndex.levelOffset+4L*total;
            }
            for(int i=0;i<delta.total;i++){
                int support=in.readUnsignedByte();
                out.writeByte(delta.confirmed.contains(i)?Math.min(255,support+1):support);
            }
            for(int i=0;i<added;i++)out.writeByte(fresh.support(i));
            for(int i=0;i<delta.total;i++){
                int old=in.readInt();
                if(!validLevel(old,i,seed,delta.total))throw new IOException("Invalid level");
                int level=Math.min(old,delta.levels.getOrDefault(i,old));
                if(!validLevel(level,i,seed,total))throw new IOException("Invalid new level");
                out.writeInt(level);
            }
            for(int i=0;i<added;i++){
                int level=fresh.anchorLevel(i);
                if(!validLevel(level,delta.total+i,seed,total))throw new IOException("Invalid appended level");
                out.writeInt(level);
            }
            out.flush();
            for(int i=0;i<delta.total;i++){
                LocalReferenceChainRisk old=readRisk(in),candidate=delta.risks.get(i);
                LocalReferenceChainRisk risk=candidate!=null&&candidate.betterThan(old)?candidate:old;
                out.writeDouble(risk.metres);out.writeDouble(risk.radians);
            }
            for(int i=0;i<added;i++){
                LocalReferenceChainRisk risk=fresh.chainRisk(i);
                out.writeDouble(risk.metres);out.writeDouble(risk.radians);
            }
            long expected=oldCrc.getValue();
            if(in.readLong()!=expected||in.read()!=-1)throw new IOException("Referenzdatei beschädigt");
            // Publish only after validating the entire old generation.
            out.writeLong(newCrc.getValue());out.flush();
            copy(file,previous);stream.commit(file);
            long committedRevision=REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();
            if(nextIndex!=null&&nextIndex.revision==committedRevision){
                try{
                    LocalReferenceChunks.RandomReader reader=chunks.openRandom(file);
                    long expectedBytes=nextIndex.riskOffset+16L*total+8;
                    if(reader!=null&&reader.size==expectedBytes){
                        nextIndex.reader=reader;
                        spatialIndex=nextIndex;persistIndex(nextIndex);
                    }
                }catch(IOException unavailable){
                    // The save has already committed. A later read can rebuild
                    // the optional index; do not report the save as failed.
                    android.util.Log.w("OpenCVStore","Index rebuild deferred",unavailable);
                }
            }
        }
        try{chunks.prune(file,previous);}
        catch(IOException cleanup){android.util.Log.w("OpenCVStore","Reference cleanup deferred",cleanup);}
    }}
    private static boolean validLevel(int level,int index,int seed,int total){
        return level>=0&&(level<=total||level==LocalReferenceSelection.UNKNOWN_LEVEL)
                &&(index<seed)==(level==0);
    }

    LocalReferenceLandmarks load() throws IOException {synchronized(IO_LOCK){
        return load(null);
    }}
    java.util.ArrayList<float[]> readRoute() throws IOException {synchronized(IO_LOCK){
        if(!exists())return null;
        try(SpatialSnapshot snapshot=loadMetadata()){
            return snapshot.route.isEmpty()?null:new java.util.ArrayList<>(snapshot.route);
        }
    }}
    private static void copy(AtomicFile source,AtomicFile target) throws IOException {
        try(InputStream in=source.openRead()){
            FileOutputStream out=target.startWrite();
            try{
                byte[] buffer=new byte[8192];
                int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                out.getFD().sync();target.finishWrite(out);
            }catch(IOException|RuntimeException e){target.failWrite(out);throw e;}
        }
    }
    LocalReferenceLandmarks load(java.util.List<float[]> route) throws IOException {synchronized(IO_LOCK){
        java.util.ArrayList<float[]> staged=new java.util.ArrayList<>();
        LocalReferenceLandmarks result;
        try{result=read(file,staged);}
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            if(!present(previous))throw damaged;
            staged.clear();
            result=read(previous,staged);
            try{copy(previous,file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();}catch(IOException e){result.close();throw e;}
        }
        if(route!=null)route.addAll(staged);
        return result;
    }}
    private LocalReferenceLandmarks read(AtomicFile source,java.util.List<float[]> route) throws IOException {
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        try(LocalReferenceChunks.SnapshotInput raw=chunks.open(source);
            DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(new BufferedInputStream(raw),crc))){
            long fileBytes=raw.size;
            int version=in.readInt();
            if(version<MAGIC||version>MAGIC_RISK)throw new IOException("Unknown map version");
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
            if(version>=MAGIC_RISK){
                for(int i=0;i<n;i++)map.chainRisks.add(readRisk(in));
            }
            if(version>=MAGIC_CRC){
                long expected=crc.getValue();
                if(in.readLong()!=expected)throw new IOException("Referenzdatei beschädigt");
            }
            if(in.read()!=-1)throw new IOException("Unexpected map data");
            ok=true;return map;
        }finally{if(!ok)map.close();}
    }
    static final class SpatialSnapshot implements AutoCloseable {
        final LocalReferenceLandmarks map;
        final int total;
        final java.util.List<float[]> route;
        final java.util.List<Integer> original=new java.util.ArrayList<>();
        boolean streaming;
        int[] globalReverse;
        long revision;
        SpatialSnapshot(LocalReferenceLandmarks map,int total,java.util.List<float[]> route){
            this.map=map;this.total=total;this.route=route;
        }
        @Override public void close(){map.close();}
    }
    private static final class SpatialRow {
        final int index;
        final Point3 point;
        final byte[] descriptor;
        final double distance;
        SpatialRow(int index,Point3 point,byte[] descriptor,double distance){
            this.index=index;this.point=point;this.descriptor=descriptor;this.distance=distance;
        }
    }
    // Rank the two nearest reference descriptors per camera feature across
    // ALL blocks. Keep their exact distances, even when only the best row
    // needs to be materialized for subsequent mutual and geometric checks.
    static final class GlobalRank {
        final int[] first,second,firstDistance,secondDistance;
        GlobalRank(int count){
            first=new int[count];second=new int[count];
            firstDistance=new int[count];secondDistance=new int[count];
            java.util.Arrays.fill(first,-1);java.util.Arrays.fill(second,-1);
            java.util.Arrays.fill(firstDistance,257);java.util.Arrays.fill(secondDistance,257);
        }
        int[] verifiedReverse(java.util.Map<Integer,Integer> local){
            int[] reverse=new int[first.length];
            java.util.Arrays.fill(reverse,-1);
            for(int i=0;i<first.length;i++){
                if(unambiguous(i))
                    reverse[i]=local.getOrDefault(first[i],-1);
            }
            return reverse;
        }
        boolean unambiguous(int i){return first[i]>=0&&second[i]>=0&&4*firstDistance[i]<3*secondDistance[i];}
        void offer(int query,int index,int distance){
            if(index==first[query]||index==second[query])return;
            if(distance<firstDistance[query]||(distance==firstDistance[query]&&index<first[query])){
                second[query]=first[query];secondDistance[query]=firstDistance[query];
                first[query]=index;firstDistance[query]=distance;
            }else if(distance<secondDistance[query]||(distance==secondDistance[query]&&index<second[query])){
                second[query]=index;secondDistance[query]=distance;
            }
        }
    }
    private static final class GlobalCollector implements AutoCloseable {
        static final int BLOCK_ROWS=4096;
        final byte[] packed=new byte[BLOCK_ROWS*32];
        final Mat query,block=new Mat();
        final org.opencv.features2d.DescriptorMatcher matcher=
                org.opencv.features2d.DescriptorMatcher.create(org.opencv.features2d.DescriptorMatcher.BRUTEFORCE_HAMMING);
        final GlobalRank rank;
        final int[] pendingIds=new int[BLOCK_ROWS];
        final Point3[] pendingPoints=new Point3[BLOCK_ROWS];
        int pendingCount;
        final java.util.Map<Integer,SpatialRow> retained=new java.util.HashMap<>();
        GlobalCollector(Mat query){this.query=query;rank=new GlobalRank(query.rows());}
        void add(int index,Point3 p,byte[] descriptor){
            pendingIds[pendingCount]=index;pendingPoints[pendingCount]=p;
            System.arraycopy(descriptor,0,packed,pendingCount*32,32);
            if(++pendingCount==BLOCK_ROWS)flush();
        }
        void addCachedBlock(byte[] descriptors,int first,int count){
            if(pendingCount!=0||count<1||count>BLOCK_ROWS)throw new IllegalArgumentException("Invalid cached batch");
            System.arraycopy(descriptors,first*32,packed,0,count*32);
            for(int i=0;i<count;i++)pendingIds[i]=first+i;
            pendingCount=count;flush();
        }
        void flush(){
            if(pendingCount==0)return;
            block.create(pendingCount,32,CvType.CV_8UC1);
            block.put(0,0,pendingCount==BLOCK_ROWS?packed:java.util.Arrays.copyOf(packed,pendingCount*32));
            java.util.List<MatOfDMatch> pairs=new java.util.ArrayList<>();
            try{
                matcher.knnMatch(query,block,pairs,Math.min(2,pendingCount));
                for(MatOfDMatch pair:pairs)for(DMatch m:pair.toArray()){
                    rank.offer(m.queryIdx,pendingIds[m.trainIdx],(int)m.distance);
                }
                java.util.Set<Integer> keep=new java.util.HashSet<>();
                for(int i=0;i<rank.first.length;i++){
                    if(rank.first[i]>=0)keep.add(rank.first[i]);
                }
                retained.keySet().retainAll(keep);
                for(int i=0;i<pendingCount;i++)if(keep.contains(pendingIds[i])){
                    int id=pendingIds[i];
                    retained.put(id,new SpatialRow(id,pendingPoints[i],
                        java.util.Arrays.copyOfRange(packed,i*32,(i+1)*32),0));
                }
            }finally{
                for(MatOfDMatch pair:pairs)pair.release();
                java.util.Arrays.fill(pendingPoints,0,pendingCount,null);pendingCount=0;
            }
        }
        java.util.List<SpatialRow> finish(){
            flush();
            java.util.Set<Integer> accepted=new java.util.HashSet<>();
            for(int i=0;i<rank.first.length;i++)if(rank.unambiguous(i))accepted.add(rank.first[i]);
            retained.keySet().retainAll(accepted);
            return new java.util.ArrayList<>(retained.values());
        }
        int[] reverse(java.util.List<SpatialRow> rows){
            java.util.Map<Integer,Integer> local=new java.util.HashMap<>();
            for(int i=0;i<rows.size();i++)local.put(rows.get(i).index,i);
            return rank.verifiedReverse(local);
        }
        @Override public void close(){block.release();matcher.clear();java.util.Arrays.fill(pendingPoints,null);pendingCount=0;retained.clear();}
    }
    private static final class IndexedPage {
        final long offset;
        final int count;
        IndexedPage(long offset,int count){this.offset=offset;this.count=count;}
    }
    // Optional bounded accelerator only. Larger maps still use the exact streaming matcher.
    private static final long GLOBAL_CACHE_BYTES=12L*1024*1024;
    private static final class GlobalDescriptorCache {
        final byte[] descriptors;
        final long[] offsets;
        GlobalDescriptorCache(int rows){descriptors=new byte[rows*32];offsets=new long[rows];}
        void put(int id,long offset,byte[] descriptor){
            System.arraycopy(descriptor,0,descriptors,id*32,32);offsets[id]=offset;
        }
    }
    // Primitive offsets avoid a boxed Long and an object reference for every
    // stored camera pose. On-disk index encoding remains unchanged.
    static final class ViewOffsets {
        private long[] values;
        private int size;
        ViewOffsets(){this(1);}
        ViewOffsets(int capacity){values=new long[capacity];}
        int size(){return size;}
        boolean isEmpty(){return size==0;}
        long get(int position){
            if(position<0||position>=size)throw new IndexOutOfBoundsException();
            return values[position];
        }
        void add(long offset) throws MapResourceException {
            if(size==values.length){
                int growth=Math.max(1,size/2);
                int capacity=(int)Math.min(Integer.MAX_VALUE-8L,(long)size+growth);
                if(capacity<=size)throw new MapResourceException();
                // Account for the new array while the old one is still live.
                if(capacity>=1024)requireWorkingMemory(8L*capacity);
                values=java.util.Arrays.copyOf(values,capacity);
            }
            values[size++]=offset;
        }
    }
    private static final class SpatialIndex {
        final long revision;
        final int total;
        LocalReferenceChunks.RandomReader reader;
        final java.util.Map<String,java.util.List<IndexedPage>> pages=new java.util.HashMap<>();
        final java.util.Map<String,ViewOffsets> views=new java.util.HashMap<>();
        java.util.List<float[]> route;
        long supportOffset,levelOffset,riskOffset;
        int seed;
        GlobalDescriptorCache globalCache;
        boolean fromDisk;
        SpatialIndex(long revision,int total,LocalReferenceChunks.RandomReader reader){
            this.revision=revision;this.total=total;this.reader=reader;
        }
        void addView(String key,long offset) throws MapResourceException {
            ViewOffsets offsets=views.get(key);
            if(offsets==null){
                // Sparse maps have per-cell overhead as well as pose offsets.
                if((views.size()&127)==0)requireWorkingMemory(128L*256);
                offsets=new ViewOffsets();
                views.put(key,offsets);
            }
            offsets.add(offset);
        }
    }
    // The disk index is a disposable acceleration cache. It is bound to the
    // checksum of the exact immutable manifest and has its own SHA-256 footer.
    private static final int INDEX_MAGIC=0x4c524931;
    private static java.security.MessageDigest indexDigest(){
        try{return java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private void persistIndex(SpatialIndex index){
        byte[] identity=index.reader.identity();
        if(identity==null)return; // old unchecked manifests are not persisted
        FileOutputStream raw=null;
        try{
            raw=indexFile.startWrite();
            java.security.MessageDigest digest=indexDigest();
            java.security.DigestOutputStream checked=new java.security.DigestOutputStream(new BufferedOutputStream(raw),digest);
            DataOutputStream out=new DataOutputStream(checked);
            out.writeInt(INDEX_MAGIC);out.write(identity);
            out.writeInt(index.total);out.writeLong(index.reader.size);out.writeInt(index.seed);
            out.writeLong(index.supportOffset);out.writeLong(index.levelOffset);out.writeLong(index.riskOffset);
            out.writeInt(index.route.size());
            for(float[] p:index.route)for(float v:p)out.writeFloat(v);
            out.writeInt(index.pages.size());
            for(java.util.Map.Entry<String,java.util.List<IndexedPage>> entry:index.pages.entrySet()){
                out.writeUTF(entry.getKey());out.writeInt(entry.getValue().size());
                for(IndexedPage page:entry.getValue()){out.writeLong(page.offset);out.writeInt(page.count);}
            }
            out.writeInt(index.views.size());
            for(java.util.Map.Entry<String,ViewOffsets> entry:index.views.entrySet()){
                ViewOffsets offsets=entry.getValue();
                out.writeUTF(entry.getKey());out.writeInt(offsets.size());
                for(int i=0;i<offsets.size();i++)out.writeLong(offsets.get(i));
            }
            byte[] checksum=digest.digest();checked.on(false);out.write(checksum);out.flush();
            raw.getFD().sync();indexFile.finishWrite(raw);
        }catch(IOException|RuntimeException failure){
            if(raw!=null)indexFile.failWrite(raw);
            android.util.Log.w("OpenCVStore","Persistent index unavailable",failure);
        }
    }
    private static void validateIndexKey(String key) throws IOException {
        String[] parts=key.split(":",-1);
        if(parts.length!=3)throw new IOException("Invalid index cell");
        try{
            for(String part:parts)if(!Long.toString(Long.parseLong(part)).equals(part))
                throw new IOException("Invalid index coordinate");
        }catch(NumberFormatException e){throw new IOException("Invalid index coordinate",e);}
    }
    private SpatialIndex readPersistedIndex() throws IOException {
        LocalReferenceChunks.RandomReader reader=chunks.openRandom(file);
        if(reader==null||reader.identity()==null)throw new IOException("Unchecked reference manifest");
        try(FileInputStream raw=indexFile.openRead()){
            long bytes=raw.getChannel().size();
            if(bytes<120||bytes>Long.MAX_VALUE/8)throw new IOException("Invalid index length");
            requireWorkingMemory(bytes*8L);
            java.security.MessageDigest digest=indexDigest();
            java.security.DigestInputStream checked=new java.security.DigestInputStream(new BufferedInputStream(raw),digest);
            DataInputStream in=new DataInputStream(checked);
            if(in.readInt()!=INDEX_MAGIC)throw new IOException("Unknown index version");
            byte[] identity=new byte[32];in.readFully(identity);
            if(!java.security.MessageDigest.isEqual(identity,reader.identity()))throw new IOException("Stale spatial index");
            int total=in.readInt();long size=in.readLong();int seed=in.readInt();
            if(total<12||seed<12||seed>total||size!=reader.size||!validStoredCount(total,12,size,60))
                throw new IOException("Invalid index dimensions");
            SpatialIndex index=new SpatialIndex(revision(),total,reader);index.seed=seed;
            index.supportOffset=in.readLong();index.levelOffset=in.readLong();index.riskOffset=in.readLong();
            if(index.supportOffset<12||index.supportOffset>size||index.levelOffset!=index.supportOffset+total
                    ||index.riskOffset!=index.levelOffset+4L*total||index.riskOffset+16L*total+8!=size)
                throw new IOException("Invalid index metadata offsets");
            int routeCount=in.readInt();
            if(routeCount<0||routeCount>100)throw new IOException("Invalid index route");
            index.route=new java.util.ArrayList<>();
            for(int i=0;i<routeCount;i++){
                float[] p=new float[3];
                for(int j=0;j<3;j++){p[j]=in.readFloat();if(!Float.isFinite(p[j]))throw new IOException("Invalid index route");}
                index.route.add(p);
            }
            int cells=in.readInt();
            if(!validStoredCount(cells,1,bytes,18)||cells>total)throw new IOException("Invalid index cells");
            int pageCount=0,rows=0;
            java.util.TreeMap<Long,Long> spans=new java.util.TreeMap<>();
            for(int i=0;i<cells;i++){
                String key=in.readUTF();validateIndexKey(key);
                int count=in.readInt();
                if(!validStoredCount(count,1,bytes,12)||count>total-pageCount||index.pages.containsKey(key))
                    throw new IOException("Invalid indexed pages");
                java.util.List<IndexedPage> pages=new java.util.ArrayList<>();
                for(int j=0;j<count;j++){
                    long offset=in.readLong();int n=in.readInt();
                    long start=offset-6-key.length();
                    if(n<1||n>LocalReferenceSelection.PAGE_ROWS||n>total-rows||start<12
                            ||offset>index.supportOffset-60L*n||spans.put(start,offset+60L*n)!=null)
                        throw new IOException("Invalid page offset");
                    pages.add(new IndexedPage(offset,n));rows+=n;pageCount++;
                }
                index.pages.put(key,pages);
            }
            if(rows!=total)throw new IOException("Incomplete index rows");
            long end=12;
            for(java.util.Map.Entry<Long,Long> span:spans.entrySet()){
                if(span.getKey()!=end)throw new IOException("Non-contiguous index pages");
                end=span.getValue();
            }
            try(DataInputStream head=reader.at(0,12)){
                if(head.readInt()!=MAGIC_RISK||head.readInt()!=total||head.readInt()!=pageCount)
                    throw new IOException("Index map header mismatch");
            }
            int actualRoute;
            try(DataInputStream route=reader.at(end,4)){
                actualRoute=route.readInt();
                if(actualRoute< -1||Math.max(0,actualRoute)!=routeCount)throw new IOException("Index route mismatch");
            }
            long viewHeader=end+4+12L*routeCount;
            try(DataInputStream route=reader.at(end+4,12*routeCount)){
                for(float[] p:index.route)for(float v:p)if(Float.floatToIntBits(route.readFloat())!=Float.floatToIntBits(v))
                    throw new IOException("Index route coordinates mismatch");
            }
            try(DataInputStream storedSeed=reader.at(index.supportOffset-4,4)){
                if(storedSeed.readInt()!=seed)throw new IOException("Index seed mismatch");
            }
            int viewCount;
            try(DataInputStream head=reader.at(viewHeader,4)){
                viewCount=head.readInt();
                if(!validStoredCount(viewCount,0,size,28)||viewHeader+8+28L*viewCount!=index.supportOffset)
                    throw new IOException("Invalid index viewpoint region");
            }
            int viewCells=in.readInt();
            if(viewCells<0||viewCells>viewCount||!validStoredCount(viewCells,0,bytes,14))
                throw new IOException("Invalid viewpoint index");
            java.util.BitSet seen=new java.util.BitSet(viewCount);
            int found=0;
            for(int i=0;i<viewCells;i++){
                String key=in.readUTF();validateIndexKey(key);
                int count=in.readInt();
                if(count<1||count>viewCount-found||index.views.containsKey(key))
                    throw new IOException("Invalid viewpoint offsets");
                if((i&127)==0)requireWorkingMemory(128L*256);
                ViewOffsets offsets=new ViewOffsets(Math.min(count,1024));
                for(int j=0;j<count;j++){
                    long offset=in.readLong(),relative=offset-viewHeader-4;
                    if(relative<0||relative%28!=0||relative/28>=viewCount||seen.get((int)(relative/28)))
                        throw new IOException("Invalid indexed viewpoint offset");
                    if(!offsets.isEmpty()&&offset<=offsets.get(offsets.size()-1))
                        throw new IOException("Unordered viewpoint offsets");
                    seen.set((int)(relative/28));offsets.add(offset);found++;
                }
                index.views.put(key,offsets);
            }
            if(found!=viewCount)throw new IOException("Incomplete viewpoint index");
            byte[] computed=digest.digest(),expected=new byte[32];checked.on(false);in.readFully(expected);
            if(in.read()!=-1||!java.security.MessageDigest.isEqual(computed,expected))
                throw new IOException("Spatial index checksum mismatch");
            reader.clearCache();index.fromDisk=true;return index;
        }
    }
    private void restoreIndex(){
        if(spatialIndex!=null&&spatialIndex.revision!=revision())spatialIndex=null;
        if(spatialIndex!=null||!present(indexFile))return;
        try{spatialIndex=readPersistedIndex();}
        catch(MapResourceException resources){/* optional cache, leave it on disk */}
        catch(IOException|RuntimeException invalid){indexFile.delete();}
    }
    // Discard only optional acceleration state; never touch reference data.
    void discardIndexCache(){synchronized(IO_LOCK){spatialIndex=null;indexFile.delete();}}
    void trimOptionalMemory(){synchronized(IO_LOCK){
        if(spatialIndex!=null){spatialIndex.globalCache=null;spatialIndex.reader.clearCache();}
        photoIndex.trimForPressure(android.os.SystemClock.elapsedRealtime());photoCaptureCache.clear();
        // Keep verified persisted indexes and all reference data.
    }}

    // A verified generation is indexed once. Subsequent requests enumerate
    // just the intersecting storage cells, not every page on the route.
    static java.util.List<String> intersectingCells(double[] center,double radius) throws IOException {
        java.util.List<String> result=new java.util.ArrayList<>();
        long[] lo=new long[3],hi=new long[3];
        for(int i=0;i<3;i++){
            if(!Double.isFinite(center[i])||Math.abs(center[i])>1e12||radius<0||radius>32)
                throw new IOException("Local index outside supported search window");
            lo[i]=(long)Math.floor((center[i]-radius)/4);
            hi[i]=(long)Math.floor((center[i]+radius)/4);
        }
        for(long x=lo[0];x<=hi[0];x++)for(long y=lo[1];y<=hi[1];y++)for(long z=lo[2];z<=hi[2];z++){
            String key=x+":"+y+":"+z;
            if(pageIntersects(key,center,radius))result.add(key);
        }
        return result;
    }
    // Each cell holds offsets in physical file order. Merge only the head of
    // each list instead of copying and sorting every viewpoint in the window.
    private static final class ViewOffsetMerge {
        private static final class Cursor {
            final ViewOffsets offsets;
            int position;
            Cursor(ViewOffsets offsets){this.offsets=offsets;}
            long current(){return offsets.get(position);}
        }
        private final java.util.PriorityQueue<Cursor> queue=new java.util.PriorityQueue<>(
            java.util.Comparator.comparingLong(Cursor::current));
        void add(ViewOffsets offsets){
            if(offsets!=null&&!offsets.isEmpty())queue.add(new Cursor(offsets));
        }
        boolean hasNext(){return !queue.isEmpty();}
        long next(){
            Cursor cursor=queue.remove();
            long offset=cursor.current();
            if(++cursor.position<cursor.offsets.size())queue.add(cursor);
            return offset;
        }
    }

    private SpatialSnapshot indexedNear(SpatialIndex index,double[] center,double radius,int limit) throws IOException {
        requireWorkingMemory((long)limit*256+1024L*128);
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        index.reader.clearCache();
        try{
            java.util.List<String> cells=intersectingCells(center,radius);
            java.util.PriorityQueue<SpatialRow> nearest=new java.util.PriorityQueue<>(
                java.util.Comparator.<SpatialRow>comparingDouble(row->row.distance)
                    .thenComparingInt(row->row.index).reversed());
            ViewOffsetMerge viewOffsets=new ViewOffsetMerge();
            byte[] descriptor=new byte[32];
            for(String key:cells){
                java.util.List<IndexedPage> pages=index.pages.get(key);
                if(pages!=null)for(IndexedPage page:pages){
                    try(DataInputStream in=index.reader.at(page.offset,page.count*60)){
                        for(int j=0;j<page.count;j++){
                            int id=in.readInt();Point3 point=readPoint(in);
                            in.readFully(descriptor);
                            if(id<0||id>=index.total||!key.equals(LocalReferenceSelection.cell(point,4)))
                                throw new IOException("Invalid indexed reference row");
                            double distance=distanceSquared(point,center);
                            if(distance>radius*radius)continue;
                            SpatialRow worst=nearest.peek();
                            if(nearest.size()==limit&&(distance>worst.distance||(distance==worst.distance&&id>=worst.index)))continue;
                            if(nearest.size()==limit)nearest.poll();
                            nearest.add(new SpatialRow(id,point,descriptor.clone(),distance));
                        }
                    }
                }
                viewOffsets.add(index.views.get(key));
            }
            byte[] viewBytes=new byte[28];
            java.nio.ByteBuffer viewValues=java.nio.ByteBuffer.wrap(viewBytes);
            float[] pose=new float[7];
            while(viewOffsets.hasNext()&&map.viewpoints.size()<1024){
                readIndexedView(index,viewOffsets.next(),viewBytes,viewValues,pose);
                if(distanceSquared(new Point3(pose[0],pose[1],pose[2]),center)<=radius*radius)
                    map.viewpoints.add(pose.clone());
            }
            java.util.List<SpatialRow> rows=new java.util.ArrayList<>(nearest);
            SpatialSnapshot snapshot=materializeIndexed(index,map,rows);
            ok=true;return snapshot;
        }finally{index.reader.clearCache();if(!ok)map.close();}
    }

    // The 0.25 m capture grid is exactly nested in the 4 m storage grid.
    // floorDiv is essential for negative coordinates.
    static java.util.Set<String> capturePageKeys(java.util.Set<String> fine) throws IOException {
        java.util.Set<String> result=new java.util.HashSet<>();
        for(String key:fine){
            String[] parts=key.split(":",-1);
            if(parts.length!=3)throw new IOException("Invalid capture cell");
            try{
                result.add(Math.floorDiv(Long.parseLong(parts[0]),16)+":"
                    +Math.floorDiv(Long.parseLong(parts[1]),16)+":"
                    +Math.floorDiv(Long.parseLong(parts[2]),16));
            }catch(NumberFormatException e){throw new IOException("Invalid capture cell",e);}
        }
        return result;
    }
    private SpatialSnapshot indexedCapture(SpatialIndex index,java.util.Set<String> cells,
            java.util.Set<String> viewCells) throws IOException {
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        index.reader.clearCache();
        try{
            java.util.List<SpatialRow> rows=new java.util.ArrayList<>();
            for(String key:capturePageKeys(cells)){
                java.util.List<IndexedPage> pages=index.pages.get(key);
                if(pages==null)continue;
                for(IndexedPage page:pages){
                    try(DataInputStream in=index.reader.at(page.offset,page.count*60)){
                        for(int j=0;j<page.count;j++){
                            int id=in.readInt();Point3 point=readPoint(in);
                            if(id<0||id>=index.total||!key.equals(LocalReferenceSelection.cell(point,4)))
                                throw new IOException("Invalid indexed reference row");
                            if(!cells.contains(LocalReferenceSelection.cell(point,0.25))){
                                in.skipBytes(32);continue;
                            }
                            if(rows.size()%128==0)requireWorkingMemory(128L*512);
                            byte[] descriptor=new byte[32];in.readFully(descriptor);
                            rows.add(new SpatialRow(id,point,descriptor,0));
                        }
                    }
                }
            }
            ViewOffsetMerge offsets=new ViewOffsetMerge();
            for(String key:capturePageKeys(viewCells))offsets.add(index.views.get(key));
            byte[] viewBytes=new byte[28];
            java.nio.ByteBuffer viewValues=java.nio.ByteBuffer.wrap(viewBytes);
            float[] pose=new float[7];
            while(offsets.hasNext()){
                readIndexedView(index,offsets.next(),viewBytes,viewValues,pose);
                if(viewCells.contains(LocalReferenceSelection.cell(new Point3(pose[0],pose[1],pose[2]),0.25))){
                    if(map.viewpoints.size()%128==0)requireWorkingMemory(128L*128);
                    map.viewpoints.add(pose.clone());
                }
            }
            requireWorkingMemory((long)rows.size()*128);
            SpatialSnapshot snapshot=materializeIndexed(index,map,rows);
            snapshot.streaming=true;snapshot.revision=index.revision;
            for(SpatialRow row:rows)snapshot.original.add(row.index);
            ok=true;return snapshot;
        }finally{index.reader.clearCache();if(!ok)map.close();}
    }
    private static void readIndexedView(SpatialIndex index,long offset,byte[] buffer,
            java.nio.ByteBuffer values,float[] pose) throws IOException {
        index.reader.readInto(offset,buffer,0,28);
        for(int i=0;i<7;i++){
            pose[i]=values.getFloat(4*i);
            if(!Float.isFinite(pose[i]))throw new IOException("Invalid viewpoint");
        }
    }
    private SpatialSnapshot materializeIndexed(SpatialIndex index,LocalReferenceLandmarks map,
            java.util.List<SpatialRow> rows) throws IOException {
            rows.sort(java.util.Comparator.comparingInt(row->row.index));
            if(!rows.isEmpty())map.descriptors.create(rows.size(),32,CvType.CV_8UC1);
            for(int i=0;i<rows.size();i++){
                SpatialRow row=rows.get(i);
                map.points.add(row.point);map.descriptors.put(i,0,row.descriptor);
                if(row.index<index.seed)map.seedCount++;
            }
            // Read in original row order, one metadata column at a time,
            // so neighbouring rows reuse the currently verified block.
            byte[] metadata=new byte[16];
            java.nio.ByteBuffer values=java.nio.ByteBuffer.wrap(metadata).order(java.nio.ByteOrder.BIG_ENDIAN);
            for(SpatialRow row:rows){
                index.reader.readInto(index.supportOffset+row.index,metadata,0,1);
                map.support.add(metadata[0]&255);
            }
            for(SpatialRow row:rows){
                index.reader.readInto(index.levelOffset+4L*row.index,metadata,0,4);
                int level=values.getInt(0);
                if(!validLevel(level,row.index,index.seed,index.total))throw new IOException("Invalid indexed level");
                map.anchorLevels.add(level);
            }
            for(SpatialRow row:rows){
                index.reader.readInto(index.riskOffset+16L*row.index,metadata,0,16);
                double metres=values.getDouble(0),radians=values.getDouble(8);
                if(!LocalReferenceChainRisk.valid(metres,radians))throw new IOException("Ungültiges Kettenrisiko");
                map.chainRisks.add(new LocalReferenceChainRisk(metres,radians));
            }
            java.util.List<float[]> route=new java.util.ArrayList<>();
            for(float[] p:index.route)route.add(p.clone());
            return new SpatialSnapshot(map,index.total,route);
    }

    private SpatialSnapshot cachedGlobal(SpatialIndex index,Mat query,
            java.util.function.BooleanSupplier cancelled) throws IOException {
        GlobalDescriptorCache cache=index.globalCache;
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        index.reader.clearCache();
        try(GlobalCollector global=new GlobalCollector(query)){
            for(int id=0;id<index.total;id+=GlobalCollector.BLOCK_ROWS){
                checkSearch(cancelled);
                global.addCachedBlock(cache.descriptors,id,Math.min(GlobalCollector.BLOCK_ROWS,index.total-id));
            }
            checkSearch(cancelled);
            java.util.List<SpatialRow> rows=global.finish();
            // The cache contains only descriptors and physical offsets.
            // Re-read every winning row from its SHA-verified storage block.
            // Physical order lets adjacent winners share the block-reader cache.
            rows.sort(java.util.Comparator.comparingLong(row->cache.offsets[row.index]));
            for(int i=0;i<rows.size();i++){
                checkSearch(cancelled);
                SpatialRow winner=rows.get(i);
                try(DataInputStream in=index.reader.at(cache.offsets[winner.index],60)){
                    int id=in.readInt();Point3 point=readPoint(in);
                    byte[] verified=new byte[32];in.readFully(verified);
                    if(id!=winner.index||!java.util.Arrays.equals(verified,winner.descriptor))
                        throw new IOException("Cached descriptor no longer matches reference block");
                    rows.set(i,new SpatialRow(id,point,verified,0));
                }
            }
            SpatialSnapshot snapshot=materializeIndexed(index,map,rows);
            snapshot.globalReverse=global.reverse(rows);
            checkSearch(cancelled);
            ok=true;return snapshot;
        }finally{index.reader.clearCache();if(!ok)map.close();}
    }

    private static double distanceSquared(Point3 p,double[] center){
        double x=p.x-center[0],y=p.y-center[1],z=p.z-center[2];
        return x*x+y*y+z*z;
    }
    // A sphere intersects a storage cell if its closest point in the cell
    // is inside the sphere. This includes negative coordinates and borders.
    static boolean pageIntersects(String key,double[] center,double radius) throws IOException {
        String[] parts=key.split(":",-1);
        if(parts.length!=3)throw new IOException("Invalid spatial page key");
        double squared=0;
        try{
            for(int axis=0;axis<3;axis++){
                double lower=Long.parseLong(parts[axis])*4.0,upper=lower+4.0;
                double delta=Math.max(0,Math.max(lower-center[axis],center[axis]-upper));
                squared+=delta*delta;
            }
        }catch(NumberFormatException e){throw new IOException("Invalid spatial page key",e);}
        return squared<=radius*radius;
    }
    // Stream the checksummed file and materialize only a bounded local set.
    // Older, unpaged files keep their original reader for migration.
    SpatialSnapshot loadNear(double[] center,double radius,int limit) throws IOException {synchronized(IO_LOCK){
        if(center==null||center.length!=3||!Double.isFinite(radius)||radius<0||limit<1||limit>6000)
            throw new IllegalArgumentException("Invalid local reference request");
        for(double value:center)if(!Double.isFinite(value))throw new IllegalArgumentException("Invalid center");
        restoreIndex();
        if(spatialIndex!=null&&radius<=32){
            try{return indexedNear(spatialIndex,center,radius,limit);}
            catch(MapResourceException resources){throw resources;}
            catch(IOException invalid){spatialIndex=null;indexFile.delete();}
        }
        try{return readNear(file,center,radius,limit);}
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            if(!present(previous))throw damaged;
            SpatialSnapshot snapshot=readNear(previous,center,radius,limit);
            try{copy(previous,file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();}
            catch(IOException e){snapshot.close();throw e;}
            return snapshot;
        }
    }}
    SpatialSnapshot loadGlobalCandidates(Mat query) throws IOException {
        return loadGlobalCandidates(query,()->false);
    }
    static final class SearchCancelled extends IOException {
        SearchCancelled(){super("OpenCV search cancelled");}
    }
    private static void checkSearch(java.util.function.BooleanSupplier cancelled) throws SearchCancelled {
        if(cancelled.getAsBoolean())throw new SearchCancelled();
    }
    SpatialSnapshot loadGlobalCandidates(Mat query,java.util.function.BooleanSupplier cancelled) throws IOException {synchronized(IO_LOCK){
        if(query==null||query.empty()||query.cols()!=32||query.type()!=CvType.CV_8UC1||query.rows()>LocalReferenceFeatures.MAX_FEATURES)
            throw new IllegalArgumentException("Invalid global camera descriptors");
        checkSearch(cancelled);
        // Keep the generation-bound spatial index across process restarts.
        // The exact global scan still verifies all descriptors and ambiguity.
        restoreIndex();
        checkSearch(cancelled);
        if(spatialIndex!=null&&spatialIndex.globalCache!=null){
            try{
                requireWorkingMemory((long)(2*query.rows()+GlobalCollector.BLOCK_ROWS)*256);
                return cachedGlobal(spatialIndex,query,cancelled);
            }catch(SearchCancelled stopped){throw stopped;}
            catch(MapResourceException resources){spatialIndex.globalCache=null;}
            catch(IOException invalid){spatialIndex=null;indexFile.delete();}
        }
        try{return readNear(file,new double[3],0,0,query,null,null,cancelled);}
        catch(SearchCancelled stopped){throw stopped;}
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            spatialIndex=null;indexFile.delete();
            checkSearch(cancelled);
            if(!present(previous))throw damaged;
            SpatialSnapshot snapshot=readNear(previous,new double[3],0,0,query,null,null,cancelled);
            try{checkSearch(cancelled);copy(previous,file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();}
            catch(IOException e){snapshot.close();throw e;}
            return snapshot;
        }
    }}
    boolean hasCurrentSpatialIndex(){synchronized(IO_LOCK){
        return spatialIndex!=null&&spatialIndex.revision==revision();
    }}
    boolean hasRestoredSpatialIndex(){synchronized(IO_LOCK){
        return spatialIndex!=null&&spatialIndex.revision==revision()&&spatialIndex.fromDisk;
    }}
    boolean hasGlobalDescriptorCache(){synchronized(IO_LOCK){
        return spatialIndex!=null&&spatialIndex.revision==revision()&&spatialIndex.globalCache!=null;
    }}
    SpatialSnapshot loadMetadata() throws IOException {synchronized(IO_LOCK){
        // Reuse a verified sidecar if present. Otherwise the mandatory full
        // metadata verification also constructs the spatial index in one pass.
        restoreIndex();
        try{return readNear(file,new double[3],0,0);}
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            spatialIndex=null;indexFile.delete();
            if(!present(previous))throw damaged;
            SpatialSnapshot snapshot=readNear(previous,new double[3],0,0);
            try{copy(previous,file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();}
            catch(IOException e){snapshot.close();throw e;}
            return snapshot;
        }
    }}
    private SpatialSnapshot readNear(AtomicFile source,double[] center,double radius,int limit) throws IOException {
        return readNear(source,center,radius,limit,null);
    }
    SpatialSnapshot loadCapture(LocalReferenceLandmarks fresh) throws IOException {
        return loadCapture(fresh,-1);
    }
    SpatialSnapshot loadCapture(LocalReferenceLandmarks fresh,long expected) throws IOException {synchronized(IO_LOCK){
        if(expected>=0&&revision()!=expected)throw new IOException("Referenzkarte wurde geändert");
        java.util.Set<String> cells=LocalReferenceSelection.neighborCells(fresh.points,0.25);
        java.util.List<Point3> views=new java.util.ArrayList<>();
        for(float[] p:fresh.viewpoints)views.add(new Point3(p[0],p[1],p[2]));
        java.util.Set<String> viewCells=LocalReferenceSelection.neighborCells(views,0.25);
        restoreIndex();
        if(spatialIndex!=null){
            try{return indexedCapture(spatialIndex,cells,viewCells);}
            catch(MapResourceException resources){throw resources;}
            catch(IOException invalid){spatialIndex=null;indexFile.delete();}
        }
        try{
            SpatialSnapshot snapshot=readNear(file,new double[3],0,0,null,cells,viewCells);
            snapshot.revision=revision();return snapshot;
        }
        catch(MapResourceException resources){throw resources;}
        catch(IOException damaged){
            if(!present(previous))throw damaged;
            SpatialSnapshot snapshot=readNear(previous,new double[3],0,0,null,cells,viewCells);
            try{copy(previous,file);REVISION.incrementAndGet();spatialIndex=null;indexFile.delete();}
            catch(IOException e){snapshot.close();throw e;}
            snapshot.revision=revision();return snapshot;
        }
    }}
    private SpatialSnapshot readNear(AtomicFile source,double[] center,double radius,int limit,Mat query) throws IOException {
        return readNear(source,center,radius,limit,query,null,null);
    }
    private SpatialSnapshot readNear(AtomicFile source,double[] center,double radius,int limit,Mat query,
            java.util.Set<String> captureCells,java.util.Set<String> captureViewCells) throws IOException {
        return readNear(source,center,radius,limit,query,captureCells,captureViewCells,()->false);
    }
    private SpatialSnapshot readNear(AtomicFile source,double[] center,double radius,int limit,Mat query,
            java.util.Set<String> captureCells,java.util.Set<String> captureViewCells,
            java.util.function.BooleanSupplier cancelled) throws IOException {
        checkSearch(cancelled);
        LocalReferenceLandmarks selected=new LocalReferenceLandmarks();
        boolean ok=false;
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        try(GlobalCollector global=query==null?null:new GlobalCollector(query);
            LocalReferenceChunks.SnapshotInput raw=chunks.open(source);
            DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(new BufferedInputStream(raw),crc))){
            long bytes=raw.size;
            int version=in.readInt();
            if(version<MAGIC||version>MAGIC_RISK)throw new IOException("Unknown map version");
            if(captureCells!=null&&version<MAGIC_RISK){
                java.util.List<float[]> route=new java.util.ArrayList<>();
                LocalReferenceLandmarks old=read(source,route);
                return new SpatialSnapshot(old,old.points.size(),route);
            }
            if(version<MAGIC_PAGES){
                java.util.List<float[]> route=new java.util.ArrayList<>();
                try(LocalReferenceLandmarks old=read(source,route)){
                    if(global!=null){
                        byte[] descriptor=new byte[32];
                        for(int i=0;i<old.points.size();i++){
                            if((i&127)==0)checkSearch(cancelled);
                            old.descriptors.get(i,0,descriptor);
                            global.add(i,old.points.get(i),descriptor);
                        }
                        java.util.List<SpatialRow> candidates=global.finish();
                        candidates.sort(java.util.Comparator.comparingInt(row->row.index));
                        if(!candidates.isEmpty())selected.descriptors.create(candidates.size(),32,CvType.CV_8UC1);
                        for(int i=0;i<candidates.size();i++){
                            SpatialRow row=candidates.get(i);
                            selected.points.add(row.point);selected.descriptors.put(i,0,row.descriptor);
                        }
                        SpatialSnapshot snapshot=new SpatialSnapshot(selected,old.points.size(),route);
                        snapshot.globalReverse=global.reverse(candidates);
                        ok=true;return snapshot;
                    }
                    java.util.List<Integer> rows=LocalReferenceRecovery.nearbyIndices(old.points,center,radius);
                    for(int i=0;i<Math.min(limit,rows.size());i++){
                        int j=rows.get(i);
                        Mat row=old.descriptors.row(j);
                        try{selected.descriptors.push_back(row);}finally{row.release();}
                        selected.points.add(old.points.get(j));
                        selected.support.add(old.support(j));selected.anchorLevels.add(old.anchorLevel(j));selected.chainRisks.add(old.chainRisk(j));
                    }
                    for(float[] p:old.viewpoints)
                        if(selected.viewpoints.size()<1024&&distanceSquared(new Point3(p[0],p[1],p[2]),center)<=radius*radius)
                            selected.viewpoints.add(p.clone());
                    ok=true;return new SpatialSnapshot(selected,old.points.size(),route);
                }
            }
            int n=in.readInt(),pages=in.readInt();
            if(!validStoredCount(n,12,bytes,60)||(version<MAGIC_EXTENDED&&n>LEGACY_MAX)||pages<1||pages>n)
                throw new IOException("Invalid spatial map size");
            // Only row-presence flags scale with total map size, not descriptor matrices.
            requireWorkingMemory(((long)n+7)/8+(long)(global==null?limit:2*query.rows()+GlobalCollector.BLOCK_ROWS)*256);
            SpatialIndex building=null;
            if(source==file&&version==MAGIC_RISK
                    &&(spatialIndex==null||spatialIndex.revision!=revision())){
                // Optional acceleration must not prevent recovery on a small heap.
                try{
                    requireWorkingMemory((long)pages*256);
                    LocalReferenceChunks.RandomReader random=chunks.openRandom(source);
                    if(random!=null&&random.size==bytes)building=new SpatialIndex(revision(),n,random);
                }catch(IOException unavailable){building=null;}
            }
            GlobalDescriptorCache cacheBuilding=null;
            SpatialIndex cacheIndex=building!=null?building:
                spatialIndex!=null&&spatialIndex.revision==revision()&&spatialIndex.total==n?spatialIndex:null;
            if(source==file&&global!=null&&version==MAGIC_RISK&&cacheIndex!=null
                    &&cacheIndex.globalCache==null&&40L*n<=GLOBAL_CACHE_BYTES){
                try{
                    requireWorkingMemory(40L*n+2L*1024*1024);
                    cacheBuilding=new GlobalDescriptorCache(n);
                }catch(MapResourceException unavailable){/* exact streaming fallback */}
            }
            long offset=12;
            java.util.BitSet seen=new java.util.BitSet(n);
            java.util.PriorityQueue<SpatialRow> nearest=new java.util.PriorityQueue<>(
                java.util.Comparator.<SpatialRow>comparingDouble(row->row.distance)
                    .thenComparingInt(row->row.index).reversed());
            java.util.List<SpatialRow> captureRows=new java.util.ArrayList<>();
            byte[] descriptor=new byte[32];
            int loaded=0;
            for(int page=0;page<pages;page++){
                checkSearch(cancelled);
                String key=in.readUTF();
                int count=in.readInt();
                if(count<1||count>LocalReferenceSelection.PAGE_ROWS||count>n-loaded)
                    throw new IOException("Invalid spatial page size");
                offset+=2L+key.length()+4;
                if(building!=null)building.pages.computeIfAbsent(key,k->new java.util.ArrayList<>()).add(new IndexedPage(offset,count));
                long pageStart=offset;
                offset+=60L*count;
                boolean relevant=global==null&&limit>0&&pageIntersects(key,center,radius);
                for(int j=0;j<count;j++){
                    int index=in.readInt();
                    if(index<0||index>=n||seen.get(index))throw new IOException("Invalid spatial row index");
                    seen.set(index);
                    Point3 point=readPoint(in);
                    if(!key.equals(LocalReferenceSelection.cell(point,4)))throw new IOException("Invalid spatial page coordinates");
                    in.readFully(descriptor);
                    if(global!=null){
                        if(cacheBuilding!=null)cacheBuilding.put(index,pageStart+60L*j,descriptor);
                        global.add(index,point,descriptor);continue;
                    }
                    if(captureCells!=null){
                        if(captureCells.contains(LocalReferenceSelection.cell(point,0.25))){
                            if(captureRows.size()%128==0)requireWorkingMemory(128L*512);
                            captureRows.add(new SpatialRow(index,point,descriptor.clone(),0));
                        }
                        continue;
                    }
                    if(!relevant)continue;
                    double distance=distanceSquared(point,center);
                    if(distance>radius*radius)continue;
                    SpatialRow worst=nearest.peek();
                    if(nearest.size()==limit&&(distance>worst.distance||(distance==worst.distance&&index>=worst.index)))continue;
                    if(nearest.size()==limit)nearest.poll();
                    nearest.add(new SpatialRow(index,point,descriptor.clone(),distance));
                }
                loaded+=count;
            }
            if(loaded!=n)throw new IOException("Incomplete spatial map");
            int routeCount=in.readInt();
            if(routeCount< -1||routeCount>100)throw new IOException("Invalid route size");
            java.util.List<float[]> route=new java.util.ArrayList<>();
            for(int i=0;i<routeCount;i++){
                float[] point={in.readFloat(),in.readFloat(),in.readFloat()};
                for(float value:point)if(!Float.isFinite(value))throw new IOException("Invalid route point");
                route.add(point);
            }
            int views=in.readInt();
            if(!validStoredCount(views,0,bytes,28)||(version<MAGIC_EXTENDED&&views>LEGACY_MAX))
                throw new IOException("Invalid viewpoint count");
            offset+=8L+Math.max(0,routeCount)*12L;
            if(building!=null){
                try{requireWorkingMemory((long)views*12);}
                catch(MapResourceException unavailable){
                    if(cacheIndex==building){cacheIndex=null;cacheBuilding=null;}
                    building=null;
                }
            }
            // A cold scan validates every pose but owns arrays only for selected views.
            float[] pose=new float[7];
            for(int i=0;i<views;i++){
                if((i&1023)==0)checkSearch(cancelled);
                for(int j=0;j<7;j++){pose[j]=in.readFloat();if(!Float.isFinite(pose[j]))throw new IOException("Invalid viewpoint");}
                if(building!=null){
                    String key=LocalReferenceSelection.cell(new Point3(pose[0],pose[1],pose[2]),4);
                    try{building.addView(key,offset+28L*i);}
                    catch(MapResourceException unavailable){
                        // Drop every strong reference to the abandoned optional
                        // index and its staged descriptor cache before continuing.
                        if(cacheIndex==building){cacheIndex=null;cacheBuilding=null;}
                        building=null;
                    }
                }
                if(captureViewCells!=null){
                    if(captureViewCells.contains(LocalReferenceSelection.cell(new Point3(pose[0],pose[1],pose[2]),0.25))){
                        if(selected.viewpoints.size()%128==0)requireWorkingMemory(128L*128);
                        selected.viewpoints.add(pose.clone());
                    }
                }else if(global==null&&limit>0&&selected.viewpoints.size()<1024&&distanceSquared(new Point3(pose[0],pose[1],pose[2]),center)<=radius*radius)
                    selected.viewpoints.add(pose.clone());
            }
            int seed=in.readInt();
            if(seed<12||seed>n)throw new IOException("Invalid seed size");
            if(building!=null){
                building.seed=seed;building.route=new java.util.ArrayList<>();
                for(float[] p:route)building.route.add(p.clone());
                building.supportOffset=offset+28L*views+4;
                building.levelOffset=building.supportOffset+n;
                building.riskOffset=building.levelOffset+4L*n;
            }
            checkSearch(cancelled);
            java.util.List<SpatialRow> rows=captureCells!=null?captureRows:global==null?new java.util.ArrayList<>(nearest):global.finish();
            rows.sort(java.util.Comparator.comparingInt(row->row.index));
            int cursor=0;
            for(int i=0;i<n;i++){
                    if((i&1023)==0)checkSearch(cancelled);
                int support=in.readUnsignedByte();
                if(cursor<rows.size()&&rows.get(cursor).index==i){selected.support.add(support);cursor++;}
            }
            cursor=0;
            for(int i=0;i<n;i++){
                    if((i&1023)==0)checkSearch(cancelled);
                int level=version<MAGIC_EXTENDED?in.readUnsignedShort():in.readInt();
                if(version<MAGIC_EXTENDED&&level==65535)level=LocalReferenceSelection.UNKNOWN_LEVEL;
                if(level<0||(level>n&&level!=LocalReferenceSelection.UNKNOWN_LEVEL)||(i<seed)!=(level==0))
                    throw new IOException("Ungültige Zonenverknüpfung");
                if(cursor<rows.size()&&rows.get(cursor).index==i){selected.anchorLevels.add(level);cursor++;}
            }
            if(version>=MAGIC_RISK){
                cursor=0;
                for(int i=0;i<n;i++){
                    if((i&1023)==0)checkSearch(cancelled);
                    double metres=in.readDouble(),radians=in.readDouble();
                    if(!LocalReferenceChainRisk.valid(metres,radians))throw new IOException("Ungültiges Kettenrisiko");
                    if(cursor<rows.size()&&rows.get(cursor).index==i){
                        selected.chainRisks.add(new LocalReferenceChainRisk(metres,radians));cursor++;
                    }
                }
            }
            long expected=crc.getValue();
            if(in.readLong()!=expected||in.read()!=-1)throw new IOException("Referenzdatei beschädigt");
            if(captureCells!=null)requireWorkingMemory((long)rows.size()*128);
            if(!rows.isEmpty())selected.descriptors.create(rows.size(),32,CvType.CV_8UC1);
            for(int i=0;i<rows.size();i++){
                SpatialRow row=rows.get(i);
                selected.points.add(row.point);selected.descriptors.put(i,0,row.descriptor);
                if(row.index<seed)selected.seedCount++;
            }
            SpatialSnapshot snapshot=new SpatialSnapshot(selected,n,route);
            if(global!=null)snapshot.globalReverse=global.reverse(rows);
            if(captureCells!=null){
                snapshot.streaming=true;
                for(SpatialRow row:rows)snapshot.original.add(row.index);
            }
            checkSearch(cancelled);
            if(building!=null){spatialIndex=building;persistIndex(building);} // only after CRC and all rows validated
            if(cacheBuilding!=null&&spatialIndex==cacheIndex)spatialIndex.globalCache=cacheBuilding;
            ok=true;return snapshot;
        }finally{if(!ok)selected.close();}
    }

    private static LocalReferenceChainRisk readRisk(DataInputStream in) throws IOException {
        double metres=in.readDouble(),radians=in.readDouble();
        if(!LocalReferenceChainRisk.valid(metres,radians))throw new IOException("Ungültiges Kettenrisiko");
        return new LocalReferenceChainRisk(metres,radians);
    }

    private static Point3 readPoint(DataInputStream in) throws IOException {
        double x=in.readDouble(),y=in.readDouble(),z=in.readDouble();
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
            throw new IOException("Invalid coordinates");
        return new Point3(x,y,z);
    }
    // A draft journal must belong to exactly this saved reference, not a later rescan.
    String fingerprint() throws IOException {synchronized(IO_LOCK){
        try {
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            try(InputStream in=chunks.open(file)){
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1)digest.update(buffer,0,count);
            }
            return android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP);
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }}
    LocalReferencePhotoIndex.Search findPhoto(LocalReferenceFeatures.ImageData image,long expected,
            java.util.function.BooleanSupplier cancelled){synchronized(IO_LOCK){
        if(cancelled.getAsBoolean())return new LocalReferencePhotoIndex.Search(LocalReferencePhotoIndex.Status.CANCELLED,null);
        if(revision()!=expected||!present(file))return new LocalReferencePhotoIndex.Search(LocalReferencePhotoIndex.Status.MAP_CHANGED,null);
        return photoIndex.find(photoDirectory,image,expected,cancelled);
    }}
    // The provisional camera pose may still be corrected at checkpoint.
    // Only a very close, high-quality reference can avoid an optional JPEG.
    // Read a slot at most once per map generation; cap the worker cache.
    private final java.util.LinkedHashMap<String,LocalReferencePhotoIndex.Entry> photoCaptureCache=
        new java.util.LinkedHashMap<>(32,.75f,true);
    private long photoCaptureRevision=-1;
    boolean redundantPhoto(LocalReferencePhotoIndex.Signature signature,float[] pose,long expected){synchronized(IO_LOCK){
        if(revision()!=expected)return false;
        if(photoCaptureRevision!=expected){photoCaptureCache.clear();photoCaptureRevision=expected;}
        String primary=LocalReferencePhoto.slot(pose);if(primary==null)return false;
        for(int n=0;n<LocalReferencePhoto.MAX_PERSPECTIVES;n++){
        String key=LocalReferencePhoto.perspectiveSlot(pose,n);
        if(!photoCaptureCache.containsKey(key)){
            LocalReferencePhotoIndex.Entry prior=null;
            File source=new File(photoDirectory,key);
            if(source.exists()||new File(source.getPath()+".bak").exists()){
                try{prior=LocalReferencePhoto.readSignature(source);}
                catch(IOException|RuntimeException ignored){/* optional evidence */}
            }
            photoCaptureCache.put(key,prior);
            if(photoCaptureCache.size()>64)photoCaptureCache.remove(photoCaptureCache.keySet().iterator().next());
        }
        LocalReferencePhotoIndex.Entry prior=photoCaptureCache.get(key);
        if(prior==null)continue;
        double distance=Math.hypot(Math.hypot(prior.center[0]-pose[0],prior.center[1]-pose[1]),prior.center[2]-pose[2]);
        if(LocalReferencePhotoIndex.redundantCapture(prior.signature,signature,distance))return true;
        }
        return false;
    }}
    LocalReferencePhoto.SaveResult savePhotoIfRevision(LocalReferencePhoto photo,float[] pose,long expected) throws IOException {synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return LocalReferencePhoto.SaveResult.SKIPPED;
        return photo.save(photoDirectory,pose,key->{
            if(!photoIndex.beforeWrite(photoDirectory,key))return false;
            photoCaptureCache.remove(key);return true;
        });
    }}
    boolean rememberCoverage(double[] center,ArLocalCoverage.Deficit deficit,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return false;
        try{return ArCoverageMemory.observe(coverageDirectory,center,deficit);}
        catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Coverage memory skipped",e);return false;}
    }}
    void rememberVerifiedRecovery(double[] center,boolean difficult,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return;
        try{ArCoverageMemory.observeRecovery(coverageDirectory,center,difficult);}
        catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Recovery memory skipped",e);}
        try{ArCoverageMemory.observeDay(coverageDirectory,center,ArCoverageMemory.utcDay(System.currentTimeMillis()),difficult);}
        catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Cross-day recovery memory skipped",e);}
    }}
    boolean witnessHistoryRecommendsGlobal(double[] center,long[] ids,long expected){synchronized(IO_LOCK){
        return revision()==expected&&present(file)&&ArWitnessHistory.recommendsGlobal(
                coverageDirectory,center,ArCoverageMemory.utcDay(System.currentTimeMillis()),ids);
    }}
    void rememberVerifiedWitnesses(double[] center,long[] ids,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return;
        try{ArWitnessHistory.persist(coverageDirectory,center,ArCoverageMemory.utcDay(System.currentTimeMillis()),ids);}
        catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Witness history skipped",e);}
    }}
    void rememberRevalidation(double[] center,boolean needed,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return;
        try{ArCoverageMemory.observeRevalidation(coverageDirectory,center,needed);}
        catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Map revalidation memory skipped",e);}
    }}
    int confirmMapRefresh(ArMapRefreshEvidence evidence,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file)||evidence==null)return 0;
        int changed=0;
        for(double[] center:evidence.qualifiedCells()){
            try{if(ArCoverageMemory.confirmRefresh(coverageDirectory,center))changed++;}
            catch(IOException|RuntimeException e){android.util.Log.w("OpenCVCoverage","Verified map refresh memory skipped",e);}
        }
        return changed;
    }}
    int recoveryPriority(double[] center,long expected){synchronized(IO_LOCK){
        if(revision()!=expected||!present(file))return 0;
        int ordinary=Math.max(ArCoverageMemory.recoveryScore(coverageDirectory,center),
                ArCoverageMemory.revalidationScore(coverageDirectory,center));
        return Math.max(ordinary,ArCoverageMemory.crossDayPriority(coverageDirectory,center,
                ArCoverageMemory.utcDay(System.currentTimeMillis())));
    }}
    void clear(){synchronized(IO_LOCK){
        ArCoverageMemory.clear(coverageDirectory);
        LocalReferencePhoto.clear(photoDirectory);photoIndex.clear();
        previous.delete();file.delete();indexFile.delete();REVISION.incrementAndGet();spatialIndex=null;
        if(!present(file)&&!present(previous)){
            try{chunks.prune(file,previous);}
            catch(IOException cleanup){android.util.Log.w("OpenCVStore","Reference cleanup deferred",cleanup);}
        }
    }}
}
