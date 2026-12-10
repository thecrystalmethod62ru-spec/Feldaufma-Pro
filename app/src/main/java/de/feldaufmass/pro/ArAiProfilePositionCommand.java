package de.feldaufmass.pro;

import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.Locale;

/** Absolute design coordinates only: offset from trench centre, bedding from sole.
 * Never interprets a relative move or a measured AR coordinate. */
final class ArAiProfilePositionCommand {
    private static final String LENGTH="([+-]?[0-9]{1,5}(?:[.,][0-9]{1,3})?)\\s*(mm|cm|m|мм|см|м)";
    private static final Pattern COMMAND=Pattern.compile(
        "^(?:achsoffset|смещение оси)\\s*[:=]?\\s*"+LENGTH+
        "\\s*[,;]?\\s+(?:bettung|подсыпка)\\s*[:=]?\\s*"+LENGTH+"[.!]?$",
        Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    final double offset,bedding;
    private ArAiProfilePositionCommand(double offset,double bedding){
        this.offset=offset;this.bedding=bedding;
    }
    static ArAiProfilePositionCommand parse(String text){
        if(text==null||text.length()>200)return null;
        Matcher m=COMMAND.matcher(text.trim());
        if(!m.matches())return null;
        try{
            double x=metres(m.group(1),m.group(2)),y=metres(m.group(3),m.group(4));
            if(!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)>100||y<0||y>100)return null;
            return new ArAiProfilePositionCommand(x,y);
        }catch(NumberFormatException e){return null;}
    }
    private static double metres(String value,String unit){
        double n=Double.parseDouble(value.replace(',','.'));
        String u=unit.toLowerCase(Locale.ROOT);
        if(u.equals("mm")||u.equals("мм"))return n/1000;
        if(u.equals("cm")||u.equals("см"))return n/100;
        return n;
    }
}
