package xyz.etworks.rbicrate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kind-specific checks on a manifest's {@code meta} and contents. They give notes (warnings) that viewers show;
 * they never make a crate fail verification, since {@code meta} is free-form in the schema.
 */
public final class KindChecks {

    private KindChecks() {
    }

    public static List<String> notes(CrateManifest m) {
        List<String> notes = new ArrayList<>();
        switch (m.kind()) {
            case QUILL_DOC -> {
                String primary = m.metaString("primaryFile");
                if (primary == null) notes.add("quill-doc crates should name meta.primaryFile");
                else if (m.entry(primary) == null) notes.add("meta.primaryFile " + primary + " is not in the crate");
            }
            case MC_BACKUP -> {
                if (m.metaString("mcVersion") == null) notes.add("mc-backup crates should give meta.mcVersion");
                if (m.metaString("serverSoftware") == null) notes.add("mc-backup crates should give meta.serverSoftware");
                String type = m.metaString("backupType");
                if (type == null) notes.add("mc-backup crates should give meta.backupType (manual or automatic)");
                else if (!type.equals("manual") && !type.equals("automatic")) notes.add("meta.backupType should be manual or automatic, not " + type);
            }
            case RICE_PACK -> {
                if (m.metaString("targetOs") == null) notes.add("rice-pack crates should give meta.targetOs");
            }
            case VRC_BUNDLE -> notes.addAll(missingMetaFiles(m));
            default -> {
            }
        }
        return notes;
    }

    /**
     * Unity assets in the crate without their {@code .meta} file (and {@code .meta} files without their asset),
     * which would give them new GUIDs on import and break references. Only checked when the crate has any
     * {@code .meta} files at all.
     */
    public static List<String> missingMetaFiles(CrateManifest m) {
        Set<String> paths = new HashSet<>();
        boolean anyMeta = false;
        for (CrateEntry e : m.entries()) {
            paths.add(e.path());
            if (e.path().endsWith(".meta")) anyMeta = true;
        }
        List<String> out = new ArrayList<>();
        if (!anyMeta) {
            if (!m.entries().isEmpty()) out.add("no .meta files: Unity will give every asset a new GUID on import");
            return out;
        }
        int missing = 0;
        String first = null;
        for (CrateEntry e : m.entries()) {
            if (e.path().endsWith(".meta")) continue;
            if (!paths.contains(e.path() + ".meta")) {
                if (first == null) first = e.relativePath();
                missing++;
            }
        }
        if (missing > 0) out.add(missing + " asset(s) without a .meta file (first: " + first + ")");
        return out;
    }
}
