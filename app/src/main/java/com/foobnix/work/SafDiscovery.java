package com.foobnix.work;

import android.content.Context;
import android.net.Uri;
import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.SafDocumentIdentity;
import com.foobnix.pdf.info.SafOpfRegistry;
import com.foobnix.pdf.info.io.SearchCore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Sequential selected-folder traversal; any incomplete listing invalidates removals. */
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
        ArrayDeque<Uri> queued = new ArrayDeque<>();
        Set<Uri> visited = new HashSet<>();
        List<FileMeta> found = new ArrayList<>();
        Map<String, SafOpfRegistry.Entry> foundSidecars = new HashMap<>();
        queued.add(root);
        visited.add(SafDocumentIdentity.canonical(root));
        while (!queued.isEmpty()) {
            if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
            List<SafDocuments.Document> children = listing.list(queued.remove(), stopped);
            Map<String, SafOpfRegistry.Entry> batchSidecars = new HashMap<>();
            List<FileMeta> batch = new ArrayList<>();
            recordSidecars(children, batchSidecars);
            for (SafDocuments.Document child : children) {
                if (stopped.getAsBoolean()) throw new IOException("SAF scan cancelled");
                if (child.directory) {
                    if (visited.add(SafDocumentIdentity.canonical(child.uri))) queued.add(child.uri);
                } else if (child.name != null
                        && SearchCore.endWith(child.name, ExtUtils.seachExts)) {
                    batch.add(child.book());
                }
            }
            if (!batch.isEmpty()) {
                listener.discovered(batch, batchSidecars);
                found.addAll(batch);
                foundSidecars.putAll(batchSidecars);
            }
        }
        output.addAll(found);
        sidecars.putAll(foundSidecars);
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
