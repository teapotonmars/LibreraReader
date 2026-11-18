package com.foobnix.tts;

import android.text.Spanned;
import androidx.test.platform.app.InstrumentationRegistry;
import com.foobnix.ext.CacheZipUtils;
import com.foobnix.pdf.info.model.BookCSS;
import org.ebookdroid.core.codec.CodecDocument;
import org.ebookdroid.droids.mupdf.codec.PdfContext;
import org.junit.Test;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class SelectionSpeechTest {
    private static String input(CharSequence speech) {
        Spanned marked = SpeechEmphasis.withoutPauses(speech);
        return marked == null ? speech.toString() : new EmphasizedUtterance(marked).xml;
    }

    @Test public void selectedWordsUseTheirOwnPageOccurrenceAndKeepTheTextGivenToTheVoice() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = instrumentation.getTargetContext();
        CacheZipUtils.init(context);
        File book = File.createTempFile("selection-", ".pdf", context.getCacheDir());
        String css = BookCSS.get().customCSS2;
        CodecDocument doc = null;
        try (InputStream data = instrumentation.getContext().getAssets().open("reader-fixtures/selection-emphasis.pdf")) {
            Files.write(book.toPath(), com.BaseExtractor.getEntryAsByte(data));
            BookCSS.get().customCSS2 = "";
            doc = new PdfContext().openDocumentInner(book.getPath(), "");
            assertEquals(2, doc.getPageCount(400, 600, 20));
            assertEquals("are", input(SpeechEmphasis.forSelection(doc, new int[]{0, 0, 0}, "are", "are")));
            assertEquals("<speak><emphasis level=\"moderate\">are</emphasis></speak>",
                    input(SpeechEmphasis.forSelection(doc, new int[]{0, 1, 0}, "are", "are")));
            String original = "They had [Glassblowers]?";
            String marked = "<emphasis level=\"moderate\">Glassblowers</emphasis>";
            assertEquals("<speak>They had [" + marked + "]?</speak>",
                    input(SpeechEmphasis.forSelection(doc, new int[]{0, 0, 0}, original, original)));
            assertEquals("<speak>They had " + marked + "?</speak>",
                    input(SpeechEmphasis.forSelection(doc, new int[]{0, 0, 0}, original, "They had Glassblowers?")));
            assertEquals("<speak>New " + marked + "?</speak>",
                    input(SpeechEmphasis.forSelection(doc, new int[]{0, 0, 0}, original, "New Glassblowers?")));
            assertEquals("<speak>" + marked + "? <emphasis level=\"strong\">Yes</emphasis></speak>",
                    input(SpeechEmphasis.forSelection(doc, new int[]{0, 0, 1}, "[Glassblowers]? Yes", "Glassblowers? Yes")));
            assertEquals("are", input(SpeechEmphasis.forSelection(doc, new int[]{0, -1, 0}, "are", "are")));
        } finally {
            if (doc != null) doc.recycle();
            BookCSS.get().customCSS2 = css;
            book.delete();
        }
    }
}
