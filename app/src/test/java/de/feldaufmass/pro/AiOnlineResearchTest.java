package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.net.URI;
import java.net.URLDecoder;

public class AiOnlineResearchTest {
    @Test public void searchOnlyUsesPublicFixedHosts() throws Exception {
        URI u=new URI(AiOnlineResearch.queryUrl("Кабель 10 кВ & test=1",true));
        assertEquals("https",u.getScheme());
        assertEquals("ru.wikipedia.org",u.getHost());
        assertTrue(u.getRawQuery().contains("%26"));
        assertTrue(URLDecoder.decode(u.getRawQuery(),"UTF-8").endsWith("Кабель 10 кВ & test=1"));
        assertEquals("de.wikipedia.org",new URI(AiOnlineResearch.queryUrl("Kabelschutzrohr",false)).getHost());
        assertEquals("https://de.wikipedia.org/?curid=123",new AiOnlineResearch.Hit("Titel","Text",123,false).url);
    }
    @Test public void noLookupForMissingProjectMeasurements(){
        assertFalse(AiOnlineResearch.mayOffer(null));
        assertFalse(AiOnlineResearch.mayOffer(AiQuestionHistory.Reason.MISSING_OBJECT));
        assertFalse(AiOnlineResearch.mayOffer(AiQuestionHistory.Reason.MISSING_DATA));
        assertTrue(AiOnlineResearch.mayOffer(AiQuestionHistory.Reason.UNKNOWN_INTENT));
        assertTrue(AiOnlineResearch.mayOffer(AiQuestionHistory.Reason.UNSUPPORTED_RELATION));
    }
    @Test public void invalidQueriesRejectedBeforeNetwork() throws Exception {
        for(String q:new String[]{null,"","  ","abc\nxyz"}){
            try{AiOnlineResearch.queryUrl(q,false);fail("Invalid query accepted");}
            catch(IllegalArgumentException expected){}
        }
    }
}
