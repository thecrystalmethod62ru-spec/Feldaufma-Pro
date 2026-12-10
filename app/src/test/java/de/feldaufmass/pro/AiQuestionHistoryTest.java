package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Collections;

public class AiQuestionHistoryTest {
    @Test public void storesBilingualExamplesWithoutDuplicates(){
        AiQuestionHistory h=new AiQuestionHistory();
        assertTrue(h.record(AiQuestionHistory.Reason.UNKNOWN_INTENT,"Что это?"));
        assertFalse(h.record(AiQuestionHistory.Reason.UNKNOWN_INTENT,"что это?"));
        assertTrue(h.record(AiQuestionHistory.Reason.MISSING_DATA,"Welche Tiefe?"));
        AiQuestionHistory decoded=AiQuestionHistory.decode(h.encode());
        assertEquals(2,decoded.size());
        assertEquals(h.encode(),decoded.encode());
        assertTrue(decoded.report().contains("Что это?"));
    }
    @Test public void limitsAndRejectsMalformedHistory(){
        AiQuestionHistory h=new AiQuestionHistory();
        for(int i=0;i<100;i++)assertTrue(h.record(AiQuestionHistory.Reason.UNKNOWN_INTENT,"Frage "+i));
        assertEquals(AiQuestionHistory.CAPACITY,h.size());
        assertFalse(h.report().contains("Frage 0\n"));
        assertFalse(h.record(AiQuestionHistory.Reason.UNKNOWN_INTENT,"  "));
        assertFalse(h.record(null,"Frage"));
        assertEquals(0,AiQuestionHistory.decode("1\nINVALID\tFrage\n").size());
        assertEquals(80,AiQuestionHistory.decode(h.encode()).size());
    }
    @Test public void distinguishesUnknownQuestionsFromMissingFacts(){
        ArMeasure.UtilityLine cable=new ArMeasure.UtilityLine("c","Kabel","Stromkabel|NAYY 4x16 mm²","Kabel",Collections.emptyList());
        assertEquals(AiQuestionHistory.Reason.UNKNOWN_INTENT,AiUtilityKnowledge.gap("Welche Farbe?",cable,1));
        assertEquals(AiQuestionHistory.Reason.MISSING_OBJECT,AiUtilityKnowledge.gap("Länge",null,1));
        assertEquals(AiQuestionHistory.Reason.MISSING_DATA,AiUtilityKnowledge.gap("Durchmesser",cable,1));
        assertEquals(AiQuestionHistory.Reason.MISSING_DATA,AiUtilityKnowledge.gap("Länge",cable,1));
        assertEquals(AiQuestionHistory.Reason.UNSUPPORTED_RELATION,AiUtilityKnowledge.gap("Tiefe",cable,1));
        assertNull(AiUtilityKnowledge.gap("Spannung",cable,1));
        assertNull(AiUtilityKnowledge.gap("Leitungstyp",cable,1));
    }
}
