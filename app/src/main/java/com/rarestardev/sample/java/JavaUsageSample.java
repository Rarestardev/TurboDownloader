package com.rarestardev.sample.java;

import android.content.Context;
import android.util.Log;

import com.rarestardev.turbodownloader.core.RetryPolicy;
import com.rarestardev.turbodownloader.core.TurboDownloader;
import com.rarestardev.turbodownloader.listener.DownloadStateListener;
import com.rarestardev.turbodownloader.state.DownloadState;
import com.rarestardev.turbodownloader.state.DownloadStatus;
import com.rarestardev.turbodownloader.torrent.TorrentState;
import com.rarestardev.turbodownloader.torrent.TorrentStateListener;
import com.rarestardev.turbodownloader.torrent.TurboTorrent;
import com.rarestardev.turbodownloader.utils.FormatUtils;

import java.util.Arrays;

/**
 * How a Java app uses TurboDownloader and TurboTorrent. The sample app compiles this class
 * but does not call it; it is the code shown in the README's Java section.
 */
public final class JavaUsageSample {

    private static final String TAG = "JavaUsageSample";

    private final TurboDownloader downloader;
    private final TurboTorrent torrent;
    private final DownloadStateListener downloadListener = states -> {
        for (DownloadState state : states.values()) {
            if (state instanceof DownloadState.Running) {
                DownloadState.Running running = (DownloadState.Running) state;
                Log.d(TAG, state.getIdValue() + " " + running.getProgress().getPercent() + "% "
                        + FormatUtils.INSTANCE.formatSpeed(running.getProgress().getSpeedBytesPerSec()));
            } else if (state.getStatus() == DownloadStatus.COMPLETED) {
                Log.d(TAG, state.getIdValue() + " saved: " + ((DownloadState.Completed) state).getFileUri());
            }
        }
    };
    private final TorrentStateListener torrentListener = states -> {
        for (TorrentState state : states.values()) {
            Log.d(TAG, state.getName() + " " + state.getPercent() + "% peers=" + state.getPeers()
                    + " status=" + state.getStatus());
        }
    };

    public JavaUsageSample(Context context) {
        downloader = new TurboDownloader.Builder(context)
                .setThread(8)
                .setRetryPolicy(new RetryPolicy(3))
                .build();
        downloader.addDownloadStateListener(downloadListener);
        downloader.setNotificationClickListener(id -> Log.d(TAG, "tapped " + id));

        torrent = new TurboTorrent.Builder(context)
                .setDownloadRateLimit(0)
                .build();
        torrent.addStateListener(torrentListener);
    }

    /** Starts one file, a batch and a magnet link. */
    public void start(String magnet) {
        downloader.startDownloadAsync("https://example.com/video.mp4", "video.mp4", "Movies")
                .thenAccept(id -> Log.d(TAG, id == null ? "no network" : "started " + id))
                .exceptionally(error -> {
                    Log.e(TAG, "start failed", error);
                    return null;
                });
        downloader.startDownloadsFromUrlsAsync(Arrays.asList(
                        "https://example.com/S01E01.mkv", "https://example.com/S01E02.mkv"), "Series/Season 1")
                .thenAccept(result -> Log.d(TAG, "batch ids " + result.getIdValues()));

        String torrentId = torrent.addMagnet(magnet, "Torrents");
        torrent.pause(torrentId);
        torrent.resume(torrentId);
    }

    /** Pauses, resumes and cancels by id string. */
    public void control(String id) {
        downloader.pause(id);
        downloader.resume(id);
        downloader.cancelAsync(id).thenRun(() -> Log.d(TAG, "cancelled " + id));
    }

    /** Stops the listeners; call it from onDestroy. */
    public void release() {
        downloader.removeDownloadStateListener(downloadListener);
        torrent.removeStateListener(torrentListener);
        downloader.release();
    }
}
