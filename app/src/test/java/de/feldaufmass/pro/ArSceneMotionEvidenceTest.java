package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArSceneMotionEvidenceTest {
    private static ArSceneMotionEvidence.Result evaluate(int stationary,int rejected,boolean clustered,double shift){
        int n=stationary+rejected;
        double[] x=new double[n],y=new double[n],u=new double[n],v=new double[n];
        boolean[] good=new boolean[n];
        for(int i=0;i<stationary;i++){
            // Independent support in three quadrants.
            int k=i%3;
            x[i]=320+500*(k==0?-.6:.2);
            y[i]=240+500*(k==2?.2:-.6);
            if(k==0)y[i]=240+500*.2;
            u[i]=x[i];v[i]=y[i];good[i]=true;
        }
        for(int i=stationary;i<n;i++){
            int k=(i-stationary)%4;
            x[i]=320+500*(clustered?-.6:(k==0||k==2?-.6:.2));
            y[i]=240+500*(clustered?-.6:(k<2?-.6:.2));
            u[i]=x[i]+shift;v[i]=y[i];
        }
        return ArSceneMotionEvidence.assess(x,y,u,v,good,320,240,500,500,1);
    }
    @Test public void concentratedLargeDisagreementRequiresDistributedIndependentSupport(){
        ArSceneMotionEvidence.Result result=evaluate(24,12,true,25);
        assertTrue(result.concentrated());
        assertEquals(1,result.suspectRegions);
        assertEquals(12,result.suspectMatches);
    }
    @Test public void insufficientIndependentSupportAndSmallResidualsAreNeutral(){
        assertFalse(evaluate(12,12,true,25).concentrated());
        assertFalse(evaluate(24,12,true,5).concentrated());
    }
    @Test public void scatteredErrorsDoNotIdentifyLocalChangedRegion(){
        assertFalse(evaluate(24,12,false,25).concentrated());
        assertFalse(evaluate(24,0,true,25).concentrated());
    }
}
