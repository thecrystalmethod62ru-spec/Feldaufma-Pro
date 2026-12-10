package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArLocalAnchorAgreementTest {
    private static Pose p(float x,float z){return Pose.makeTranslation(x,0,z);}
    private static Pose yaw(float x,double degrees){
        double half=Math.toRadians(degrees)/2;
        return new Pose(new float[]{x,0,0},new float[]{0,(float)Math.sin(half),0,(float)Math.cos(half)});
    }
    @Test public void commonWorldChangeDoesNotDisturbLocalAgreement(){
        Pose project=yaw(2,15),rebase=yaw(3,27);
        Pose first=p(0,0),second=p(2,0),third=p(2,3);
        Pose camera=project.compose(p(1,1));
        ArLocalAnchorAgreement a=new ArLocalAnchorAgreement();
        a.observe(project,first,second,project.compose(second),camera);
        a.observe(project,first,third,project.compose(third),camera);
        assertTrue(a.corroborated());assertFalse(a.conflicting());
        a.reset();
        Pose next=rebase.compose(project);
        a.observe(next,first,second,rebase.compose(project.compose(second)),rebase.compose(camera));
        a.observe(next,first,third,rebase.compose(project.compose(third)),rebase.compose(camera));
        assertTrue(a.corroborated());assertFalse(a.conflicting());
        assertEquals(0,ArLocalAnchorAgreement.localError(next,third,rebase.compose(project.compose(third))),.00001);
    }
    @Test public void isolatedDriftStillShowsDisagreementAfterRebase(){
        Pose project=yaw(2,15),rebase=yaw(3,27);
        Pose first=p(0,0),second=p(2,0),third=p(2,3);
        Pose camera=project.compose(p(1,1));
        Pose drifted=project.compose(p(2.07f,0));
        assertEquals(.07,ArLocalAnchorAgreement.localError(project,second,drifted),.00001);
        ArLocalAnchorAgreement a=new ArLocalAnchorAgreement();
        Pose next=rebase.compose(project);
        a.observe(next,first,second,rebase.compose(drifted),rebase.compose(camera));
        a.observe(next,first,third,rebase.compose(project.compose(third)),rebase.compose(camera));
        assertTrue(a.conflicting());assertFalse(a.corroborated());
    }
    @Test public void missingCloseAndDistantControlsCannotEstablishAgreement(){
        Pose identity=p(0,0);
        ArLocalAnchorAgreement a=new ArLocalAnchorAgreement();
        a.observe(identity,identity,p(1,0),p(1,0),identity);
        a.observe(identity,identity,p(12,0),p(12,0),identity);
        assertFalse(a.corroborated());assertFalse(a.conflicting());
        a.observe(identity,identity,p(3,0),p(3,0),identity);
        assertFalse(a.corroborated());assertFalse(a.conflicting());
    }
    @Test public void fiveCentimetreLocalWorkingBandIsNotAnAbsoluteAccuracyClaim(){
        Pose identity=p(0,0);
        ArLocalAnchorAgreement a=new ArLocalAnchorAgreement();
        a.observe(identity,identity,p(3,0),p(3.04f,0),identity);
        a.observe(identity,identity,p(4,0),p(4.04f,0),identity);
        assertTrue(a.corroborated());assertFalse(a.conflicting());
        a.reset();
        a.observe(identity,identity,p(3,0),p(3.06f,0),identity);
        assertTrue(a.conflicting());assertFalse(a.corroborated());
    }
}
