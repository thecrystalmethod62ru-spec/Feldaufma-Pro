package de.feldaufmass.pro;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Stable allowlist for a future local dialogue model and existing speech
 * input. No arbitrary method names, scripts, coordinates or write commands.
 * Exact navigation commands only; ordinary dictation stays in its own path. */
final class AiCommandRouter {
    enum Action {
        OPEN_AR, OPEN_DRAWING, OPEN_PROFILE, OPEN_LONGITUDINAL,
        OPEN_QUANTITIES, OPEN_PROJECT_FILE, OPEN_DAILY_REPORT,
        OPEN_DIAGNOSTICS, OPEN_PROJECTS, HELP
    }
    private static final Map<String,Action> COMMANDS;
    static {
        Map<String,Action> m=new HashMap<>();
        add(m,Action.OPEN_AR,"ar aufmaß öffnen","öffne ar","öffne ar aufmaß","ar aufmaß starten","öffne die kamera","открой ar","открой ар","открой ар режим","открой камеру","запусти ar");
        add(m,Action.OPEN_DRAWING,"zeichnung öffnen","öffne zeichnung","öffne die zeichnung","zeichnungsebene öffnen","öffne zeichnungsebene","открой чертеж","открой чертёж","покажи чертеж","открой zeichnungsebene");
        add(m,Action.OPEN_PROFILE,"regelprofil öffnen","öffne regelprofil","öffne querschnitt","querschnitt öffnen","открой regelprofil","открой поперечный профиль","покажи поперечный профиль");
        add(m,Action.OPEN_LONGITUDINAL,"längsschnitt öffnen","öffne längsschnitt","открой продольный профиль","покажи продольный профиль","открой längsschnitt");
        add(m,Action.OPEN_QUANTITIES,"mengen öffnen","zeige mengen","zeig die mengen","öffne mengen","покажи объемы","покажи объёмы","открой mengen","открой объемы","открой объёмы");
        add(m,Action.OPEN_PROJECT_FILE,"projektakte öffnen","öffne projektakte","открой проектную документацию","открой projektakte");
        add(m,Action.OPEN_DAILY_REPORT,"bautagesbericht öffnen","öffne bautagesbericht","открой bautagesbericht","открой строительный журнал");
        add(m,Action.OPEN_DIAGNOSTICS,"diagnose öffnen","öffne diagnose","problem melden","открой диагностику","сообщить об ошибке");
        add(m,Action.OPEN_PROJECTS,"projekte öffnen","zeige projekte","открой проекты","покажи проекты");
        add(m,Action.HELP,"assistent hilfe","was kannst du","welche befehle kennst du","что ты умеешь","какие команды ты знаешь");
        COMMANDS=Collections.unmodifiableMap(m);
    }
    private static void add(Map<String,Action> m,Action action,String... aliases){
        for(String s:aliases)m.put(normalize(s),action);
    }
    private static String normalize(String text){
        return Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("[\\p{Punct}\\p{P}]"," ").trim().replaceAll("\\s+"," ");
    }
    static Action fromSpeech(String text){
        if(text==null||text.length()>200)return null;
        return COMMANDS.get(normalize(text));
    }
    /** Future model calls use stable enum identifiers, with no free-form args.
     * Returning a command does not mean authorization to execute it. */
    static Action fromModel(String id){
        if(id==null||id.length()>64)return null;
        try{return Action.valueOf(id);}catch(IllegalArgumentException ex){return null;}
    }
    static boolean requiresProject(Action a){
        return a!=Action.HELP&&a!=Action.OPEN_PROJECTS&&a!=Action.OPEN_DIAGNOSTICS;
    }
    static String help(){
        return "Feldaufmaß AI – lokale Navigation\n\n"
            +"AR-Aufmaß öffnen · Zeichnung öffnen · Regelprofil öffnen · Längsschnitt öffnen · Mengen öffnen\n"
            +"Projektakte öffnen · Bautagesbericht öffnen · Diagnose öffnen · Projekte öffnen\n\n"
            +"Открой камеру · Открой чертёж · Открой поперечный профиль · Покажи объёмы · Открой диагностику\n\n"
            +"Standardprofil Breite 40 cm Tiefe 1 m / Стандартный профиль ширина 40 см глубина 1 м\n\n"
            +"Navigation ändert keine Messwerte; Standardprofil erst nach Bestätigung. Freier KI-Dialog folgt später.";
    }
}
