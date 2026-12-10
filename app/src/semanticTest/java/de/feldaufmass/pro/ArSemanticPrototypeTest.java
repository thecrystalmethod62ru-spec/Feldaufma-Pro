package de.feldaufmass.pro;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.DataType;
import java.io.*;
import java.nio.*;
import java.security.MessageDigest;
import static org.junit.Assert.*;

/** Real offline inference smoke test. Synthetic color inputs do not establish
 * object recognition quality, physical accuracy or production performance. */
@RunWith(AndroidJUnit4.class)
public class ArSemanticPrototypeTest {
    private static final String HASH="ff36e24d40547fe9e645e2f4e8745d1876d6e38b332d39a82f0bf0f5d1d561b3";
    @Test public void pinnedModelExecutesOnDevice()throws Exception{
        Context test=InstrumentationRegistry.getInstrumentation().getContext();
        byte[] raw;
        try(InputStream in=test.getAssets().open("deeplab_v3.tflite")){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buf=new byte[8192];int count;
            while((count=in.read(buf))!=-1)bytes.write(buf,0,count);
            raw=bytes.toByteArray();
        }
        assertEquals(2780176,raw.length);
        StringBuilder sha=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))sha.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        assertEquals(HASH,sha.toString());
        ByteBuffer model=ByteBuffer.allocateDirect(raw.length).order(ByteOrder.nativeOrder());
        model.put(raw).rewind();
        int size=ArSemanticMask.SIZE,classes=ArSemanticMask.CLASSES;
        FloatBuffer input=ByteBuffer.allocateDirect(size*size*3*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        ByteBuffer output=ByteBuffer.allocateDirect(size*size*classes*4).order(ByteOrder.nativeOrder());
        long start=SystemClock.elapsedRealtime();
        try(Interpreter runner=new Interpreter(model,new Interpreter.Options().setNumThreads(2))){
            assertArrayEquals(new int[]{1,size,size,3},runner.getInputTensor(0).shape());
            assertArrayEquals(new int[]{1,size,size,classes},runner.getOutputTensor(0).shape());
            assertEquals(DataType.FLOAT32,runner.getInputTensor(0).dataType());
            assertEquals(DataType.FLOAT32,runner.getOutputTensor(0).dataType());
            long initMs=SystemClock.elapsedRealtime()-start;
            for(int trial=0;trial<3;trial++){
                input.rewind();
                for(int y=0;y<size;y++)for(int x=0;x<size;x++){
                    input.put(2f*x/(size-1)-1);input.put(2f*y/(size-1)-1);input.put(trial-1f);
                }
                input.rewind();output.rewind();long t=SystemClock.elapsedRealtime();
                runner.run(input,output);
                long elapsed=SystemClock.elapsedRealtime()-t;
                output.rewind();
                float[] values=new float[size*size*classes];output.asFloatBuffer().get(values);
                int normalized=0;
                for(int p=0;p<size*size;p++){
                    double sum=0;boolean prob=true;
                    for(int c=0;c<classes;c++){
                        float v=values[p*classes+c];assertTrue(Float.isFinite(v));
                        sum+=v;prob&=v>=0&&v<=1;
                    }
                    if(prob&&Math.abs(sum-1)<.02)normalized++;
                }
                ArSemanticMask mask=ArSemanticMask.fromProbabilities(trial+1,values);
                assertFalse(mask.movableAt(trial+2,size,size,100,100));
                Log.i("ArSemanticSmoke","trial="+trial+" init_ms="+initMs+" inference_ms="+elapsed+" normalized_pixels="+normalized+"/"+(size*size));
            }
        }
    }
}
