package com.foobnix.work;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;

import com.foobnix.sys.TempHolder;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Retains the reader's native lane and one foreground-safe Java lane during library scans. */
final class ScanMetadataQueue<R> implements AutoCloseable {
    private final ExecutorService nativePool;
    private final ExecutorService javaPool;
    private final BlockingQueue<Future<R>> finished = new LinkedBlockingQueue<>();
    private final ExecutorCompletionService<R> nativeReads;
    private final ExecutorCompletionService<R> javaReads;
    private final BooleanSupplier stopped;
    private final int threads;
    private int pending;

    ScanMetadataQueue(Context context, BooleanSupplier stopped) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        threads = manager != null && manager.isLowRamDevice() ? 2
                : Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        this.stopped = stopped;
        nativePool = Executors.newSingleThreadExecutor(factory("scan-native", 0));
        javaPool = Executors.newFixedThreadPool(threads - 1, factory("scan-java", 1));
        nativeReads = new ExecutorCompletionService<>(nativePool, finished);
        javaReads = new ExecutorCompletionService<>(javaPool, finished);
    }

    private static ThreadFactory factory(String name, int first) {
        AtomicInteger index = new AtomicInteger(first);
        return work -> new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            work.run();
        }, name + "-" + index.getAndIncrement());
    }

    interface Receiver<R> {
        void accept(R value) throws IOException;
    }

    void submit(boolean nativeFormat, Callable<R> read, Receiver<R> receive) throws IOException {
        // A paused native queue must still let discovery reach books for the Java lane.
        while (pending >= 2 * threads && !TempHolder.isReaderOnScreen) poll(receive);
        checkRunning();
        (nativeFormat ? nativeReads : javaReads).submit(() -> {
            if (!Thread.currentThread().getName().equals("scan-java-1")) {
                while (TempHolder.isReaderOnScreen) {
                    checkRunning();
                    Thread.sleep(300);
                }
            }
            checkRunning();
            return read.call();
        });
        pending++;
    }

    void finish(Receiver<R> receive) throws IOException {
        while (pending > 0) poll(receive);
    }

    private void checkRunning() throws IOException {
        if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new IOException("Library scan stopped");
    }

    private void poll(Receiver<R> receive) throws IOException {
        checkRunning();
        try {
            Future<R> next = finished.poll(250, TimeUnit.MILLISECONDS);
            if (next != null) {
                pending--;
                receive.accept(next.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Library scan interrupted", e);
        } catch (ExecutionException e) {
            throw new IOException("Metadata task failed", e.getCause());
        }
    }

    @Override public void close() {
        nativePool.shutdownNow();
        javaPool.shutdownNow();
        try {
            nativePool.awaitTermination(5, TimeUnit.SECONDS);
            javaPool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
