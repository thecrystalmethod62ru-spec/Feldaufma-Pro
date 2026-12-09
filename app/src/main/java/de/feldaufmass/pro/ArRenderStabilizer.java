package de.feldaufmass.pro;

/** Render-only translation filter. Never use for capture, export or registration. */
final class ArRenderStabilizer {
    private static final double MAX_LAG=0.01, SNAP_METRES=0.02, TAU_SECONDS=0.09;
    private long timestamp=-1;
    private final float[] filtered=new float[3];
    void reset(){timestamp=-1;}
    float[] update(long time,float[] raw,boolean enabled){
        boolean finite=Float.isFinite(raw[0])&&Float.isFinite(raw[1])&&Float.isFinite(raw[2]);
        if(!finite||time<=0||!enabled){reset();return raw.clone();}
        double dx=raw[0]-filtered[0],dy=raw[1]-filtered[1],dz=raw[2]-filtered[2];
        double distance=Math.sqrt(dx*dx+dy*dy+dz*dz);
        double dt=(time-timestamp)*1e-9;
        if(time==timestamp&&distance<=MAX_LAG)return filtered.clone();
        if(timestamp<0||dt<=0||dt>0.25||distance>SNAP_METRES){
            System.arraycopy(raw,0,filtered,0,3);
        }else{
            double residual=Math.min(distance*Math.exp(-dt/TAU_SECONDS),MAX_LAG);
            double ratio=distance>0?residual/distance:0;
            filtered[0]=(float)(raw[0]-dx*ratio);
            filtered[1]=(float)(raw[1]-dy*ratio);
            filtered[2]=(float)(raw[2]-dz*ratio);
        }
        timestamp=time;
        return filtered.clone();
    }
}
