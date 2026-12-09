package de.feldaufmass.pro;

import android.util.AtomicFile;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LocalReferenceChunksTest {
    private File root,blocks;
    private LocalReferenceChunks chunks;
    private AtomicFile manifest;
    @Before public void prepare() throws IOException {
        root=java.nio.file.Files.createTempDirectory(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir().toPath(),
                "reference-chunks").toFile();
        blocks=new File(root,"blocks");
        chunks=new LocalReferenceChunks(blocks);
        manifest=new AtomicFile(new File(root,"map.bin"));
    }
    @After public void cleanup(){delete(root);}
    private static void delete(File file){
        if(file==null)return;
        File[] children=file.listFiles();
        if(children!=null)for(File child:children)delete(child);
        file.delete();
    }
    private static byte[] bytes(String value){return value.getBytes(StandardCharsets.UTF_8);}
    private byte[] read(AtomicFile file) throws IOException {
        try(LocalReferenceChunks.SnapshotInput in=chunks.open(file)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[4096];int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            assertEquals(in.size,out.size());return out.toByteArray();
        }
    }
    private void save(AtomicFile file,String... pages) throws IOException {
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            for(String page:pages){writer.write(bytes(page));writer.flush();}
            writer.commit(file);
        }
    }
    @Test public void verifiedBlockReuseRetainsByteExactGenerations() throws Exception {
        byte[] source=new byte[LocalReferenceChunks.BLOCK_BYTES+37];
        new java.util.Random(43).nextBytes(source);
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.write(source);writer.commit(manifest);
        }
        AtomicFile next=new AtomicFile(new File(root,"next.bin"));
        try(LocalReferenceChunks.SnapshotInput input=chunks.open(manifest);
            LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.reuseVerifiedFrom(input);
            byte[] buffer=new byte[4096];int n;
            while((n=input.read(buffer))!=-1)writer.write(buffer,0,n);
            writer.commit(next);
        }
        assertEquals(2,blocks.list().length);
        assertArrayEquals(source,read(next));
        assertArrayEquals(source,read(manifest));
    }
    @Test public void verifiedReuseDoesNotBypassSourceCorruption() throws Exception {
        save(manifest,"first","second");
        File damaged=new File(blocks,LocalReferenceChunks.key(LocalReferenceChunks.digest(bytes("second")))+".block");
        try(RandomAccessFile out=new RandomAccessFile(damaged,"rw")){out.seek(0);out.writeByte(0);}
        AtomicFile next=new AtomicFile(new File(root,"next.bin"));
        try(LocalReferenceChunks.SnapshotInput input=chunks.open(manifest);
            LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.reuseVerifiedFrom(input);
            byte[] buffer=new byte[1024];int n;
            while((n=input.read(buffer))!=-1)writer.write(buffer,0,n);
            writer.commit(next);fail("Corrupt source was published");
        }catch(IOException expected){}
        assertFalse(next.getBaseFile().exists());
    }
    @Test public void unchangedPagesAreReusedAndPreviousManifestStillWorks() throws Exception {
        save(manifest,"first","second");
        assertEquals(2,blocks.list().length);
        AtomicFile previous=new AtomicFile(new File(root,"previous.bin"));
        try(FileInputStream in=manifest.openRead()){
            FileOutputStream out=previous.startWrite();
            byte[] b=new byte[256];int n;
            while((n=in.read(b))!=-1)out.write(b,0,n);
            previous.finishWrite(out);
        }
        save(manifest,"first","second","third");
        assertEquals(3,blocks.list().length);
        assertArrayEquals(bytes("firstsecondthird"),read(manifest));
        assertArrayEquals(bytes("firstsecond"),read(previous));
    }
    @Test public void pruneKeepsBothGenerationsAndRemovesOrphans() throws Exception {
        AtomicFile previous=new AtomicFile(new File(root,"previous.bin"));
        save(previous,"shared","previous-only");
        save(manifest,"shared","active-only");
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.write(bytes("aborted"));writer.flush();
        }
        assertEquals(4,blocks.list().length);
        chunks.prune(manifest,previous);
        assertEquals(3,blocks.list().length);
        assertArrayEquals(bytes("sharedactive-only"),read(manifest));
        assertArrayEquals(bytes("sharedprevious-only"),read(previous));
        previous.delete();manifest.delete();
        chunks.prune(manifest,previous);
        assertFalse(blocks.exists());
    }
    @Test public void pruneAbortsIfRetainedManifestIsDamaged() throws Exception {
        save(manifest,"active");
        AtomicFile previous=new AtomicFile(new File(root,"previous.bin"));
        save(previous,"previous");
        try(FileOutputStream out=new FileOutputStream(previous.getBaseFile(),true)){
            out.write(0);
        }
        try{chunks.prune(manifest,previous);fail("Expected damaged manifest");}
        catch(IOException expected){assertEquals(2,blocks.list().length);}
    }
    @Test public void sameLengthManifestDamageBlocksAllReadsAndGarbageCollection() throws Exception {
        AtomicFile previous=new AtomicFile(new File(root,"previous.bin"));
        save(previous,"previous");save(manifest,"active");
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.write(bytes("aborted"));writer.flush();
        }
        try(RandomAccessFile out=new RandomAccessFile(manifest.getBaseFile(),"rw")){
            out.seek(16);int original=out.read();out.seek(16);out.write(original^1);
        }
        try{read(manifest);fail("Corrupt manifest accepted");}catch(IOException expected){}
        try{chunks.openRandom(manifest);fail("Corrupt random-access index accepted");}catch(IOException expected){}
        try{chunks.prune(manifest,previous);fail("Unsafe pruning");}catch(IOException expected){}
        assertEquals(3,blocks.list().length);
        assertArrayEquals(bytes("previous"),read(previous));
    }
    @Test public void legacyChunkManifestReadableButNotUsedForPruning() throws Exception {
        byte[] payload=bytes("legacy-chunk");
        save(manifest,"legacy-chunk");
        try(RandomAccessFile raw=new RandomAccessFile(manifest.getBaseFile(),"rw")){
            raw.seek(0);raw.writeInt(0x4c524d31);raw.setLength(raw.length()-32);
        }
        assertArrayEquals(payload,read(manifest));
        assertArrayEquals(payload,chunks.openRandom(manifest).read(0,payload.length));
        AtomicFile previous=new AtomicFile(new File(root,"previous.bin"));
        save(previous,"previous");
        try{chunks.prune(manifest,previous);fail("Unchecked old manifest used for pruning");}catch(IOException expected){}
        assertEquals(2,blocks.list().length);
    }
    @Test public void interruptedManifestReplacementRetainsLastPublishedGeneration() throws Exception {
        save(manifest,"stable");
        FileOutputStream unfinished=manifest.startWrite();
        unfinished.write(bytes("incomplete"));unfinished.getFD().sync();
        // Simulate process death before finishWrite; do not call failWrite.
        unfinished.close();
        assertArrayEquals(bytes("stable"),read(manifest));
        save(manifest,"replacement");
        assertArrayEquals(bytes("replacement"),read(manifest));
    }

    @Test public void abortedGenerationLeavesPublishedMapUntouched() throws Exception {
        save(manifest,"stable");
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.write(bytes("unfinished"));writer.flush();
        }
        assertArrayEquals(bytes("stable"),read(manifest));
    }
    @Test public void legacySingleFileRemainsReadable() throws Exception {
        FileOutputStream out=manifest.startWrite();
        out.write(bytes("legacy-map"));manifest.finishWrite(out);
        assertArrayEquals(bytes("legacy-map"),read(manifest));
    }
    @Test public void largePayloadSplitsIntoBoundedBlocks() throws Exception {
        byte[] source=new byte[LocalReferenceChunks.BLOCK_BYTES*2+37];
        new java.util.Random(43).nextBytes(source);
        try(LocalReferenceChunks.Writer writer=chunks.writer()){
            writer.write(source);writer.commit(manifest);
        }
        assertEquals(3,blocks.list().length);
        assertArrayEquals(source,read(manifest));
    }
    @Test(expected=IOException.class) public void corruptedBlockCannotBeReadAsValid() throws Exception {
        save(manifest,"stable");
        File block=new File(blocks,LocalReferenceChunks.key(LocalReferenceChunks.digest(bytes("stable")))+".block");
        try(FileOutputStream out=new FileOutputStream(block)){out.write(bytes("broken"));}
        read(manifest);
    }
}
