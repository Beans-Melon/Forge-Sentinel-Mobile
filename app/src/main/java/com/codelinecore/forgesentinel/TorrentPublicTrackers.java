package com.codelinecore.forgesentinel;

import org.libtorrent4j.AnnounceEntry;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class TorrentPublicTrackers {
    private static final List<String> PUBLIC_TRACKERS = List.of(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "https://tracker.gbitt.info/announce",
            "https://tracker.tamersunion.org:443/announce");

    private TorrentPublicTrackers() {}

    static void addToVerifiedPublicTorrent(TorrentHandle handle) {
        TorrentInfo metadata = handle.torrentFile();
        // Magnet privacy is unknown until metadata arrives. Never leak private hashes to public trackers.
        if (metadata == null || !metadata.isValid() || metadata.isPrivate() || metadata.isI2p()) return;

        Set<URI> existing = new HashSet<>();
        int highestTier = 0;
        for (AnnounceEntry tracker : handle.trackers()) {
            try {
                existing.add(trackerKey(tracker.url()));
            } catch (IllegalArgumentException ignored) {
                // A malformed source URL is left to libtorrent without blocking valid trackers.
            }
            highestTier = Math.max(highestTier, tracker.tier());
        }
        for (String url : PUBLIC_TRACKERS) {
            if (existing.add(trackerKey(url))) {
                AnnounceEntry tracker = new AnnounceEntry(url);
                tracker.tier((short) Math.min(highestTier + 1, 255));
                handle.addTracker(tracker);
            }
        }
    }

    private static URI trackerKey(String url) {
        URI uri = URI.create(url).normalize();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getPort() != 443) return uri;
        String authority = uri.getRawAuthority();
        return URI.create(url.replace(authority, authority.substring(0, authority.length() - 4))).normalize();
    }
}
