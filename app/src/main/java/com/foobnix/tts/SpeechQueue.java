package com.foobnix.tts;

import android.speech.tts.TextToSpeech;
import android.text.Spanned;
import android.text.style.StyleSpan;
import com.foobnix.android.utils.TxtUtils;
import java.util.HashMap;

/** Submits a page without depending on mutable reader or application settings. */
final class SpeechQueue {
    static boolean enqueue(TextToSpeech tts, String text, boolean continuing, int pause,
                           int startParagraph, SpeechRequest request) {
        try {
            int pageBoundary = spokenLength(text.substring(0, request.pageBoundary));
            SpeechPageTurn turn = request.startPageTurn(pageBoundary);
            SpeechPageTurn.Output output = (chunk, mode, signal, start) ->
                    submit(tts, chunk, mode, request, signal, pageBoundary - start, start);
            if (pause > 0 && text.contains(TxtUtils.TTS_PAUSE)) {
                if (!continuing) silence(tts, 0, TextToSpeech.QUEUE_FLUSH, request, "Temp");
                String[] parts = text.split(TxtUtils.TTS_PAUSE);
                int offset = 0;
                for (int i = 0; i < parts.length; i++) {
                    int partOffset = offset;
                    offset += parts[i].length();
                    if (i < startParagraph) continue;
                    String part = parts[i].trim();
                    if (part.isEmpty() || part.contains(TxtUtils.TTS_SKIP)
                            || (part.length() == 1 && !Character.isLetterOrDigit(part.charAt(0)))) continue;
                    if (part.contains(TxtUtils.TTS_STOP)) {
                        silence(tts, pause, TextToSpeech.QUEUE_ADD, request, TTSEngine.STOP_SIGNAL);
                    }
                    // The single completion below also handles explicit next-page commands.
                    if (part.contains(TxtUtils.TTS_NEXT)) break;
                    int start = partOffset + parts[i].indexOf(part);
                    turn.speak(part, TextToSpeech.QUEUE_ADD, TTSEngine.FINISHED_SIGNAL + i, start, output);
                    silence(tts, pause, TextToSpeech.QUEUE_ADD, request, "Temp");
                }
                silence(tts, 0, TextToSpeech.QUEUE_ADD, request, TTSEngine.UTTERANCE_ID_DONE);
            } else {
                turn.speakWithoutPauses(text, continuing ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH,
                        TTSEngine.UTTERANCE_ID_DONE, output);
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static int spokenLength(String text) {
        return text.replace(TxtUtils.TTS_PAUSE, "").length();
    }

    private static void submit(TextToSpeech tts, String text, int mode, SpeechRequest request,
                               String signal, int boundary, int start) {
        request.register(signal, boundary, text.length());
        if (request.styledText != null && request.styledText.getSpans(start, start + text.length(),
                StyleSpan.class).length > 0) {
            Spanned phrase = (Spanned) request.styledText.subSequence(start, start + text.length());
            CharSequence input = phrase;
            if (request.googleEmphasis) {
                EmphasizedUtterance markup = new EmphasizedUtterance(phrase);
                if (markup.xml.length() <= TextToSpeech.getMaxSpeechInputLength()) {
                    input = markup.xml;
                    request.registerMarkup(signal, markup);
                }
            }
            check(tts.speak(input, mode, null, request.id(signal)));
        } else {
            check(tts.speak(text, mode, params(request, signal)));
        }
    }

    private static void silence(TextToSpeech tts, long duration, int mode,
                                SpeechRequest request, String signal) {
        check(tts.playSilence(duration, mode, params(request, signal)));
    }

    private static HashMap<String, String> params(SpeechRequest request, String signal) {
        HashMap<String, String> params = new HashMap<>();
        params.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, request.id(signal));
        return params;
    }

    private static void check(int result) {
        if (result == TextToSpeech.ERROR) throw new IllegalStateException("TTS rejected speech request");
    }
}
