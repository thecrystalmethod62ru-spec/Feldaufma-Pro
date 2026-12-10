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
        if(!active(a,valid))return;
        if(question==null||question.trim().isEmpty())return;
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("Offline-Referenzen")
            .setMessage("Lokale Quellen werden gesucht…").setNegativeButton("Abbrechen",null).create();
        loading.show();
        new Thread(()->{
            List<AiReferenceLibrary.Entry> hits=null;
            try(AiReferenceLibrary db=new AiReferenceLibrary(a.getApplicationContext())){
                hits=db.search(question);
            }catch(RuntimeException ignored){}
            final List<AiReferenceLibrary.Entry> entries=hits;
            a.runOnUiThread(()->{
                if(!loading.isShowing())return;
                loading.dismiss();
                if(!active(a,valid))return;
                if(entries==null||entries.isEmpty()){
                    showOnline(a,question,valid);return;
                }
                showLocalHits(a,question,valid,entries);
            });
        },"ai-offline-reference-search").start();
    }
    private static boolean active(Activity a,BooleanSupplier valid){
        return !a.isFinishing()&&!a.isDestroyed()&&valid.getAsBoolean();
    }
    private static void showLocalHits(Activity a,String question,BooleanSupplier valid,List<AiReferenceLibrary.Entry> entries){
        if(!active(a,valid))return;
        String[] labels=new String[entries.size()];
        for(int i=0;i<entries.size();i++)labels[i]=entries.get(i).title;
        new AlertDialog.Builder(a).setTitle("AI · Gespeicherte Quellen (ungeprüft)")
            .setItems(labels,(d,i)->{
                if(!active(a,valid))return;
                AiReferenceLibrary.Entry e=entries.get(i);
                new AlertDialog.Builder(a).setTitle(e.title)
                    .setMessage("Gespeicherter, ungeprüfter Wikipedia-Auszug:\n\n"+e.excerpt+
                        "\n\n"+e.url+"\nCC BY-SA 4.0\nGespeichert: "+new java.util.Date(e.savedAt)+
                        "\n\nKein Ersatz für Normen oder Messungen.")
                    .setNeutralButton("Quelle",(x,y)->open(a,e.url))
                    .setNegativeButton("Zurück",(x,y)->showLocalHits(a,question,valid,entries))
                    .setPositiveButton("OK",null).show();
            })
            .setNeutralButton("Online suchen",(d,w)->showOnline(a,question,valid))
            .setNegativeButton("Schließen",null).show();
    }
    private static void showOnline(Activity a,String question,BooleanSupplier valid){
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
                        .setItems(labels,(d,i)->showExcerpt(a,result.get(i),ru,valid))
                        .setNeutralButton("CC BY-SA 4.0",(d,w)->open(a,"https://creativecommons.org/licenses/by-sa/4.0/"))
                        .setNegativeButton("Schließen",null).show();
                    Toast.makeText(a,ru?"Авторы и источники — по ссылкам. Не заменяет нормы и измерения.":"Autoren und Quellen im Artikel. Kein Ersatz für Normen oder Messungen.",Toast.LENGTH_LONG).show();
                });
            },"ai-online-research").start();
        });
    }
    private static void showExcerpt(Activity a,AiOnlineResearch.Hit hit,boolean ru,BooleanSupplier valid){
        if(!valid.getAsBoolean()||a.isFinishing()||a.isDestroyed())return;
        AlertDialog loading=new AlertDialog.Builder(a).setTitle(hit.title)
            .setMessage(ru?"Загрузка введения статьи…":"Artikeleinleitung wird geladen…").setNegativeButton("Abbrechen",null).create();
        loading.show();
        new Thread(()->{
            String value=null;
            try{value=AiOnlineResearch.extract(hit);}catch(Exception ignored){}
            final String excerpt=value;
            a.runOnUiThread(()->{
                if(!loading.isShowing())return;
                loading.dismiss();
                if(!valid.getAsBoolean()||a.isFinishing()||a.isDestroyed())return;
                if(excerpt==null){
                    new AlertDialog.Builder(a).setTitle(hit.title).setMessage(ru?"Текст недоступен.":"Text nicht verfügbar.")
                        .setPositiveButton("Wikipedia",(d,w)->open(a,hit.url)).setNegativeButton("Schließen",null).show();return;
                }
                new AlertDialog.Builder(a).setTitle(hit.title)
                    .setMessage((ru?"Справочный отрывок, не проверенная норма:\n\n":"Auszug zur Orientierung, keine geprüfte Norm:\n\n")+excerpt+
                        "\n\nWikipedia · "+hit.url+"\nCC BY-SA 4.0")
                    .setNeutralButton("Wikipedia",(d,w)->open(a,hit.url))
                    .setNegativeButton("Schließen",null)
                    .setPositiveButton(ru?"Сохранить":"Speichern",(d,w)->reviewExcerpt(a,hit,excerpt,ru)).show();
            });
        },"ai-article-extract").start();
    }
    private static void reviewExcerpt(Activity a,AiOnlineResearch.Hit hit,String excerpt,boolean ru){
        EditText note=new EditText(a);note.setHint(ru?"Личная заметка (необязательно)":"Eigene Notiz (optional)");
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        new AlertDialog.Builder(a).setTitle(ru?"Сохранить справочный материал?":"Referenzmaterial speichern?")
            .setMessage(ru?"Прочитанный отрывок и ссылка будут сохранены локально. Это не подтверждает корректность для конкретного проекта.":"Gelesener Auszug und Quelle werden lokal gespeichert. Das bestätigt keine Eignung für das konkrete Projekt.")
            .setView(note).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(d,w)->{
                try(AiReferenceLibrary db=new AiReferenceLibrary(a)){
                    boolean saved=db.save(new AiReferenceLibrary.Entry(hit.url,hit.title,excerpt,note.getText().toString(),System.currentTimeMillis()));
                    Toast.makeText(a,saved?"Referenz gespeichert":"Speichern fehlgeschlagen",Toast.LENGTH_SHORT).show();
                }catch(RuntimeException failure){Toast.makeText(a,"Speichern fehlgeschlagen",Toast.LENGTH_SHORT).show();}
            }).show();
    }
    static void showLibrary(Activity a,int offset){
        List<AiReferenceLibrary.Entry> entries;
        try(AiReferenceLibrary db=new AiReferenceLibrary(a)){entries=db.page(offset);}
        catch(RuntimeException failure){Toast.makeText(a,"Bibliothek nicht verfügbar",Toast.LENGTH_SHORT).show();return;}
        String[] labels=new String[entries.size()];
        for(int i=0;i<entries.size();i++)labels[i]=entries.get(i).title;
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("AI · Offline-Referenzen")
            .setNegativeButton("Schließen",null);
        if(entries.isEmpty())dialog.setMessage("Keine Referenzen auf dieser Seite.");
        else dialog.setItems(labels,(d,i)->{
            AiReferenceLibrary.Entry e=entries.get(i);
            new AlertDialog.Builder(a).setTitle(e.title).setMessage("Ungeprüfter Wikipedia-Auszug:\n"+e.excerpt+
                "\n\nEigene Notiz:\n"+e.note+"\n\n"+e.url+"\nCC BY-SA 4.0\nGespeichert: "+new java.util.Date(e.savedAt))
                .setPositiveButton("OK",null).setNeutralButton("Quelle",(x,y)->open(a,e.url))
                .setNegativeButton("Löschen",(x,y)->new AlertDialog.Builder(a).setTitle("Referenz löschen?")
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(p,q)->{
                        try(AiReferenceLibrary db=new AiReferenceLibrary(a)){db.delete(e.url);}
                        catch(RuntimeException failure){Toast.makeText(a,"Löschen fehlgeschlagen",Toast.LENGTH_SHORT).show();}
                        showLibrary(a,offset);
                    }).show()).show();
        });
        if(entries.size()==50&&offset<=Integer.MAX_VALUE-50)dialog.setPositiveButton("Weiter",(d,w)->showLibrary(a,offset+50));
        if(offset>0)dialog.setNeutralButton("Zurück",(d,w)->showLibrary(a,Math.max(0,offset-50)));
        dialog.show();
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
