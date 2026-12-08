package de.feldaufmass.pro;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import org.opencv.core.*;

final class LocalReferenceStore {
    private static final int MAGIC=0x4C524631, MAGIC_CRC=0x4C524632, MAX=20000;
    private final AtomicFile file;
    LocalReferenceStore(Context context){
        file=new AtomicFile(new File(context.getFilesDir(),"opencv_experiment_v1.bin"));
    }
    synchronized void save(LocalReferenceLandmarks map) throws IOException {
        int n=map.points.size();
        if(n<12||n>MAX||map.descriptors.rows()!=n||
           map.descriptors.cols()!=32||map.descriptors.type()!=CvType.CV_8UC1)
            throw new IOException("Invalid landmark map");
        FileOutputStream stream=file.startWrite();
        try {
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();
            DataOutputStream out=new DataOutputStream(new java.util.zip.CheckedOutputStream(stream,crc));
            out.writeInt(MAGIC_CRC);out.writeInt(n);
            byte[] row=new byte[32];
            for(int i=0;i<n;i++){
                Point3 p=map.points.get(i);
                if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))
                    throw new IOException("Invalid coordinates");
                out.writeDouble(p.x);out.writeDouble(p.y);out.writeDouble(p.z);
                map.descriptors.get(i,0,row);out.write(row);
            }
            long checksum=crc.getValue();
            out.writeLong(checksum);
            out.flush();file.finishWrite(stream);
        }catch(IOException|RuntimeException e){file.failWrite(stream);throw e;}
    }
    synchronized LocalReferenceLandmarks load() throws IOException {
        LocalReferenceLandmarks map=new LocalReferenceLandmarks();
        boolean ok=false;
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        try(DataInputStream in=new DataInputStream(new java.util.zip.CheckedInputStream(file.openRead(),crc))){
            int version=in.readInt();
            if(version!=MAGIC && version!=MAGIC_CRC)throw new IOException("Unknown map version");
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
            if(version==MAGIC_CRC){
                long expected=crc.getValue();
                if(in.readLong()!=expected)throw new IOException("Referenzdatei beschädigt");
            }
            if(in.read()!=-1)throw new IOException("Unexpected map data");
            ok=true;return map;
        }finally{if(!ok)map.close();}
    }
    synchronized void clear(){file.delete();}
}
