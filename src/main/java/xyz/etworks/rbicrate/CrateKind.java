package xyz.etworks.rbicrate;

import java.util.Locale;
import java.util.Optional;

/** The standard crate kinds of spec section 3. The kind tells viewers which preview and actions to offer. */
public enum CrateKind {
    /** A general-purpose verified archive. */
    GENERIC("generic", "Generic", "General-purpose verified file archive"),
    /** A document bundle from EDX Quill: .docx, .quill.json, .txt and files/media/*. */
    QUILL_DOC("quill-doc", "Quill document", "Document bundle from EDX Quill"),
    /** A code or project snapshot from the rbi command line. */
    PROJECT_ARCHIVE("project-archive", "Project archive", "Code or project snapshot from rbi"),
    /** A Minecraft server backup from EDX Screen Terminal Plus. */
    MC_BACKUP("mc-backup", "Minecraft backup", "Minecraft server backup from EDX Screen Terminal Plus"),
    /** A desktop and terminal theme bundle for E_DX Rose. */
    RICE_PACK("rice-pack", "Rice pack", "E_DX Rose desktop and terminal theme bundle"),
    /** Unity/VRChat prefabs, UdonSharp scripts, materials and their .meta files. */
    VRC_BUNDLE("vrc-bundle", "VRChat bundle", "Unity/VRChat assets with their .meta GUIDs");

    private final String id;
    private final String displayName;
    private final String description;

    CrateKind(String id, String displayName, String description) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
    }

    /** The value written in {@code rbi-crate.json}, e.g. {@code "quill-doc"}. */
    public String id() {
        return id;
    }

    /** A short human name, e.g. "Quill document". */
    public String displayName() {
        return displayName;
    }

    /** One line on what crates of this kind hold. */
    public String description() {
        return description;
    }

    /** The kind with this manifest id, if it is a standard one. Case and surrounding spaces are ignored. */
    public static Optional<CrateKind> fromId(String id) {
        if (id == null) return Optional.empty();
        String want = id.trim().toLowerCase(Locale.ROOT);
        for (CrateKind k : values()) {
            if (k.id.equals(want)) return Optional.of(k);
        }
        return Optional.empty();
    }

    /** Like {@link #fromId} but throws a helpful error listing the kinds. */
    public static CrateKind parse(String id) {
        return fromId(id).orElseThrow(() -> new IllegalArgumentException(
                "Unknown crate kind \"" + id + "\". Use one of: " + idList()));
    }

    /** "generic, quill-doc, ..." */
    public static String idList() {
        StringBuilder sb = new StringBuilder();
        for (CrateKind k : values()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(k.id);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return id;
    }
}
