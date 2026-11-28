package com.foobnix.sys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;

import androidx.core.content.FileProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import com.foobnix.model.AppProfile;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.PageUrl;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderPageTest {
    @Test public void secondProviderPageRendersTheSamePixelsAsTheLocalPage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppProfile.init(context);
        File file = File.createTempFile("color-pages-", ".pdf", context.getCacheDir());
        boolean old = AppState.get().isSafBookCovers;
        try {
            PdfDocument pdf = new PdfDocument();
            try (FileOutputStream output = new FileOutputStream(file)) {
                for (int n = 0; n < 2; n++) {
                    PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(100, 100, n + 1).create());
                    page.getCanvas().drawColor(n == 0 ? Color.RED : Color.BLUE);
                    pdf.finishPage(page);
                }
                pdf.writeTo(output);
            } finally {
                pdf.close();
            }
            AppState.get().isSafBookCovers = true;
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".provider", file);
            Bitmap local = render(context, file.getPath());
            Bitmap provided = render(context, uri.toString());
            assertTrue(local.sameAs(provided));
        } finally {
            ImageExtractor.clearCodeDocument();
            AppState.get().isSafBookCovers = old;
            file.delete();
        }
    }

    private static Bitmap render(Context context, String path) throws Exception {
        String request = PageUrl.build(path, 1, 100, 100).toString();
        try (InputStream image = ImageExtractor.getInstance(context).getStreamInner(request, null)) {
            assertTrue("Rendered book page", image instanceof InputStreamBitmap);
            Bitmap bitmap = ((InputStreamBitmap) image).getBitmap();
            assertNotNull(bitmap);
            return bitmap;
        }
    }
}
