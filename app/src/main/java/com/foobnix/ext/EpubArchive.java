package com.foobnix.ext;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import com.BaseExtractor;
import com.foobnix.sys.ArchiveEntry;
import com.foobnix.sys.ZipArchiveInputStream;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Only the selected entries (package XML or cover) need to be read from a seekable EPUB. */
abstract class EpubArchive implements Closeable {
    interface Source {
        EpubArchive open() throws IOException;
    }

    abstract String next() throws IOException;
    abstract InputStream contents() throws IOException;
    abstract long finishEntry() throws IOException;

    byte[] readEntry(String selected, Source source) throws IOException {
        // A pipe can only reach an earlier cover by asking its provider for a new stream.
        close();
        try (EpubArchive again = source.open()) {
            String name;
            while ((name = again.next()) != null) {
                if (selected.equals(name)) return BaseExtractor.getEntryAsByte(again.contents());
            }
        }
        throw new IOException("EPUB entry disappeared: " + selected);
    }

    static EpubArchive open(String path) {
        return new EpubArchive() {
            final ZipArchiveInputStream zip = new ZipArchiveInputStream(path);
            ArchiveEntry entry;

            @Override String next() {
                entry = zip.getNextEntry();
                return entry == null ? null : entry.getName();
            }
            @Override InputStream contents() { return zip; }
            @Override long finishEntry() { return entry.getSize(); }
            @Override public void close() throws IOException { zip.close(); }
        };
    }

    /** Takes ownership of the provider grant. Pipes can only be traversed in storage order. */
    static EpubArchive open(ParcelFileDescriptor descriptor) throws IOException {
        try {
            Os.lseek(descriptor.getFileDescriptor(), 0, OsConstants.SEEK_SET);
        } catch (ErrnoException e) {
            if (e.errno == OsConstants.ESPIPE) return stream(descriptor);
            descriptor.close();
            throw new IOException(e);
        }
        if (!NativeArchive.isAvailable()) return stream(descriptor);
        NativeArchive archive;
        try (ParcelFileDescriptor owned = descriptor) {
            archive = NativeArchive.open(owned);
        }
        if (archive == null) throw new IOException("Cannot open EPUB archive");
        return new EpubArchive() {
            int index = -1;

            @Override String next() {
                while (++index < archive.getNames().size()) {
                    String name = archive.getNames().get(index);
                    if (name != null) return name;
                }
                return null;
            }
            @Override InputStream contents() throws IOException {
                byte[] data = archive.read(index);
                if (data == null) throw new IOException("Cannot read EPUB entry " + archive.getNames().get(index));
                return new ByteArrayInputStream(data);
            }
            @Override byte[] readEntry(String selected, Source source) throws IOException {
                byte[] data = archive.read(archive.indexOf(selected));
                if (data == null) throw new IOException("Cannot read EPUB entry " + selected);
                return data;
            }
            @Override long finishEntry() { return archive.getSize(index); }
            @Override public void close() { archive.close(); }
        };
    }

    private static EpubArchive stream(ParcelFileDescriptor descriptor) {
        return new EpubArchive() {
            final ZipInputStream zip = new ZipInputStream(new BufferedInputStream(
                    new ParcelFileDescriptor.AutoCloseInputStream(descriptor)));
            ZipEntry entry;

            @Override String next() throws IOException {
                entry = zip.getNextEntry();
                return entry == null ? null : entry.getName();
            }
            @Override InputStream contents() { return zip; }
            @Override long finishEntry() throws IOException {
                // A streamed ZIP may store the uncompressed size after the entry body.
                zip.closeEntry();
                return entry.getSize();
            }
            @Override public void close() throws IOException { zip.close(); }
        };
    }
}
