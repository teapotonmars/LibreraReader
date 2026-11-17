package com.foobnix.work;

import androidx.test.platform.app.InstrumentationRegistry;

import com.foobnix.sys.TempHolder;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class ScanMetadataQueueTest {
    @Test public void javaBooksCanFinishWhileNativeBooksWaitForTheReader() throws Exception {
        boolean previous = TempHolder.isReaderOnScreen;
        CountDownLatch nativeRead = new CountDownLatch(1);
        CountDownLatch javaRead = new CountDownLatch(1);
        TempHolder.isReaderOnScreen = true;
        try (ScanMetadataQueue<Boolean> reads = new ScanMetadataQueue<>(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), () -> false)) {
            for (int n = 0; n < 10; n++) {
                reads.submit(true, () -> { nativeRead.countDown(); return true; }, ignored -> {});
            }
            reads.submit(false, () -> { javaRead.countDown(); return true; }, ignored -> {});
            assertTrue(javaRead.await(5, TimeUnit.SECONDS));
            assertEquals(1, nativeRead.getCount());
            TempHolder.isReaderOnScreen = false;
            reads.finish(ignored -> {});
            assertEquals(0, nativeRead.getCount());
        } finally {
            TempHolder.isReaderOnScreen = previous;
        }
    }
}
