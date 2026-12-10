package de.feldaufmass.pro;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Explicitly scoped planning defaults. Never changes measured sections,
 * coordinates, utility geometry, or quantities. */
final class AiDefaultProfileProposal {
    private static final String PREFIX="(?:standardprofil|standardgraben|стандартный профиль|профиль по умолчанию)";
    private static final String NUMBER="([0-9]{1,6}(?:[.,][0-9]{1,6})?)";
    private static final String UNIT="(zentimeter|centimeter|millimeter|meter|cm|mm|m|сантиметр(?:а|ов)?|миллиметр(?:а|ов)?|метр(?:а|ов)?|см|мм|м)";
    private static final Pattern COMMAND=Pattern.compile("^(?:(?:setze|ändere|установи|измени)\\s+)?"+PREFIX+"\\s*[:=]?\\s*(?:breite|ширина|шириной)\\s*[:=]?\\s*"+NUMBER+"\\s*"+UNIT+"\\s*(?:,|;|und|и)?\\s*(?:tiefe|глубина|глубиной)\\s*[:=]?\\s*"+NUMBER+"\\s*"+UNIT+"\\s*[.!]?$",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern INTENT=Pattern.compile("^(?:(?:setze|ändere|установи|измени)\\s+)?"+PREFIX+"(?:\\s|:|=|$)",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    final double widthM,depthM;
    private AiDefaultProfileProposal(double width,double depth){widthM=width;depthM=depth;}
    static boolean recognizedScope(String text){
        return text!=null&&INTENT.matcher(text.trim()).find();
    }
    static AiDefaultProfileProposal fromSpeech(String text){
        if(text==null||text.length()>200)return null;
        Matcher m=COMMAND.matcher(text.trim());if(!m.matches())return null;
        try{return fromModel(toMetres(m.group(1),m.group(2)),toMetres(m.group(3),m.group(4)));}
        catch(NumberFormatException e){return null;}
    }
    private static double toMetres(String number,String unit){
        double v=Double.parseDouble(number.replace(',','.'));
        String u=unit.toLowerCase(Locale.ROOT);
        if(u.equals("cm")||u.equals("см")||u.equals("zentimeter")||u.equals("centimeter")||u.startsWith("сантиметр"))return v/100;
        if(u.equals("mm")||u.equals("мм")||u.equals("millimeter")||u.startsWith("миллиметр"))return v/1000;
        return v;
    }
    /** Typed interface for a future model, always requires explicit UI approval. */
    static AiDefaultProfileProposal fromModel(double widthM,double depthM){
        if(!valid(widthM)||!valid(depthM))return null;
        return new AiDefaultProfileProposal(widthM,depthM);
    }
    private static boolean valid(double v){return Double.isFinite(v)&&v>=.01&&v<=100;}
    String preview(){
        return String.format(Locale.GERMANY,"Standardprofil für fehlende Profilmaße:\nGrabenbreite: %.3f m\nGrabentiefe: %.3f m\n\nBereits gespeicherte Abschnitte und Ist-Maße werden nicht geändert.",widthM,depthM);
    }
}
