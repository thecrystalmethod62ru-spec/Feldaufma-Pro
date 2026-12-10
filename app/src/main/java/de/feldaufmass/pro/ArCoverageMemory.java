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
    // Separate record type, same per-map cleanup and coarse cell key.
    private static final int RECOVERY_MAGIC=0x41525231;
    static int nextRecoveryScore(int prior,boolean difficult){
        int safe=Math.max(0,Math.min(6,prior));
        return difficult?Math.min(6,safe+2):Math.max(0,safe-1);
    }
    static int readRecovery(DataInputStream in) throws IOException {
        if(in.readInt()!=RECOVERY_MAGIC)return 0;
        int n=in.readUnsignedByte();
        return n>=1&&n<=6&&in.read()==-1?n:0;
    }
    static void writeRecovery(DataOutputStream out,int score) throws IOException {
        out.writeInt(RECOVERY_MAGIC);out.writeByte(score);
    }
    private static File recoveryPath(File directory,double[] center){
        String k=key(center);
        return k==null?null:new File(directory,k+".rec");
    }
    static int recoveryScore(File directory,double[] center){
        return scoreAt(recoveryPath(directory,center));
    }
    private static int scoreAt(File path){
        if(path==null||(!path.exists()&&!new File(path.getPath()+".bak").exists()))return 0;
        try(DataInputStream in=new DataInputStream(new android.util.AtomicFile(path).openRead())){
            return readRecovery(in);
        }catch(IOException|RuntimeException invalid){return 0;}
    }
    static void observeRecovery(File directory,double[] center,boolean difficult) throws IOException {
        updateScore(directory,recoveryPath(directory,center),difficult);
    }
    private static File revalidationPath(File directory,double[] center){
        String k=key(center);return k==null?null:new File(directory,k+".recheck");
    }
    static int revalidationScore(File directory,double[] center){return scoreAt(revalidationPath(directory,center));}
    static void observeRevalidation(File directory,double[] center,boolean needed) throws IOException {
        updateScore(directory,revalidationPath(directory,center),needed);
    }
    static boolean confirmRefresh(File directory,double[] center) throws IOException {
        File path=revalidationPath(directory,center);
        if(scoreAt(path)==0)return false;
        updateScore(directory,path,false);
        return true;
    }
    private static void updateScore(File directory,File path,boolean difficult) throws IOException {
        if(path==null)return;
        int prior=scoreAt(path),score=nextRecoveryScore(prior,difficult);
        if(score==prior)return;
        android.util.AtomicFile file=new android.util.AtomicFile(path);
        if(score==0){file.delete();return;}
        if(!directory.isDirectory()&&!directory.mkdirs())return;
        if(directory.getUsableSpace()<128L*1024*1024)return;
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);writeRecovery(out,score);out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
    }
    // Calendar-day evidence (UTC) from applied registrations only.
    // Repeated recoveries on one day cannot manufacture cross-day support.
    private static final int DAY_MAGIC=0x41524431;
    static final class DayHistory {
        final long day;
        final int difficultDays;
        DayHistory(long day,int difficultDays){this.day=day;this.difficultDays=difficultDays;}
    }
    static long utcDay(long millis){return Math.floorDiv(millis,86400000L);}
    static DayHistory nextDay(DayHistory prior,long day,boolean difficult){
        if(day<0||prior!=null&&day<prior.day)return prior;
        if(prior!=null&&day==prior.day){
            if(!difficult||prior.difficultDays>0)return prior;
            return new DayHistory(day,1);
        }
        int count=prior==null||day-prior.day>30?0:prior.difficultDays;
        return new DayHistory(day,difficult?Math.min(3,count+1):0);
    }
    static int dayPriority(DayHistory history,long day){
        return history!=null&&day>=history.day&&day-history.day<=30&&history.difficultDays>=2?4:0;
    }
    static DayHistory readDays(DataInputStream in) throws IOException {
        if(in.readInt()!=DAY_MAGIC)return null;
        long day=in.readLong();int n=in.readUnsignedByte();
        return day>=0&&n<=3&&in.read()==-1?new DayHistory(day,n):null;
    }
    static void writeDays(DataOutputStream out,DayHistory history) throws IOException {
        out.writeInt(DAY_MAGIC);out.writeLong(history.day);out.writeByte(history.difficultDays);
    }
    private static File dayPath(File directory,double[] center){
        String k=key(center);return k==null?null:new File(directory,k+".days");
    }
    private static DayHistory historyAt(File path){
        if(path==null||(!path.exists()&&!new File(path.getPath()+".bak").exists()))return null;
        try(DataInputStream in=new DataInputStream(new android.util.AtomicFile(path).openRead())){
            return readDays(in);
        }catch(IOException|RuntimeException invalid){return null;}
    }
    static int crossDayPriority(File directory,double[] center,long day){
        return dayPriority(historyAt(dayPath(directory,center)),day);
    }
    static void observeDay(File directory,double[] center,long day,boolean difficult) throws IOException {
        File path=dayPath(directory,center);if(path==null)return;
        DayHistory prior=historyAt(path),next=nextDay(prior,day,difficult);
        if(next==null||next==prior)return;
        if(!directory.isDirectory()&&!directory.mkdirs())return;
        if(directory.getUsableSpace()<128L*1024*1024)return;
        android.util.AtomicFile file=new android.util.AtomicFile(path);
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);writeDays(out,next);out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
    }
    static void clear(File directory){
        File[] entries=directory.listFiles();
        if(entries!=null)for(File entry:entries)if(entry.isFile())entry.delete();
        directory.delete();
    }
}
