"""Deterministic geometry fixtures for the V34 independent support guard."""
import cv2
import numpy as np
from reference_metric_eval import spatial_agreement, robust_surface_support

def self_test():
    rng=np.random.default_rng(42)
    K=np.array([[280.,0.,159.5],[0.,280.,159.5],[0.,0.,1.]])
    P=[];src=[]
    for y in range(4):
        for x in range(4):
            for _ in range(5):
                u=x*80+rng.uniform(12,68);v=y*80+rng.uniform(12,68)
                z=rng.uniform(2,7)
                P.append([(u-159.5)*z/280,(v-159.5)*z/280,z])
                src.append([u,v])
    P=np.asarray(P);src=np.asarray(src)
    C=np.array([.12,-.03,.04]);R=np.eye(3)
    q,_=cv2.projectPoints(P,np.zeros(3),-C,K,None);q=q.reshape(-1,2)
    result=spatial_agreement(P,q,src,K,(320,320),(C,R),.05)
    assert result["passed"],result
    # Deliberately conflicting independent poses with consistent local support.
    conflicting=q.copy()
    mask=(np.floor(src[:,0]/80)+np.floor(src[:,1]/80)).astype(int)%2==1
    shifted,_=cv2.projectPoints(P[mask],np.zeros(3),-(C+np.array([.30,0.,0.])),K,None)
    conflicting[mask]=shifted.reshape(-1,2)
    result=spatial_agreement(P,conflicting,src,K,(320,320),(C,R),.05)
    assert not result["passed"],result
    # Missing second group and an exactly planar reference must fail closed.
    result=spatial_agreement(P[mask],q[mask],src[mask],K,(320,320),(C,R),.05)
    assert not result["passed"],result
    flat=P.copy();flat[:,2]=4.
    result=spatial_agreement(flat,q,src,K,(320,320),(C,R),.05)
    assert not result["passed"],result
    # Depth noise and sparse gross outliers must not turn a flat wall into
    # apparently independent spatial geometry.
    noisy=flat.copy()
    noisy[:,2]+=rng.normal(0,.018,size=len(noisy))
    noisy[[1,12,23,34,45],2]+=.35
    wall=robust_surface_support(noisy,src,(320,320),.05)
    assert not wall["passed"] and wall["plane_fraction"]>=.80,wall
    assert robust_surface_support(P,src,(320,320),.05)["passed"]
    assert not robust_surface_support(P[:10],src[:10],(320,320),.05)["passed"]
    print("INDEPENDENT_REFERENCE_GROUPS_SELF_TEST_OK")

if __name__=="__main__":self_test()
