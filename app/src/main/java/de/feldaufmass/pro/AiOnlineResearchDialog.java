package de.feldaufmass.pro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.Toast;
import java.util.List;
import java.util.function.BooleanSupplier;

final class AiOnlineResearchDialog {
    private AiOnlineResearchDialog(){}
    static void launch(Activity a,String question,BooleanSupplier valid){
        if(!valid.getAsBoolean()||a.isFinishing()||a.isDestroyed())return;
        boolean ru=ArAiDiameterCommand.russian(question);
        EditText text=new EditText(a);
        text.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(240)});
        text.setText(question.replaceAll("[\\p{Cntrl}]+"," "));text.setSingleLine(true);
        AlertDialog confirm=new AlertDialog.Builder(a).setTitle(ru?"Поиск открытых источников":"Öffentliche Quellen suchen")
            .setMessage(ru?"Проверь запрос и убери конфиденциальные данные. Только этот текст отправляется в Wikipedia.":"Suchtext prüfen und vertrauliche Angaben entfernen. Nur dieser Text wird an Wikipedia gesendet.")
            .setView(text).setNegativeButton("Abbrechen",null).setNeutralButton(ru?"Проф. источники":"Fachquellen",null).setPositiveButton("Suchen",null).create();
        confirm.show();
        confirm.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(!valid.getAsBoolean()){confirm.dismiss();return;}
            showProfessional(a,text.getText().toString(),ru);
        });
        confirm.getButton(-1).setOnClickListener(v->{
            String q=text.getText().toString().trim();
            if(q.isEmpty()){text.setError("Suchtext fehlt");return;}
            if(!valid.getAsBoolean()){confirm.dismiss();return;}
            confirm.dismiss();
            AlertDialog progress=new AlertDialog.Builder(a).setTitle(ru?"Поиск":"Recherche").setMessage(ru?"Поиск источников…":"Quellen werden gesucht…").setNegativeButton("Abbrechen",null).create();
            progress.show();
            new Thread(()->{
                List<AiOnlineResearch.Hit> hits=null;
                try{hits=AiOnlineResearch.search(q,ArAiDiameterCommand.russian(q));}catch(Exception ignored){}
                final List<AiOnlineResearch.Hit> result=hits;
                a.runOnUiThread(()->{
                    if(!progress.isShowing())return;
                    progress.dismiss();
                    if(!valid.getAsBoolean()||a.isFinishing()||a.isDestroyed())return;
                    if(result==null||result.isEmpty()){
                        new AlertDialog.Builder(a).setTitle(ru?"Нет результата":"Keine Treffer")
                            .setMessage(ru?"Источник недоступен или ничего не найдено. Локальные данные не изменены.":"Quelle nicht erreichbar oder keine Treffer. Lokale Daten unverändert.")
                            .setPositiveButton("OK",null).show();return;
                    }
                    String[] labels=new String[result.size()];
                    for(int i=0;i<result.size();i++)labels[i]=result.get(i).title+"\n"+android.text.Html.fromHtml(result.get(i).snippet,android.text.Html.FROM_HTML_MODE_LEGACY).toString();
                    new AlertDialog.Builder(a).setTitle(ru?"Wikipedia · непроверенные источники":"Wikipedia · ungeprüfte Quellen")
                        .setItems(labels,(d,i)->open(a,result.get(i).url))
                        .setNeutralButton("CC BY-SA 4.0",(d,w)->open(a,"https://creativecommons.org/licenses/by-sa/4.0/"))
                        .setNegativeButton("Schließen",null).show();
                    Toast.makeText(a,ru?"Авторы и источники — по ссылкам. Не заменяет нормы и измерения.":"Autoren und Quellen im Artikel. Kein Ersatz für Normen oder Messungen.",Toast.LENGTH_LONG).show();
                });
            },"ai-online-research").start();
        });
    }
    private static void showProfessional(Activity a,String question,boolean ru){
        List<AiProfessionalSources.Source> sources=AiProfessionalSources.relevant(question);
        if(sources.isEmpty()){
            new AlertDialog.Builder(a).setTitle(ru?"Профессиональные источники":"Fachquellen")
                .setMessage(ru?"Уточни тему: кабель, труба, траншея или стандарт.":"Thema präzisieren: Kabel, Rohr, Graben oder Norm.")
                .setPositiveButton("OK",null).show();return;
        }
        String[] labels=new String[sources.size()];
        for(int i=0;i<sources.size();i++){
            AiProfessionalSources.Source source=sources.get(i);
            labels[i]=source.title+"\n"+(ru?source.ru:source.de);
        }
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels);
        new AlertDialog.Builder(a).setTitle(ru?"Профессиональные источники · справочно":"Fachquellen · zur Orientierung")
            .setMessage(AiProfessionalSources.guidance(ru))
            .setNeutralButton(ru?"Источники":"Quellen",(dialog,w)->new AlertDialog.Builder(a)
                .setTitle(ru?"Открыть источник":"Quelle öffnen")
                .setAdapter(adapter,(x,i)->open(a,sources.get(i).url)).setNegativeButton("Schließen",null).show())
            .setPositiveButton("OK",null).show();
    }
    private static void open(Activity a,String url){
        try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(RuntimeException e){Toast.makeText(a,"Browser nicht verfügbar",Toast.LENGTH_SHORT).show();}
    }
}
