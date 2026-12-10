package com.codelinecore.forgesentinel;

import org.libtorrent4j.SettingsPack;
import org.libtorrent4j.swig.settings_pack;

import java.security.SecureRandom;

final class TorrentSessionSettings {
    private static final String DHT_ROUTERS = "router.bittorrent.com:6881,router.utorrent.com:6881,"
            + "dht.transmissionbt.com:6881,dht.aelitis.com:6881";
    private static final int FIRST_HIGH_PORT = 49152;
    private static final int HIGH_PORT_COUNT = 65536 - FIRST_HIGH_PORT;

    private TorrentSessionSettings() {}

    static SettingsPack create(int downloadLimitKib, int memoryClass, boolean batterySaver) {
        int port = FIRST_HIGH_PORT + new SecureRandom().nextInt(HIGH_PORT_COUNT);
        SettingsPack settings = new SettingsPack()
                .listenInterfaces("0.0.0.0:" + port + ",[::]:" + port)
                .connectionsLimit(batterySaver ? 120 : 600)
                .activeDownloads(batterySaver ? 3 : 6)
                .downloadRateLimit(toBytesPerSecond(downloadLimitKib))
                .uploadRateLimit(0);
        settings.setDhtBootstrapNodes(DHT_ROUTERS);

        for (settings_pack.bool_types option : new settings_pack.bool_types[]{
                settings_pack.bool_types.enable_dht, settings_pack.bool_types.enable_lsd,
                settings_pack.bool_types.enable_upnp, settings_pack.bool_types.enable_natpmp,
                settings_pack.bool_types.enable_incoming_tcp, settings_pack.bool_types.enable_outgoing_tcp,
                settings_pack.bool_types.enable_incoming_utp, settings_pack.bool_types.enable_outgoing_utp}) {
            settings.setBoolean(option.swigValue(), true);
        }
        // Keep all bind attempts within the selected high-port range.
        settings.setBoolean(settings_pack.bool_types.listen_system_port_fallback.swigValue(), false);
        settings.setInteger(settings_pack.int_types.max_retry_port_bind.swigValue(), Math.min(10, 65535 - port));
        settings.setInteger(settings_pack.int_types.max_peerlist_size.swigValue(), 4000);
        settings.setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), 2000);
        settings.setInteger(settings_pack.int_types.mixed_mode_algorithm.swigValue(),
                settings_pack.bandwidth_mixed_algo_t.prefer_tcp.swigValue());
        settings.setInteger(settings_pack.int_types.choking_algorithm.swigValue(),
                settings_pack.choking_algorithm_t.rate_based_choker.swigValue());
        settings.setInteger(settings_pack.int_types.seed_choking_algorithm.swigValue(),
                settings_pack.seed_choking_algorithm_t.fastest_upload.swigValue());
        settings.setInteger(settings_pack.int_types.aio_threads.swigValue(), 4);
        settings.setInteger(settings_pack.int_types.hashing_threads.swigValue(), 2);
        // Libtorrent 2.x uses the OS page cache. This bounds its separate pending write queue.
        settings.setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(),
                (memoryClass >= 256 && !batterySaver ? 64 : 16) * 1024 * 1024);
        return settings;
    }

    static int toBytesPerSecond(int kib) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, kib * 1024L));
    }
}
