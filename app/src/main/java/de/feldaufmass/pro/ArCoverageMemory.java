package de.feldaufmass.pro;

import java.io.*;

/** Per-map, coarse spatial memory. Only fresh coverage can confirm an old deficit.
 * One small record per visited weak cell; no images or exact camera poses. */
final class ArCoverageMemory {
    private static final int MAGIC=0x41524331;
    static String key(double[] center){
        if(center==null||center.length!=3)return null;
        for(double v:center)if(!Double.isFinite(v)||Math.abs(v)>1e8)return null;
        return (long)Math.floor(center[0]/4)+"_"+(long)Math.floor(center[1]/4)+"_"+(long)Math.floor(center[2]/4)+".cov";
    }
    static boolean recurring(ArLocalCoverage.Deficit previous,ArLocalCoverage.Deficit current){
        return current!=null&&current!=ArLocalCoverage.Deficit.NONE&&previous==current;
    }
    static ArLocalCoverage.Deficit read(DataInputStream in) throws IOException {
        if(in.readInt()!=MAGIC)return null;
        int n=in.readUnsignedByte();
        ArLocalCoverage.Deficit[] values=ArLocalCoverage.Deficit.values();
        if(n==0||n>=values.length||in.read()!=-1)return null;
        return values[n];
    }
    static void write(DataOutputStream out,ArLocalCoverage.Deficit deficit) throws IOException {
        out.writeInt(MAGIC);out.writeByte(deficit.ordinal());
    }
    static boolean observe(File directory,double[] center,ArLocalCoverage.Deficit current) throws IOException {
        String key=key(center);if(key==null||current==null)return false;
        File path=new File(directory,key);
        android.util.AtomicFile file=new android.util.AtomicFile(path);
        if(current==ArLocalCoverage.Deficit.NONE){
            file.delete();return false;
        }
        ArLocalCoverage.Deficit prior=null;
        if(path.exists()||new File(path.getPath()+".bak").exists()){
            try(DataInputStream in=new DataInputStream(file.openRead())){prior=read(in);}
            catch(IOException invalid){/* replace only with current observations */}
        }
        if(recurring(prior,current))return true;
        if(!directory.isDirectory()&&!directory.mkdirs())return false;
        if(directory.getUsableSpace()<128L*1024*1024)return false;
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);write(out,current);out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
        return false;
    }
    static void clear(File directory){
        File[] entries=directory.listFiles();
        if(entries!=null)for(File entry:entries)if(entry.isFile())entry.delete();
        directory.delete();
    }
}
