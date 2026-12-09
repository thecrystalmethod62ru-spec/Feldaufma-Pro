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
}
