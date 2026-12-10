package de.feldaufmass.pro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.Toast;

/** Separate from anonymous diagnostics. No network or automatic export. */
final class AiQuestionFeedback {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("ai_question_feedback",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return prefs(c).getBoolean("enabled",false);}
    static void enable(Context c,boolean value){prefs(c).edit().putBoolean("enabled",value).apply();}
    static synchronized void record(Context c,AiQuestionHistory.Reason reason,String phrase){
        try{
            if(!enabled(c))return;
            SharedPreferences p=prefs(c);
            AiQuestionHistory h=AiQuestionHistory.decode(p.getString("history",null));
            if(h.record(reason,phrase))p.edit().putString("history",h.encode()).apply();
        }catch(RuntimeException ignored){}
    }
    static synchronized void clear(Context c){prefs(c).edit().remove("history").apply();}
    static synchronized String report(Context c){return AiQuestionHistory.decode(prefs(c).getString("history",null)).report();}
    static void show(Activity a){
        final boolean on=enabled(a);
        new AlertDialog.Builder(a).setTitle("AI · Lernbeispiele")
            .setMessage("Unverstandene Fragen und fehlende Daten können als Text lokal gespeichert werden. Keine automatische Übertragung. Keine vertraulichen Projektangaben eingeben.\n\n"+(on?"Speicherung aktiv":"Speicherung aus")+"\n\n"+report(a))
            .setNeutralButton(on?"Deaktivieren":"Aktivieren",(d,w)->{
                if(on)enable(a,false);
                else new AlertDialog.Builder(a).setTitle("Lokale Lernbeispiele aktivieren?")
                    .setMessage("Unbeantwortete Texte werden auf diesem Gerät gespeichert. Sie sind keine geprüften Fakten und werden nicht automatisch geteilt.")
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Aktivieren",(x,y)->enable(a,true)).show();
            })
            .setNegativeButton("Löschen",(d,w)->new AlertDialog.Builder(a).setTitle("Lernbeispiele löschen?")
                .setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(x,y)->clear(a)).show())
            .setPositiveButton("Prüfen / Teilen",(d,w)->review(a)).show();
    }
    private static void review(Activity a){
        EditText text=new EditText(a);text.setText(report(a));text.setMinLines(4);text.setMaxLines(12);
        new AlertDialog.Builder(a).setTitle("Lernbeispiele vor dem Teilen prüfen")
            .setMessage("Vertrauliche Angaben entfernen. Nur der sichtbare bearbeitete Text wird geteilt.")
            .setView(text).setNegativeButton("Abbrechen",null).setPositiveButton("Teilen",(d,w)->{
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text.getText().toString());
                try{a.startActivity(Intent.createChooser(send,"Lernbeispiele teilen"));}
                catch(RuntimeException e){Toast.makeText(a,"Teilen nicht möglich.",Toast.LENGTH_SHORT).show();}
            }).show();
    }
}
