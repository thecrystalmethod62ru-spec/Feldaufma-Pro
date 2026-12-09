package de.feldaufmass.pro;

import android.util.AtomicFile;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Immutable content-addressed blocks. Only the small generation manifest is
 * replaced atomically. Legacy single-file maps remain readable. */
final class LocalReferenceChunks {
    private static final int MAGIC=0x4c524d31;
    static final int BLOCK_BYTES=64*1024;
    private final File directory;
    LocalReferenceChunks(File directory){this.directory=directory;}

    static byte[] digest(byte[] bytes){
        try{return MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static String key(byte[] hash){
        char[] result=new char[hash.length*2];
        String hex="0123456789abcdef";
        for(int i=0;i<hash.length;i++){
            int b=hash[i]&255;result[i*2]=hex.charAt(b>>>4);result[i*2+1]=hex.charAt(b&15);
        }
        return new String(result);
    }
    private File block(byte[] hash){return new File(directory,key(hash)+".block");}
    private static final class Entry {
        final byte[] hash;final int length;
        Entry(byte[] hash,int length){this.hash=hash;this.length=length;}
    }
    private byte[] readBlock(Entry entry) throws IOException {
        byte[] bytes=new byte[entry.length];
        try(DataInputStream in=new DataInputStream(new AtomicFile(block(entry.hash)).openRead())){
            in.readFully(bytes);
            if(in.read()!=-1||!Arrays.equals(digest(bytes),entry.hash))throw new IOException("Referenzblock beschädigt");
        }
        return bytes;
    }
    private Entry persist(byte[] bytes) throws IOException {
        if(!directory.isDirectory()&&!directory.mkdirs()&&!directory.isDirectory())
            throw new IOException("Referenzordner fehlt");
        Entry entry=new Entry(digest(bytes),bytes.length);
        AtomicFile target=new AtomicFile(block(entry.hash));
        if(target.getBaseFile().exists()){
            try{if(Arrays.equals(readBlock(entry),bytes))return entry;}
            catch(IOException damaged){/* Recreate the immutable block from verified bytes. */}
        }
        FileOutputStream out=target.startWrite();
        try{out.write(bytes);target.finishWrite(out);}
        catch(IOException|RuntimeException e){target.failWrite(out);throw e;}
        return entry;
    }
    Writer writer(){return new Writer();}
    final class Writer extends OutputStream {
        private final ByteArrayOutputStream pending=new ByteArrayOutputStream(BLOCK_BYTES);
        private final List<Entry> entries=new ArrayList<>();
        private long length;
        private boolean committed;
        @Override public void write(int value) throws IOException {
            pending.write(value);if(pending.size()==BLOCK_BYTES)flush();
        }
        @Override public void write(byte[] bytes,int off,int len) throws IOException {
            if(off<0||len<0||off>bytes.length-len)throw new IndexOutOfBoundsException();
            while(len>0){
                int count=Math.min(len,BLOCK_BYTES-pending.size());
                pending.write(bytes,off,count);off+=count;len-=count;
                if(pending.size()==BLOCK_BYTES)flush();
            }
        }
        @Override public void flush() throws IOException {
            if(pending.size()==0)return;
            Entry entry=persist(pending.toByteArray());
            entries.add(entry);length+=entry.length;pending.reset();
        }
        // Every referenced block is durable before the manifest is published.
        void commit(AtomicFile manifest) throws IOException {
            if(committed)throw new IllegalStateException("Generation already committed");
            flush();
            if(entries.isEmpty())throw new IOException("Empty reference generation");
            FileOutputStream raw=manifest.startWrite();
            try{
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw));
                out.writeInt(MAGIC);out.writeLong(length);out.writeInt(entries.size());
                for(Entry entry:entries){out.write(entry.hash);out.writeInt(entry.length);}
                out.flush();manifest.finishWrite(raw);committed=true;
            }catch(IOException|RuntimeException e){manifest.failWrite(raw);throw e;}
        }
        // Never publish an incomplete generation when a caller aborts.
        @Override public void close(){pending.reset();entries.clear();}
    }
    static final class SnapshotInput extends InputStream {
        final long size;
        private final InputStream source;
        SnapshotInput(long size,InputStream source){this.size=size;this.source=source;}
        @Override public int read() throws IOException{return source.read();}
        @Override public int read(byte[] b,int off,int len) throws IOException{return source.read(b,off,len);}
        @Override public void close() throws IOException{source.close();}
    }
    // Do not remove anything if either retained manifest cannot be parsed.
    // The caller holds the store transaction lock for the entire sweep.
    private void retain(AtomicFile manifest,java.util.Set<String> live) throws IOException {
        File base=manifest.getBaseFile();
        if(!base.exists()&&!new File(base.getPath()+".bak").exists())return;
        try(FileInputStream raw=manifest.openRead();
            DataInputStream in=new DataInputStream(raw)){
            long bytes=raw.getChannel().size();
            if(in.readInt()!=MAGIC)return; // legacy inline map has no external blocks
            long length=in.readLong();int count=in.readInt();
            if(length<1||count<1||bytes!=16L+36L*count)throw new IOException("Invalid reference manifest");
            long sum=0;
            for(int i=0;i<count;i++){
                byte[] hash=new byte[32];in.readFully(hash);
                int size=in.readInt();
                if(size<1||size>BLOCK_BYTES||sum>length-size)throw new IOException("Invalid reference block length");
                live.add(key(hash)+".block");sum+=size;
            }
            if(sum!=length||in.read()!=-1)throw new IOException("Incomplete reference manifest");
        }
    }
    void prune(AtomicFile active,AtomicFile previous) throws IOException {
        java.util.Set<String> live=new java.util.HashSet<>();
        retain(active,live);retain(previous,live);
        File[] files=directory.listFiles();
        if(files==null)return;
        for(File entry:files){
            String name=entry.getName();
            if(!name.matches("[0-9a-f]{64}\\.block(\\.bak|\\.new)?"))continue;
            String base=name.substring(0,70);
            if(!live.contains(base))new AtomicFile(new File(directory,base)).delete();
        }
        directory.delete(); // only succeeds when no retained blocks remain
    }
    // Random access is restricted to immutable blocks and verifies the hash
    // of every block actually read. The caller binds it to a verified generation.
    final class RandomReader {
        final long size;
        private final List<Entry> entries;
        private final long[] starts;
        private int cached=-1;
        private byte[] bytes;
        RandomReader(long size,List<Entry> entries){
            this.size=size;this.entries=entries;starts=new long[entries.size()+1];
            for(int i=0;i<entries.size();i++)starts[i+1]=starts[i]+entries.get(i).length;
        }
        byte[] read(long offset,int length) throws IOException {
            if(offset<0||length<0||offset>size-length)throw new EOFException("Invalid reference offset");
            byte[] result=new byte[length];
            int written=0;
            while(written<length){
                int index=Arrays.binarySearch(starts,offset);
                if(index<0)index=-index-2;
                if(index<0||index>=entries.size())throw new EOFException("Missing reference block");
                if(cached!=index){bytes=readBlock(entries.get(index));cached=index;}
                int within=(int)(offset-starts[index]);
                int count=Math.min(length-written,bytes.length-within);
                System.arraycopy(bytes,within,result,written,count);
                offset+=count;written+=count;
            }
            return result;
        }
        DataInputStream at(long offset,int length) throws IOException {
            return new DataInputStream(new ByteArrayInputStream(read(offset,length)));
        }
        void clearCache(){cached=-1;bytes=null;}
    }
    RandomReader openRandom(AtomicFile manifest) throws IOException {
        try(FileInputStream raw=manifest.openRead();DataInputStream in=new DataInputStream(raw)){
            long bytes=raw.getChannel().size();
            if(in.readInt()!=MAGIC)return null;
            long length=in.readLong();int count=in.readInt();
            if(length<1||count<1||bytes!=16L+36L*count)throw new IOException("Invalid reference manifest");
            List<Entry> entries=new ArrayList<>();long sum=0;
            for(int i=0;i<count;i++){
                byte[] hash=new byte[32];in.readFully(hash);
                int n=in.readInt();
                if(n<1||n>BLOCK_BYTES||sum>length-n)throw new IOException("Invalid reference block length");
                entries.add(new Entry(hash,n));sum+=n;
            }
            if(sum!=length||in.read()!=-1)throw new IOException("Incomplete reference manifest");
            return new RandomReader(length,entries);
        }
    }

    SnapshotInput open(AtomicFile manifest) throws IOException {
        FileInputStream raw=manifest.openRead();
        boolean transfer=false;
        try{
            long bytes=raw.getChannel().size();
            DataInputStream in=new DataInputStream(raw);
            int magic=in.readInt();
            if(magic!=MAGIC){
                raw.getChannel().position(0);
                transfer=true;return new SnapshotInput(bytes,raw);
            }
            long length=in.readLong();int count=in.readInt();
            if(length<1||count<1||bytes!=16L+36L*count)throw new IOException("Invalid reference manifest");
            List<Entry> entries=new ArrayList<>();
            long sum=0;
            for(int i=0;i<count;i++){
                byte[] hash=new byte[32];in.readFully(hash);
                int size=in.readInt();
                if(size<1||size>BLOCK_BYTES||sum>length-size)throw new IOException("Invalid reference block length");
                entries.add(new Entry(hash,size));sum+=size;
            }
            if(sum!=length||in.read()!=-1)throw new IOException("Incomplete reference manifest");
            return new SnapshotInput(length,new InputStream(){
                int next;ByteArrayInputStream current;
                private boolean ready() throws IOException {
                    while(current==null||current.available()==0){
                        if(next==entries.size())return false;
                        current=new ByteArrayInputStream(readBlock(entries.get(next++)));
                    }
                    return true;
                }
                @Override public int read() throws IOException{return ready()?current.read():-1;}
                @Override public int read(byte[] b,int off,int len) throws IOException {
                    if(off<0||len<0||off>b.length-len)throw new IndexOutOfBoundsException();
                    if(len==0)return 0;
                    return ready()?current.read(b,off,len):-1;
                }
                @Override public void close(){current=null;next=entries.size();}
            });
        }finally{if(!transfer)raw.close();}
    }
}
