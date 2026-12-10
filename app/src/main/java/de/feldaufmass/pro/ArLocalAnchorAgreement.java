package de.feldaufmass.pro;

import com.google.ar.core.Pose;

/** Local corroboration, not independent survey evidence. Both anchors are
 * sampled in the same ARCore frame. Common world-frame changes cancel out. */
final class ArLocalAnchorAgreement {
    static final double MAX_RANGE_M=8, MIN_SPACING_M=2;
    static final double LOCAL_TOLERANCE_M=ArAccuracyProfile.ACTIVE.maxMetres;
    private int nearby,agreeing,conflicting;
    private double maxError;
    void reset(){nearby=agreeing=conflicting=0;maxError=0;}
    static double distance(Pose a,Pose b){
        return Math.hypot(Math.hypot((double)a.tx()-b.tx(),(double)a.ty()-b.ty()),(double)a.tz()-b.tz());
    }
    static double localError(Pose primaryProjectToWorld,Pose secondaryOriginal,Pose secondaryLive){
        // Compare the secondary anchor's known project location in the
        // primary frame with its observed location in that same frame.
        Pose observed=primaryProjectToWorld.inverse().compose(secondaryLive);
        return distance(secondaryOriginal,observed);
    }
    void observe(Pose primaryProjectToWorld,Pose primaryOriginal,Pose secondaryOriginal,Pose secondaryLive,Pose camera){
        if(distance(camera,secondaryLive)>MAX_RANGE_M||
                distance(primaryOriginal,secondaryOriginal)<MIN_SPACING_M)return;
        nearby++;
        double error=localError(primaryProjectToWorld,secondaryOriginal,secondaryLive);
        if(!Double.isFinite(error)){conflicting++;return;}
        maxError=Math.max(maxError,error);
        if(error<=LOCAL_TOLERANCE_M)agreeing++;else conflicting++;
    }
    boolean corroborated(){return agreeing>=2&&conflicting==0;}
    boolean conflicting(){return conflicting>0;}
    String report(){
        return String.format(java.util.Locale.GERMANY,
            "ARCore · Lokale Anker: %d nah · %d übereinstimmend · %d abweichend · max. %.2f cm · %s",
            nearby,agreeing,conflicting,maxError*100,conflicting()?"lokaler Widerspruch":corroborated()?"lokal konsistent (keine unabhängige Messung)":"zu wenige lokale Kontrollen");
    }
}
