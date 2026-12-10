package de.feldaufmass.pro;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/** User-reviewed reference material only; not executable commands or validated engineering facts. */
final class AiReferenceLibrary extends SQLiteOpenHelper {
    static final class Entry {
        final String url,title,excerpt,note;
        final long savedAt;
        Entry(String url,String title,String excerpt,String note,long savedAt){
            this.url=url;this.title=title;this.excerpt=excerpt;this.note=note;this.savedAt=savedAt;
        }
    }
    AiReferenceLibrary(Context c){super(c,"ai_reference_library.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE sources (url TEXT PRIMARY KEY NOT NULL,title TEXT NOT NULL,excerpt TEXT NOT NULL,note TEXT NOT NULL,saved_at INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        throw new IllegalStateException("Unsupported reference schema");
    }
    static boolean valid(Entry e){
        return e!=null&&e.url!=null&&e.url.matches("https://(?:de|ru)\\.wikipedia\\.org/\\?curid=[1-9][0-9]{0,18}")
            &&e.title!=null&&!e.title.trim().isEmpty()&&e.title.length()<=300
            &&e.excerpt!=null&&!e.excerpt.trim().isEmpty()&&e.excerpt.length()<=2000
            &&e.note!=null&&e.note.length()<=2000&&e.savedAt>0;
    }
    boolean save(Entry e){
        if(!valid(e))return false;
        ContentValues v=new ContentValues();
        v.put("url",e.url);v.put("title",e.title);v.put("excerpt",e.excerpt);v.put("note",e.note);v.put("saved_at",e.savedAt);
        return getWritableDatabase().insertWithOnConflict("sources",null,v,SQLiteDatabase.CONFLICT_REPLACE)!=-1;
    }
    List<Entry> page(int offset){
        List<Entry> out=new ArrayList<>();
        if(offset<0)return out;
        try(Cursor c=getReadableDatabase().query("sources",new String[]{"url","title","excerpt","note","saved_at"},
            null,null,null,null,"saved_at DESC, url ASC","50 OFFSET "+offset)){
            while(c.moveToNext())out.add(new Entry(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4)));
        }
        return out;
    }
    /** Curated bilingual equivalents for reference discovery only, never for command execution. */
    private static final java.util.Map<String,String> TERMS=buildTerms();
    private static java.util.Map<String,String> buildTerms(){
        java.util.Map<String,String> terms=new java.util.HashMap<>();
        String[][] groups={
            {"kabel","kabeln","кабель","кабеля","кабелю","кабели","кабелей","кабелем","кабел"},
            {"rohr","rohre","rohren","rohrs","труба","трубы","трубе","трубу","труб","трубой"},
            {"schutzrohr","schutzrohre","schutzrohren","kabelschutzrohr","kabelschutzrohre","защитнаятруба","защитныетрубы"},
            {"graben","gräben","graeben","grabens","траншея","траншеи","траншею","траншее","траншей"},
            {"aushub","bodenaushub","выемка","выемки"},
            {"bettung","rohrbettung","подсыпка","подсыпки","подсыпку"},
            {"verfüllung","verfuellung","verfullung","засыпка","засыпки","засыпку"},
            {"böschung","boeschung","boschung","откос","откоса","откосы","откосов"},
            {"durchmesser","durchmessers","durchmeser","диаметр","диаметра","диаметром","диаметры"},
            {"tiefe","tiefen","глубина","глубины","глубину","глубине"},
            {"breite","breiten","ширина","ширины","ширину","ширине"},
            {"länge","laenge","длина","длины","длину","длине"},
            {"glasfaser","glasfasern","оптоволокно","оптоволокна"},
            {"muffe","muffen","муфта","муфты","муфту"},
            {"querschnitt","querschnitte","поперечноесечение"},
            {"millimeter","мм","mm"},{"zentimeter","сантиметр","см","cm"},
            {"kilovolt","киловольт","кв","kv"}
        };
        for(String[] group:groups)for(String word:group)terms.put(word,group[0]);
        return java.util.Collections.unmodifiableMap(terms);
    }
    /** Match substantial whole words; private notes are not evidence. */
    private static java.util.Set<String> words(String value){
        java.util.Set<String> result=new java.util.LinkedHashSet<>();
        if(value==null)return result;
        String normalized=java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFKC)
            .toLowerCase(java.util.Locale.ROOT).replace('ё','е')
            .replaceAll("(?<!\\p{L})защитн(?:ая|ые)\\s+труб(?:а|ы)(?!\\p{L})","защитнаятруба")
            .replaceAll("(?<!\\p{L})поперечное\\s+сечение(?!\\p{L})","поперечноесечение");
        java.util.regex.Matcher tokens=java.util.regex.Pattern.compile("\\p{L}+|[0-9]+(?:[.,][0-9]+)?").matcher(normalized);
        while(tokens.find()){
            String word=tokens.group();
            if(word.length()<3&&!TERMS.containsKey(word)&&!word.matches("[0-9]+")
                &&!java.util.Arrays.asList("dn","pe","pp","od","id","pn","ps","sn","m","м","v","в").contains(word))continue;
            if(java.util.Arrays.asList("was","ist","sind","wie","der","die","das","den","dem","ein","eine","einer","und","oder","mit","von","für","über","mir","bitte","welche","welcher","welches","erkläre","что","это","как","для","или","мне","расскажи","объясни","такое","какой","какая","какие","пожалуйста").contains(word))continue;
            result.add(TERMS.getOrDefault(word,word));
        }
        return result;
    }
    static int relevance(String question,Entry entry){
        if(!valid(entry)||question==null||question.length()>1000)return 0;
        java.util.Set<String> query=words(question),title=words(entry.title),body=words(entry.excerpt);
        if(query.isEmpty()||query.size()>20)return 0;
        int score=0,matched=0;
        for(String word:query){
            if(title.contains(word)){score+=4;matched++;}
            else if(body.contains(word)){score++;matched++;}
        }
        return matched==query.size()?score:0;
    }
    /** Read-only local retrieval, limited to ten results. Never executes saved content. */
    List<Entry> search(String question){
        List<Entry> out=new ArrayList<>();
        java.util.Comparator<Entry> order=java.util.Comparator
            .comparingInt((Entry e)->relevance(question,e)).reversed()
            .thenComparing(java.util.Comparator.comparingLong((Entry e)->e.savedAt).reversed())
            .thenComparing(e->e.url);
        if(question==null||question.length()>1000||words(question).isEmpty())return out;
        try(Cursor c=getReadableDatabase().query("sources",new String[]{"url","title","excerpt","note","saved_at"},
            null,null,null,null,null)){
            while(c.moveToNext()){
                Entry e=new Entry(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4));
                if(relevance(question,e)==0)continue;
                out.add(e);out.sort(order);
                if(out.size()>10)out.remove(out.size()-1);
            }
        }
        return out;
    }
    boolean delete(String url){
        return getWritableDatabase().delete("sources","url=?",new String[]{url})>0;
    }
}
