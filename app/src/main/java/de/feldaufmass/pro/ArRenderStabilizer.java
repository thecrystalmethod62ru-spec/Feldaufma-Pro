package de.feldaufmass.pro;

/** Render-only translation filter. Never use for capture, export or registration. */
final class ArRenderStabilizer {
    private static final double MAX_LAG=0.01, SNAP_METRES=0.02, TAU_SECONDS=0.09;
    private static final double FAST_TAU_SECONDS=0.025, FAST_SPEED=0.20;
    private final float[] previousRaw=new float[3],previousRotation=new float[4];
    private boolean hasRaw,hasRotation;
    private long timestamp=-1;
    private final float[] filtered=new float[3];
    void reset(){timestamp=-1;hasRaw=false;hasRotation=false;}
    // Rotation is intentionally never filtered: even a tiny angular lag
    // can shift the far end of a kilometre-long route substantially.
    float[] update(long time,float[] raw,float[] rotation,boolean enabled){
        // Missing or invalid orientation cannot establish continuity across frames.
        if(!validRotation(rotation)){
            reset();
            return raw.clone();
        }
        if(!hasRotation||rotationChanged(previousRotation,rotation))reset();
        float[] result=update(time,raw,enabled);
        if(enabled&&time>0&&hasRaw){
            System.arraycopy(rotation,0,previousRotation,0,4);hasRotation=true;
        }else hasRotation=false;
        return result;
    }
    private static boolean validRotation(float[] rotation){
        if(rotation==null||rotation.length<4)return false;
        double norm=0;
        for(int i=0;i<4;i++)norm+=(double)rotation[i]*rotation[i];
        return Double.isFinite(norm)&&norm>=1e-12;
    }
    static boolean rotationChanged(float[] a,float[] b){
        if(!validRotation(a)||!validRotation(b))return true;
        double dot=0,aa=0,bb=0;
        for(int i=0;i<4;i++){dot+=(double)a[i]*b[i];aa+=(double)a[i]*a[i];bb+=(double)b[i]*b[i];}
        if(!Double.isFinite(aa)||!Double.isFinite(bb)||aa<1e-12||bb<1e-12)return true;
        double angle=2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(aa*bb)));
        return angle>Math.toRadians(0.10);
    }
    float[] update(long time,float[] raw,boolean enabled){
        boolean finite=Float.isFinite(raw[0])&&Float.isFinite(raw[1])&&Float.isFinite(raw[2]);
        if(!finite||time<=0||!enabled){reset();return raw.clone();}
        double dx=raw[0]-filtered[0],dy=raw[1]-filtered[1],dz=raw[2]-filtered[2];
        double distance=Math.sqrt(dx*dx+dy*dy+dz*dz);
        double dt=(time-timestamp)*1e-9;
        // Repeated rendering of the identical frame must be idempotent.
        // A changed pose with the same timestamp is an explicit correction,
        // not another observation to smooth against stale history.
        if(time==timestamp&&hasRaw&&raw[0]==previousRaw[0]
                &&raw[1]==previousRaw[1]&&raw[2]==previousRaw[2])return filtered.clone();
        if(timestamp<0||dt<=0||dt>0.25||distance>SNAP_METRES){
            System.arraycopy(raw,0,filtered,0,3);
        }else{
            double speed=0;
            if(hasRaw){
                double vx=raw[0]-previousRaw[0],vy=raw[1]-previousRaw[1],vz=raw[2]-previousRaw[2];
                speed=Math.sqrt(vx*vx+vy*vy+vz*vz)/dt;
            }
            double blend=Math.min(1,speed/FAST_SPEED);
            double tau=TAU_SECONDS+(FAST_TAU_SECONDS-TAU_SECONDS)*blend;
            double residual=Math.min(distance*Math.exp(-dt/tau),MAX_LAG);
            double ratio=distance>0?residual/distance:0;
            filtered[0]=(float)(raw[0]-dx*ratio);
            filtered[1]=(float)(raw[1]-dy*ratio);
            filtered[2]=(float)(raw[2]-dz*ratio);
        }
        timestamp=time;System.arraycopy(raw,0,previousRaw,0,3);hasRaw=true;
        return filtered.clone();
    }
}
