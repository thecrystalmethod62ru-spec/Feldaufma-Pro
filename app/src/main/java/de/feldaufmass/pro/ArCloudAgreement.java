package de.feldaufmass.pro;

/** Relative consistency only; two matching estimates can share an absolute bias. */
final class ArCloudAgreement {
    private ArCloudAgreement(){}
    static boolean accept(double maxShiftM,double angleDegrees){
        return Double.isFinite(maxShiftM)&&Double.isFinite(angleDegrees)
            &&maxShiftM>=0&&angleDegrees>=0&&maxShiftM<=0.05&&angleDegrees<=3.0;
    }
    static double distance(float[] a,float[] b){
        double x=(double)a[0]-b[0],y=(double)a[1]-b[1],z=(double)a[2]-b[2];
        return Math.sqrt(x*x+y*y+z*z);
    }
}
