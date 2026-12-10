package de.feldaufmass.pro;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only public research. No project context, location or attachments. */
final class AiOnlineResearch {
    private static final AtomicBoolean BUSY=new AtomicBoolean();
    private static final int MAX_BYTES=131072;
    static String host(boolean russian){return russian?"ru.wikipedia.org":"de.wikipedia.org";}
    static String queryUrl(String phrase,boolean russian) throws IOException {
        if(phrase==null||phrase.trim().isEmpty()||phrase.length()>240||phrase.matches("(?s).*\\p{Cntrl}.*"))
            throw new IllegalArgumentException("Invalid search text");
        return "https://"+host(russian)+"/w/api.php?action=query&list=search&format=json&formatversion=2&srnamespace=0&srlimit=5&srprop=snippet&srsearch="
            +URLEncoder.encode(phrase.trim(),"UTF-8");
    }
    static boolean mayOffer(AiQuestionHistory.Reason gap){
        return gap==AiQuestionHistory.Reason.UNKNOWN_INTENT||gap==AiQuestionHistory.Reason.UNSUPPORTED_RELATION;
    }
    static final class Hit {
        final String title,snippet,url;
        Hit(String title,String snippet,long id,boolean russian){
            if(id<=0)throw new IllegalArgumentException("Invalid page ID");
            this.title=title;this.snippet=snippet;this.url="https://"+host(russian)+"/?curid="+id;
        }
    }
    static List<Hit> search(String phrase,boolean russian) throws Exception {
        String address=queryUrl(phrase,russian);
        if(!BUSY.compareAndSet(false,true))throw new IOException("Search already running");
        HttpsURLConnection c=null;
        try{
            c=(HttpsURLConnection)new URL(address).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5000);c.setReadTimeout(7000);
            c.setRequestProperty("User-Agent","FeldaufmassPro/0.1 (https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro)");
            c.setRequestProperty("Accept","application/json");
            if(c.getResponseCode()!=200)throw new IOException("Search unavailable");
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            long start=android.os.SystemClock.elapsedRealtime();
            try(InputStream in=c.getInputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){
                    if(data.size()+n>MAX_BYTES||android.os.SystemClock.elapsedRealtime()-start>12000)
                        throw new IOException("Search response too large or slow");
                    data.write(buffer,0,n);
                }
            }
            JSONObject root=new JSONObject(new String(data.toByteArray(),StandardCharsets.UTF_8));
            JSONArray hits=root.getJSONObject("query").getJSONArray("search");
            List<Hit> result=new ArrayList<>();
            for(int i=0;i<Math.min(5,hits.length());i++){
                JSONObject h=hits.getJSONObject(i);
                long id=h.optLong("pageid",-1);
                String title=h.optString("title","");
                if(id>0&&!title.isEmpty())result.add(new Hit(title,h.optString("snippet",""),id,russian));
            }
            return result;
        }finally{
            if(c!=null)c.disconnect();
            BUSY.set(false);
        }
    }
}
