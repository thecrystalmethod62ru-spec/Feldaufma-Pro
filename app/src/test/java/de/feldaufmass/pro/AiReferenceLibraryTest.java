package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.net.URI;

public class AiReferenceLibraryTest {
    @Test public void extractsOnlySelectedPublicArticle() throws Exception {
        AiOnlineResearch.Hit hit=new AiOnlineResearch.Hit("Rohr","Auszug",42,false);
        URI url=new URI(AiOnlineResearch.extractUrl(hit));
        assertEquals("https",url.getScheme());
        assertEquals("de.wikipedia.org",url.getHost());
        assertTrue(url.getQuery().contains("explaintext=1"));
        assertTrue(url.getQuery().endsWith("pageids=42"));
        assertFalse(url.getQuery().contains("Rohr"));
    }
    @Test public void validatesSourceAndBoundedTextBeforeStorage(){
        String good="https://ru.wikipedia.org/?curid=42";
        assertTrue(AiReferenceLibrary.valid(new AiReferenceLibrary.Entry(good,"Труба","Текст","Заметка",1)));
        assertFalse(AiReferenceLibrary.valid(new AiReferenceLibrary.Entry("https://example.com/?curid=42","Titel","Text","",1)));
        assertFalse(AiReferenceLibrary.valid(new AiReferenceLibrary.Entry(good,"Titel","","",1)));
        assertFalse(AiReferenceLibrary.valid(new AiReferenceLibrary.Entry(good,"Titel","Text","",0)));
        assertFalse(AiReferenceLibrary.valid(null));
    }

    @Test public void offlineSearchPrefersTitleAndRejectsPartialOrUnrelatedMatches(){
        String url="https://de.wikipedia.org/?curid=42";
        AiReferenceLibrary.Entry title=new AiReferenceLibrary.Entry(url,"Kabel","Elektrischer Leiter","Rohr",1);
        AiReferenceLibrary.Entry body=new AiReferenceLibrary.Entry(url,"Leiter","Ein Kabel ist isoliert","",1);
        assertTrue(AiReferenceLibrary.relevance("Was ist ein KABEL?",title)>AiReferenceLibrary.relevance("Kabel",body));
        assertEquals(0,AiReferenceLibrary.relevance("Kabel Rohr",title));
        assertEquals(0,AiReferenceLibrary.relevance("Rohr",title));
        assertEquals(0,AiReferenceLibrary.relevance("Kab",title));
        assertEquals(0,AiReferenceLibrary.relevance("Was ist das?",title));
        assertEquals(0,AiReferenceLibrary.relevance(null,title));
    }
    @Test public void offlineSearchHandlesRussianCaseAndYo(){
        AiReferenceLibrary.Entry e=new AiReferenceLibrary.Entry("https://ru.wikipedia.org/?curid=42","Подъём","Труба","",1);
        assertTrue(AiReferenceLibrary.relevance("Что такое ПОДЪЕМ?",e)>0);
        assertTrue(AiReferenceLibrary.relevance("труба",e)>0);
        assertEquals(0,AiReferenceLibrary.relevance("труба кабель",e));
    }

    @Test public void recognizesBilingualTermsAndInflections(){
        String url="https://de.wikipedia.org/?curid=42";
        AiReferenceLibrary.Entry e=new AiReferenceLibrary.Entry(url,"Kabelschutzrohr","Durchmesser 160 mm","",1);
        assertTrue(AiReferenceLibrary.relevance("защитная труба",e)>0);
        assertTrue(AiReferenceLibrary.relevance("диаметр 160мм",e)>0);
        assertTrue(AiReferenceLibrary.relevance("Durchmeser 160 mm",e)>0);
        assertEquals(0,AiReferenceLibrary.relevance("диаметр 140 мм",e));
        assertEquals(0,AiReferenceLibrary.relevance("диаметр 160,5 мм",e));
        assertEquals(0,AiReferenceLibrary.relevance("труба",e));
        assertEquals(0,AiReferenceLibrary.relevance("DN160",e));
        AiReferenceLibrary.Entry pipe=new AiReferenceLibrary.Entry(url,"Rohr","DN 160","",1);
        assertTrue(AiReferenceLibrary.relevance("трубы DN160",pipe)>0);
        assertEquals(0,AiReferenceLibrary.relevance("трубы DN140",pipe));
    }
    @Test public void distinguishesConstructionProcesses(){
        String url="https://de.wikipedia.org/?curid=42";
        AiReferenceLibrary.Entry e=new AiReferenceLibrary.Entry(url,"Gräben","Bettung und Verfüllung","",1);
        assertTrue(AiReferenceLibrary.relevance("подсыпка траншеи",e)>0);
        assertTrue(AiReferenceLibrary.relevance("Verfuellung",e)>0);
        assertEquals(0,AiReferenceLibrary.relevance("откос траншеи",e));
        assertEquals(0,AiReferenceLibrary.relevance("Aushub",e));
    }
}
