package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.*;

/** Deterministic generated interruption/corruption scenarios using production
 * Java model and evidence gate. No claim to simulate the ARCore camera. */
public class ArAutonomousResilienceTest {
    private static final long SECOND=1_000_000_000L;
    private static void sameDraft(JSONObject expected,ArMeasure actual,String context) throws Exception {
        assertTrue(context,ArDraftStore.sameJson(expected,actual.draft()));
    }
    private static void rejectRoutePoint(ArMeasure m,boolean tracking){
        try{m.add(new ArMeasure.Point(999,999,999),tracking);fail("Unregistered point accepted");}
        catch(IllegalStateException expected){}
    }
    private static ArMeasure fixture(int seed){
        Random r=new Random(seed);
        ArMeasure m=new ArMeasure();
        for(int i=0;i<5;i++)m.add(new ArMeasure.Point(i*(1+r.nextDouble()),r.nextDouble(),r.nextDouble()),true);
        m.addHelper(new ArMeasure.Point(1,2,3),true);
        String cable=m.createUtility("Kabel","test","Testkabel");
        assertTrue(m.appendUtilityPoint(cable,new ArMeasure.Point(0,-.8,0)));
        assertTrue(m.appendUtilityPoint(cable,new ArMeasure.Point(4,-.8,0)));
        return m;
    }
    @Test public void generatedTrackingLossAndReopenPreserveGeometry() throws Exception {
        for(int seed=0;seed<64;seed++){
            ArMeasure m=fixture(seed);Random r=new Random(seed);
            for(int cycle=0;cycle<12;cycle++){
                String context="seed="+seed+" cycle="+cycle;
                JSONObject before=m.draft();
                m.trackingLost();assertTrue(context,m.isInterrupted());
                rejectRoutePoint(m,true);rejectRoutePoint(m,false);
                assertFalse(m.appendUtilityPoint(m.utilities().get(0).id,new ArMeasure.Point(8,0,0)));
                sameDraft(before,m,context);
                if(r.nextBoolean()){
                    ArMeasure restored=new ArMeasure();
                    restored.restoreDraft(new JSONObject(before.toString()));m=restored;
                    assertTrue(context,m.isInterrupted());rejectRoutePoint(m,true);
                    sameDraft(before,m,context);
                }
                // The controller may only call this after its separate pose gate.
                m.registrationReconfirmed();assertFalse(m.isInterrupted());
                sameDraft(before,m,context);
                m.add(new ArMeasure.Point(10+cycle,0,0),true);
                JSONObject extended=m.draft();
                assertTrue(context,m.undo());sameDraft(before,m,context);
                assertTrue(context,m.redo());sameDraft(extended,m,context);
            }
        }
    }
    @Test public void malformedLateMetadataCannotPartiallyReplaceLiveDraft() throws Exception {
        for(int seed=0;seed<32;seed++){
            ArMeasure m=fixture(seed);
            JSONObject before=m.draft();
            ArMeasure other=fixture(seed+100);
            JSONObject broken=other.draft();
            if(seed%2==0)broken.put("segmentProfiles",new JSONObject().put("broken","not a JSON profile"));
            else broken.put("segmentCuts",new JSONObject().put("broken",new JSONArray().put(.1)));
            try{m.restoreDraft(broken);fail("corrupt draft accepted seed="+seed);}
            catch(org.json.JSONException expected){}
            sameDraft(before,m,"corrupt draft seed="+seed);
            assertFalse(m.isInterrupted());
            assertTrue(m.undo()); // live undo history remains usable
            assertTrue(m.redo());sameDraft(before,m,"undo after failed restore seed="+seed);
        }
    }
    @Test public void generatedEvidenceInterruptionsCannotConfirmStaleSequence(){
        for(int seed=0;seed<128;seed++){
            Random r=new Random(seed);
            LocalReferenceStability gate=new LocalReferenceStability();
            List<float[]> geometry=Arrays.asList(new float[]{0,0,0},new float[]{1+r.nextInt(1000),0,0});
            float x=r.nextFloat();
            Pose pose=Pose.makeTranslation(x,0,0);
            long t=(1+r.nextInt(50))*SECOND;
            assertNull(gate.accept(t,pose,25,30,geometry));
            assertNull(gate.accept(t+SECOND,pose,25,30,geometry));
            switch(seed%4){
                case 0:
                    assertNull(gate.accept(t+2*SECOND,null,0,30,geometry));
                    t+=3*SECOND;break;
                case 1:
                    gate.discardResult(t+2*SECOND);
                    assertNull(gate.accept(t+SECOND,pose,25,30,geometry));
                    t+=3*SECOND;break;
                case 2:
                    t+=23*SECOND;break;
                default:
                    gate.reset();t+=2*SECOND;break;
            }
            assertNull("seed="+seed,gate.accept(t,pose,25,30,geometry));
            assertNull(gate.accept(t,pose,25,30,geometry));
            assertNull(gate.accept(t+SECOND,pose,25,30,geometry));
            assertNotNull(gate.accept(t+2*SECOND,pose,25,30,geometry));
        }
    }
    @Test public void delayedAsyncResultsCannotCrossRegistrationGeneration(){
        Random r=new Random(139);
        for(int i=0;i<1000;i++){
            int generation=r.nextInt(100000);long epoch=r.nextInt(100000);
            assertTrue(LocalReferenceAsyncRecovery.current(epoch,epoch,generation,generation));
            assertFalse(LocalReferenceAsyncRecovery.current(epoch,epoch+1,generation,generation));
            assertFalse(LocalReferenceAsyncRecovery.current(epoch,epoch,generation,generation+1));
        }
    }
}
