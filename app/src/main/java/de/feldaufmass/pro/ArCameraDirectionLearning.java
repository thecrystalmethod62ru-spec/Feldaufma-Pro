package de.feldaufmass.pro;

/** Session-local advisory feedback. Never changes geometry or pose acceptance.
 * Learn only from actual directional hints followed by comparable camera turns. */
final class ArCameraDirectionLearning {
    private static final long WINDOW=4_000_000_000L, COOLDOWN=6_000_000_000L;
    private static final double MAX_MOVE_SQ=.35*.35;
    private long issuedAt=-1, blockedUntil=-1;
    private float[] origin,blockedOrigin;
    private double heading,blockedHeading;
    private int side,features,matches,failedSide,failures,blockedSide;
    private float[] failureOrigin;
    private double failureHeading;
    private static boolean valid(float[] p,double h){
        return p!=null&&p.length==3&&Float.isFinite(p[0])&&Float.isFinite(p[1])&&Float.isFinite(p[2])&&Double.isFinite(h);
    }
    private static boolean close(float[] a,float[] b){
        if(a==null||b==null)return false;
        double x=(double)a[0]-b[0],y=(double)a[1]-b[1],z=(double)a[2]-b[2];
        return x*x+y*y+z*z<=MAX_MOVE_SQ;
    }
    void issued(long time,float[] p,double h,int f,int m,int s){
        if(issuedAt>=0||time<=0||!valid(p,h)||f<80||m<0||Math.abs(s)!=1||!allow(time,p,h,s))return;
        issuedAt=time;origin=p.clone();heading=h;features=f;matches=m;side=s;
    }
    void observe(long time,float[] p,double h,int f,int m,boolean candidate,boolean clustered){
        if(issuedAt<0)return;
        if(!valid(p,h)||time<issuedAt||time-issuedAt>WINDOW||!close(p,origin)
                ||clustered||f<80||m<0){clearTrial();return;}
        double turn=LocalReferenceCameraGuide.turn(heading,h);
        if(Math.abs(turn)>Math.toRadians(35)||turn*side<Math.toRadians(-5)){clearTrial();return;}
        if(candidate){failures=0;failedSide=0;blockedSide=0;clearTrial();return;}
        if(turn*side<Math.toRadians(10))return;
        if(f<features*.65||f>features*1.5){clearTrial();return;}
        int improvement=m-matches;
        if(improvement>=Math.max(3,(int)Math.ceil(matches*.25))){
            failures=0;failedSide=0;blockedSide=0;
        }else{
            if(failedSide!=side||!close(origin,failureOrigin)
                    ||Math.abs(LocalReferenceCameraGuide.turn(failureHeading,heading))>Math.toRadians(30))failures=0;
            failedSide=side;failureOrigin=origin.clone();failureHeading=heading;
            if(++failures>=2){
                blockedSide=side;blockedUntil=time+COOLDOWN;blockedOrigin=p.clone();blockedHeading=h;
                failures=0;
            }
        }
        clearTrial();
    }
    boolean allow(long time,float[] p,double h,int s){
        return blockedSide!=s||time>=blockedUntil||!valid(p,h)||!close(p,blockedOrigin)
                ||Math.abs(LocalReferenceCameraGuide.turn(blockedHeading,h))>Math.toRadians(35);
    }
    private void clearTrial(){issuedAt=-1;origin=null;side=0;}
    void reset(){clearTrial();blockedUntil=-1;blockedSide=0;blockedOrigin=null;failures=0;failedSide=0;failureOrigin=null;}
}
