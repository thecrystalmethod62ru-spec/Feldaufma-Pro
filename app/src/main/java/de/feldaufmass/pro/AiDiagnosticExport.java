package de.feldaufmass.pro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.widget.EditText;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** User-initiated local export. No automatic transfer or project attachments. */
final class AiDiagnosticExport {
    private AiDiagnosticExport(){}
    static void show(Activity activity){
        new AlertDialog.Builder(activity).setTitle("Feldaufmaß AI · Diagnose")
            .setMessage(FeldaufmassApplication.diagnosticReport())
            .setNeutralButton("Verlauf löschen",(d,w)->{
                new AlertDialog.Builder(activity).setTitle("Diagnoseverlauf löschen?")
                    .setMessage("Messungen, Projekte und Lerndaten bleiben unverändert.")
                    .setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(a,b)->FeldaufmassApplication.clearDiagnostics()).show();
            })
            .setNegativeButton("Schließen",null)
            .setPositiveButton("Diagnosepaket",(d,w)->problem(activity)).show();
    }
    private static void problem(Activity activity){
        EditText note=new EditText(activity);
        note.setHint("Problem beschreiben (optional)");
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        new AlertDialog.Builder(activity).setTitle("Problem melden / Diagnosepaket")
            .setMessage("ZIP enthält App-Version, Android-Gerätetyp, technische Ereignisse, zusammengefasste Spatial-AI-Befunde, aggregierte Lernwartungsstatistik und Ihre optionale Beschreibung. Keine Projektdateien, Fotos, GPS-Daten oder Sprachaufnahmen. Bitte keine vertraulichen Angaben eingeben. Teilen nur über Ihre Auswahl.")
            .setView(note).setNegativeButton("Abbrechen",null)
            .setPositiveButton("ZIP erstellen",(d,w)->share(activity,note.getText().toString())).show();
    }
    private static void share(Activity activity,String note){
        try{
            File dir=new File(activity.getCacheDir(),"ai_diagnostics");
            if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Diagnoseordner fehlt");
            File[] old=dir.listFiles();
            if(old!=null)for(File f:old)if(f.isFile()&&f.getName().startsWith("diagnose_")&&System.currentTimeMillis()-f.lastModified()>86400000L)f.delete();
            File file=new File(dir,"diagnose_"+UUID.randomUUID()+".zip");
            PackageInfo p=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0);
            long code=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(file))){
                entry(zip,"diagnose.txt","App: "+p.versionName+" ("+code+")\nAndroid API: "+Build.VERSION.SDK_INT+"\nGerätetyp: "+Build.MODEL+"\n\n"+FeldaufmassApplication.diagnosticReport());
                if(!note.trim().isEmpty())entry(zip,"problem.txt",note);
            }
            android.net.Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".photos",file);
            Intent send=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("Diagnosepaket",uri));
            activity.startActivity(Intent.createChooser(send,"Diagnosepaket teilen"));
        }catch(Exception e){Toast.makeText(activity,"Diagnoseexport fehlgeschlagen",Toast.LENGTH_LONG).show();}
    }
    private static void entry(ZipOutputStream zip,String name,String text) throws java.io.IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
}
