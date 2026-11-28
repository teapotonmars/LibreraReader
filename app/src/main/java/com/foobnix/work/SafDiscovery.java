package com.foobnix.work;

import android.content.Context;
import android.net.Uri;
import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.SafDocumentIdentity;
import com.foobnix.pdf.info.SafOpfRegistry;
import com.foobnix.pdf.info.Tunables;
import com.foobnix.pdf.info.io.SearchCore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Bounded selected-folder traversal; any incomplete listing invalidates removals. */
final class SafDiscovery {
    private SafDiscovery() {}

    interface DirectoryListing {
        List<SafDocuments.Document> list(Uri folder, BooleanSupplier stopped)
                throws IOException, InterruptedException;
    }

    interface BatchListener {
        void discovered(List<FileMeta> books, Map<String, SafOpfRegistry.Entry> sidecars)
                throws IOException;
    }

    static void collect(Context context, Uri root, List<FileMeta> output,
                        BooleanSupplier stopped) throws IOException, InterruptedException {
        collect(context, root, output, new HashMap<>(), stopped);
    }

    static void collect(Context context, Uri root, List<FileMeta> output,
                        Map<String, SafOpfRegistry.Entry> sidecars, BooleanSupplier stopped)
            throws IOException, InterruptedException {
        collect(context, root, output, sidecars, stopped, (books, entries) -> {});
    }

    static void collect(Context context, Uri root, List<FileMeta> output,
                        Map<String, SafOpfRegistry.Entry> sidecars, BooleanSupplier stopped,
                        BatchListener listener) throws IOException, InterruptedException {
        collect(root, output, sidecars, stopped,
                (folder, cancelled) -> SafDocuments.list(context, folder, cancelled), listener);
    }

    static void collect(Uri root, List<FileMeta> output,
                        Map<String, SafOpfRegistry.Entry> sidecars,
                        BooleanSupplier stopped, DirectoryListing listing)
            throws IOException, InterruptedException {
        collect(root, output, sidecars, stopped, listing, (books, entries) -> {});
    }

    static void collect(Uri root, List<FileMeta> output,
                        Map<String, SafOpfRegistry.Entry> sidecars,
                        BooleanSupplier stopped, DirectoryListing listing, BatchListener listener)
            throws IOException, InterruptedException {
        // A failed listing protects this root from removals. Its healthy siblings can still publish books.
        AtomicReference<IOException> firstFailure = new AtomicReference<>();
        collectAvailable(root, output, sidecars, stopped, (folder, cancelled) -> {
            try {
                return listing.list(folder, cancelled);
            } catch (IOException | RuntimeException cause) {
                IOException failure = new IOException("Cannot list " + folder, cause);
                if (cancelled.getAsBoolean()) throw failure;
                firstFailure.compareAndSet(null, failure);
                return Collections.emptyList();
            }
        }, listener);
        if (firstFailure.get() != null) throw firstFailure.get();
    }

    private static void collectAvailable(Uri root, List<FileMeta> output,
                        Map<String, SafOpfRegistry.Entry> sidecars,
                        BooleanSupplier stopped, DirectoryListing listing, BatchListener listener)
            throws IOException, InterruptedException {
        int parallelism = Tunables.SAF_DISCOVERY_PARALLELISM;
        ExecutorService workers = Executors.newFixedThreadPool(parallelism);
        ExecutorCompletionService<List<SafDocuments.Document>> completed = new ExecutorCompletionService<>(workers);
        FolderQueue<Uri> queued = new FolderQueue<>();
        Set<Uri> visited = new HashSet<>();
        List<FileMeta> found = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> foundSidecars = new HashMap<>();
        visited.add(SafDocumentIdentity.canonical(root));
        try {
            if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
            submitFolder(completed, root, listing, stopped);
            int pending = 1;
            while (pending != 0) {
                if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                Future<List<SafDocuments.Document>> next = completed.poll(100, TimeUnit.MILLISECONDS);
                if (next == null) continue;
                pending--;
                List<SafDocuments.Document> children;
                try {
                    children = next.get();
                } catch (ExecutionException failed) {
                    Throwable cause = failed.getCause();
                    if (cause instanceof InterruptedException) throw (InterruptedException) cause;
                    if (cause instanceof IOException) throw (IOException) cause;
                    throw new IOException("Cannot list SAF folder", cause);
                }
                Map<String, SafOpfRegistry.Entry> batchSidecars = new HashMap<>();
                List<FileMeta> batch = new ArrayList<>();
                recordSidecars(children, batchSidecars);
                for (SafDocuments.Document child : children) {
                    if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                    if (child.directory) {
                        if (visited.add(SafDocumentIdentity.canonical(child.uri))) queued.add(child.uri, child.modified);
                    } else if (child.name != null
                            && SearchCore.endWith(child.name, ExtUtils.seachExts)) {
                        batch.add(child.book());
                    }
                }
                // Keep provider requests in flight while this thread publishes books to the library.
                while (pending < parallelism && !queued.isEmpty()) {
                    if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                    submitFolder(completed, queued.remove(), listing, stopped);
                    pending++;
                }
                if (!batch.isEmpty()) {
                    listener.discovered(batch, batchSidecars);
                    found.addAll(batch);
                    foundSidecars.putAll(batchSidecars);
                }
            }
        } finally {
            output.addAll(found);
            sidecars.putAll(foundSidecars);
            workers.shutdownNow();
        }
    }

    private static void submitFolder(ExecutorCompletionService<List<SafDocuments.Document>> completed, Uri folder,
                                     DirectoryListing listing, BooleanSupplier stopped) {
        completed.submit(() -> listing.list(folder,
                () -> stopped.getAsBoolean() || Thread.currentThread().isInterrupted()));
    }

    static void recordSidecars(List<SafDocuments.Document> children,
                               Map<String, SafOpfRegistry.Entry> sidecars) {
        Map<String, Uri> siblings = new HashMap<>();
        List<String> revisions = new ArrayList<>();
        for (SafDocuments.Document child : children) {
            if (child.directory || child.name == null) continue;
            String name = child.name.toLowerCase(Locale.US);
            if (ExtUtils.imageExts.stream().anyMatch(name::endsWith) || name.endsWith(".opf")) {
                siblings.put(name, child.uri);
                revisions.add(SidecarRevision.file(name, child.size, child.modified));
            }
        }
        String revision = SidecarRevision.combine(revisions);
        for (SafDocuments.Document child : children) {
            if (!child.directory && child.name != null
                    && SearchCore.endWith(child.name, ExtUtils.seachExts)) {
                String stem = ExtUtils.getFileNameWithoutExt(child.name).toLowerCase(Locale.US);
                Uri opf = siblings.get(stem + ".opf");
                if (opf == null) opf = siblings.get("metadata.opf");
                if (opf != null) sidecars.put(SafDocumentIdentity.canonical(child.uri).toString(),
                        new SafOpfRegistry.Entry(opf, siblings, revision));
            }
        }
    }
}
