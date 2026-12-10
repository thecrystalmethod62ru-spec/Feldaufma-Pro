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
}
