package de.feldaufmass.pro;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only explicit pipe outer-diameter corrections, with explicit units.
 * Catalog material, medium and series must remain identical. */
final class ArAiDiameterCommand {
    private static final Pattern COMMAND=Pattern.compile(
        "^(?:(?:nein|нет)[, ]+)?(?:(?:ändere|korrigiere|setze|измени|исправь|установи)\\s+)?(?:(?:außendurchmesser|durchmesser|диаметр|наружный диаметр|диаметр трубы)\\s*(?:auf|на|[:=])?\\s*)?([0-9]{1,5}(?:[.,][0-9]{1,3})?)\\s*(mm|millimeter|мм|миллиметр(?:а|ов)?|cm|zentimeter|см|сантиметр(?:а|ов)?|m|meter|м|метр(?:а|ов)?)(?:\\s*[, ]\\s*(?:исправь|измени|korrigieren))?[.!]?$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    // Conversational corrections still require exactly one explicit measurement.
    private static final Pattern CONTEXT=Pattern.compile(
        "^(?:(?:nein|нет)[, ]+)?(?:das (?:ist|sind)|(?:dieses|das) rohr hat|(?:это|эта труба|у этой трубы)(?:\\s+(?:диаметр|наружный диаметр))?)\\s+(.+)$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern CORRECTION=Pattern.compile(
        "\\s*[,;]?\\s*(?:bitte ändern|bitte korrigieren|ändere das|korrigiere das|измени это|исправь это|поменяй это)[.!]?$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    static int millimetres(String text){
        if(text==null||text.length()>200)return -1;
        String command=text.trim();
        Matcher context=CONTEXT.matcher(command);
        if(context.matches())command=CORRECTION.matcher(context.group(1)).replaceFirst("").trim();
        Matcher m=COMMAND.matcher(command);if(!m.matches())return -1;
        try{
            java.math.BigDecimal n=new java.math.BigDecimal(m.group(1).replace(',','.'));
            String unit=m.group(2).toLowerCase(Locale.ROOT);
            if(unit.equals("cm")||unit.equals("см")||unit.equals("zentimeter")||unit.startsWith("сантиметр"))n=n.multiply(java.math.BigDecimal.TEN);
            else if(unit.equals("m")||unit.equals("м")||unit.equals("meter")||unit.startsWith("метр"))n=n.multiply(java.math.BigDecimal.valueOf(1000));
            int mm=n.intValueExact();return mm>0&&mm<=10000?mm:-1;
        }catch(ArithmeticException|NumberFormatException e){return -1;}
    }
    // Only the explicit, selected-pipe diameter dialog may infer millimetres.
    // The global parser still rejects unitless numbers.
    private static final Pattern DIALOG_CORRECTION=Pattern.compile(
        "^(?:нет[, ]+|nein[, ]+)(?:(?:вс[её][- ]таки|лучше|doch|lieber)\\s+)?([0-9]{1,5})[.!]?$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern NATURAL_PREFIX=Pattern.compile(
        "^(?:пожалуйста[, ]+)?(?:поменяй|сделай|измени|исправь|установи)\\s+(?:(?:у этой трубы|у трубы)\\s+)?(?:диаметр(?:\\s+(?:этой трубы|трубы))?|наружный диаметр)\\s+(?:на\\s+)?(.+)$|^(?:bitte\\s+)?(?:ändere|ändere bitte|setze|korrigiere)\\s+(?:(?:den|das)\\s+)?(?:außendurchmesser|durchmesser)(?:\\s+(?:dieses rohrs|des rohrs))?\\s+auf\\s+(.+)$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    static int dialogMillimetres(String text){
        int explicit=millimetres(text);
        if(explicit>0)return explicit;
        if(text==null||text.length()>200)return -1;
        String t=text.trim();
        Matcher correction=DIALOG_CORRECTION.matcher(t);
        if(correction.matches())return millimetres(correction.group(1)+" mm");
        Matcher natural=NATURAL_PREFIX.matcher(t);
        if(natural.matches())return millimetres(natural.group(1)!=null?natural.group(1):natural.group(2));
        return -1;
    }
    private static final Pattern QUESTION=Pattern.compile(
        "^(?:какой (?:сейчас )?(?:наружный )?диаметр(?: у этой трубы| у трубы| этой трубы)?|какого диаметра (?:эта |данная )?труба|wie (?:groß|gross) ist (?:der )?(?:aktuelle )?(?:außendurchmesser|durchmesser)(?: (?:dieses|des) rohrs)?|welchen durchmesser hat (?:das|dieses) rohr)[?!.]?$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    static boolean asksDiameter(String text){
        return text!=null&&text.length()<=200&&QUESTION.matcher(text.trim()).matches();
    }
    static boolean russian(String text){
        return text!=null&&Pattern.compile("[А-Яа-яЁё]").matcher(text).find();
    }
    static String diameterAnswer(String question,PipeCatalog.Entry entry){
        if(entry==null)return russian(question)?"Диаметр неизвестен: труба не найдена в каталоге.":"Durchmesser unbekannt: Rohr nicht im Katalog gefunden.";
        return russian(question)?"Наружный диаметр выбранной трубы: "+entry.diameter+" мм.":"Der Außendurchmesser des ausgewählten Rohrs beträgt "+entry.diameter+" mm.";
    }
    static PipeCatalog.Entry currentEntry(String key){
        for(PipeCatalog.Entry e:PipeCatalog.entries())if(e.key().equals(key))return e;
        return null;
    }
    static PipeCatalog.Entry replacement(String currentKey,int mm){
        PipeCatalog.Entry current=null;
        for(PipeCatalog.Entry e:PipeCatalog.entries())if(e.key().equals(currentKey)){current=e;break;}
        if(current==null)return null;
        for(PipeCatalog.Entry e:PipeCatalog.entries())
            if(e.diameter==mm&&e.medium.equals(current.medium)&&e.material.equals(current.material)&&e.series.equals(current.series))return e;
        return null;
    }
}
