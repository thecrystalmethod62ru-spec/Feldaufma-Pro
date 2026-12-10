package de.feldaufmass.pro;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectArchiveLimitsTest {
    @Test public void exactLimitIsAllowedAndOverrunRejected() throws Exception {
        long limit=MainActivity.PROJECT_ARCHIVE_BYTES;
        assertEquals(0, MainActivity.archiveRemaining(limit,limit));
        assertEquals(limit-10, MainActivity.archiveRemaining(limit,10));
        assertEquals(0, MainActivity.archiveRemaining(0,0));
        for(long bad:new long[]{-1,limit+1,Long.MAX_VALUE}){
            try { MainActivity.archiveRemaining(limit,bad); fail("Invalid size accepted"); }
            catch(IOException expected){}
        }
    }
    @Test public void manifestAndPhotosShareOneBudget() throws Exception {
        long remaining=MainActivity.archiveRemaining(10,4);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        remaining=MainActivity.archiveRemaining(remaining,
            MainActivity.copyRestoreBytes(new ByteArrayInputStream(new byte[6]),out,remaining));
        assertEquals(0,remaining);
        try {
            MainActivity.copyRestoreBytes(new ByteArrayInputStream(new byte[1]),out,remaining);
            fail("Overflow accepted");
        } catch(IOException expected){}
        assertEquals(6,out.size());
    }
    @Test public void entryLimitIncludesManifest() throws Exception {
        MainActivity.validateArchiveEntryCount(1);
        MainActivity.validateArchiveEntryCount(MainActivity.PROJECT_ARCHIVE_ENTRIES);
        for(int bad:new int[]{0,-1,MainActivity.PROJECT_ARCHIVE_ENTRIES+1}){
            try {MainActivity.validateArchiveEntryCount(bad);fail("Invalid entry count accepted");}
            catch(IOException expected){}
        }
    }
}
