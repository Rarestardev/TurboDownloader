package com.rarestardev.turbodownloader.torrent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.ContextWrapper;
import android.net.Uri;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

/**
 * Uses the public torrent API from Java: it must compile without Kotlin-only constructs
 * (default arguments, companion objects, suspend functions, Kotlin lambdas) and behave as
 * documented where it can run on the JVM (no native libtorrent here).
 */
public class TorrentJavaApiTest {

    @Test
    public void magnetLinkIsUsableFromJava() {
        MagnetLink link = MagnetLink.parse("magnet:?xt=urn:btih:" + repeat("AB", 20) + "&dn=Debian");
        assertNotNull(link);
        assertEquals(repeat("ab", 20), link.getInfoHash());
        assertEquals("Debian", link.getDisplayName());
        assertTrue(link.getTrackers().isEmpty());
        assertFalse(MagnetLink.isValid("not a magnet"));
        assertNull(MagnetLink.parse("magnet:?dn=x"));
    }

    @Test
    public void stateAndFilesHaveJavaGetters() {
        TorrentFile file = new TorrentFile(0, "Show/E01.mkv", 200L, 50L, true);
        List<Uri> saved = Collections.emptyList();
        TorrentState state = new TorrentState(
                "id", "Show", TorrentDownloadStatus.DOWNLOADING, 200L, 50L, 10L, 1L, 3, 2, 15_000L,
                Collections.singletonList(file), "Series", saved, null);
        assertEquals(25, state.getPercent());
        assertTrue(state.isActive());
        assertEquals("E01.mkv", state.getFiles().get(0).getName());
        assertEquals(TorrentDownloadStatus.DOWNLOADING, state.getStatus());
        assertEquals(5, state.getPeers() + state.getSeeds());
        assertNull(state.getError());
        assertEquals(state, state.copy(state.getId(), state.getName(), state.getStatus(), state.getTotalBytes(),
                state.getDownloadedBytes(), state.getDownloadSpeedBytesPerSec(), state.getUploadSpeedBytesPerSec(),
                state.getPeers(), state.getSeeds(), state.getRemainingTimeMillis(), state.getFiles(),
                state.getDestinationSubfolder(), state.getSavedFiles(), state.getError()));
    }

    @Test
    public void listenerIsAJavaLambda() {
        AtomicReference<Map<String, TorrentState>> received = new AtomicReference<>();
        TorrentStateListener listener = received::set;
        listener.onTorrentStatesChanged(Collections.emptyMap());
        assertNotNull(received.get());
    }

    @Test
    public void builderFailsClearlyWithoutTheNativeLibrary() {
        assertFalse(TurboTorrent.isNativeLibraryAvailable());
        assertEquals("2.1.0-39", TurboTorrent.LIBTORRENT4J_VERSION);
        TurboTorrent.Builder builder = new TurboTorrent.Builder(new ContextWrapper(null))
                .setDhtEnabled(false)
                .setLocalPeerDiscoveryEnabled(false)
                .setDownloadRateLimit(1024)
                .setUploadRateLimit(0)
                .setListenInterfaces("0.0.0.0:0")
                .setShowNotifications(false);
        try {
            builder.build();
            fail("build() must fail without libtorrent4j-android-<abi>");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("libtorrent4j-android"));
        }
    }

    /** Never run: proves every TurboTorrent method has a plain Java signature. */
    @SuppressWarnings("unused")
    private static void compileOnlyUsage(TurboTorrent torrent, File file, Uri uri, byte[] bytes) throws Exception {
        String a = torrent.addMagnet("magnet:?xt=urn:btih:" + repeat("a", 40));
        String b = torrent.addMagnet("magnet:?xt=urn:btih:" + repeat("b", 40), "Linux");
        String c = torrent.addMagnet("magnet:?xt=urn:btih:" + repeat("c", 40), null, new int[] {0, 1});
        String d = torrent.addTorrentFile(file);
        String e = torrent.addTorrentFile(file, "Linux", null);
        String f = torrent.addTorrentUri(uri, null);
        String g = torrent.addTorrentBytes(bytes);
        CompletableFuture<String> h = torrent.addTorrentUrlAsync("https://example.com/x.torrent");
        CompletableFuture<String> i = torrent.addTorrentUrlAsync("https://example.com/x.torrent", "Linux", new int[] {2});
        boolean selected = torrent.selectFiles(a, new int[] {0});
        boolean paused = torrent.pause(a);
        boolean resumed = torrent.resume(a);
        boolean cancelled = torrent.cancel(b);
        boolean removed = torrent.remove(c, true);
        boolean connected = torrent.connectPeer(d, "10.0.2.2", 6881);
        TorrentState state = torrent.getState(e);
        List<TorrentState> states = torrent.getStates();
        Map<String, TorrentState> map = torrent.torrentState().getValue();
        TorrentStateListener listener = changed -> { };
        torrent.addStateListener(listener);
        torrent.addStateListener(listener, Runnable::run);
        torrent.removeStateListener(listener);
        torrent.release();
    }

    private static String repeat(String value, int times) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < times; i++) out.append(value);
        return out.toString();
    }
}
