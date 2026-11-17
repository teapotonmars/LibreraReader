package com.foobnix.tts;

import android.speech.tts.TextToSpeech;

import com.foobnix.android.utils.TxtUtils;

/** Tags the speech segment that crosses the physical page boundary. */
final class SpeechPageTurn {
    interface Output {
        void speak(String text, int mode, String signal, int start);
    }

    private final int boundary;
    private String crossingSignal;
    private int offset;
    private boolean turned;

    SpeechPageTurn(int boundary) {
        this.boundary = boundary;
    }

    void speak(String text, int mode, String signal, int start, Output output) {
        speak(text, mode, signal, start, -1, output);
    }

    void speakWithoutPauses(String markedText, int mode, String signal, Output output) {
        StringBuilder spoken = new StringBuilder(markedText.length());
        int sentenceEnd = -1;
        for (String part : markedText.split(TxtUtils.TTS_PAUSE, -1)) {
            // Removing a pause marker can also remove the only separator between sentences.
            if (sentenceEnd < 0 && spoken.length() > boundary) sentenceEnd = spoken.length();
            spoken.append(part);
        }
        speak(spoken.toString(), mode, signal, 0, sentenceEnd, output);
    }

    private void speak(String text, int mode, String signal, int start, int sentenceEnd, Output output) {
        int end = text.length();
        String firstSignal = signal;
        synchronized (this) {
            if (crossingSignal == null && start + end > boundary) {
                offset = Math.max(0, boundary - start);
                if (offset > 0) {
                    end = sentenceEnd > 0 ? sentenceEnd : SpeechRequest.firstSentenceEnd(text, offset);
                }
                if (end < text.length()) firstSignal = "Boundary" + signal;
                crossingSignal = firstSignal;
            }
        }
        output.speak(text.substring(0, end), mode, firstSignal, start);
        if (end < text.length()) {
            output.speak(text.substring(end), TextToSpeech.QUEUE_ADD, signal, start + end);
        }
    }

    synchronized boolean progress(String signal, int end) {
        if (turned || crossingSignal == null || !crossingSignal.equals(signal) || end <= offset) return false;
        turned = true;
        return true;
    }
}
