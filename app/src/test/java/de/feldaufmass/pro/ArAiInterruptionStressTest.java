package de.feldaufmass.pro;

import org.junit.Test;
import org.json.JSONObject;
import java.util.Random;
import static org.junit.Assert.*;

/** Model-level stress, not a physical camera or speech benchmark. */
public class ArAiInterruptionStressTest {
    @Test public void generatedCommandsCannotChangeUnregisteredGeometry() throws Exception {
        for(int seed=0;seed<64;seed++){
            Random random=new Random(seed);
            ArMeasure m=new ArMeasure();
            for(int i=0;i<5;i++)m.add(new ArMeasure.Point(i*2,random.nextDouble(),random.nextDouble()),true);
            String id=m.createUtility("Rohr","Gas|PE 100|SDR 11|140","Gas");
            assertTrue(m.appendUtilityPoint(id,new ArMeasure.Point(0,-.8,0)));
            assertTrue(m.appendUtilityPoint(id,new ArMeasure.Point(4,-.8,0)));
            for(int cycle=0;cycle<16;cycle++){
                String context="seed="+seed+" cycle="+cycle;
                JSONObject before=m.draft();
                ArMeasure.UtilityLine selected=m.utilities().get(0);
                int diameter=selected.catalogKey.endsWith("|140")?160:140;
                PipeCatalog.Entry replacement=ArAiDiameterCommand.replacement(selected.catalogKey,diameter);
                assertNotNull(context,replacement);
                m.trackingLost();
                assertFalse(context,m.correctPipeCatalog(selected,replacement));
                assertTrue(context,ArDraftStore.sameJson(before,m.draft()));
                if(random.nextBoolean()){
                    ArMeasure restored=new ArMeasure();
                    restored.restoreDraft(new JSONObject(before.toString()));
                    m=restored;
                    assertTrue(context,m.isInterrupted());
                    assertFalse(context,m.correctPipeCatalog(m.utilities().get(0),replacement));
                    assertTrue(context,ArDraftStore.sameJson(before,m.draft()));
                }
                m.registrationReconfirmed();
                if(selected!=m.utilities().get(0))assertFalse(context,m.correctPipeCatalog(selected,replacement));
                ArMeasure.UtilityLine current=m.utilities().get(0);
                assertTrue(context,m.correctPipeCatalog(current,replacement));
                assertEquals(context,current.vertices,m.utilities().get(0).vertices);
                JSONObject after=m.draft();
                assertTrue(context,m.undo());
                assertTrue(context,ArDraftStore.sameJson(before,m.draft()));
                assertTrue(context,m.redo());
                assertTrue(context,ArDraftStore.sameJson(after,m.draft()));
                assertFalse(context,m.correctPipeCatalog(current,replacement));
            }
        }
    }
}
