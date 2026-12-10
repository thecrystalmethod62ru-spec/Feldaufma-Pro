package de.feldaufmass.pro;

import android.graphics.Bitmap;
import android.util.AtomicFile;
import java.io.*;

/** Small, local grayscale keyframes. Not a source of metric pose evidence. */
final class LocalReferencePhoto {
    static final int MAX_SIDE=320, MAX_BYTES=96*1024;
    private static final long FREE_RESERVE=128L*1024*1024;
    private static final int MAGIC=0x4C504831, MAGIC_SIGNATURE=0x4C504832, MAGIC_EDGE_MASK=0x4C504833;
    final LocalReferencePhotoIndex.Signature signature;
    final byte[] jpeg;
    final int width,height;
    final float fx,fy,cx,cy;
    final long timestamp;
    private LocalReferencePhoto(byte[] jpeg,int width,int height,float fx,float fy,float cx,float cy,long timestamp,LocalReferencePhotoIndex.Signature signature){
        this.signature=signature;
        this.jpeg=jpeg;this.width=width;this.height=height;this.fx=fx;this.fy=fy;this.cx=cx;this.cy=cy;this.timestamp=timestamp;
    }
    static LocalReferencePhoto capture(LocalReferenceFeatures.ImageData image){
        if(image.width<=0||image.height<=0||(long)image.width*image.height!=image.pixels.length)return null;
        return capture(image,LocalReferencePhotoIndex.signature(image.pixels,image.width,image.height));
    }
    static LocalReferencePhoto capture(LocalReferenceFeatures.ImageData image,LocalReferencePhotoIndex.Signature signature){
        if(signature==null||!signature.usable())return null;
        double scale=Math.min(1.0,MAX_SIDE/(double)Math.max(image.width,image.height));
        int w=Math.max(1,(int)Math.round(image.width*scale)),h=Math.max(1,(int)Math.round(image.height*scale));
        int[] pixels=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int sx=(int)((long)x*image.width/w),sy=(int)((long)y*image.height/h);
            int v=image.pixels[sy*image.width+sx]&255;
            pixels[y*w+x]=0xff000000|v*0x010101;
        }
        Bitmap bitmap=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
        try{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,72,out)||out.size()==0||out.size()>MAX_BYTES)return null;
            float sx=w/(float)image.width,sy=h/(float)image.height;
            return new LocalReferencePhoto(out.toByteArray(),w,h,image.fx*sx,image.fy*sy,image.cx*sx,image.cy*sy,image.timestamp,signature);
        }finally{bitmap.recycle();}
    }
    // A bounded 8 azimuth x 3 elevation slots per four-metre spatial cell.
    // No global viewpoint cap: long routes can acquire their own cells.
    static String slot(float[] pose){
        if(pose==null||pose.length!=7)return null;
        for(float v:pose)if(!Float.isFinite(v))return null;
        double x=pose[3],y=pose[4],z=pose[5],w=pose[6],n=Math.sqrt(x*x+y*y+z*z+w*w);
        if(n<1e-6)return null;
        x/=n;y/=n;z/=n;w/=n;
        double dx=-2*(x*z+w*y),dy=-2*(y*z-w*x),dz=-(1-2*(x*x+y*y));
        int heading=(int)Math.floor((Math.atan2(dx,-dz)+Math.PI)*4/Math.PI)%8;
        int elevation=dy>0.5?2:dy< -0.5?0:1;
        return (long)Math.floor(pose[0]/4.0)+"_"+(long)Math.floor(pose[1]/4.0)+"_"
            +(long)Math.floor(pose[2]/4.0)+"_"+heading+"_"+elevation+".ref";
    }
    // Per direction, retain only useful verified perspectives. The ceiling
    // bounds disk and index costs, not the number of cells along the route.
    static final int MAX_PERSPECTIVES=8;
    static String perspectiveSlot(float[] pose,int index){
        String key=slot(pose);
        if(key==null||index<0||index>=MAX_PERSPECTIVES)return null;
        if(index==0)return key;
        return key.substring(0,key.length()-4)+(index==1?"_alt":"_alt"+index)+".ref";
    }
    static String alternateSlot(float[] pose){return perspectiveSlot(pose,1);}
    static boolean validSlot(String name,float[] pose){
        if(name==null)return false;
        for(int i=0;i<MAX_PERSPECTIVES;i++)if(name.equals(perspectiveSlot(pose,i)))return true;
        return false;
    }
    enum SaveResult { SAVED, RETAINED, SKIPPED }
    SaveResult save(File directory,float[] pose) throws IOException {
        return save(directory,pose,null);
    }
    SaveResult save(File directory,float[] pose,java.util.function.Predicate<String> beforeWrite) throws IOException {
        String key=slot(pose);if(key==null||!signature.usable())return SaveResult.SKIPPED;
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Fotoordner nicht verfügbar");
        LocalReferencePhotoIndex.Entry[] prior=new LocalReferencePhotoIndex.Entry[MAX_PERSPECTIVES];
        boolean[] occupied=new boolean[MAX_PERSPECTIVES];
        for(int n=0;n<MAX_PERSPECTIVES;n++){
            File source=new File(directory,perspectiveSlot(pose,n));
            occupied[n]=source.exists()||new File(source.getPath()+".bak").exists();
            if(occupied[n]){
                try{prior[n]=readSignature(source);}
                catch(IOException damaged){android.util.Log.w("OpenCVPhoto","Unreadable photo retained",damaged);}
            }
        }
        int selected=LocalReferencePhotoIndex.selectPerspective(prior,occupied,signature,pose);
        if(selected<0)return SaveResult.RETAINED;
        File path=new File(directory,perspectiveSlot(pose,selected));
        if(directory.getUsableSpace()<FREE_RESERVE+MAX_BYTES)return SaveResult.SKIPPED;
        if(beforeWrite!=null&&!beforeWrite.test(path.getName()))return SaveResult.SKIPPED;
        AtomicFile target=new AtomicFile(path);
        FileOutputStream stream=target.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);
            out.writeInt(MAGIC_EDGE_MASK);out.writeInt(width);out.writeInt(height);
            out.writeFloat(fx);out.writeFloat(fy);out.writeFloat(cx);out.writeFloat(cy);
            out.writeLong(timestamp);
            for(float v:pose)out.writeFloat(v);
            out.writeLong(signature.horizontal);out.writeLong(signature.vertical);out.writeInt(signature.contrast);
            out.writeLong(signature.strongHorizontal);out.writeLong(signature.strongVertical);
            out.writeInt(jpeg.length);out.write(jpeg);out.flush();
            target.finishWrite(stream);
        }catch(IOException|RuntimeException e){target.failWrite(stream);throw e;}
        return SaveResult.SAVED;
    }
    // Legacy images are decoded once during bounded index construction; new files
    // expose their signature in the header without reading or decoding the JPEG.
    static LocalReferencePhotoIndex.Entry readSignature(File file) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new AtomicFile(file).openRead()))){
            int magic=in.readInt(),w=in.readInt(),h=in.readInt();
            if((magic!=MAGIC&&magic!=MAGIC_SIGNATURE&&magic!=MAGIC_EDGE_MASK)||w<1||h<1||w>MAX_SIDE||h>MAX_SIDE)return null;
            for(int i=0;i<4;i++)if(!Float.isFinite(in.readFloat()))return null;
            in.readLong();
            float[] pose=new float[7];for(int i=0;i<7;i++)pose[i]=in.readFloat();
            if(!validSlot(file.getName(),pose))return null;
            LocalReferencePhotoIndex.Signature sig;
            if(magic==MAGIC_SIGNATURE||magic==MAGIC_EDGE_MASK){
                long horizontal=in.readLong(),vertical=in.readLong();int contrast=in.readInt();
                boolean masked=magic==MAGIC_EDGE_MASK;
                sig=masked?new LocalReferencePhotoIndex.Signature(horizontal,vertical,contrast,in.readLong(),in.readLong())
                    :new LocalReferencePhotoIndex.Signature(horizontal,vertical,contrast);
                int bytes=in.readInt();if(bytes<=0||bytes>MAX_BYTES||file.length()!=(masked?104L:88L)+bytes)return null;
            }else{
                int bytes=in.readInt();if(bytes<=0||bytes>MAX_BYTES)return null;
                byte[] jpeg=new byte[bytes];in.readFully(jpeg);if(in.read()!=-1)return null;
                android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
                options.inJustDecodeBounds=true;
                android.graphics.BitmapFactory.decodeByteArray(jpeg,0,bytes,options);
                if(options.outWidth!=w||options.outHeight!=h)return null;
                options.inJustDecodeBounds=false;
                Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(jpeg,0,bytes,options);
                if(bitmap==null)return null;
                try{
                    int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
                    byte[] gray=new byte[pixels.length];for(int i=0;i<gray.length;i++)gray[i]=(byte)(pixels[i]&255);
                    sig=LocalReferencePhotoIndex.signature(gray,w,h);
                }finally{bitmap.recycle();}
            }
            return sig.usable()?new LocalReferencePhotoIndex.Entry(sig,pose):null;
        }
    }
    static void clear(File directory){
        File[] entries=directory.listFiles();
        if(entries!=null)for(File entry:entries)if(entry.isFile()&&!entry.delete())
            android.util.Log.w("OpenCVPhoto","Reference photo cleanup deferred");
        if(directory.isDirectory()&&!directory.delete())android.util.Log.w("OpenCVPhoto","Photo directory cleanup deferred");
    }
}
