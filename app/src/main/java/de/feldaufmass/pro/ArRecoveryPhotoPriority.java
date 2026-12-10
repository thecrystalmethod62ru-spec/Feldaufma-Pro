package de.feldaufmass.pro;

/** Short-lived acquisition priority after a difficult but verified restore.
 * Never approves a position, changes thresholds or requires a photo quota. */
final class ArRecoveryPhotoPriority {
    static final long MAX_AGE_MS=30000;
    static final int MAX_REQUESTS=4;
    private long started=-1;
    private int generation=-1,requests;
    private String scope;
    private float[] center;
    void clear(){started=-1;generation=-1;requests=0;scope=null;center=null;}
    void start(long now,int generation,String scope,float[] confirmedCamera){
        clear();
        if(now<0||scope==null||!valid(confirmedCamera))return;
        this.started=now;this.generation=generation;this.scope=scope;this.center=confirmedCamera.clone();
    }
    private static boolean valid(float[] p){
        if(p==null||p.length!=3)return false;
        for(float v:p)if(!Float.isFinite(v))return false;
        return true;
    }
    boolean active(long now,int generation,String scope,float[] camera){
        if(center==null||this.generation!=generation||!this.scope.equals(scope)
                ||now<started||now-started>MAX_AGE_MS||requests>=MAX_REQUESTS||!valid(camera))return false;
        double dx=(double)camera[0]-center[0],dy=(double)camera[1]-center[1],dz=(double)camera[2]-center[2];
        return dx*dx+dy*dy+dz*dz<=2.25;
    }
    // A priority never overrides independent metric agreement or device load.
    boolean permitted(long now,int generation,String scope,float[] camera,
                      boolean resourcesPermit,ArTrackingRisk risk){
        return resourcesPermit&&risk!=null&&risk.reinforceForCoverage(now)
                &&active(now,generation,scope,camera);
    }
    void requested(){if(requests<MAX_REQUESTS)requests++;}
}
