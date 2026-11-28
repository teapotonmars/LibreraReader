package com.foobnix.work;

import android.content.Context;
import android.net.Uri;

import androidx.core.content.FileProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppProfile;
import com.foobnix.ui2.FileMetaCore;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class ProviderComicTest {
    @Test public void scanReadsPageCountAndTitleFromTheProviderDocument() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppProfile.init(context);
        File file = File.createTempFile("scan-comic-", ".cbz", context.getCacheDir());
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
                for (String name : new String[]{"1.png", "2.png", "ComicInfo.xml"}) {
                    zip.putNextEntry(new ZipEntry(name));
                    if (name.endsWith(".xml")) {
                        zip.write("<ComicInfo><Title>Embedded title</Title></ComicInfo>"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } else {
                        zip.write(1);
                    }
                    zip.closeEntry();
                }
            }
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".provider", file);
            assertNotNull(FileMetaCore.get().readProviderComic(context, uri, file.getName()));
            FileMeta row = new FileMeta(uri.toString());
            row.setPathTxt(file.getName());
            SearchAllBooksWorker worker = new SearchAllBooksWorker(context, RootIsolationTest.parameters());
            var meta = worker.readSafMetadataForScan(row);
            assertEquals("Embedded title", meta.getTitle());
            assertEquals(2, meta.getPagesCount());
            assertEquals(file.getName(), meta.getUnzipPath());
        } finally {
            file.delete();
        }
    }
}
