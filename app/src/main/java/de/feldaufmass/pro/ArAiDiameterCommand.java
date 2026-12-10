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
    static PipeCatalog.Entry replacement(String currentKey,int mm){
        PipeCatalog.Entry current=null;
        for(PipeCatalog.Entry e:PipeCatalog.entries())if(e.key().equals(currentKey)){current=e;break;}
        if(current==null)return null;
        for(PipeCatalog.Entry e:PipeCatalog.entries())
            if(e.diameter==mm&&e.medium.equals(current.medium)&&e.material.equals(current.material)&&e.series.equals(current.series))return e;
        return null;
    }
}
