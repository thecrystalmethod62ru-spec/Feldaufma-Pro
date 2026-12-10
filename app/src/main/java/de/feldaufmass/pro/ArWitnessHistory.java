package de.feldaufmass.pro;

import java.io.*;
import java.util.*;

/** Optional per-region history of reliable witnesses from applied registrations.
 * No raw descriptors or coordinates are stored. Hashes are local identifiers,
 * not proof of permanence; missing observations never count against a point. */
final class ArWitnessHistory {
    private static final int MAGIC=0x41574831, CAPACITY=256;
    static final int MAX_OBSERVATION=128;
    static final class Seen {
        final long day;final int days;
        Seen(long day,int days){this.day=day;this.days=days;}
    }
    private final LinkedHashMap<Long,Seen> rows=new LinkedHashMap<>();
    static long identifier(double x,double y,double z,byte[] descriptor){
        // Stored project coordinates and descriptor, not transient map row index.
        long h=0xcbf29ce484222325L;
        for(long v:new long[]{Double.doubleToLongBits(x),Double.doubleToLongBits(y),Double.doubleToLongBits(z)})
            for(int i=0;i<8;i++){h^=(v>>>(8*i))&255;h*=0x100000001b3L;}
        for(byte v:descriptor){h^=v&255;h*=0x100000001b3L;}
        return h;
    }
    int days(long key,long today){
        Seen s=rows.get(key);
        return s!=null&&today>=s.day&&today-s.day<=30?s.days:0;
    }
    boolean observe(long today,long[] keys){
        if(today<0||keys==null||keys.length>MAX_OBSERVATION)return false;
        boolean changed=false;
        for(long key:keys){
            Seen s=rows.get(key);
            if(s!=null&&today<=s.day)continue;
            int n=s==null||today-s.day>30?1:Math.min(3,s.days+1);
            rows.remove(key);rows.put(key,new Seen(today,n));changed=true;
            while(rows.size()>CAPACITY)rows.remove(rows.keySet().iterator().next());
        }
        return changed;
    }
    void write(DataOutputStream out)throws IOException{
        out.writeInt(MAGIC);out.writeInt(rows.size());
        for(Map.Entry<Long,Seen> e:rows.entrySet()){
            out.writeLong(e.getKey());out.writeLong(e.getValue().day);out.writeByte(e.getValue().days);
        }
    }
    static ArWitnessHistory read(DataInputStream in)throws IOException{
        ArWitnessHistory h=new ArWitnessHistory();
        if(in.readInt()!=MAGIC)throw new IOException("Invalid witness history");
        int count=in.readInt();
        if(count<0||count>CAPACITY)throw new IOException("Invalid witness count");
        for(int i=0;i<count;i++){
            long key=in.readLong(),day=in.readLong();int n=in.readUnsignedByte();
            if(day<0||n<1||n>3||h.rows.put(key,new Seen(day,n))!=null)
                throw new IOException("Invalid witness record");
        }
        if(in.read()!=-1)throw new IOException("Trailing witness data");
        return h;
    }
    // A lack of history is neutral. Only a well-populated recent history
    // can suggest another independent search, never certify a pose.
    boolean recommendsGlobal(long today,long[] keys){
        if(keys==null||keys.length<8||keys.length>MAX_OBSERVATION)return false;
        int established=0;
        for(long key:rows.keySet())if(days(key,today)>=2)established++;
        if(established<12)return false;
        Set<Long> unique=new HashSet<>();
        int shared=0;
        for(long key:keys)if(unique.add(key)&&days(key,today)>=2)shared++;
        return unique.size()>=8&&shared*4<unique.size();
    }
    static boolean recommendsGlobal(File directory,double[] center,long today,long[] keys){
        String name=ArCoverageMemory.key(center);
        if(name==null||keys==null||keys.length<8||keys.length>MAX_OBSERVATION)return false;
        android.util.AtomicFile file=new android.util.AtomicFile(new File(directory,name+".witness"));
        try(DataInputStream in=new DataInputStream(file.openRead())){
            return read(in).recommendsGlobal(today,keys);
        }catch(IOException|RuntimeException unavailable){return false;}
    }
    static void persist(File directory,double[] center,long today,long[] keys)throws IOException{
        String name=ArCoverageMemory.key(center);
        if(name==null||keys==null||keys.length==0||keys.length>MAX_OBSERVATION)return;
        if(!directory.isDirectory()&&!directory.mkdirs())return;
        if(directory.getUsableSpace()<128L*1024*1024)return;
        android.util.AtomicFile file=new android.util.AtomicFile(new File(directory,name+".witness"));
        ArWitnessHistory h=new ArWitnessHistory();
        try(DataInputStream in=new DataInputStream(file.openRead())){h=read(in);}
        catch(FileNotFoundException missing){/* first observation */}
        catch(IOException invalid){return;} // do not overwrite unreadable evidence
        if(!h.observe(today,keys))return;
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);h.write(out);out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException failure){file.failWrite(stream);throw failure;}
    }
}
