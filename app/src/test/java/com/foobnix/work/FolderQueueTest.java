package com.foobnix.work;

import org.junit.Test;
import static org.junit.Assert.*;

public class FolderQueueTest {
    @Test public void newlyDiscoveredFoldersCanOvertakeOlderPendingFolders() {
        FolderQueue<String> folders = new FolderQueue<>();
        folders.add("old", 10L);
        folders.add("new", 20L);
        assertEquals("new", folders.remove());
        folders.add("nested", 30L);
        assertEquals("nested", folders.remove());
        assertEquals("old", folders.remove());
        assertTrue(folders.isEmpty());
    }

    @Test public void tiedAndUndatedFoldersRetainListingOrder() {
        FolderQueue<String> folders = new FolderQueue<>();
        folders.add("unknown", null);
        folders.add("first", 1L);
        folders.add("zero", 0L);
        folders.add("second", 1L);
        assertEquals("first", folders.remove());
        assertEquals("second", folders.remove());
        assertEquals("unknown", folders.remove());
        assertEquals("zero", folders.remove());
    }
}
