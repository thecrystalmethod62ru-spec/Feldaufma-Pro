package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.HashSet;

public class AiSkillRegistryTest {
    @Test public void stableUniqueIdsAndBilingualLabels(){
        HashSet<String> ids=new HashSet<>();
        for(AiSkillRegistry.Skill skill:AiSkillRegistry.skills()){
            assertTrue(ids.add(skill.id));
            assertSame(skill,AiSkillRegistry.byId(skill.id));
            assertFalse(skill.de.trim().isEmpty());
            assertFalse(skill.ru.trim().isEmpty());
            assertNotEquals(skill.de,skill.ru);
        }
        assertEquals(ids.size(),AiSkillRegistry.labels(false).length);
        assertEquals(ids.size(),AiSkillRegistry.labels(true).length);
        assertNull(AiSkillRegistry.byId("future.unimplemented"));
        assertNull(AiSkillRegistry.byId(null));
    }
    @Test public void mutationsRequireConfirmation(){
        assertFalse(AiSkillRegistry.Skill.SELECT_UTILITY.confirmationForWrite);
        assertTrue(AiSkillRegistry.Skill.PIPE_DIAMETER.confirmationForWrite);
        assertTrue(AiSkillRegistry.Skill.PROFILE_POSITION.confirmationForWrite);
    }
}
