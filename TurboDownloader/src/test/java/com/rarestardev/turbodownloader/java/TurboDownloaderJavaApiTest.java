package com.rarestardev.turbodownloader.java;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.rarestardev.turbodownloader.core.RetryPolicy;
import com.rarestardev.turbodownloader.core.TurboDownloader;
import com.rarestardev.turbodownloader.listener.DownloadStateListener;
import com.rarestardev.turbodownloader.listener.NotificationClickListener;
import com.rarestardev.turbodownloader.listener.ScheduledQueueFinishedListener;
import com.rarestardev.turbodownloader.model.BatchDownloadItem;
import com.rarestardev.turbodownloader.model.BatchDownloadResult;
import com.rarestardev.turbodownloader.model.BatchItemResult;
import com.rarestardev.turbodownloader.model.DownloadSchedule;
import com.rarestardev.turbodownloader.model.DownloadScheduleKt;
import com.rarestardev.turbodownloader.model.SchedulePhase;
import com.rarestardev.turbodownloader.state.DownloadState;
import com.rarestardev.turbodownloader.state.DownloadStatus;
import com.rarestardev.turbodownloader.utils.FormatUtils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Uses the core library from Java the way an app would. If an API becomes uncallable from
 * Java (value-class name mangling, missing overloads, suspend-only methods), this file stops
 * compiling.
 */
public class TurboDownloaderJavaApiTest {

    @Test
    public void builderAndInstanceMethodsAreCallableFromJava() {
        Context context = JavaTestSupport.relaxedContext();
        TurboDownloader downloader = new TurboDownloader.Builder(context)
                .setThread(8)
                .setAutoThreading(false)
                .setShowFormatter(true)
                .setRetryPolicy(new RetryPolicy(3))
                .build();

        assertEquals("2.0 MB/s", downloader.formatSpeed(2L * 1024 * 1024));
        assertEquals("3m 20s", downloader.formatEta(200));
        assertTrue(downloader.getDownloadStates().isEmpty());
        downloader.setNotificationClickListener(id -> { });
        downloader.setNotificationClickListener(null);
        downloader.setScheduledQueueFinishedListener(() -> { });
        downloader.release();
    }

    @Test
    public void stateListenerReceivesTheCurrentStatesOnTheGivenExecutor() throws Exception {
        TurboDownloader downloader = new TurboDownloader.Builder(JavaTestSupport.relaxedContext()).build();
        CountDownLatch called = new CountDownLatch(1);
        AtomicReference<Map<String, DownloadState>> received = new AtomicReference<>();
        DownloadStateListener listener = states -> {
            received.set(states);
            called.countDown();
        };

        downloader.addDownloadStateListener(listener, Runnable::run);

        assertTrue("listener was not called", called.await(10, TimeUnit.SECONDS));
        assertNotNull(received.get());
        assertTrue(received.get().isEmpty());
        downloader.removeDownloadStateListener(listener);
        downloader.release();
    }

    @Test
    public void invalidThreadCountIsRejected() {
        TurboDownloader.Builder builder = new TurboDownloader.Builder(JavaTestSupport.relaxedContext()).setThread(17);
        try {
            builder.build();
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("16"));
        }
    }

    @Test
    public void retryPolicyHasJavaOverloadsAndStaticNone() {
        RetryPolicy defaults = new RetryPolicy();
        assertEquals(RetryPolicy.DEFAULT_MAX_ATTEMPTS, defaults.getMaxAttempts());
        RetryPolicy custom = new RetryPolicy(4, 1_000L, 10_000L, 2.0, 0.0);
        assertEquals(1_000L, custom.delayForRetry(1));
        assertEquals(2_000L, custom.delayForRetry(2));
        assertEquals(1, RetryPolicy.getNONE().getMaxAttempts());
        assertSame(RetryPolicy.getNONE(), RetryPolicy.Companion.getNONE());
    }

    @Test
    public void scheduleHelpersWorkWithoutAClock() {
        long now = System.currentTimeMillis();
        DownloadSchedule open = new DownloadSchedule(now - 60_000, now + 60_000);
        assertTrue(open.isActive());
        assertFalse(open.isBeforeStart());
        assertFalse(open.isExpired());
        assertTrue(open.isExpired(now + 120_000));
        assertEquals(SchedulePhase.ACTIVE, DownloadScheduleKt.schedulePhase(open, now));
        assertNull(DownloadScheduleKt.validateDownloadSchedule(now, now + 1, now));
    }

    @Test
    public void formatUtilsAreCallableThroughInstance() {
        // Kotlin objects: Java calls them through INSTANCE (kept non-static for 1.8.0 binary compatibility).
        assertEquals("1.5 KB", FormatUtils.INSTANCE.formatBytes(1536));
        assertEquals("0 B/s", FormatUtils.INSTANCE.formatBytesPerSecond(0));
        assertEquals("--", FormatUtils.INSTANCE.formatEta(-1));
    }

    @Test
    public void modelsExposeIdStringsToJava() {
        DownloadState running = JavaTestSupport.running("abc");
        assertEquals("abc", running.getIdValue());
        assertEquals(DownloadStatus.RUNNING, running.getStatus());
        assertEquals(10L, ((DownloadState.Running) running).getProgress().getDownloadBytes());

        DownloadState idle = new DownloadState.Idle();
        assertNull(idle.getIdValue());
        assertEquals(DownloadStatus.IDLE, idle.getStatus());

        BatchDownloadResult result = JavaTestSupport.batchResult();
        assertEquals(Collections.singletonList("id-0"), result.getIdValues());
        assertEquals("id-0", result.getAccepted().get(0).getIdValue());
        assertFalse(result.getAllAccepted());

        BatchDownloadItem item = new BatchDownloadItem("https://a.example/x.zip");
        assertNull(item.getFileName());
        assertNull(item.getDestinationSubfolder());
    }

    /** Never run: only proves that every Java entry point compiles. */
    @SuppressWarnings({"unused", "ResultOfMethodCallIgnored"})
    private static void compileOnlyUsage(TurboDownloader downloader) {
        CompletableFuture<String> started = downloader.startDownloadAsync("https://a.example/x.zip");
        downloader.startDownloadAsync("https://a.example/x.zip", "x.zip");
        downloader.startDownloadAsync("https://a.example/x.zip", "x.zip", "Movies/Silo");
        CompletableFuture<String> queued = downloader.addToQueuesAsync("https://a.example/x.zip", null, "Movies");
        List<BatchDownloadItem> items = Arrays.asList(new BatchDownloadItem("https://a.example/1.zip"),
                new BatchDownloadItem("https://a.example/2.zip", "2.zip", "Season 1"));
        CompletableFuture<BatchDownloadResult> batch = downloader.startDownloadsAsync(items, "Silo");
        downloader.startDownloadsFromUrlsAsync(Arrays.asList("https://a.example/1.zip"));
        downloader.addAllToQueuesAsync(items);
        downloader.addAllToQueuesFromUrlsAsync(Arrays.asList("https://a.example/1.zip"), "Silo");
        CompletableFuture<Void> cancelled = downloader.cancelAsync("id");
        downloader.pause("id");
        downloader.resume("id");
        downloader.removeDownloadFile("id", true);
        downloader.addDownloadStateListener(states -> { });
        NotificationClickListener click = id -> { };
        downloader.setNotificationClickListener(click);
        ScheduledQueueFinishedListener finished = () -> { };
        downloader.setScheduledQueueFinishedListener(finished);
        downloader.setMaxConcurrentDownloads(2);
        downloader.setFinishAfterScheduledQueue(true);
        downloader.setScheduleEnabled(true);
        downloader.isNetworkAvailable();
        new TurboDownloader.Builder(null).enableSchedule().enableSchedule(false);
        for (BatchItemResult r : batch.join().getItems()) {
            r.getIndex();
        }
    }
}
