package de.feldaufmass.pro;

/** Screen-space consistency check for experimental EIS hit tests.
 * Not a physical accuracy estimate. Matrices use OpenGL column-major layout. */
final class ArEisProjectionCheck {
    private ArEisProjectionCheck(){}
    static double errorPixels(float[] view,float[] projection,float x,float y,float z,
                              int width,int height,float targetX,float targetY){
        if(width<=0||height<=0)return Double.NaN;
        double vx=view[0]*x+view[4]*y+view[8]*z+view[12];
        double vy=view[1]*x+view[5]*y+view[9]*z+view[13];
        double vz=view[2]*x+view[6]*y+view[10]*z+view[14];
        double vw=view[3]*x+view[7]*y+view[11]*z+view[15];
        double cx=projection[0]*vx+projection[4]*vy+projection[8]*vz+projection[12]*vw;
        double cy=projection[1]*vx+projection[5]*vy+projection[9]*vz+projection[13]*vw;
        double cw=projection[3]*vx+projection[7]*vy+projection[11]*vz+projection[15]*vw;
        if(!Double.isFinite(cw)||cw<=0.05)return Double.NaN;
        return Math.hypot((cx/cw+1)*width*.5-targetX,(1-cy/cw)*height*.5-targetY);
    }
    static boolean consistent(double error,int width,int height){
        return Double.isFinite(error)&&error<=Math.max(4,Math.min(width,height)*.005);
    }
}
