package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAiDiameterCommandTest {
    @Test public void acceptsExplicitCorrections(){
        assertEquals(160,ArAiDiameterCommand.millimetres("нет, это 160 миллиметров, измени это"));
        assertEquals(160,ArAiDiameterCommand.millimetres("Nein, das ist 160 Millimeter, bitte ändern"));
        assertEquals(140,ArAiDiameterCommand.millimetres("эта труба 140 мм"));
        assertEquals(160,ArAiDiameterCommand.millimetres("Durchmesser auf 16 cm"));
        assertEquals(160,ArAiDiameterCommand.millimetres("0,16 m"));
    }
    @Test public void rejectsAmbiguousOrUnrelatedCommands(){
        for(String command:new String[]{null,"","160","140 oder 160 mm","нет, это 140 или 160 мм","160 mm nach links","глубина 160 мм","160 mm 200 mm","DN 160","0 mm","1,5 mm","10001 mm","не меняй 160 мм","das ist 160 mm oder mehr"})
            assertEquals(command,-1,ArAiDiameterCommand.millimetres(command));
    }
    @Test public void preservesCatalogFamily(){
        PipeCatalog.Entry replacement=ArAiDiameterCommand.replacement("Gas|PE 100|SDR 11|140",160);
        assertNotNull(replacement);
        assertEquals("Gas|PE 100|SDR 11|160",replacement.key());
        assertNull(ArAiDiameterCommand.replacement("Gas|PE 100|SDR 11|140",161));
        assertNull(ArAiDiameterCommand.replacement("unknown",160));
        assertNull(ArAiDiameterCommand.replacement("Gas|PE 100|SDR 17|140",40));
    }
}
