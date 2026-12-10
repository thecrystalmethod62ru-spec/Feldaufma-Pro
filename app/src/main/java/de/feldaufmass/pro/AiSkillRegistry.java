package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stable skill IDs are shared by command interpretation, help and UI dispatch.
 * Only implemented actions belong in this registry. Planned skills are not advertised. */
final class AiSkillRegistry {
    enum Skill {
        SELECT_UTILITY("ar.utility.select","Leitung auswählen","Выбрать трубу или кабель",false),
        UTILITY_INFO("ar.utility.info","Leitungsdaten abfragen","Спросить о трубе или кабеле",false),
        OFFLINE_REFERENCES("ai.reference.library","Offline-Referenzen ansehen","Просмотреть сохранённые источники",false),
        PIPE_DIAMETER("ar.pipe.diameter","Rohrdurchmesser anzeigen oder korrigieren","Узнать или исправить диаметр трубы",true),
        PROFILE_POSITION("ar.profile.position","Geplante Rohrposition im Querschnitt ändern","Изменить проектное положение трубы в поперечном профиле",true);
        final String id,de,ru;
        final boolean confirmationForWrite;
        Skill(String id,String de,String ru,boolean confirmationForWrite){
            this.id=id;this.de=de;this.ru=ru;this.confirmationForWrite=confirmationForWrite;
        }
    }
    static List<Skill> skills(){
        List<Skill> result=new ArrayList<>();
        Collections.addAll(result,Skill.values());
        return Collections.unmodifiableList(result);
    }
    static Skill byId(String id){
        if(id==null)return null;
        for(Skill skill:Skill.values())if(skill.id.equals(id))return skill;
        return null;
    }
    static String[] labels(boolean russian){
        List<Skill> skills=skills();
        String[] result=new String[skills.size()];
        for(int i=0;i<result.length;i++)result[i]=russian?skills.get(i).ru:skills.get(i).de;
        return result;
    }
}
