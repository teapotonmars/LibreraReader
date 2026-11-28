package com.foobnix.work;

import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.io.SearchCore;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Local listing that distinguishes a complete empty folder from an unreadable one. */
final class LocalDiscovery {
    private LocalDiscovery() {}

    static void collect(File root, List<String> extensions, List<FileMeta> output,
                        BooleanSupplier stopped) throws IOException {
        collect(root, extensions, output, stopped, File::listFiles);
    }

    static void collect(File root, List<String> extensions, List<FileMeta> output,
                        BooleanSupplier stopped, Function<File, File[]> list) throws IOException {
        Set<String> incomplete = new HashSet<>();
        collectPartial(root, extensions, output, stopped, list, incomplete);
        if (!incomplete.isEmpty()) throw new IOException("Cannot list local folder: " + incomplete.iterator().next());
    }

    /** Only unreadable prefixes lose absence evidence; readable siblings still reconcile. */
    static void collectPartial(File root, List<String> extensions, List<FileMeta> output,
                               BooleanSupplier stopped, Function<File, File[]> list,
                               Set<String> incomplete) throws IOException {
        collectPartial(root, extensions, output, stopped, list, incomplete, books -> {});
    }

    interface BatchListener {
        void discovered(List<FileMeta> books) throws IOException;
    }

    static void collectPartial(File root, List<String> extensions, List<FileMeta> output,
                               BooleanSupplier stopped, Function<File, File[]> list,
                               Set<String> incomplete, BatchListener listener) throws IOException {
        boolean alreadyIncomplete = incomplete.contains(root.getPath());
        incomplete.add(root.getPath());
        if (!root.isDirectory()) throw new IOException("Scan root unavailable: " + root);
        if ("/".equals(root.getPath())) throw new IOException("Root directory scan is disabled");

        FolderQueue<File> queued = new FolderQueue<>();
        queued.add(root, null);
        boolean skippedAndroidData = false;
        while (!queued.isEmpty()) {
            if (stopped.getAsBoolean()) throw new IOException("Local scan cancelled");
            File folder = queued.remove();
            int firstBook = output.size();
            try {
                File[] children = list.apply(folder);
                if (children == null) throw new IOException("Cannot list local folder: " + folder);
                for (File child : children) {
                    if (stopped.getAsBoolean()) throw new IOException("Local scan cancelled");
                    if (child.isHidden()) continue;
                    if (child.isDirectory()) {
                        if (isSymbolicLink(child) && pointsToAncestor(child)) continue;
                        if (AppState.get().isSkipFolderWithNOMEDIA
                                && new File(child, SearchCore.NOMEDIA).isFile()) continue;
                        if (!skippedAndroidData && child.getPath().endsWith("/Android/data")) {
                            skippedAndroidData = true;
                            continue;
                        }
                        queued.add(child, child.lastModified());
                    } else if (child.isFile()) {
                        if (child.length() > 0 && SearchCore.endWith(child.getName(), extensions)) {
                            FileMeta book = new FileMeta(child.getPath());
                            book.setTitle(child.getName());
                            output.add(book);
                        }
                    } else if (!isSymbolicLink(child)) {
                        // A path returned by the parent but no longer readable is not an absence proof.
                        incomplete.add(child.getPath());
                    }
                }
            } catch (IOException | RuntimeException unavailable) {
                if (folder.equals(root) || stopped.getAsBoolean()) throw unavailable;
                incomplete.add(folder.getPath());
            }
            if (output.size() > firstBook) listener.discovered(output.subList(firstBook, output.size()));
        }
        if (!alreadyIncomplete) incomplete.remove(root.getPath());
    }

    private static boolean pointsToAncestor(File link) throws IOException {
        File target = link.getCanonicalFile();
        for (File parent = link.getParentFile(); parent != null; parent = parent.getParentFile()) {
            if (target.equals(parent.getCanonicalFile())) return true;
        }
        return false;
    }

    private static boolean isSymbolicLink(File file) {
        try {
            return android.system.OsConstants.S_ISLNK(android.system.Os.lstat(file.getPath()).st_mode);
        } catch (android.system.ErrnoException unavailable) { return false; }
    }

}
