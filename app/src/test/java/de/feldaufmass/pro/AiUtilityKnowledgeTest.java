package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;

public class AiUtilityKnowledgeTest {
    private ArMeasure.UtilityLine cable(){
        return new ArMeasure.UtilityLine("c","Kabel","Stromkabel|NA2XS2Y 1x150 RM/16 · 6/10 kV|Bayka","Kabel",
            Arrays.asList(new ArMeasure.Point(0,0,0),new ArMeasure.Point(3,4,0)));
    }
    @Test public void cableFactsComeFromCatalogAndMeasuredPoints(){
        ArMeasure.UtilityLine c=cable();
        assertTrue(AiUtilityKnowledge.answer("Какое у него напряжение?",c,1).contains("10 kV"));
        assertTrue(AiUtilityKnowledge.answer("Какой у него диаметр?",c,1).contains("32,00"));
        assertTrue(AiUtilityKnowledge.answer("Wie lang ist das Kabel?",c,1).contains("5,00"));
        assertTrue(AiUtilityKnowledge.answer("Какая горизонтальная длина?",c,2).contains("6,00"));
        assertTrue(AiUtilityKnowledge.answer("Расскажи об этом кабеле",c,1).contains("Bayka")||
            AiUtilityKnowledge.answer("Расскажи об этом кабеле",c,1).contains("NA2XS2Y"));
    }
    @Test public void missingDataIsNotInvented(){
        ArMeasure.UtilityLine c=new ArMeasure.UtilityLine("c","Kabel","Stromkabel|NAYY 4x16 mm²","Kabel",Collections.emptyList());
        assertTrue(AiUtilityKnowledge.answer("Durchmesser",c,1).contains("Kein Außendurchmesser"));
        assertTrue(AiUtilityKnowledge.answer("Какая длина?",c,1).contains("неизвестна"));
        assertTrue(AiUtilityKnowledge.answer("Tiefe",c,1).contains("nicht bestätigt"));
        assertTrue(AiUtilityKnowledge.answer("Schutzrohr",c,1).contains("nicht bestätigt"));
        assertTrue(AiUtilityKnowledge.answer("Länge",cable(),Double.NaN).contains("unbekannt"));
        assertTrue(AiUtilityKnowledge.answer("Какая длина?",null,1).contains("выбери"));
    }
    @Test public void pipeFactsAndNoWrites(){
        ArMeasure.UtilityLine p=new ArMeasure.UtilityLine("p","Rohr","Gas|PE 100|SDR 11|140","Rohr",Collections.emptyList());
        assertTrue(AiUtilityKnowledge.answer("Material",p,1).contains("PE 100"));
        assertTrue(AiUtilityKnowledge.answer("Durchmesser",p,1).contains("140,00"));
        assertEquals(AiUtilityKnowledge.Topic.UNKNOWN,AiUtilityKnowledge.topic("Измени диаметр на 160 мм"));
        assertEquals(AiUtilityKnowledge.Topic.UNKNOWN,AiUtilityKnowledge.topic("Länge und lösche das Kabel"));
        assertEquals(AiUtilityKnowledge.Topic.UNKNOWN,AiUtilityKnowledge.topic(null));
        assertEquals("Gas|PE 100|SDR 11|140",p.catalogKey);
    }
}
