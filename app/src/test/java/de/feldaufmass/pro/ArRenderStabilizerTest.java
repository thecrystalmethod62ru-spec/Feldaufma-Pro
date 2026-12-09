package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArRenderStabilizerTest {
    private static long ms(long t){return t*1_000_000L;}
    @Test public void smallCorrectionsAreSmoothedAndBounded(){
        ArRenderStabilizer filter=new ArRenderStabilizer();
        filter.update(ms(100),new float[3],true);
        float[] raw={.015f,0,0};
        float[] display=filter.update(ms(116),raw,true);
        assertTrue(display[0]>0&&display[0]<raw[0]);
        assertTrue(raw[0]-display[0]<=.010001);
        assertEquals(.015f,raw[0],0);
        float[] later=filter.update(ms(216),raw,true);
        assertTrue(later[0]>display[0]);
    }
    @Test public void realMotionReceivesFasterResponseAndRotationForcesSnap(){
        ArRenderStabilizer fast=new ArRenderStabilizer(),slow=new ArRenderStabilizer();
        fast.update(ms(100),new float[3],true);
        slow.update(ms(100),new float[3],true);
        float fastLag=.015f-fast.update(ms(116),new float[]{.015f,0,0},true)[0];
        float slowLag=.015f-slow.update(ms(200),new float[]{.015f,0,0},true)[0];
        assertTrue(fastLag<.01f);
        assertTrue(slowLag<.01f);
        float[] identity={0,0,0,1};
        float[] negative={0,0,0,-1};
        float[] yaw={0,(float)Math.sin(Math.toRadians(.1)),0,(float)Math.cos(Math.toRadians(.1))};
        assertFalse(ArRenderStabilizer.rotationChanged(identity,negative));
        assertTrue(ArRenderStabilizer.rotationChanged(identity,yaw));
        ArRenderStabilizer filter=new ArRenderStabilizer();
        filter.update(ms(100),new float[3],identity,true);
        assertArrayEquals(new float[]{.005f,0,0},filter.update(ms(116),new float[]{.005f,0,0},yaw,true),0);
    }
    @Test public void jumpsGapsAndDisabledModeNeverInterpolate(){
        ArRenderStabilizer filter=new ArRenderStabilizer();
        filter.update(ms(100),new float[3],true);
        assertArrayEquals(new float[]{.05f,0,0},filter.update(ms(116),new float[]{.05f,0,0},true),0);
        assertArrayEquals(new float[]{.055f,0,0},filter.update(ms(500),new float[]{.055f,0,0},true),0);
        assertArrayEquals(new float[]{.06f,0,0},filter.update(ms(516),new float[]{.06f,0,0},false),0);
        assertArrayEquals(new float[]{.065f,0,0},filter.update(ms(532),new float[]{.065f,0,0},true),0);
        assertArrayEquals(new float[]{.085f,0,0},filter.update(ms(532),new float[]{.085f,0,0},true),0);
        filter.reset();
        assertArrayEquals(new float[]{.09f,0,0},filter.update(ms(548),new float[]{.09f,0,0},true),0);
    }
    @Test public void reusedInputAndReturnedBuffersCannotCorruptHistory(){
        ArRenderStabilizer reused=new ArRenderStabilizer(),independent=new ArRenderStabilizer();
        float[] raw={0,0,0},rotation={0,0,0,1};
        for(int i=0;i<30;i++){
            raw[0]=i%2==0?.005f:.012f;
            raw[1]=i%3==0?.002f:0;
            double yaw=Math.toRadians(i==15?.4:0);
            rotation[1]=(float)Math.sin(yaw/2);
            rotation[3]=(float)Math.cos(yaw/2);
            float[] expected=independent.update(ms(100+i*16),raw.clone(),rotation.clone(),true);
            float[] actual=reused.update(ms(100+i*16),raw,rotation,true);
            assertArrayEquals(expected,actual,0);
            actual[0]=100;actual[1]=100;actual[2]=100;
        }
    }
    @Test public void reusedBuffersStillResetAfterDisabledFrame(){
        ArRenderStabilizer filter=new ArRenderStabilizer();
        float[] raw={0,0,0},rotation={0,0,0,1};
        filter.update(ms(100),raw,rotation,true);
        raw[0]=.012f;
        filter.update(ms(116),raw,rotation,true);
        raw[0]=.015f;
        assertArrayEquals(raw,filter.update(ms(132),raw,rotation,false),0);
        raw[0]=.016f;
        assertArrayEquals(raw,filter.update(ms(148),raw,rotation,true),0);
    }
    @Test public void missingOrInvalidRotationBreaksSmoothingContinuity(){
        float[] identity={0,0,0,1};
        float[][] invalid={null,new float[0],new float[4],new float[]{0,Float.NaN,0,1}};
        for(float[] rotation:invalid){
            ArRenderStabilizer filter=new ArRenderStabilizer();
            filter.update(ms(100),new float[3],identity,true);
            float[] raw={.012f,0,0};
            assertTrue(filter.update(ms(116),raw,identity,true)[0]<raw[0]);
            assertArrayEquals(raw,filter.update(ms(132),raw,rotation,true),0);
            float[] next={.015f,0,0};
            assertArrayEquals(next,filter.update(ms(148),next,identity,true),0);
            assertTrue(filter.update(ms(164),new float[]{.018f,0,0},identity,true)[0]<.018f);
        }
    }
    @Test public void sameFrameCorrectionSnapsButIdenticalRenderIsIdempotent(){
        ArRenderStabilizer filter=new ArRenderStabilizer();
        float[] rotation={0,0,0,1};
        filter.update(ms(100),new float[3],rotation,true);
        float[] raw={.012f,0,0};
        float[] display=filter.update(ms(116),raw,rotation,true);
        assertTrue(display[0]<raw[0]);
        assertArrayEquals(display,filter.update(ms(116),raw.clone(),rotation,true),0);
        float[] corrected={.009f,.001f,0};
        assertArrayEquals(corrected,filter.update(ms(116),corrected,rotation,true),0);
        assertArrayEquals(corrected,filter.update(ms(116),corrected.clone(),rotation,true),0);
    }
}
