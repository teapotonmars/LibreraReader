package com.foobnix.tts;

import android.speech.tts.TextToSpeech;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class SpeechPageTurnTest {
    private final SpeechPageTurn.Output output = mock(SpeechPageTurn.Output.class);

    @Test public void turnsOnceWhenTheSpokenRangeCrossesThePhysicalPageBoundary() {
        SpeechPageTurn page = new SpeechPageTurn(5);
        page.speak("crossing", TextToSpeech.QUEUE_ADD, "joined", 0, output);
        assertFalse(page.progress("joined", 1));
        assertFalse(page.progress("joined", 5));
        assertTrue(page.progress("joined", 8));
        assertFalse(page.progress("joined", Integer.MAX_VALUE));
    }

    @Test public void previousParagraphCannotTurnThePage() {
        SpeechPageTurn page = new SpeechPageTurn(4);
        page.speak("old.", TextToSpeech.QUEUE_ADD, "old", 0, output);
        page.speak("New page.", TextToSpeech.QUEUE_ADD, "new", 5, output);
        assertFalse(page.progress("old", Integer.MAX_VALUE));
        assertTrue(page.progress("new", 1));
    }

    @Test public void pauseMarkersCanSeparateSentencesEvenWithoutSpokenSilence() {
        SpeechPageTurn page = new SpeechPageTurn(5);
        page.speakWithoutPauses("The river ends.ttsPAUSEAnother starts.", TextToSpeech.QUEUE_FLUSH, "page", output);
        verify(output).speak("The river ends.", TextToSpeech.QUEUE_FLUSH, "Boundarypage", 0);
        verify(output).speak("Another starts.", TextToSpeech.QUEUE_ADD, "page", 15);
        assertTrue(page.progress("Boundarypage", Integer.MAX_VALUE));
    }

    @Test public void voiceWithoutRangesTurnsAfterTheCrossingSentence() {
        SpeechPageTurn page = new SpeechPageTurn(8);
        page.speak("Carried words end. More follows.", TextToSpeech.QUEUE_FLUSH, "page", 0, output);
        verify(output).speak("Carried words end.", TextToSpeech.QUEUE_FLUSH, "Boundarypage", 0);
        verify(output).speak(" More follows.", TextToSpeech.QUEUE_ADD, "page", 18);
        assertFalse(page.progress("Boundarypage", 1));
        assertTrue(page.progress("Boundarypage", Integer.MAX_VALUE));
        assertFalse(page.progress("page", Integer.MAX_VALUE));
    }
}
