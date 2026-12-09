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
    private static final int MAGIC_V1=0x4c524d31, MAGIC=0x4c524d32;
    static final int BLOCK_BYTES=64*1024;
    private final File directory;
    LocalReferenceChunks(File directory){this.directory=directory;}

    static byte[] digest(byte[] bytes){
        return sha256().digest(bytes);
    }
    private static MessageDigest sha256(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static byte[] header(int magic,long length,int count){
        return java.nio.ByteBuffer.allocate(16).putInt(magic).putLong(length).putInt(count).array();
    }
    private static byte[] encodedEntry(Entry entry){
        return java.nio.ByteBuffer.allocate(36).put(entry.hash).putInt(entry.length).array();
    }
    private static boolean chunked(int magic){return magic==MAGIC||magic==MAGIC_V1;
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
    private Entry persist(byte[] bytes,java.util.Set<String> verified) throws IOException {
        if(!directory.isDirectory()&&!directory.mkdirs()&&!directory.isDirectory())
            throw new IOException("Referenzordner fehlt");
        Entry entry=new Entry(digest(bytes),bytes.length);
        AtomicFile target=new AtomicFile(block(entry.hash));
        if(target.getBaseFile().exists()){
            // A source block already verified in the same locked store
            // transaction need not be opened and hashed a second time.
            if(verified!=null&&verified.contains(key(entry.hash)))return entry;
            try{if(Arrays.equals(readBlock(entry),bytes))return entry;}
            catch(IOException damaged){/* Recreate the immutable block from verified bytes. */}
        }
        FileOutputStream out=target.startWrite();
        try{out.write(bytes);out.getFD().sync();target.finishWrite(out);}
        catch(IOException|RuntimeException e){target.failWrite(out);throw e;}
        return entry;
    }
    Writer writer(){return new Writer();}
    final class Writer extends OutputStream {
        private final ByteArrayOutputStream pending=new ByteArrayOutputStream(BLOCK_BYTES);
        private final List<Entry> entries=new ArrayList<>();
        private long length;
        private boolean committed;
        private java.util.Set<String> verified;
        void reuseVerifiedFrom(SnapshotInput input){
            if(length!=0||pending.size()!=0)throw new IllegalStateException("Writer already started");
            verified=input.verification!=null&&input.verification.owner==LocalReferenceChunks.this
                    ?input.trackVerified():null;
        }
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
            Entry entry=persist(pending.toByteArray(),verified);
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
                MessageDigest checksum=sha256();
                byte[] head=header(MAGIC,length,entries.size());
                out.write(head);checksum.update(head);
                for(Entry entry:entries){byte[] encoded=encodedEntry(entry);out.write(encoded);checksum.update(encoded);}
                out.write(checksum.digest());
                out.flush();raw.getFD().sync();manifest.finishWrite(raw);committed=true;
            }catch(IOException|RuntimeException e){manifest.failWrite(raw);throw e;}
        }
        // Never publish an incomplete generation when a caller aborts.
        @Override public void close(){pending.reset();entries.clear();}
    }
    static final class SnapshotInput extends InputStream {
        final long size;
        private final InputStream source;
        private final Verification verification;
        SnapshotInput(long size,InputStream source){this(size,source,null);}
        SnapshotInput(long size,InputStream source,Verification verification){this.size=size;this.source=source;this.verification=verification;}
        private java.util.Set<String> trackVerified(){
            if(verification==null)return null;
            if(verification.keys==null)verification.keys=new java.util.HashSet<>();
            return verification.keys;
        }
        @Override public int read() throws IOException{return source.read();}
        @Override public int read(byte[] b,int off,int len) throws IOException{return source.read(b,off,len);}
        @Override public void close() throws IOException{source.close();}
    }
    private static final class Verification {
        final LocalReferenceChunks owner;
        java.util.Set<String> keys;
        Verification(LocalReferenceChunks owner){this.owner=owner;}
    }
    private static final class Manifest {
        final long length;
        final List<Entry> entries;
        final byte[] identity;
        Manifest(long length,List<Entry> entries,byte[] identity){this.length=length;this.entries=entries;this.identity=identity;}
    }
    private static Manifest parse(DataInputStream in,long bytes,int magic) throws IOException {
        long length=in.readLong();int count=in.readInt();
        long footer=magic==MAGIC?32:0;
        if(length<1||count<1||bytes!=16L+36L*count+footer)
            throw new IOException("Invalid reference manifest");
        MessageDigest checksum=sha256();
        checksum.update(header(magic,length,count));
        List<Entry> entries=new ArrayList<>();long sum=0;
        for(int i=0;i<count;i++){
            byte[] hash=new byte[32];in.readFully(hash);
            int size=in.readInt();
            if(size<1||size>BLOCK_BYTES||sum>length-size)throw new IOException("Invalid reference block length");
            Entry entry=new Entry(hash,size);
            entries.add(entry);sum+=size;checksum.update(encodedEntry(entry));
        }
        byte[] identity=null;
        if(magic==MAGIC){
            byte[] expected=new byte[32];in.readFully(expected);
            if(!MessageDigest.isEqual(expected,checksum.digest()))throw new IOException("Referenzmanifest beschädigt");
            identity=expected;
        }
        if(sum!=length||in.read()!=-1)throw new IOException("Incomplete reference manifest");
        return new Manifest(length,entries,identity);
    }
    // Never collect blocks using an unchecked manifest. Old manifests remain
    // readable but sweeping is deferred until both generations use checksums.
    private void retain(AtomicFile manifest,java.util.Set<String> live) throws IOException {
        File base=manifest.getBaseFile();
        if(!base.exists()&&!new File(base.getPath()+".bak").exists())return;
        try(FileInputStream raw=manifest.openRead();DataInputStream in=new DataInputStream(raw)){
            int magic=in.readInt();
            if(magic==MAGIC_V1)throw new IOException("Legacy manifest: cleanup deferred");
            if(magic!=MAGIC){
                if(magic>=0x4C524631&&magic<=0x4C52463A)return;
                throw new IOException("Unknown reference manifest");
            }
            Manifest parsed=parse(in,raw.getChannel().size(),magic);
            for(Entry entry:parsed.entries)live.add(key(entry.hash)+".block");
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
        // A small request-scoped LRU avoids repeated hashing when spatial
        // cells or metadata reads alternate between nearby physical blocks.
        static final int CACHE_BLOCKS=4;
        private final java.util.LinkedHashMap<Integer,byte[]> cache=
            new java.util.LinkedHashMap<>(CACHE_BLOCKS+1,0.75f,true);
        private final byte[] identity;
        RandomReader(long size,List<Entry> entries,byte[] identity){
            this.identity=identity;
            this.size=size;this.entries=entries;starts=new long[entries.size()+1];
            for(int i=0;i<entries.size();i++)starts[i+1]=starts[i]+entries.get(i).length;
        }
        byte[] read(long offset,int length) throws IOException {
            if(offset<0||length<0||offset>size-length)throw new EOFException("Invalid reference offset");
            byte[] result=new byte[length];
            readInto(offset,result,0,length);
            return result;
        }
        // Reuse a caller-owned buffer for small indexed metadata reads.
        // Every crossed block is still SHA-verified by readBlock.
        void readInto(long offset,byte[] result,int destination,int length) throws IOException {
            if(offset<0||length<0||offset>size-length)throw new EOFException("Invalid reference offset");
            if(destination<0||destination>result.length-length)throw new IndexOutOfBoundsException();
            int written=0;
            while(written<length){
                int index=Arrays.binarySearch(starts,offset);
                if(index<0)index=-index-2;
                if(index<0||index>=entries.size())throw new EOFException("Missing reference block");
                byte[] bytes=cache.get(index);
                if(bytes==null){
                    if(cache.size()>=CACHE_BLOCKS){
                        java.util.Iterator<Integer> oldest=cache.keySet().iterator();
                        oldest.next();oldest.remove();
                    }
                    bytes=readBlock(entries.get(index));
                    cache.put(index,bytes);
                }
                int within=(int)(offset-starts[index]);
                int count=Math.min(length-written,bytes.length-within);
                System.arraycopy(bytes,within,result,destination+written,count);
                offset+=count;written+=count;
            }
        }
        DataInputStream at(long offset,int length) throws IOException {
            return new DataInputStream(new ByteArrayInputStream(read(offset,length)));
        }
        byte[] identity(){return identity==null?null:identity.clone();}
        int cachedBlockCount(){return cache.size();}
        void clearCache(){cache.clear();}
    }
    RandomReader openRandom(AtomicFile manifest) throws IOException {
        try(FileInputStream raw=manifest.openRead();DataInputStream in=new DataInputStream(raw)){
            long bytes=raw.getChannel().size();
            int magic=in.readInt();
            if(!chunked(magic))return null;
            Manifest parsed=parse(in,bytes,magic);
            return new RandomReader(parsed.length,parsed.entries,parsed.identity);
        }
    }

    SnapshotInput open(AtomicFile manifest) throws IOException {
        FileInputStream raw=manifest.openRead();
        boolean transfer=false;
        try{
            long bytes=raw.getChannel().size();
            DataInputStream in=new DataInputStream(raw);
            int magic=in.readInt();
            if(!chunked(magic)){
                raw.getChannel().position(0);
                transfer=true;return new SnapshotInput(bytes,raw);
            }
            Manifest parsed=parse(in,bytes,magic);
            long length=parsed.length;
            List<Entry> entries=parsed.entries;
            Verification verification=new Verification(this);
            return new SnapshotInput(length,new InputStream(){
                int next;ByteArrayInputStream current;
                private boolean ready() throws IOException {
                    while(current==null||current.available()==0){
                        if(next==entries.size())return false;
                        Entry entry=entries.get(next++);
                        current=new ByteArrayInputStream(readBlock(entry));
                        if(verification.keys!=null)verification.keys.add(key(entry.hash));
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
            },verification);
        }finally{if(!transfer)raw.close();}
    }
}
