package com.foobnix.ui2.fragment;

import static org.junit.Assert.*;
import java.util.Arrays;

import com.foobnix.dao2.FileMeta;
import com.foobnix.ui2.adapter.FileMetaAdapter;
import org.junit.Test;

public class UIFragmentPreloadTest {
    @Test public void onlyVisibleBookRowsBecomeCoverRequests() {
        FileMetaAdapter adapter = new FileMetaAdapter();
        FileMeta header = new FileMeta();
        header.setCusType(FileMetaAdapter.DISPALY_TYPE_LAYOUT_TITLE_BOOKS);
        FileMeta book = new FileMeta("content://fixture/book");
        adapter.getItemsList().addAll(Arrays.asList(header, book, new FileMeta()));
        assertTrue(UIFragment.coverPreloadItems(adapter, -1).isEmpty());
        assertTrue(UIFragment.coverPreloadItems(adapter, 0).isEmpty());
        assertTrue(UIFragment.coverPreloadItems(adapter, 1).isEmpty());
        book.setSafSidecarRevision("");
        assertSame(book, UIFragment.coverPreloadItems(adapter, 1).get(0));
        assertTrue(UIFragment.coverPreloadItems(adapter, 2).isEmpty());
        assertTrue(UIFragment.coverPreloadItems(adapter, 3).isEmpty());
    }
}
