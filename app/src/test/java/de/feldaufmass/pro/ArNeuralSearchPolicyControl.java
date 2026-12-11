package de.feldaufmass.pro;

/** Standalone deterministic JVM control; no Android runtime or neural weights. */
public final class ArNeuralSearchPolicyControl {
    private static final ArRecoveryStrategy.Cause MISS=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES;
    private static void equal(ArNeuralSearchPolicy.Decision expected,ArNeuralSearchPolicy.Decision actual){
        if(expected!=actual)throw new AssertionError(expected+" != "+actual);
    }
    private static ArNeuralSearchPolicy.Decision sample(ArNeuralSearchPolicy p,long frame,long now){
        return p.afterOrb(frame,now,MISS,false,true,true,true,true,true,0,false,true);
    }
    public static void main(String[] args){
        ArNeuralSearchPolicy p=new ArNeuralSearchPolicy();
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,1,100));
        equal(ArNeuralSearchPolicy.Decision.SHADOW_TRIAL,sample(p,2,200));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,3,300));
        equal(ArNeuralSearchPolicy.Decision.COOLDOWN,sample(p,4,400));
        equal(ArNeuralSearchPolicy.Decision.SHADOW_TRIAL,sample(p,5,5200));
        equal(ArNeuralSearchPolicy.Decision.INVALID_FRAME,sample(p,5,5300));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,6,5400));
        equal(ArNeuralSearchPolicy.Decision.ORB_SUFFICIENT,p.afterOrb(7,5500,MISS,true,true,true,true,true,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,8,5600));
        equal(ArNeuralSearchPolicy.Decision.NEED_BETTER_VIEW,p.afterOrb(9,5700,ArRecoveryStrategy.Cause.GEOMETRY_REJECTED,false,true,true,true,true,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,10,5800));
        equal(ArNeuralSearchPolicy.Decision.RESOURCE_LIMIT,p.afterOrb(11,5900,MISS,false,true,true,true,true,true,3,false,true));
        equal(ArNeuralSearchPolicy.Decision.RESOURCE_LIMIT,p.afterOrb(12,6000,MISS,false,true,true,true,true,true,-1,false,true));
        equal(ArNeuralSearchPolicy.Decision.RESOURCE_LIMIT,p.afterOrb(13,6100,MISS,false,true,true,true,true,true,0,true,true));
        equal(ArNeuralSearchPolicy.Decision.RESOURCE_LIMIT,p.afterOrb(14,6200,MISS,false,true,true,true,true,true,0,false,false));
        equal(ArNeuralSearchPolicy.Decision.UNAVAILABLE,p.afterOrb(15,6300,MISS,false,true,true,true,false,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.UNAVAILABLE,p.afterOrb(16,6400,MISS,false,true,true,false,true,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.NEED_GLOBAL_ORB,p.afterOrb(17,6500,MISS,false,false,true,true,true,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.NEED_BETTER_VIEW,p.afterOrb(18,6600,MISS,false,true,false,true,true,true,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.INVALID_FRAME,p.afterOrb(19,6700,MISS,false,true,true,true,true,false,0,false,true));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,20,6800));
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,21,18000));
        equal(ArNeuralSearchPolicy.Decision.SHADOW_TRIAL,sample(p,22,18100));
        p.reset();
        equal(ArNeuralSearchPolicy.Decision.NEED_MORE_EVIDENCE,sample(p,1,1));
        System.out.println("AR_NEURAL_SHADOW_POLICY_OK");
    }
}
