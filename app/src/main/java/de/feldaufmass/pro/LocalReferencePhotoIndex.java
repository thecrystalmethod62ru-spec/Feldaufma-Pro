package de.feldaufmass.pro;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Coarse appearance retrieval only. A matching image is not a metric pose. */
final class LocalReferencePhotoIndex {
    static final class Signature {
        private static final int MIN_SHARED_EDGES=48;
        private static final long[] QUADRANTS={
            0x000000000f0f0f0fL,0x00000000f0f0f0f0L,
            0x0f0f0f0f00000000L,0xf0f0f0f000000000L
        };
        final long horizontal,vertical,strongHorizontal,strongVertical;
        final int contrast;
        // Older signatures have no strength mask: they remain readable.
        Signature(long horizontal,long vertical,int contrast){
            this(horizontal,vertical,contrast,-1L,-1L);
        }
        Signature(long horizontal,long vertical,int contrast,long strongHorizontal,long strongVertical){
            this.horizontal=horizontal;this.vertical=vertical;this.contrast=contrast;
            this.strongHorizontal=strongHorizontal;this.strongVertical=strongVertical;
        }
        boolean usable(){return contrast>=24&&contrast<=255
                &&Long.bitCount(strongHorizontal)+Long.bitCount(strongVertical)>=MIN_SHARED_EDGES;}
        // Reward distributed texture rather than a single high-contrast object.
        int quality(){
            if(!usable())return 0;
            int min=32;
            for(long quadrant:QUADRANTS)min=Math.min(min,
                    Long.bitCount(strongHorizontal&quadrant)+Long.bitCount(strongVertical&quadrant));
            return Long.bitCount(strongHorizontal)+Long.bitCount(strongVertical)+2*min+Math.min(contrast,96)/8;
        }
        int distance(Signature other){
            return distance(other.horizontal,other.vertical,other.strongHorizontal,other.strongVertical);
        }
        private int distance(long oh,long ov,long mh,long mv){
            long h=strongHorizontal&mh,v=strongVertical&mv;
            int shared=Long.bitCount(h)+Long.bitCount(v);
            if(shared<MIN_SHARED_EDGES)return 129;
            int different=Long.bitCount((horizontal^oh)&h)+Long.bitCount((vertical^ov)&v);
            return (different*128+shared-1)/shared;
        }
        // One local obstruction may spoil a quadrant. Require strong,
        // spatially distributed agreement in ALL three remaining quadrants.
        // This is a conservative retrieval hint, not a metric observation.
        int occlusionDistance(Signature other){
            return occlusionDistance(other.horizontal,other.vertical,other.strongHorizontal,other.strongVertical);
        }
        private int occlusionDistance(long oh,long ov,long mh,long mv){
            long h=strongHorizontal&mh;
            long v=strongVertical&mv;
            long dh=(horizontal^oh)&h,dv=(vertical^ov)&v;
            int total=Long.bitCount(h)+Long.bitCount(v);
            int errors=Long.bitCount(dh)+Long.bitCount(dv);
            int best=129,omitted=-1,omittedEdges=0,omittedErrors=0;
            for(int i=0;i<4;i++){
                long mask=QUADRANTS[i];
                int n=Long.bitCount(h&mask)+Long.bitCount(v&mask);
                int bad=Long.bitCount(dh&mask)+Long.bitCount(dv&mask);
                // Only one quadrant may be weak or contradictory.
                if(n<18||bad*128>10*n){
                    if(omitted!=-1)return 129;
                    omitted=i;omittedEdges=n;omittedErrors=bad;
                }
            }
            if(omitted==-1)return 129;
            int shared=total-omittedEdges,different=errors-omittedErrors;
            if(shared<72)return 129;
            // Do not reward excluding a mildly mismatched quadrant. The
            // omitted region must be largely absent or clearly obstructed.
            if(omittedEdges>=18&&2*omittedErrors<omittedEdges)return 129;
            best=10+(different*128+shared-1)/shared;
            return best<=20?best:129;
        }
        // Coarse one-cell image alignment only, not a homography or pose.
        // Penalize displaced matches and never wrap across image boundaries.
        int alignedDistance(Signature other){
            int best=distance(other);
            if(best<=6)return best;
            if(best>20)best=Math.min(best,occlusionDistance(other));
            for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                if(dx==0&&dy==0)continue;
                int penalty=6*(Math.abs(dx)+Math.abs(dy));
                long h=shift(other.horizontal,dx,dy),v=shift(other.vertical,dx,dy);
                long mh=shift(other.strongHorizontal,dx,dy),mv=shift(other.strongVertical,dx,dy);
                int d=distance(h,v,mh,mv);
                if(d<=128)best=Math.min(best,d+penalty);
                // A slightly changed camera angle and one obstructed area
                // can coexist on a construction site. Only a cardinal shift
                // may use the fallback, with BOTH penalties retained and
                // the same three-quadrant agreement requirement. No change
                // to metric verification or the global ambiguity check.
                if(best>20&&penalty==6){
                    int partial=occlusionDistance(h,v,mh,mv);
                    if(partial+penalty<=20)best=partial+penalty;
                }
            }
            return best;
        }
    }
    // Prepare the inverse image shifts once per query. Comparing shifted
    // reference edges is exactly equivalent to comparing the reverse-shifted
    // query edges: both strength masks discard pixels outside the overlap.
    // Quadrant occlusion is NOT translation invariant; keep that calculation
    // in the original query coordinate system.
    static final class PreparedQuery {
        private final Signature query;
        private final Signature[] inverse=new Signature[8];
        private final int[] dx=new int[8],dy=new int[8],penalties=new int[8];
        PreparedQuery(Signature query){
            this.query=query;
            int n=0;
            for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){
                if(x==0&&y==0)continue;
                dx[n]=x;dy[n]=y;penalties[n]=6*(Math.abs(x)+Math.abs(y));
                inverse[n]=new Signature(shift(query.horizontal,-x,-y),shift(query.vertical,-x,-y),
                        query.contrast,shift(query.strongHorizontal,-x,-y),shift(query.strongVertical,-x,-y));
                n++;
            }
        }
        int distance(Signature other){
            int best=query.distance(other);
            if(best<=6)return best;
            if(best>20)best=Math.min(best,query.occlusionDistance(other));
            for(int n=0;n<inverse.length;n++){
                int penalty=penalties[n];
                // A displaced score cannot beat its own nonnegative penalty.
                if(best<=penalty)continue;
                int d=inverse[n].distance(other);
                if(d<=128)best=Math.min(best,d+penalty);
                if(best>20&&penalty==6){
                    int x=dx[n],y=dy[n];
                    int partial=query.occlusionDistance(shift(other.horizontal,x,y),shift(other.vertical,x,y),
                            shift(other.strongHorizontal,x,y),shift(other.strongVertical,x,y));
                    if(partial+penalty<=20)best=partial+penalty;
                }
            }
            return best;
        }
    }
    // Each byte is one image row. Bits shifted out of the image are discarded,
    // including the corresponding strength mask, rather than wrapping around.
    static long shift(long bits,int dx,int dy){
        if(dx==1)bits=(bits&0x7f7f7f7f7f7f7f7fL)<<1;
        else if(dx==-1)bits=(bits&0xfefefefefefefefeL)>>>1;
        if(dy==1)bits<<=8;
        else if(dy==-1)bits>>>=8;
        return bits;
    }
    static Signature signature(byte[] pixels,int w,int h){
        if(pixels==null||w<9||h<9||(long)w*h!=pixels.length)return new Signature(0,0,0);
        int[] values=new int[81];int min=255,max=0;
        // Fixed-size stratified samples; work does not grow with camera resolution.
        for(int y=0;y<9;y++)for(int x=0;x<9;x++){
            int sum=0;
            for(int dy=0;dy<4;dy++)for(int dx=0;dx<4;dx++){
                int sx=(int)((long)(8*x+2*dx+1)*w/72);
                int sy=(int)((long)(8*y+2*dy+1)*h/72);
                sum+=pixels[sy*w+sx]&255;
            }
            int v=sum/16;values[y*9+x]=v;min=Math.min(min,v);max=Math.max(max,v);
        }
        long horizontal=0,vertical=0,strongHorizontal=0,strongVertical=0;
        int threshold=Math.max(2,(max-min)/24);
        for(int y=0;y<8;y++)for(int x=0;x<8;x++){
            int i=y*9+x;long bit=1L<<(y*8+x);
            int dx=values[i+1]-values[i],dy=values[i+9]-values[i];
            if(dx>0)horizontal|=bit;
            if(dy>0)vertical|=bit;
            if(Math.abs(dx)>=threshold)strongHorizontal|=bit;
            if(Math.abs(dy)>=threshold)strongVertical|=bit;
        }
        return new Signature(horizontal,vertical,max-min,strongHorizontal,strongVertical);
    }
    static final class Entry {
        final Signature signature;
        final double[] center;
        Entry(Signature signature,float[] pose){
            this.signature=signature;center=new double[]{pose[0],pose[1],pose[2]};
        }
    }
    // Never replace a stable reference merely because a passing object
    // provides new edges. No shifted or occlusion-tolerant match is used here.
    static boolean preferReplacement(Signature previous,Signature candidate){
        if(candidate==null||!candidate.usable())return false;
        if(previous==null||!previous.usable())return true;
        return previous.distance(candidate)<=12&&candidate.quality()>=previous.quality()+8
                &&preservesEstablishedRegions(previous,candidate);
    }
    // A global similarity score can hide a changed patch (e.g. excavation,
    // a vehicle or a worker). Protect established texture in every quadrant
    // before replacing a stored photo. This is not semantic classification.
    static boolean preservesEstablishedRegions(Signature previous,Signature candidate){
        for(long mask:Signature.QUADRANTS){
            long ph=previous.strongHorizontal&mask,pv=previous.strongVertical&mask;
            int established=Long.bitCount(ph)+Long.bitCount(pv);
            if(established<8)continue;
            long h=ph&candidate.strongHorizontal,v=pv&candidate.strongVertical;
            int shared=Long.bitCount(h)+Long.bitCount(v);
            int changed=Long.bitCount((previous.horizontal^candidate.horizontal)&h)
                    +Long.bitCount((previous.vertical^candidate.vertical)&v);
            if(2*shared<established||4*changed>shared)return false;
        }
        return true;
    }
    // Skip encoding only near a strong, matching reference. A new scene,
    // a weak stored image or a potentially better image is still sampled.
    // This is a workload heuristic, never a measurement quality gate.
    static boolean redundantCapture(Signature previous,Signature candidate,double separation){
        return previous!=null&&candidate!=null&&previous.usable()&&candidate.usable()
                &&Double.isFinite(separation)&&separation>=0&&separation<=.25
                &&previous.quality()>=120&&previous.distance(candidate)<=8
                &&!preferReplacement(previous,candidate);
    }
    // Extra photos are useful when the viewpoint and appearance both
    // differ. A changing object at the same camera position is not enough.
    static boolean distinctPerspective(Entry previous,Signature candidate,float[] pose){
        if(previous==null||candidate==null||!candidate.usable()||candidate.quality()<120
                ||pose==null||pose.length!=7)return false;
        double dx=pose[0]-previous.center[0],dy=pose[1]-previous.center[1],dz=pose[2]-previous.center[2];
        double d=dx*dx+dy*dy+dz*dz;
        return Double.isFinite(d)&&d>=.75*.75&&previous.signature.alignedDistance(candidate)>20;
    }
    // No target quota: every new perspective must add information relative
    // to ALL existing photographs. Better matching nearby images may replace
    // their own slot only, while corrupted/unknown occupied files are kept.
    static int selectPerspective(Entry[] prior,boolean[] occupied,Signature candidate,float[] pose){
        if(prior==null||occupied==null||prior.length!=occupied.length||candidate==null
                ||!candidate.usable()||pose==null||pose.length!=7)return -1;
        for(float v:pose)if(!Float.isFinite(v))return -1;
        int free=-1,replacement=-1,bestScore=129;
        boolean novel=true;
        for(int n=0;n<prior.length;n++){
            Entry e=prior[n];
            if(e==null){
                if(!occupied[n]&&free<0)free=n;
                continue;
            }
            double dx=pose[0]-e.center[0],dy=pose[1]-e.center[1],dz=pose[2]-e.center[2];
            double d=dx*dx+dy*dy+dz*dz;
            int score=e.signature.distance(candidate);
            if(Double.isFinite(d)&&d<.75*.75&&preferReplacement(e.signature,candidate)&&score<bestScore){
                replacement=n;bestScore=score;
            }
            if(!distinctPerspective(e,candidate,pose))novel=false;
        }
        if(replacement>=0)return replacement;
        return novel?free:-1;
    }
    static final class Match {
        final double[] center;
        final int distance;
        Match(Entry entry,int distance){center=entry.center.clone();this.distance=distance;}
    }
    enum Status { LOW_CONTRAST, INDEX_LOADING, NO_PHOTOS, NO_MATCH, AMBIGUOUS, MATCH, CANCELLED, MAP_CHANGED, RESOURCE_LIMIT }
    static final class Search {
        final Status status;
        final Match match;
        Search(Status status,Match match){this.status=status;this.match=match;}
    }
    private static Search result(Status status){return new Search(status,null);}
    static Match rank(Signature query,List<Entry> entries,BooleanSupplier cancelled){
        return rankDetailed(query,entries,cancelled).match;
    }
    static Search rankDetailed(Signature query,List<Entry> entries,BooleanSupplier cancelled){
        if(cancelled.getAsBoolean())return result(Status.CANCELLED);
        if(!query.usable())return result(Status.LOW_CONTRAST);
        Entry best=null;int score=129;
        PreparedQuery prepared=new PreparedQuery(query);
        // Scores fit in unsigned bytes, including the 129 sentinel.
        byte[] scores=new byte[entries.size()];
        java.util.Arrays.fill(scores,(byte)129);
        for(int i=0;i<entries.size();i++){
            if((i&127)==0&&cancelled.getAsBoolean())return result(Status.CANCELLED);
            Entry e=entries.get(i);if(!e.signature.usable())continue;
            int d=prepared.distance(e.signature);scores[i]=(byte)d;
            if(best==null||d<score){score=d;best=e;}
        }
        if(best==null)return result(Status.NO_PHOTOS);
        if(score>20)return result(Status.NO_MATCH);
        // Repeated or similar distant scenes are ambiguous even when one wins.
        for(int i=0;i<entries.size();i++){
            if((i&127)==0&&cancelled.getAsBoolean())return result(Status.CANCELLED);
            Entry e=entries.get(i);if(!e.signature.usable())continue;
            double dx=e.center[0]-best.center[0],dy=e.center[1]-best.center[1],dz=e.center[2]-best.center[2];
            if(dx*dx+dy*dy+dz*dz>16&&(scores[i]&255)<score+8)return result(Status.AMBIGUOUS);
        }
        return cancelled.getAsBoolean()?result(Status.CANCELLED):new Search(Status.MATCH,new Match(best,score));
    }
    // The store shares this index per project under its IO lock. A successful
    // write explicitly invalidates the slot even when length and mtime match.
    static final class HeaderCache {
        private static final class Header {
            final long modified,length;
            final Entry entry;
            Header(File file,Entry entry){this(file.lastModified(),file.length(),entry);}
            Header(long modified,long length,Entry entry){this.modified=modified;this.length=length;this.entry=entry;}
            boolean unchanged(File file){return modified==file.lastModified()&&length==file.length();}
        }
        private java.util.HashMap<String,Header> headers=new java.util.HashMap<>();
        int size(){return headers.size();}
        boolean known(File file){
            Header old=headers.get(file.getName());
            return old!=null&&old.unchanged(file)
                    &&!new File(file.getPath()+".bak").exists();
        }
        Entry get(File file){Header old=headers.get(file.getName());return old==null?null:old.entry;}
        void remember(File file,Entry entry){headers.put(file.getName(),new Header(file,entry));}
        void invalidate(String name){headers.remove(name);}
        void retain(File[] files){
            java.util.HashSet<String> names=new java.util.HashSet<>();
            for(File file:files)names.add(file.getName());
            headers.keySet().retainAll(names);
        }
        void clear(){headers=new java.util.HashMap<>();}
        private static final int MAGIC=0x46504831,MAX_RECORDS=50000,MAX_BYTES=8*1024*1024;
        // This is a disposable optimization. Never trust a partially decoded
        // snapshot, and never cache a failed read across process restarts.
        byte[] encode() throws IOException {
            if(headers.size()>MAX_RECORDS)return null;
            ByteArrayOutputStream body=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(body);
            out.writeInt(MAGIC);
            int count=0;for(Header h:headers.values())if(h.entry!=null)count++;
            out.writeInt(count);
            for(java.util.Map.Entry<String,Header> row:headers.entrySet()){
                Header h=row.getValue();if(h.entry==null)continue;
                out.writeUTF(row.getKey());out.writeLong(h.modified);out.writeLong(h.length);
                Signature q=h.entry.signature;
                out.writeLong(q.horizontal);out.writeLong(q.vertical);out.writeInt(q.contrast);
                out.writeLong(q.strongHorizontal);out.writeLong(q.strongVertical);
                for(double v:h.entry.center)out.writeFloat((float)v);
                if(body.size()>MAX_BYTES-8)return null;
            }
            out.flush();byte[] raw=body.toByteArray();
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(raw);
            out.writeLong(crc.getValue());out.flush();return body.toByteArray();
        }
        boolean decode(byte[] raw){
            if(raw==null||raw.length<16||raw.length>MAX_BYTES)return false;
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(raw,0,raw.length-8);
            try(DataInputStream tail=new DataInputStream(new ByteArrayInputStream(raw,raw.length-8,8));
                DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw,0,raw.length-8))){
                if(tail.readLong()!=crc.getValue()||in.readInt()!=MAGIC)return false;
                int count=in.readInt();if(count<0||count>MAX_RECORDS||count>(raw.length-16)/65)return false;
                java.util.HashMap<String,Header> restored=new java.util.HashMap<>();
                for(int n=0;n<count;n++){
                    String name=in.readUTF();long modified=in.readLong(),length=in.readLong();
                    if(name.length()>128||!name.matches("[-0-9_]+(?:alt[2-7]?)?[.]ref")
                            ||modified<0||length<=0||length>LocalReferencePhoto.MAX_BYTES+104)return false;
                    long h=in.readLong(),v=in.readLong();int contrast=in.readInt();
                    Signature q=new Signature(h,v,contrast,in.readLong(),in.readLong());
                    float[] pose={in.readFloat(),in.readFloat(),in.readFloat(),0,0,0,1};
                    if(!q.usable()||!Float.isFinite(pose[0])||!Float.isFinite(pose[1])||!Float.isFinite(pose[2])
                            ||restored.put(name,new Header(modified,length,new Entry(q,pose)))!=null)return false;
                }
                if(in.read()!=-1)return false;
                headers.putAll(restored);return true;
            }catch(IOException|RuntimeException invalid){return false;}
        }
    }
    private final HeaderCache headers=new HeaderCache();
    private long revision=-1, completedAt=-1;
    private boolean dirty,diskLoaded,diskDirty=true;
    private File[] files;
    private int cursor;
    private List<Entry> entries=new ArrayList<>();
    private static final long MIB=1024L*1024;
    private static final long MIN_FREE=16*MIB;
    static boolean memoryPermits(long available,long estimated){
        return available>=MIN_FREE&&estimated>=0&&estimated<=Math.min(available-MIN_FREE,available/2);
    }
    private static long availableHeap(){
        Runtime r=Runtime.getRuntime();return r.maxMemory()-(r.totalMemory()-r.freeMemory());
    }
    private static boolean memoryPermits(long estimated){return memoryPermits(availableHeap(),estimated);}
    private long memoryRetryAt=-1;
    private Search releaseForPressure(long now){
        // Keep disk data. Replace collections rather than retain their
        // backing capacity after clear; never rank an incomplete subset.
        trimForPressure(now);
        return result(Status.RESOURCE_LIMIT);
    }
    // External memory-pressure signals use the same backoff as local
    // heap checks. Do not rebuild the optional index immediately after trim.
    void trimForPressure(long now){
        long previousRetry=memoryRetryAt;
        clear();
        memoryRetryAt=Math.max(previousRetry,now+5000);
    }
    boolean memoryCoolingDown(long now){return memoryRetryAt>=0&&now<memoryRetryAt;}
    void changed(String name){headers.invalidate(name);dirty=true;diskDirty=true;}
    private static File diskFile(File directory){return new File(directory,"headers.v1");}
    boolean beforeWrite(File directory,String name){
        File file=diskFile(directory);
        // Invalidate before changing a photo, including same-size writes
        // within one filesystem timestamp tick. Refuse optional photo write
        // if a stale snapshot cannot be removed.
        new android.util.AtomicFile(file).delete();
        if(file.exists()||new File(file.getPath()+".bak").exists()||new File(file.getPath()+".new").exists())return false;
        diskLoaded=true;changed(name);return true;
    }
    private void loadDisk(File directory){
        if(diskLoaded)return;
        diskLoaded=true;
        File file=diskFile(directory);
        if(!file.exists()&&!new File(file.getPath()+".bak").exists())return;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new android.util.AtomicFile(file).openRead()))){
            long size=file.length();if(size<16||size>HeaderCache.MAX_BYTES||!memoryPermits(size*6))return;
            byte[] raw=new byte[(int)size];in.readFully(raw);
            if(in.read()==-1&&headers.decode(raw))diskDirty=false;
        }catch(IOException|RuntimeException ignored){/* rebuild from photos */}
    }
    private void saveDisk(File directory){
        if(!diskDirty||!directory.isDirectory()||directory.getUsableSpace()<128L*1024*1024
                ||!memoryPermits(256L*headers.size()+MIB))return;
        try{
            byte[] raw=headers.encode();if(raw==null)return;
            android.util.AtomicFile target=new android.util.AtomicFile(diskFile(directory));
            FileOutputStream stream=target.startWrite();
            try{stream.write(raw);target.finishWrite(stream);diskDirty=false;}
            catch(IOException|RuntimeException e){target.failWrite(stream);throw e;}
        }catch(IOException|RuntimeException ignored){/* optional cache */}
    }
    void clear(){headers.clear();files=null;entries=new ArrayList<>();cursor=0;dirty=true;completedAt=-1;diskLoaded=false;diskDirty=true;memoryRetryAt=-1;}
    Search find(File directory,LocalReferenceFeatures.ImageData image,long current,BooleanSupplier cancelled){
        Signature query=signature(image.pixels,image.width,image.height);
        if(cancelled.getAsBoolean())return result(Status.CANCELLED);
        if(!query.usable())return result(Status.LOW_CONTRAST);
        long now=android.os.SystemClock.elapsedRealtime();
        if(memoryCoolingDown(now))return result(Status.RESOURCE_LIMIT);
        if(!memoryPermits(MIB))return releaseForPressure(now);
        loadDisk(directory);
        if(revision!=current||files==null||dirty||(cursor==files.length&&now-completedAt>60000)){
            File[] next=directory.listFiles((dir,name)->name.endsWith(".ref"));
            // Do not publish a partial or empty index after a failed listing.
            if(next==null&&directory.isDirectory())return result(Status.INDEX_LOADING);
            if(next==null)next=new File[0];
            // Conservative allowance for file names, entries and map
            // bookkeeping. Existing headers already occupy current heap.
            if(!memoryPermits(128L*next.length+256L*Math.max(0,next.length-headers.size())))
                return releaseForPressure(now);
            headers.retain(next);
            files=next;cursor=0;entries.clear();revision=current;dirty=false;
            completedAt=files.length==0?now:-1;
        }
        long until=System.nanoTime()+12_000_000L;
        int reads=24,checks=4096;
        // Cached headers do not consume the expensive-read quota. Warm
        // scans may validate more names, still bounded by the same deadline.
        while(cursor<files.length&&reads>0&&checks-->0&&!cancelled.getAsBoolean()&&System.nanoTime()<until){
            if((cursor&127)==0&&!memoryPermits(MIB))return releaseForPressure(now);
            File file=files[cursor++];
            Entry entry;
            if(headers.known(file))entry=headers.get(file);
            else{
                reads--;
                try{entry=LocalReferencePhoto.readSignature(file);}
                catch(IOException|RuntimeException ignored){entry=null;}
                headers.remember(file,entry);diskDirty=true;
            }
            if(entry!=null)entries.add(entry);
        }
        if(cursor==files.length&&completedAt<0)completedAt=android.os.SystemClock.elapsedRealtime();
        // No winner while unseen distant images could still invalidate it.
        if(cancelled.getAsBoolean())return result(Status.CANCELLED);
        if(cursor<files.length)return result(Status.INDEX_LOADING);
        if(!memoryPermits(MIB+entries.size()))return releaseForPressure(now);
        saveDisk(directory);
        return rankDetailed(query,entries,cancelled);
    }
}
