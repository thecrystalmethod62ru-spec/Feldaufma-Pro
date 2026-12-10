package de.feldaufmass.pro;

import java.util.Locale;
import java.util.regex.Pattern;

/** Read-only questions about an explicitly selected AR utility. No visual or depth guesses. */
final class AiUtilityKnowledge {
    enum Topic { SUMMARY, TYPE, DIAMETER, VOLTAGE, LENGTH, HORIZONTAL_LENGTH, DEPTH, DUCT, MATERIAL, UNKNOWN }
    private static boolean matches(String t,String pattern){return Pattern.matches(pattern,t);}
    static Topic topic(String phrase){
        if(phrase==null||phrase.length()>240)return Topic.UNKNOWN;
        String t=phrase.trim().toLowerCase(Locale.ROOT).replaceAll("[?!.]+$","").replaceAll("\\s+"," ").trim();
        if(matches(t,"(?:что (?:ты можешь )?(?:рассказать|знаешь) (?:об|о) (?:этом кабеле|этой трубе|этой линии)|расскажи (?:об|о) (?:этом кабеле|этой трубе|этой линии)|что это за (?:кабель|труба|линия)|was (?:weißt du|kannst du sagen) (?:über|zu) (?:dieses kabel|dieses rohr|diese leitung)|was ist das für (?:ein kabel|ein rohr|eine leitung)|informationen zur leitung|leitungsdaten)"))return Topic.SUMMARY;
        if(matches(t,"(?:какой (?:это )?кабель|какая (?:это )?труба|какой тип(?: кабеля| трубы)?|welcher kabeltyp|welcher rohrtyp|welches kabel ist das|welches rohr ist das|leitungstyp)"))return Topic.TYPE;
        if(ArAiDiameterCommand.asksDiameter(phrase)||matches(t,"(?:какой (?:у него |у неё )?(?:наружный )?диаметр(?: кабеля| трубы)?|какой диаметр у (?:этого кабеля|него|неё)|welchen durchmesser hat (?:das kabel|dieses kabel|es)|wie dick ist (?:das kabel|das rohr|es)|außendurchmesser|durchmesser)"))return Topic.DIAMETER;
        if(matches(t,"(?:какое (?:у него |у кабеля )?напряжение(?: кабеля)?|сколько киловольт|сколько кв|welche spannung hat (?:das kabel|es)|welche spannung|spannung|spannungsebene)"))return Topic.VOLTAGE;
        if(matches(t,"(?:какая горизонтальная длина(?: кабеля| трубы)?|горизонтальная длина|horizontale länge|grundrisslänge)"))return Topic.HORIZONTAL_LENGTH;
        if(matches(t,"(?:какая (?:у него |у неё )?длина(?: этого кабеля| этой трубы| кабеля| трубы| линии)?|сколько метров(?: кабеля| трубы)?|wie lang ist (?:das kabel|das rohr|die leitung|es)|leitungslänge|länge)"))return Topic.LENGTH;
        if(matches(t,"(?:на какой глубине (?:он|она|кабель|труба) (?:лежит|проложен|проложена)|какая глубина(?: кабеля| трубы| заложения)?|wie tief liegt (?:das kabel|das rohr|die leitung)|verlegetiefe|tiefe)"))return Topic.DEPTH;
        if(matches(t,"(?:в каком (?:schutzrohr|защитном рукаве|защитном трубопроводе) (?:он|кабель)|какой schutzrohr(?: подходит)?|in welchem schutzrohr liegt (?:das kabel|es)|welches schutzrohr(?: passt)?|schutzrohr)"))return Topic.DUCT;
        if(matches(t,"(?:из какого материала (?:труба|она)|какой материал(?: трубы)?|aus welchem material ist (?:das rohr|die leitung)|material)"))return Topic.MATERIAL;
        return Topic.UNKNOWN;
    }
    static AiQuestionHistory.Reason gap(String phrase,ArMeasure.UtilityLine line,double scale){
        Topic t=topic(phrase);
        if(t==Topic.UNKNOWN)return AiQuestionHistory.Reason.UNKNOWN_INTENT;
        if(line==null)return AiQuestionHistory.Reason.MISSING_OBJECT;
        if(t==Topic.DEPTH||t==Topic.DUCT)return AiQuestionHistory.Reason.UNSUPPORTED_RELATION;
        if(t==Topic.TYPE)return null;
        CableCatalog.Entry cable=null;
        if("Kabel".equals(line.kind))for(CableCatalog.Entry e:CableCatalog.entries())
            if(e.key().equals(line.catalogKey)){cable=e;break;}
        PipeCatalog.Entry pipe="Rohr".equals(line.kind)?ArAiDiameterCommand.currentEntry(line.catalogKey):null;
        boolean diameter=pipe!=null||(cable!=null&&cable.hasCatalogDiameter());
        boolean voltage=cable!=null&&"Stromkabel".equals(cable.medium);
        boolean length=line.vertices.size()>=2&&Double.isFinite(scale)&&scale>0&&
            Double.isFinite(line.spatialLength(scale))&&line.spatialLength(scale)>0;
        switch(t){
            case DIAMETER:if(diameter)return null;break;
            case VOLTAGE:if(voltage)return null;break;
            case MATERIAL:if(pipe!=null)return null;break;
            case LENGTH:if(length)return null;break;
            case HORIZONTAL_LENGTH:
                if(length&&Double.isFinite(line.horizontalLength(scale))&&line.horizontalLength(scale)>0)return null;break;
            case SUMMARY:
                if(diameter&&length&&(!"Kabel".equals(line.kind)||voltage))return null;break;
            default:return null;
        }
        return AiQuestionHistory.Reason.MISSING_DATA;
    }
    static String answer(String phrase,ArMeasure.UtilityLine line,double scale){
        boolean ru=ArAiDiameterCommand.russian(phrase);
        Topic topic=topic(phrase);
        if(topic==Topic.UNKNOWN)return ru?"Не понял вопрос. Спроси о типе, диаметре, напряжении, длине или материале выбранной линии.":"Frage nicht verstanden. Frage nach Typ, Durchmesser, Spannung, Länge oder Material der gewählten Leitung.";
        if(line==null)return ru?"Сначала выбери трубу или кабель в AR.":"Zuerst ein Rohr oder Kabel in AR auswählen.";
        CableCatalog.Entry cable=null;
        PipeCatalog.Entry pipe=null;
        if("Kabel".equals(line.kind))for(CableCatalog.Entry e:CableCatalog.entries()){if(e.key().equals(line.catalogKey)){cable=e;break;}}
        if("Rohr".equals(line.kind))pipe=ArAiDiameterCommand.currentEntry(line.catalogKey);
        String type=cable!=null?cable.label():pipe!=null?pipe.label():line.name;
        double diameter=cable!=null?cable.outerDiameterMm:pipe!=null?pipe.diameter:Double.NaN;
        String diam=Double.isFinite(diameter)&&diameter>0
            ?(ru?"Наружный диаметр по каталогу: ":"Außendurchmesser laut Katalog: ")+number(diameter,ru)+" mm."
            :(ru?"Наружный диаметр в каталоге не указан.":"Kein Außendurchmesser im Katalog hinterlegt.");
        String volt=cable!=null&&"Stromkabel".equals(cable.medium)
            ?(ru?"Класс напряжения по каталогу: ":"Spannungsklasse laut Katalog: ")+cable.group+"."
            :(ru?"Класс напряжения не указан или неприменим.":"Spannungsklasse nicht hinterlegt oder nicht anwendbar.");
        switch(topic){
            case TYPE:return (ru?"Тип по данным проекта: ":"Typ laut Projekt: ")+type+".";
            case DIAMETER:return diam;
            case VOLTAGE:return volt;
            case LENGTH:return length(line,scale,false,ru);
            case HORIZONTAL_LENGTH:return length(line,scale,true,ru);
            case DEPTH:return ru?"Глубина заложения относительно поверхности не подтверждена. По одной линии AR её определить нельзя.":"Verlegetiefe zur Geländeoberfläche nicht bestätigt. Aus der AR-Leitung allein nicht bestimmbar.";
            case DUCT:return ru?"Связь с защитной трубой не подтверждена. Для подбора нужны условия прокладки и размеры.":"Schutzrohrzuordnung nicht bestätigt. Für eine Auswahl sind Verlegebedingungen und Abmessungen nötig.";
            case MATERIAL:return pipe!=null?(ru?"Материал по каталогу: ":"Material laut Katalog: ")+pipe.material+".":(ru?"Материал не указан отдельным параметром каталога.":"Material nicht als separates Katalogmerkmal hinterlegt.");
            case SUMMARY:
                return (ru?"Выбранная линия: ":"Gewählte Leitung: ")+type+".\n"+diam+
                    ("Kabel".equals(line.kind)?"\n"+volt:"")+"\n"+length(line,scale,false,ru);
            default:return "";
        }
    }
    private static String length(ArMeasure.UtilityLine line,double scale,boolean horizontal,boolean ru){
        if(line.vertices.size()<2||!Double.isFinite(scale)||scale<=0)
            return ru?"Длина неизвестна: недостаточно точек замера.":"Länge unbekannt: nicht genügend Messpunkte.";
        double length=horizontal?line.horizontalLength(scale):line.spatialLength(scale);
        if(!Double.isFinite(length)||length<=0)return ru?"Длина не определена.":"Länge nicht bestimmbar.";
        return (horizontal?(ru?"Горизонтальная длина AR: ":"Horizontale AR-Länge: "):(ru?"Пространственная длина по точкам AR: ":"Räumliche Länge aus AR-Punkten: "))+number(length,ru)+" m.";
    }
    private static String number(double value,boolean ru){
        return String.format(ru?Locale.forLanguageTag("ru-RU"):Locale.GERMANY,"%.2f",value);
    }
}
