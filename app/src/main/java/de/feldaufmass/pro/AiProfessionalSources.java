package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Curated reference links, not fetched or verified answers to individual questions. */
final class AiProfessionalSources {
    static final class Source {
        final String title,url,de,ru;
        Source(String title,String url,String de,String ru){
            this.title=title;this.url=url;this.de=de;this.ru=ru;
        }
    }
    private static final Source VDE=new Source("VDE FNN · VDE-AR-N 4222",
        "https://www.vde.com/de/fnn/arbeitsgebiete/netzbetriebsmittel/kabel/legen-von-schutzrohren-und-kabeln-vde-ar-n-4222",
        "Anwendungsregel zur Verlegung von Kabeln und Schutzrohren im Erdreich.",
        "Описание области применения правил прокладки кабелей и защитных труб в грунте.");
    private static final Source DVGW=new Source("DVGW · Rohrleitungsbau",
        "https://www.dvgw.de/themen/sicherheit/rohrleitungsbau-gw-301",
        "Fachinformationen zum Gas- und Wasserrohrleitungsbau.",
        "Профессиональная информация по газовым и водопроводным сетям.");
    private static final Source GABO=new Source("gabocom · Downloadcenter",
        "https://www.gabocom.de/downloads",
        "Herstellerunterlagen für Mikrorohre und Verlegeanleitungen.",
        "Документация производителя микротруб и инструкции по прокладке.");
    private static final Source BG=new Source("BG BAU · Baugruben und Gräben",
        "https://bauportal.bgbau.de/bauportal-22025/anwendung-der-baustellenverordnung-bei-baugruben-und-graeben",
        "Arbeitsschutz und Planung von Baugruben und Gräben.",
        "Охрана труда и планирование котлованов и траншей.");
    private static final Source DIN=new Source("DIN Media · Regelwerke",
        "https://www.dinmedia.de/de/normen-produkte/normen-regelwerke",
        "Normenkatalog; vollständige Texte können kostenpflichtig sein.",
        "Каталог стандартов; полный текст может быть платным.");
    static List<Source> relevant(String question){
        String q=question==null?"":question.toLowerCase(Locale.ROOT);
        if(q.length()>240)return Collections.emptyList();
        List<Source> result=new ArrayList<>();
        boolean duct=contains(q,"schutzrohr","mikro","speedpipe","leerrohr","защитн","микротруб","футляр","гофр");
        boolean cable=duct||contains(q,"kabel","strom","vde","spannung","кабел","напряж","киловольт");
        boolean pipe=contains(q,"rohr","gas","wasser","dvgw","труб","газ","водопровод");
        boolean ground=contains(q,"graben","baugrub","tiefbau","aushub","verfüll","bettung","böschung","транше","котлован","грунт","засып","песок","откос","подсып");
        boolean norm=contains(q,"norm","din","regelwerk","норм","стандарт","правил");
        if(cable)result.add(VDE);
        if(duct||contains(q,"glasfaser","lwl","оптоволок"))result.add(GABO);
        if(pipe&&!duct||contains(q,"dvgw","gas","wasser","газ","водопровод"))result.add(DVGW);
        if(ground)result.add(BG);
        if(norm||cable||pipe||ground)result.add(DIN);
        return Collections.unmodifiableList(result);
    }
    private static boolean contains(String q,String... words){
        for(String word:words)if(q.contains(word))return true;
        return false;
    }
    static String guidance(boolean ru){
        return ru?"Подобраны тематические источники, а не проверенный ответ. Сверь актуальную редакцию, область применения и требования заказчика.":"Thematisch ausgewählte Quellen, keine geprüfte Antwort. Aktuelle Ausgabe, Geltungsbereich und Vorgaben des Auftraggebers prüfen.";
    }
}
