package com.foobnix.work;

import static org.junit.Assert.*;

import android.net.Uri;
import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.SafOpfRegistry;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class SafDiscoveryConcurrencyTest {
    private final Uri root = Uri.parse("content://fixture/tree/root/document/root");
    private final Uri first = Uri.parse("content://fixture/tree/root/document/first");
    private final Uri second = Uri.parse("content://fixture/tree/root/document/second");

    private SafDocuments.Document folder(String name, Uri uri) {
        return new SafDocuments.Document(name, uri, true, null, null);
    }
    private SafDocuments.Document book(String name, Uri uri) {
        return new SafDocuments.Document(name, uri, false, 10L, 20L);
    }

    @Test public void offlineChildDoesNotHideBooksInHealthySiblings() {
        List<FileMeta> books = new ArrayList<>();
        boolean added = !ExtUtils.seachExts.contains(".epub");
        if (added) ExtUtils.seachExts.add(".epub");
        try {
            assertThrows(IOException.class, () -> SafDiscovery.collect(root, books, new HashMap<>(),
                    () -> false, (uri, stopped) -> {
                        if (uri.equals(root)) return Arrays.asList(folder("offline", first), folder("healthy", second));
                        if (uri.equals(first)) throw new IOException("offline");
                        return Collections.singletonList(book("Found.epub", Uri.withAppendedPath(uri, "found")));
                    }));
            assertEquals(1, books.size());
            assertEquals("Found.epub", books.get(0).getTitle());
        } finally {
            if (added) ExtUtils.seachExts.remove(".epub");
        }
    }

    @Test public void siblingFoldersListConcurrentlyAndPublishAllBooks() throws Exception {
        CountDownLatch bothStarted = new CountDownLatch(2);
        List<FileMeta> books = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> sidecars = new HashMap<>();
        boolean addedExtension = !ExtUtils.seachExts.contains(".epub");
        if (addedExtension) ExtUtils.seachExts.add(".epub");
        try {
            SafDiscovery.collect(root, books, sidecars, () -> false, (uri, stopped) -> {
                if (uri.equals(root)) return Arrays.asList(folder("first", first), folder("second", second));
                bothStarted.countDown();
                if (!bothStarted.await(2, TimeUnit.SECONDS))
                    throw new IOException("Folder listings did not overlap");
                return Collections.singletonList(book("book.epub", Uri.withAppendedPath(uri, "book")));
            });
            assertEquals(2, books.size());
        } finally {
            if (addedExtension) ExtUtils.seachExts.remove(".epub");
        }
    }

    @Test public void childListingStartsWhileParentBooksAreBeingPublished() throws Exception {
        CountDownLatch listed = new CountDownLatch(1);
        boolean added = !ExtUtils.seachExts.contains(".epub");
        if (added) ExtUtils.seachExts.add(".epub");
        try {
            SafDiscovery.collect(root, new ArrayList<>(), new HashMap<>(), () -> false, (uri, stopped) -> {
                if (root.equals(uri)) return Arrays.asList(folder("child", first),
                        book("Book.epub", Uri.parse("content://fixture/document/book")));
                listed.countDown();
                return Collections.emptyList();
            }, (books, sidecars) -> {
                try {
                    assertTrue("Folder discovery waited for database publication", listed.await(3, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
            });
        } finally {
            if (added) ExtUtils.seachExts.remove(".epub");
        }
    }

    @Test public void folderListingsOverlapWithinTheSharedLimit() throws Exception {
        int limit = com.foobnix.pdf.info.Tunables.SAF_DISCOVERY_PARALLELISM;
        List<SafDocuments.Document> folders = new ArrayList<>();
        for (int i = 0; i < 2 * limit; i++) {
            String name = "folder" + i;
            folders.add(folder(name, android.provider.DocumentsContract.buildDocumentUriUsingTree(root, name)));
        }
        CountDownLatch firstWave = new CountDownLatch(limit);
        java.util.concurrent.atomic.AtomicInteger active = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger listed = new java.util.concurrent.atomic.AtomicInteger();
        SafDiscovery.collect(root, new ArrayList<>(), new HashMap<>(), () -> false, (uri, stopped) -> {
            if (root.equals(uri)) return folders;
            int concurrent = active.incrementAndGet();
            try {
                firstWave.countDown();
                assertTrue(concurrent <= limit);
                assertTrue(firstWave.await(3, TimeUnit.SECONDS));
                listed.incrementAndGet();
                return Collections.emptyList();
            } finally {
                active.decrementAndGet();
            }
        });
        assertEquals(folders.size(), listed.get());
    }

    @Test public void newestFoldersTakeTheFirstAvailableWorkers() throws Exception {
        int workers = com.foobnix.pdf.info.Tunables.SAF_DISCOVERY_PARALLELISM;
        CountDownLatch newestStarted = new CountDownLatch(workers);
        List<SafDocuments.Document> folders = new ArrayList<>();
        folders.add(folder("undated", first));
        for (int i = 1; i <= workers; i++) {
            folders.add(new SafDocuments.Document("dated" + i, android.provider.DocumentsContract.buildDocumentUriUsingTree(root, "dated" + i),
                    true, null, (long) i));
        }
        SafDiscovery.collect(root, new ArrayList<>(), new HashMap<>(), () -> false, (uri, stopped) -> {
            if (uri.equals(root)) return folders;
            if (uri.equals(first)) {
                assertEquals(0L, newestStarted.getCount());
            } else {
                newestStarted.countDown();
                assertTrue(newestStarted.await(3, TimeUnit.SECONDS));
            }
            return Collections.emptyList();
        });
    }

    @Test public void failedListingRetainsConfirmedBooksAndCancellationRejectsUnconfirmedBooks() throws Exception {
        List<FileMeta> books = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> sidecars = new HashMap<>();
        boolean addedExtension = !ExtUtils.seachExts.contains(".epub");
        if (addedExtension) ExtUtils.seachExts.add(".epub");
        try {
            SafDiscovery.DirectoryListing failure = (uri, stopped) -> {
                if (uri.equals(root)) return Arrays.asList(
                        book("book.epub", Uri.withAppendedPath(root, "book")), folder("first", first));
                throw new IOException("Provider offline");
            };
            assertThrows(IOException.class,
                    () -> SafDiscovery.collect(root, books, sidecars, () -> false, failure));
            assertEquals(1, books.size());
            assertTrue(sidecars.isEmpty());
            books.clear();

            AtomicBoolean cancelled = new AtomicBoolean();
            assertThrows(IOException.class, () -> SafDiscovery.collect(root, books, sidecars,
                    cancelled::get, (uri, stopped) -> {
                        if (uri.equals(root)) return Collections.singletonList(folder("second", second));
                        cancelled.set(true);
                        return Collections.singletonList(book("book.epub", Uri.withAppendedPath(uri, "book")));
                    }));
            assertTrue(books.isEmpty());
            assertTrue(sidecars.isEmpty());
        } finally {
            if (addedExtension) ExtUtils.seachExts.remove(".epub");
        }
    }

    @Test public void confirmedBatchesCanRemainAfterLaterFolderFailure() throws Exception {
        List<FileMeta> completeOutput = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> sidecars = new HashMap<>();
        List<FileMeta> published = new ArrayList<>();
        boolean addedExtension = !ExtUtils.seachExts.contains(".epub");
        if (addedExtension) ExtUtils.seachExts.add(".epub");
        try {
            assertThrows(IOException.class, () -> SafDiscovery.collect(root, completeOutput,
                    sidecars, () -> false, (uri, stopped) -> {
                        if (uri.equals(root)) return Arrays.asList(
                                book("found.epub", Uri.withAppendedPath(root, "found")),
                                folder("first", first));
                        throw new IOException("Provider offline");
                    }, (batch, entries) -> published.addAll(batch)));
            assertEquals(1, published.size());
            assertEquals(published.size(), completeOutput.size());
            assertEquals(published.get(0).getPath(), completeOutput.get(0).getPath());
        } finally {
            if (addedExtension) ExtUtils.seachExts.remove(".epub");
        }
    }
    @Test public void sharedChildAndBackEdgeAreVisitedOnlyOnce() throws Exception {
        Uri shared = Uri.parse("content://fixture/tree/root/document/shared");
        java.util.concurrent.atomic.AtomicInteger sharedListings = new java.util.concurrent.atomic.AtomicInteger();
        List<FileMeta> books = new ArrayList<>();
        boolean added = !ExtUtils.seachExts.contains(".epub");
        if (added) ExtUtils.seachExts.add(".epub");
        try {
            SafDiscovery.collect(root, books, new HashMap<>(), () -> false, (uri, stopped) -> {
                if (uri.equals(root)) return Arrays.asList(folder("first", first), folder("second", second));
                if (uri.equals(first) || uri.equals(second)) return Collections.singletonList(folder("shared", shared));
                sharedListings.incrementAndGet();
                return Arrays.asList(folder("back", root), book("Book.epub", Uri.parse("content://fixture/document/book")));
            });
            assertEquals(1, sharedListings.get());
            assertEquals(1, books.size());
        } finally { if (added) ExtUtils.seachExts.remove(".epub"); }
    }
}
