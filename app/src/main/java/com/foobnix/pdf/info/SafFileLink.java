package com.foobnix.pdf.info;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.IOException;

/** A descriptor-backed local path whose basename remains the provider's display name. */
public final class SafFileLink implements AutoCloseable {
    public final File file;
    private final File directory;
    private final ParcelFileDescriptor descriptor;
    private final AutoCloseable lease;

    public SafFileLink(Context context, Uri uri, String displayName) throws Exception {
        this(context, SafDocumentIdentity.openDescriptor(context, uri), displayName);
    }

    SafFileLink(Context context, ParcelFileDescriptor opened, String displayName) throws Exception {
        descriptor = opened;
        File temporaryDirectory = null;
        File temporaryLink = null;
        AutoCloseable temporaryLease = null;
        try {
            BookCacheLeases.LeasedFile owned = BookCacheLeases.temporaryDirectoryWithLease(
                    context.getCacheDir(), "saf-book-");
            temporaryDirectory = owned.file;
            temporaryLease = owned;
            temporaryLink = new File(temporaryDirectory, new File(displayName).getName());
            String descriptorPath = "/proc/self/fd/" + descriptor.getFd();
            boolean seekable = seekableRegularFile(descriptor);
            if (seekable && canReopen(descriptorPath)) {
                Os.symlink(descriptorPath, temporaryLink.getAbsolutePath());
            } else {
                // Read through the provider's grant when a codec cannot open its own handle.
                if (seekable) Os.lseek(descriptor.getFileDescriptor(), 0, OsConstants.SEEK_SET);
                try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                        ParcelFileDescriptor.dup(descriptor.getFileDescriptor()));
                     FileOutputStream output = new FileOutputStream(temporaryLink)) {
                    byte[] buffer = new byte[64 * 1024];
                    long bytes = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw new IOException("SAF read cancelled");
                        bytes += count;
                        if (bytes > 512L * 1024 * 1024) throw new IOException("SAF metadata stream exceeds staging limit");
                        output.write(buffer, 0, count);
                    }
                }
            }
        } catch (Exception e) {
            if (temporaryLease != null) temporaryLease.close();
            if (temporaryDirectory != null) BookCacheLeases.evictTree(temporaryDirectory);
            descriptor.close();
            throw e;
        }
        directory = temporaryDirectory;
        file = temporaryLink;
        lease = temporaryLease;
    }

    static boolean seekableRegularFile(ParcelFileDescriptor descriptor) {
        try {
            if (!OsConstants.S_ISREG(Os.fstat(descriptor.getFileDescriptor()).st_mode)) return false;
            Os.lseek(descriptor.getFileDescriptor(), 0, OsConstants.SEEK_CUR);
            return true;
        } catch (Exception notSeekable) { return false; }
    }

    private static boolean canReopen(String path) {
        try (FileInputStream ignored = new FileInputStream(path)) {
            return true;
        } catch (IOException inaccessible) {
            return false;
        }
    }

    @Override public void close() throws IOException {
        try { descriptor.close(); }
        finally {
            try { lease.close(); BookCacheLeases.evictTree(directory); }
            catch (Exception failure) { throw new IOException("Cannot release SAF staging lease", failure); }
        }
    }
}
