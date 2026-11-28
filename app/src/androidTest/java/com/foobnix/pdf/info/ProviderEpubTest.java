package com.foobnix.pdf.info;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.foobnix.ext.CacheZipUtils.CacheDir;
import com.foobnix.ext.EpubExtractor;
import com.foobnix.ext.PageEstimate;
import com.foobnix.model.AppProfile;
import com.foobnix.model.AppState;
import com.foobnix.ui2.FileMetaCore;

import org.junit.Test;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

@SdkSuppress(minSdkVersion = 29)
public class ProviderEpubTest {
    @Test public void regularDescriptorReadsMetadataPagesAndCoverInPlace() throws Exception {
        checkBook(false);
    }

    @Test public void pipeReadsMetadataPagesAndCoverInPlace() throws Exception {
        checkBook(true);
    }

    private void checkBook(boolean pipe) throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context target = instrumentation.getTargetContext();
        AppProfile.init(target);
        File file = File.createTempFile("direct-provider-", ".epub", target.getCacheDir());
        boolean originalNames = AppState.get().isShowOnlyOriginalFileNames;
        try {
            byte[] book;
            try (var input = instrumentation.getContext().getAssets().open("reader-fixtures/book.epub")) {
                book = com.BaseExtractor.getEntryAsByte(input);
            }
            Files.write(file.toPath(), book);
            ContentProvider provider = new ContentProvider() {
                @Override public boolean onCreate() { return true; }
                @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
                    if (!pipe) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                    return openPipeHelper(uri, "application/epub+zip", null, book, (fd, u, mime, opts, bytes) -> {
                        try (var out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
                            out.write(bytes);
                        } catch (IOException ignored) {
                            // Cover extraction may finish before the producer writes the last entry.
                        }
                    });
                }
                @Override public String getType(Uri uri) { return "application/epub+zip"; }
                @Override public Cursor query(Uri u, String[] cols, String s, String[] args, String order) { return null; }
                @Override public int delete(Uri u, String s, String[] args) { throw new UnsupportedOperationException(); }
                @Override public int update(Uri u, ContentValues v, String s, String[] args) { throw new UnsupportedOperationException(); }
                @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
            };
            ProviderInfo info = new ProviderInfo();
            info.authority = "direct-epub.fixture";
            provider.attachInfo(target, info);
            ContentResolver resolver = ContentResolver.wrap(provider);
            Context context = new ContextWrapper(target) {
                @Override public ContentResolver getContentResolver() { return resolver; }
                @Override public File getCacheDir() { throw new AssertionError("EPUB extraction attempted to stage a file"); }
            };
            Uri uri = Uri.parse("content://direct-epub.fixture/book");
            String displayName = "Wrong title - Wrong author.epub";
            AppState.get().isShowOnlyOriginalFileNames = false;
            var meta = FileMetaCore.get().readProviderMetadata(context, uri, displayName, CacheDir.ZipApp);
            assertEquals("Disposable fixture", meta.getTitle());
            assertEquals("Test Author", meta.getAuthor());
            assertEquals(displayName, meta.getUnzipPath());
            assertTrue(meta.getPagesCount() > 0);
            assertEquals(PageEstimate.of(file.getPath(), meta.getLang(), meta.getTitle()), meta.getPagesCount());
            byte[] cover = EpubExtractor.get().getBookCover(file.getPath());
            assertTrue(cover.length > 0);
            assertArrayEquals(cover, EpubExtractor.get().readDocumentCover(context, uri));
            AppState.get().isShowOnlyOriginalFileNames = true;
            var named = FileMetaCore.get().readProviderMetadata(context, uri, displayName, CacheDir.ZipService);
            assertEquals(displayName, named.getTitle());
            assertEquals(meta.getPagesCount(), named.getPagesCount());
        } finally {
            AppState.get().isShowOnlyOriginalFileNames = originalNames;
            file.delete();
        }
    }
}
