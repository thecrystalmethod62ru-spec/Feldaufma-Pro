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
    @Test public void contextualCorrectionsOnlyInsideSelectedPipeDialog(){
        for(String phrase:new String[]{"нет, всё-таки 160","Нет, лучше 160.","Nein, doch 160","nein, lieber 160"}){
            assertEquals(phrase,160,ArAiDiameterCommand.dialogMillimetres(phrase));
            assertEquals(phrase,-1,ArAiDiameterCommand.millimetres(phrase));
        }
        assertEquals(160,ArAiDiameterCommand.dialogMillimetres("Пожалуйста, поменяй диаметр этой трубы на 16 см"));
        assertEquals(140,ArAiDiameterCommand.dialogMillimetres("Ändere den Durchmesser dieses Rohrs auf 140 mm"));
        for(String phrase:new String[]{"160","нет, 140 или 160","нет, 160 и 140","нет, 160 см вправо","нет, глубина 160","не меняй диаметр на 160 мм","DN 160","нет, 0","нет, 10001"})
            assertEquals(phrase,-1,ArAiDiameterCommand.dialogMillimetres(phrase));
    }
    @Test public void answersOnlyGroundedReadOnlyQuestions(){
        PipeCatalog.Entry pipe=ArAiDiameterCommand.currentEntry("Gas|PE 100|SDR 11|140");
        assertNotNull(pipe);
        assertTrue(ArAiDiameterCommand.asksDiameter("Какой сейчас диаметр этой трубы?"));
        assertTrue(ArAiDiameterCommand.asksDiameter("Wie groß ist der aktuelle Außendurchmesser?"));
        assertFalse(ArAiDiameterCommand.asksDiameter("Какой диаметр и измени на 160 мм"));
        assertEquals(-1,ArAiDiameterCommand.dialogMillimetres("Какой диаметр?"));
        assertEquals("Наружный диаметр выбранной трубы: 140 мм.",ArAiDiameterCommand.diameterAnswer("Какой диаметр?",pipe));
        assertEquals("Der Außendurchmesser des ausgewählten Rohrs beträgt 140 mm.",ArAiDiameterCommand.diameterAnswer("Welchen Durchmesser hat das Rohr?",pipe));
        assertNull(ArAiDiameterCommand.currentEntry("unknown"));
        assertTrue(ArAiDiameterCommand.diameterAnswer("Какой диаметр?",null).contains("неизвестен"));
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
