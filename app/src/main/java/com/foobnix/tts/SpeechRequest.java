package com.foobnix.tts;

import com.foobnix.android.utils.TtsSentenceSplitter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Identifies one page's speech, including offsets in the text sent to the engine. */
final class SpeechRequest {
    private static final AtomicLong nextId = new AtomicLong();
    private final String prefix = "page-" + nextId.incrementAndGet() + ":";
    private static final class Utterance {
        final int boundary;
        final int length;

        Utterance(int boundary, int length) {
            this.boundary = boundary;
            this.length = length;
        }
    }

    private final Map<String, Utterance> utterances = new ConcurrentHashMap<>();
    final int pageBoundary;
    private volatile SpeechPageTurn pageTurn;

    SpeechPageTurn startPageTurn(int spokenBoundary) {
        pageTurn = new SpeechPageTurn(spokenBoundary);
        return pageTurn;
    }

    boolean turnOnProgress(String signal, int end) {
        SpeechPageTurn turn = pageTurn;
        return turn != null && turn.progress(signal, end);
    }

    final android.text.Spanned styledText;
    boolean googleEmphasis;
    private final Map<String, EmphasizedUtterance> markedUtterances = new ConcurrentHashMap<>();

    void registerMarkup(String signal, EmphasizedUtterance markup) {
        markedUtterances.put(signal, markup);
    }

    int rangeBase(String signal, int start, int end) {
        EmphasizedUtterance markup = markedUtterances.get(signal);
        return markup == null ? 0 : markup.rangeBase(start, end);
    }

    SpeechRequest(int pageBoundary) {
        this(pageBoundary, null);
    }

    SpeechRequest(int pageBoundary, CharSequence text) {
        this.pageBoundary = pageBoundary;
        styledText = SpeechEmphasis.withoutPauses(text);
    }

    String id(String signal) { return prefix + signal; }

    String signal(String id) {
        return id != null && id.startsWith(prefix) ? id.substring(prefix.length()) : null;
    }

    void register(String signal, int boundary, int length) {
        utterances.put(signal, new Utterance(boundary, length));
    }

    boolean reachesPage(String signal, int end) {
        Utterance utterance = utterances.get(signal);
        return utterance != null && Math.min(end, utterance.length) > utterance.boundary;
    }

    // Position relative to the new page in spoken characters, excluding pause markers.
    // A word joined across a page break belongs to the new page as soon as it is spoken.
    Integer highlightOffset(String signal, int start, int end) {
        Utterance utterance = utterances.get(signal);
        if (utterance == null || utterance.length == 0) return null;
        int offset = Math.min(start, utterance.length - 1) - utterance.boundary;
        return reachesPage(signal, end) ? Math.max(0, offset) : offset;
    }

    // Keep unsupported engines' fallback within the first sentence on the new page.
    static int firstSentenceEnd(String text, int boundary) {
        for (int i = boundary; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') {
                int end = i + 1;
                while (end < text.length() && ".!?".indexOf(text.charAt(end)) >= 0) end++;
                end = TtsSentenceSplitter.afterClosingQuotes(text, end);
                if (end == text.length() || Character.isWhitespace(text.charAt(end))) return end;
            }
        }
        return text.length();
    }
}
