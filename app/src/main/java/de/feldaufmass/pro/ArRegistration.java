package de.feldaufmass.pro;

/** Rigid gravity-aligned registration, mapping a new AR session into saved raw coordinates. */
final class ArRegistration {
    static final double MIN_BASELINE=0.30;
    final double cos,sin,tx,ty,tz,rms,maxError;
    private ArRegistration(double cos,double sin,double tx,double ty,double tz,double rms,double maxError){
        this.cos=cos;this.sin=sin;this.tx=tx;this.ty=ty;this.tz=tz;this.rms=rms;this.maxError=maxError;
    }
    ArMeasure.Point map(ArMeasure.Point p){
        return new ArMeasure.Point(cos*p.x-sin*p.z+tx,p.y+ty,sin*p.x+cos*p.z+tz);
    }
    /** Project saved coordinates back into the live camera coordinate frame. */
    ArMeasure.Point inverse(ArMeasure.Point p){
        double x=p.x-tx,z=p.z-tz;
        return new ArMeasure.Point(cos*x+sin*z,p.y-ty,-sin*x+cos*z);
    }
    /** Move the rendered project in live AR coordinates, rotating about a live pivot.
     * Original project points remain unchanged. Errors are unknown after manual adjustment.
     */
    ArRegistration adjusted(ArMeasure.Point pivot,double dx,double dy,double dz,double yaw){
        if(pivot==null)throw new IllegalArgumentException("Drehpunkt fehlt");
        for(double v:new double[]{dx,dy,dz,yaw})
            if(!Double.isFinite(v))throw new IllegalArgumentException("Ungültige Korrektur");
        double c=Math.cos(yaw),s=Math.sin(yaw);
        double ax=pivot.x+dx-c*pivot.x+s*pivot.z;
        double az=pivot.z+dz-s*pivot.x-c*pivot.z;
        double nc=cos*c+sin*s,ns=sin*c-cos*s;
        return new ArRegistration(nc,ns,tx-nc*ax+ns*az,ty-dy,tz-ns*ax-nc*az,
            Double.NaN,Double.NaN);
    }
    /** Forward rigid correction in the persistent project frame. */
    static ArRegistration projectCorrection(double dx,double dy,double dz,double yaw,double pivotX,double pivotZ){
        for(double v:new double[]{dx,dy,dz,yaw,pivotX,pivotZ})
            if(!Double.isFinite(v))throw new IllegalArgumentException("Ungültige Korrektur");
        double c=Math.cos(yaw),s=Math.sin(yaw);
        return new ArRegistration(c,s,pivotX+dx-c*pivotX+s*pivotZ,dy,
            pivotZ+dz-s*pivotX-c*pivotZ,Double.NaN,Double.NaN);
    }
    boolean within(double tolerance){
        return Double.isFinite(tolerance)&&tolerance>0&&maxError<=tolerance;
    }
    static ArRegistration single(ArMeasure.Point saved,ArMeasure.Point observed){
        return single(saved,observed,0);
    }
    /** Rotate live coordinates about the matched reference, without changing project dimensions. */
    static ArRegistration single(ArMeasure.Point saved,ArMeasure.Point observed,double yawRadians){
        if(saved==null||observed==null||!Double.isFinite(yawRadians))throw new IllegalArgumentException("Ungültige Referenz");
        double c=Math.cos(yawRadians),s=Math.sin(yawRadians);
        return new ArRegistration(c,s,saved.x-c*observed.x+s*observed.z,saved.y-observed.y,saved.z-s*observed.x-c*observed.z,0,0);
    }
    static ArRegistration fit(ArMeasure.Point[] saved,ArMeasure.Point[] observed){
        if(saved==null||observed==null||saved.length!=observed.length||saved.length<2)
            throw new IllegalArgumentException("Mindestens zwei Referenzpunkte erforderlich");
        int n=saved.length;
        double sx=0,sy=0,sz=0,ox=0,oy=0,oz=0,bs=0,bo=0;
        for(int i=0;i<n;i++){
            if(saved[i]==null||observed[i]==null)throw new IllegalArgumentException("Referenzpunkt fehlt");
            sx+=saved[i].x;sy+=saved[i].y;sz+=saved[i].z;
            ox+=observed[i].x;oy+=observed[i].y;oz+=observed[i].z;
            for(int j=0;j<i;j++){
                bs=Math.max(bs,saved[i].horizontalTo(saved[j]));
                bo=Math.max(bo,observed[i].horizontalTo(observed[j]));
            }
        }
        if(Math.min(bs,bo)<MIN_BASELINE)throw new IllegalArgumentException("Referenzpunkte zu nah");
        sx/=n;sy/=n;sz/=n;ox/=n;oy/=n;oz/=n;
        double dot=0,cross=0;
        for(int i=0;i<n;i++){
            double x=observed[i].x-ox,z=observed[i].z-oz,a=saved[i].x-sx,b=saved[i].z-sz;
            dot+=x*a+z*b;cross+=x*b-z*a;
        }
        double norm=Math.hypot(dot,cross);
        if(!Double.isFinite(norm)||norm<1e-9)throw new IllegalArgumentException("Referenzgeometrie unklar");
        double c=dot/norm,s=cross/norm,tx=sx-c*ox+s*oz,ty=sy-oy,tz=sz-s*ox-c*oz;
        ArRegistration transform=new ArRegistration(c,s,tx,ty,tz,0,0);
        double sum=0,max=0;
        for(int i=0;i<n;i++){
            double e=transform.map(observed[i]).spatialTo(saved[i]);
            sum+=e*e;max=Math.max(max,e);
        }
        if(!Double.isFinite(sum))throw new IllegalArgumentException("Ungültige Abweichung");
        return new ArRegistration(c,s,tx,ty,tz,Math.sqrt(sum/n),max);
    }
}
