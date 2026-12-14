package com.rarestardev.turbodownloader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.Manifest;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.rarestardev.turbodownloader.core.TurboDownloader;
import com.rarestardev.turbodownloader.listener.DownloadStateListener;
import com.rarestardev.turbodownloader.state.DownloadState;
import com.rarestardev.turbodownloader.state.DownloadStatus;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A real download written in Java: {@code startDownloadAsync} plus a
 * {@link DownloadStateListener}, into a {@code destinationSubfolder}. Needs dl.google.com;
 * skipped when it is not reachable. The saved file is deleted again.
 */
@LargeTest
@RunWith(AndroidJUnit4.class)
public class JavaPublicApiDownloadTest {

    private static final String SMALL_URL =
            "https://dl.google.com/android/repository/platform-tools-latest-windows.zip";

    @Test
    public void downloadsWithTheJavaApi() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .grantRuntimePermission(context.getPackageName(), Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        long size = remoteSize(SMALL_URL);
        assumeTrue("dl.google.com is not reachable", size > 0);

        TurboDownloader downloader = new TurboDownloader.Builder(context).setThread(4).build();
        String name = "td-java-" + System.currentTimeMillis() + ".zip";
        String subfolder = "TurboJavaTest";

        String id = downloader.startDownloadAsync(SMALL_URL, name, subfolder).get(60, TimeUnit.SECONDS);
        assertNotNull("no network", id);

        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<DownloadState> last = new AtomicReference<>();
        DownloadStateListener listener = states -> {
            DownloadState state = states.get(id);
            if (state == null) return;
            last.set(state);
            if (state.getStatus() == DownloadStatus.COMPLETED || state.getStatus() == DownloadStatus.FAILED) {
                finished.countDown();
            }
        };
        downloader.addDownloadStateListener(listener, Runnable::run);
        try {
            assertTrue("timed out, last state " + last.get(), finished.await(300, TimeUnit.SECONDS));
        } finally {
            downloader.removeDownloadStateListener(listener);
        }

        DownloadState done = last.get();
        assertEquals("download failed: " + done, DownloadStatus.COMPLETED, done.getStatus());
        assertEquals(id, done.getIdValue());
        assertTrue(downloader.getDownloadStates().containsKey(id));
        Uri uri = ((DownloadState.Completed) done).getFileUri();
        assertNotNull(uri);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try (Cursor cursor = context.getContentResolver().query(uri,
                        new String[]{MediaStore.Downloads.RELATIVE_PATH, MediaStore.Downloads.SIZE},
                        null, null, null)) {
                    assertNotNull(cursor);
                    assertTrue(cursor.moveToFirst());
                    assertEquals(Environment.DIRECTORY_DOWNLOADS + "/" + subfolder + "/", cursor.getString(0));
                    assertEquals(size, cursor.getLong(1));
                }
            } else {
                @SuppressWarnings("deprecation")
                File file = new File(new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), subfolder), name);
                assertEquals(size, file.length());
            }
        } finally {
            context.getContentResolver().delete(uri, null, null);
            downloader.removeDownloadFile(id, false);
        }
    }

    private static long remoteSize(String url) {
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("HEAD");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(15_000);
            try {
                return connection.getResponseCode() == 200 ? connection.getContentLengthLong() : -1L;
            } finally {
                connection.disconnect();
            }
        } catch (Exception e) {
            return -1L;
        }
    }
}
