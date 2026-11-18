package com.foobnix.tts;

import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.StyleSpan;

import org.junit.Test;

import static org.junit.Assert.*;

public class SpeechEmphasisTest {
    @Test public void correctionKeepsTheSentenceAndMarksOnlyTheSecondAre() {
        String plain = "Why are they even bigger now? Why are they even bigger now?";
        String html = "<p>Why are they even bigger now?</p><p>Why <i>a</i><i>r</i><i>e</i> they even bigger now?</p>";
        Spanned result = (Spanned) SpeechEmphasis.apply(html, plain);
        assertEquals(plain, result.toString());
        StyleSpan[] spans = result.getSpans(0, result.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(plain.lastIndexOf("are"), result.getSpanStart(spans[0]));
        assertEquals(Typeface.ITALIC, spans[0].getStyle());
        assertEquals("<speak>Why are they even bigger now? Why <emphasis level=\"moderate\">are</emphasis> they even bigger now?</speak>",
                new EmphasizedUtterance(result).xml);
    }

    @Test public void normalizationCanChangeWordsWithoutShiftingEmphasisToAnotherWord() {
        String html = "<p>Dr. Birch chose <i><b>this book</b></i> &amp; &lt;that&gt;.</p>";
        String plain = "Doctor Birch chosettsPAUSEthis book & <that>.";
        Spanned result = SpeechEmphasis.withoutPauses(SpeechEmphasis.apply(html, plain));
        assertEquals("Doctor Birch chosethis book & <that>.", result.toString());
        assertEquals("<speak>Doctor Birch chose<emphasis level=\"strong\">this book</emphasis> &amp; &lt;that&gt;.</speak>",
                new EmphasizedUtterance(result).xml);
    }

    @Test public void googleWordRangesAreLocalToEachTextNode() {
        String plain = "Why are they even bigger now?";
        Spanned styled = (Spanned) SpeechEmphasis.apply("Why <i>are</i> they even bigger now?", plain);
        EmphasizedUtterance markup = new EmphasizedUtterance(styled);
        int[][] ranges = {{0,3}, {0,3}, {1,5}, {6,10}, {11,17}, {18,21}};
        String[] words = {"Why","are","they","even","bigger","now"};
        for (int i = 0; i < ranges.length; i++) {
            int a = ranges[i][0], b = ranges[i][1];
            int base = markup.rangeBase(a,b);
            assertEquals(words[i], plain.substring(base + a, base + b));
        }
    }

    @Test public void queueSendsMarkupOnlyOnTheVerifiedVoiceAndPreservesBoundaryOwnership() {
        String plain = "Why are they even bigger now?";
        CharSequence styled = SpeechEmphasis.apply("Why <i>are</i> they even bigger now?", plain);
        class Recorder extends android.speech.tts.TextToSpeech {
            CharSequence input;
            String id;
            Recorder() { super(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                    .getTargetContext(), status -> {}); }
            @Override public int speak(CharSequence text, int mode, android.os.Bundle params, String utteranceId) {
                input = text;
                id = utteranceId;
                return SUCCESS;
            }
        }
        Recorder recorder = new Recorder();
        try {
            for (boolean google : new boolean[]{false, true}) {
                SpeechRequest request = new SpeechRequest(4, styled);
                request.googleEmphasis = google;
                assertTrue(SpeechQueue.enqueue(recorder, plain, false, 0, 0, request));
                String signal = request.signal(recorder.id);
                assertEquals(TTSEngine.UTTERANCE_ID_DONE, signal);
                if (google) {
                    assertEquals("<speak>Why <emphasis level=\"moderate\">are</emphasis> they even bigger now?</speak>",
                            recorder.input.toString());
                    assertEquals(0, request.rangeBase(signal, 0, 3));
                    int base = request.rangeBase(signal, 0, 3);
                    assertEquals(4, base);
                    assertEquals(Integer.valueOf(0), request.highlightOffset(signal, base, base + 3));
                } else {
                    assertTrue(recorder.input instanceof Spanned);
                    assertEquals(plain, recorder.input.toString());
                    assertEquals(1, ((Spanned) recorder.input).getSpans(4, 7, StyleSpan.class).length);
                }
            }
        } finally { recorder.shutdown(); }
    }

    @Test public void semanticMarkupAndCarriedTextKeepThePlainOffsets() {
        String html = "<p>Why <em>are</em> they <strong>bigger</strong> now?</p>";
        CharSequence first = SpeechEmphasis.fromHtml(html, true);
        CharSequence plain = SpeechEmphasis.fromHtml(html, false);
        assertEquals(first.toString(), plain);
        assertNull(SpeechEmphasis.withoutPauses(plain));
        Spanned styled = SpeechEmphasis.withoutPauses(first);
        assertNotNull(styled);
        int offset = styled.toString().indexOf("are");
        assertTrue(offset >= 0);
        Spanned carry = (Spanned) styled.subSequence(offset, styled.length());
        assertEquals(Typeface.ITALIC, carry.getSpans(0, 3, StyleSpan.class)[0].getStyle());
        assertTrue(new EmphasizedUtterance(carry).xml.contains("<emphasis level=\"strong\">bigger</emphasis>"));
    }
}
