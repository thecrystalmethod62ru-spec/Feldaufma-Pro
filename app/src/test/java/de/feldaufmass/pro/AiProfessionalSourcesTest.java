package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.net.URI;
import java.util.List;

public class AiProfessionalSourcesTest {
    private boolean includes(String question,String host) throws Exception {
        for(AiProfessionalSources.Source s:AiProfessionalSources.relevant(question))
            if(host.equals(new URI(s.url).getHost()))return true;
        return false;
    }
    @Test public void routesBilingualTechnicalQuestions() throws Exception {
        assertTrue(includes("Welches Schutzrohr passt zum Kabel?","www.vde.com"));
        assertTrue(includes("Какой защитный футляр нужен кабелю?","www.gabocom.de"));
        assertTrue(includes("Какая труба подходит для водопровода?","www.dvgw.de"));
        assertTrue(includes("Böschung und Graben","bauportal.bgbau.de"));
        assertTrue(includes("Какие нормы действуют?","www.dinmedia.de"));
        assertTrue(AiProfessionalSources.relevant("Hallo").isEmpty());
        assertTrue(AiProfessionalSources.relevant(null).isEmpty());
    }
    @Test public void neverAddsQuestionToProfessionalLinks() throws Exception {
        List<AiProfessionalSources.Source> sources=AiProfessionalSources.relevant("Kabel & geheim=42");
        assertFalse(sources.isEmpty());
        for(AiProfessionalSources.Source s:sources){
            URI u=new URI(s.url);
            assertEquals("https",u.getScheme());
            assertNull(u.getRawQuery());
            assertFalse(s.url.contains("geheim"));
            assertFalse(s.ru.isEmpty());
            assertFalse(s.de.isEmpty());
        }
    }
}
