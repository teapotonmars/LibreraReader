package com.foobnix.tts;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.recyclerview.widget.DiffUtil;
import com.foobnix.android.utils.TxtUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Carry emphasis from the renderer to words that survive the reader's pronunciation rules. */
final class SpeechEmphasis {
    private static final Pattern MARKUP = Pattern.compile("<[^>]*>|&(?:amp|lt|gt|quot|nbsp);");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+(?:['’][\\p{L}\\p{M}\\p{N}]+)*");

    private static final String PAUSE_SPACES = TxtUtils.TTS_PAUSE.replaceAll(".", " ");

    static CharSequence fromHtml(String html) {
        String markup = html.replace("<em>", "<i>").replace("</em>", "</i>")
                .replace("<strong>", "<b>").replace("</strong>", "</b>");
        String clean = TxtUtils.replaceHTMLforTTS(markup, com.foobnix.model.AppState.get().ttsPauseAfterParagraph
                && com.foobnix.pdf.info.ExtUtils.isTextFomat(com.foobnix.model.AppSP.get().lastBookPath));
        // If a pronunciation rule throws, TxtUtils returns the source HTML.
        if (clean == markup && (markup.contains("<i>") || markup.contains("<b>"))) {
            clean = markup.replace("<i>", "").replace("</i>", "").replace("<b>", "").replace("</b>", "");
        }
        return apply(markup, clean);
    }

    static CharSequence apply(String html, String spoken) {
        if (!html.contains("<i>") && !html.contains("<b>")) return spoken;
        StringBuilder source = new StringBuilder();
        int[] styles = new int[html.length()];
        int italic = 0, bold = 0, last = 0;
        Matcher tag = MARKUP.matcher(html);
        while (tag.find()) {
            int offset = source.length();
            source.append(html, last, tag.start());
            java.util.Arrays.fill(styles, offset, source.length(),
                    (italic > 0 ? Typeface.ITALIC : 0) | (bold > 0 ? Typeface.BOLD : 0));
            switch (tag.group()) {
                case "<i>": italic++; break;
                case "</i>": italic = Math.max(0, italic - 1); break;
                case "<b>": bold++; break;
                case "</b>": bold = Math.max(0, bold - 1); break;
                default: source.append(' '); break;
            }
            last = tag.end();
        }
        int offset = source.length();
        source.append(html, last, html.length());
        java.util.Arrays.fill(styles, offset, source.length(),
                (italic > 0 ? Typeface.ITALIC : 0) | (bold > 0 ? Typeface.BOLD : 0));
        List<Word> before = words(source);
        // Mask the pause marker without changing offsets in the normalized page.
        List<Word> after = words(spoken.replace(TxtUtils.TTS_PAUSE, PAUSE_SPACES));
        DiffUtil.DiffResult alignment = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            public int getOldListSize() { return before.size(); }
            public int getNewListSize() { return after.size(); }
            public boolean areItemsTheSame(int a, int b) {
                return before.get(a).value.equalsIgnoreCase(after.get(b).value);
            }
            public boolean areContentsTheSame(int a, int b) { return true; }
        }, false);
        SpannableString marked = new SpannableString(spoken);
        int from = 0, to = 0, style = 0;
        for (int i = 0; i < after.size(); i++) {
            Word word = after.get(i);
            int original = alignment.convertNewPositionToOld(i);
            int next = 0;
            if (original >= 0) {
                Word old = before.get(original);
                next = styles[old.start];
                for (int j = old.start + 1; j < old.end && next != 0; j++) next &= styles[j];
            }
            if (next == style && next != 0 && spoken.substring(to, word.start).trim().isEmpty()) {
                to = word.end;
                continue;
            }
            if (style != 0) mark(marked, from, to, style);
            from = word.start;
            to = word.end;
            style = next;
        }
        if (style != 0) mark(marked, from, to, style);
        return marked;
    }

    private static void mark(SpannableString text, int from, int to, int style) {
        text.setSpan(new StyleSpan(style), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static class Word {
        final String value;
        final int start, end;
        Word(Matcher m) { value = m.group(); start = m.start(); end = m.end(); }
    }

    private static List<Word> words(CharSequence text) {
        List<Word> words = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) words.add(new Word(m));
        return words;
    }

    /** Engine offsets already exclude pause markers, including when a paragraph was skipped. */
    static Spanned withoutPauses(CharSequence input) {
        if (!(input instanceof Spanned)) return null;
        Spanned spans = (Spanned) input;
        if (spans.getSpans(0, spans.length(), StyleSpan.class).length == 0) return null;
        String s = input.toString();
        SpannableStringBuilder result = new SpannableStringBuilder(input);
        for (int i = s.lastIndexOf(TxtUtils.TTS_PAUSE); i >= 0; i = s.lastIndexOf(TxtUtils.TTS_PAUSE, i - 1)) {
            result.delete(i, i + TxtUtils.TTS_PAUSE.length());
        }
        return result;
    }
}
