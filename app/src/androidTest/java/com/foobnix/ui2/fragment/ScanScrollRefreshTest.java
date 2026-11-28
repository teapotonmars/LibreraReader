package com.foobnix.ui2.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.foobnix.ui2.BooksService;
import java.util.Collections;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScanScrollRefreshTest {
    private static final class Library extends SearchFragment2 {
        final LinkedBlockingQueue<Boolean> queries = new LinkedBlockingQueue<>();
        int scrollState = RecyclerView.SCROLL_STATE_DRAGGING;

        Library(Context context) {
            handler = new Handler(Looper.getMainLooper());
            recyclerView = new RecyclerView(context) {
                @Override public int getScrollState() { return scrollState; }
            };
        }

        @Override public View getView() { return recyclerView; }
        @Override public void populate() { queries.add(true); }

        void publishBatch() {
            broadcastReceiver.onReceive(recyclerView.getContext(),
                    new Intent(BooksService.INTENT_NAME)
                            .putExtra(Intent.EXTRA_TEXT, BooksService.RESULT_SEARCH_BATCH));
        }
    }

    @Test public void scanRefreshWaitsForScrollAndRechecksWhenQueryFinishes() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var holder = new java.util.concurrent.atomic.AtomicReference<Library>();
        instrumentation.runOnMainSync(() -> holder.set(new Library(instrumentation.getTargetContext())));
        Library library = holder.get();
        try {
            instrumentation.runOnMainSync(() -> {
                for (int i = 0; i < 10; i++) library.publishBatch();
            });
            assertNull(library.queries.poll(600, TimeUnit.MILLISECONDS));
            instrumentation.runOnMainSync(() -> library.scrollState = RecyclerView.SCROLL_STATE_IDLE);
            assertNotNull(library.queries.poll(3, TimeUnit.SECONDS));

            instrumentation.runOnMainSync(() -> {
                library.scrollState = RecyclerView.SCROLL_STATE_SETTLING;
                library.populateDataInUI(Collections.emptyList());
            });
            assertNull(library.queries.poll(600, TimeUnit.MILLISECONDS));
            instrumentation.runOnMainSync(() -> library.scrollState = RecyclerView.SCROLL_STATE_IDLE);
            assertNotNull(library.queries.poll(3, TimeUnit.SECONDS));
            assertNull(library.queries.poll(400, TimeUnit.MILLISECONDS));
        } finally {
            instrumentation.runOnMainSync(() -> library.handler.removeCallbacksAndMessages(null));
        }
    }
}
