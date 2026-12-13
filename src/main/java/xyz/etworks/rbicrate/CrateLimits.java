package xyz.etworks.rbicrate;

/**
 * Safety limits applied when reading a crate, so a hostile file can't fill a disk or memory ("zip bombs").
 *
 * @param maxTotalBytes    the most uncompressed payload bytes a crate may declare or contain
 * @param maxEntries       the most zip entries a crate may hold
 * @param maxManifestBytes the largest {@code rbi-crate.json} accepted
 */
public record CrateLimits(long maxTotalBytes, int maxEntries, long maxManifestBytes) {

    /** 16 GiB of payload, 200,000 entries, a 32 MiB manifest: room for big Minecraft backups. */
    public static final CrateLimits DEFAULT = new CrateLimits(16L << 30, 200_000, 32L << 20);

    public CrateLimits {
        if (maxTotalBytes <= 0 || maxEntries <= 0 || maxManifestBytes <= 0) {
            throw new IllegalArgumentException("Limits must be positive");
        }
    }

    public CrateLimits withMaxTotalBytes(long bytes) {
        return new CrateLimits(bytes, maxEntries, maxManifestBytes);
    }

    public CrateLimits withMaxEntries(int entries) {
        return new CrateLimits(maxTotalBytes, entries, maxManifestBytes);
    }
}
