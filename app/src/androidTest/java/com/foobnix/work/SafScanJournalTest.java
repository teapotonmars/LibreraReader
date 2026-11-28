package com.foobnix.work;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import androidx.test.platform.app.InstrumentationRegistry;
import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.SafOpfRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class SafScanJournalTest {
    private final Uri root = Uri.parse("content://fixture/tree/root/document/root");
    private final Uri child = DocumentsContract.buildDocumentUriUsingTree(root, "subfolder");
    private Context context;
    private File database;
    private SafScanJournal.Store store;
    private boolean addedExtension;

    @Before public void open() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        database = new File(context.getCacheDir(), "scan-journal-" + UUID.randomUUID());
        store = new SafScanJournal.Store(context, database);
        addedExtension = !ExtUtils.seachExts.contains(".epub");
        if (addedExtension) ExtUtils.seachExts.add(".epub");
    }

    @After public void close() {
        if (addedExtension) ExtUtils.seachExts.remove(".epub");
        store.close();
        android.database.sqlite.SQLiteDatabase.deleteDatabase(database);
    }

    private SafDocuments.Document file(String name) {
        return new SafDocuments.Document(name, DocumentsContract.buildDocumentUriUsingTree(root, name),
                false, null, 1234L);
    }

    @Test public void restartReplaysConfirmedBooksAndSidecarsAndOnlyQueriesPendingFolders() throws Exception {
        List<SafDocuments.Document> original = Arrays.asList(
                new SafDocuments.Document("folder", child, true, null, 7L), file("parent.epub"), file("metadata.opf"));
        SafScanJournal first = new SafScanJournal(store, "work-A", (uri, stop) -> {
            if (uri.equals(root)) return original;
            throw new IOException("Interrupted during child listing");
        });
        assertThrows(IOException.class, () -> SafDiscovery.collect(root, new ArrayList<>(), new HashMap<>(),
                () -> false, first));
        // Reopen from disk as a new worker process would.
        store.close();
        store = new SafScanJournal.Store(context, database);
        List<Uri> queried = new ArrayList<>();
        SafScanJournal resumed = new SafScanJournal(store, "work-A", (uri, stop) -> {
            queried.add(uri);
            return Collections.singletonList(file("child.epub"));
        });
        List<FileMeta> books = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> sidecars = new HashMap<>();
        SafDiscovery.collect(root, books, sidecars, () -> false, resumed);
        assertEquals(Collections.singletonList(child), queried);
        assertEquals(2, books.size());
        assertEquals("parent.epub", books.get(0).getTitle());
        assertEquals(Long.valueOf(1234), books.get(0).getDate());
        assertEquals(file("metadata.opf").uri, sidecars.get(books.get(0).getPath()).opfUri);
        resumed.finish();

        // A manual scan must observe removals even if both entries were saved by the previous job.
        List<Uri> newRequests = new ArrayList<>();
        SafScanJournal fresh = new SafScanJournal(store, "work-B", (uri, stop) -> {
            newRequests.add(uri);
            return Collections.emptyList();
        });
        books.clear();
        SafDiscovery.collect(root, books, new HashMap<>(), () -> false, fresh);
        assertTrue(books.isEmpty());
        assertEquals(Collections.singletonList(root), newRequests);
    }

    @Test public void interruptionRollsBackPartialDirectoryAndFinishedEmptyListingSurvives() throws Exception {
        SafScanJournal first = new SafScanJournal(store, "work-A", (uri, stop) ->
                Arrays.asList(file("first.epub"), file("second.epub")));
        AtomicInteger checks = new AtomicInteger();
        assertThrows(IOException.class, () -> first.list(root, () -> checks.incrementAndGet() == 4));
        AtomicInteger queries = new AtomicInteger();
        SafScanJournal resumed = new SafScanJournal(store, "work-A", (uri, stop) -> {
            queries.incrementAndGet();
            return Collections.emptyList();
        });
        assertTrue(resumed.list(root, () -> false).isEmpty());
        assertTrue(resumed.list(root, () -> false).isEmpty());
        assertEquals(1, queries.get());
    }

    @Test public void replacementFencesLateWriterAndLateCleanup() throws Exception {
        SafScanJournal old = new SafScanJournal(store, "old", (uri, stop) -> Collections.singletonList(file("old.epub")));
        old.list(root, () -> false);
        AtomicInteger queries = new AtomicInteger();
        SafScanJournal current = new SafScanJournal(store, "new", (uri, stop) -> {
            queries.incrementAndGet();
            return Collections.singletonList(file("new.epub"));
        });
        assertEquals("new.epub", current.list(root, () -> false).get(0).name);
        assertThrows(IOException.class, () -> old.list(child, () -> false));
        old.finish();
        assertEquals("new.epub", current.list(root, () -> false).get(0).name);
        assertEquals(1, queries.get());
    }
}
