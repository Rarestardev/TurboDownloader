package com.rarestardev.turbodownloader.torrent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.net.Uri;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * A real torrent download written in Java against the public API: the process-wide
 * {@link TurboTorrent} from {@code Builder.build()}, a {@link TorrentStateListener} lambda and
 * {@code connectPeer} to a {@link LocalSeeder} on 127.0.0.1.
 */
@RunWith(AndroidJUnit4.class)
public class JavaTorrentDownloadTest {

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private LocalSeeder seeder;
    private TurboTorrent torrent;
    private String id;

    @After
    public void tearDown() {
        if (torrent != null && id != null) torrent.remove(id, true);
        if (torrent != null) torrent.release();
        if (seeder != null) seeder.close();
    }

    @Test
    public void downloadsWithTheJavaApi() throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .grantRuntimePermission(context.getPackageName(), Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        assertTrue(TurboTorrent.isNativeLibraryAvailable());
        seeder = new LocalSeeder(context, Collections.singletonMap("java.bin", 2 * 1024 * 1024));
        torrent = new TurboTorrent.Builder(context)
                .setDhtEnabled(false)
                .setLocalPeerDiscoveryEnabled(false)
                .build();

        String subfolder = "TurboTorrentTest/java-" + System.currentTimeMillis();
        id = torrent.addTorrentBytes(seeder.getTorrentBytes(), subfolder);
        assertEquals(seeder.getInfoHash(), id);

        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<TorrentState> last = new AtomicReference<>();
        TorrentStateListener listener = (Map<String, TorrentState> states) -> {
            TorrentState state = states.get(id);
            if (state == null) return;
            last.set(state);
            if (state.getStatus() == TorrentDownloadStatus.COMPLETED) completed.countDown();
        };
        torrent.addStateListener(listener, Runnable::run);

        long deadline = System.currentTimeMillis() + 120_000;
        while (completed.getCount() > 0 && System.currentTimeMillis() < deadline) {
            torrent.connectPeer(id, "127.0.0.1", seeder.getPort());
            completed.await(2, TimeUnit.SECONDS);
        }
        torrent.removeStateListener(listener);
        assertEquals("last state: " + last.get(), 0, completed.getCount());

        TorrentState done = torrent.getState(id);
        assertNotNull(done);
        assertEquals(1, done.getSavedFiles().size());
        Uri uri = done.getSavedFiles().get(0);
        byte[] saved = readAll(context.getContentResolver().openInputStream(uri));
        assertEquals(LocalSeeder.sha256(seeder.getContents().get("java.bin")), LocalSeeder.sha256(saved));
    }

    private static byte[] readAll(InputStream input) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }
}
