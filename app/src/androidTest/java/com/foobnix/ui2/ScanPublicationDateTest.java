package com.foobnix.ui2;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.foobnix.dao2.FileMeta;
import com.foobnix.ext.EbookMeta;
import com.foobnix.model.AppProfile;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScanPublicationDateTest {
    private Context context;
    private String previousDatabase;
    private String database;

    @Before public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppProfile.init(context);
        previousDatabase = AppDB.get().currentDB;
        database = "publication-date-" + UUID.randomUUID();
        AppDB.get().open(context, database);
    }

    @After public void tearDown() {
        AppDB.get().open(context, previousDatabase);
        context.deleteDatabase(database);
    }

    @Test public void scannedDatesReplaceMissingAndStaleValuesAndSortChronologically() {
        FileMeta older = book("A older", 2024, "2021");
        FileMeta early = book("B early", 2025, null);
        FileMeta later = book("Z later", 2025, null);
        AppDB.get().saveAll(Arrays.asList(older, early, later));

        publish(older, "2024-12-31T00:00:00+00:00", true);
        publish(early, "2025-01-01", true);
        publish(later, "2025-03-15", true);

        assertEquals("2024-12-31", AppDB.get().load(older.getPath()).getPubDate());
        FileMeta result = AppDB.get().load(later.getPath());
        assertEquals("2025-03-15", result.getPubDate());
        assertEquals(Integer.valueOf(2025), result.getYear());
        assertEquals(Boolean.TRUE, result.getIsStar());
        assertEquals(Boolean.TRUE, result.getIsRecent());
        assertEquals(Long.valueOf(1234), result.getIsRecentTime());
        assertEquals(0.75f, result.getIsRecentProgress(), 0);
        assertEquals(Arrays.asList(later.getPath(), early.getPath(), older.getPath()),
                AppDB.get().searchBy("", AppDB.SORT_BY.PUBLICATION_YEAR, false).stream()
                        .map(FileMeta::getPath).collect(Collectors.toList()));
        assertEquals(Arrays.asList(older.getPath(), early.getPath(), later.getPath()),
                AppDB.get().searchBy("", AppDB.SORT_BY.PUBLICATION_YEAR, true).stream()
                        .map(FileMeta::getPath).collect(Collectors.toList()));
    }

    @Test public void successfulExtractionWithoutDateClearsBothDateFields() {
        FileMeta before = book("Unknown publication", 2020, "2020-04-01");
        AppDB.get().saveAll(Collections.singletonList(before));
        publish(before, null, true);
        FileMeta result = AppDB.get().load(before.getPath());
        assertNull(result.getPubDate());
        assertNull(result.getYear());
    }

    @Test public void failedExtractionPreservesKnownDate() {
        FileMeta before = book("Unavailable book", 2020, "2020-04-01");
        AppDB.get().saveAll(Collections.singletonList(before));
        publish(before, null, false);
        FileMeta result = AppDB.get().load(before.getPath());
        assertEquals("2020-04-01", result.getPubDate());
        assertEquals(Integer.valueOf(2020), result.getYear());
        assertEquals(0.75f, result.getIsRecentProgress(), 0);
    }

    @Test public void concurrentDateEditSurvivesScanPublication() {
        FileMeta before = book("Edited book", 2020, "2020-04-01");
        AppDB.get().saveAll(Collections.singletonList(before));
        FileMeta snapshot = AppDB.get().scanSnapshot().get(0);
        FileMeta edited = AppDB.get().load(before.getPath());
        edited.setPubDate("2023-08-09");
        edited.setYear(2023);
        AppDB.get().update(edited);
        publish(snapshot, "2021-01-01", true);
        FileMeta result = AppDB.get().load(before.getPath());
        assertEquals("2023-08-09", result.getPubDate());
        assertEquals(Integer.valueOf(2023), result.getYear());
    }

    private FileMeta book(String title, Integer year, String date) {
        FileMeta book = new FileMeta("/publication-fixture/" + title + ".epub");
        book.setTitle(title);
        book.setYear(year);
        book.setPubDate(date);
        book.setState(FileMetaCore.STATE_FULL);
        book.setIsSearchBook(true);
        book.setIsStar(true);
        book.setIsRecent(true);
        book.setIsRecentTime(1234L);
        book.setIsRecentProgress(0.75f);
        return book;
    }

    private void publish(FileMeta before, String date, boolean succeeded) {
        EbookMeta metadata = new EbookMeta(before.getTitle(), "Author");
        metadata.setYear(date);
        FileMeta extracted = new FileMeta(before.getPath());
        FileMetaCore.get().udpateFullMeta(extracted, metadata);
        AppDB.get().updateScannedMetadata(extracted, before, succeeded);
    }
}
