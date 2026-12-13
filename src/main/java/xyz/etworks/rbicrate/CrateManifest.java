package xyz.etworks.rbicrate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The {@code rbi-crate.json} manifest (spec section 4, {@code spec/rbi-crate.schema.json}).
 *
 * <p>Instances are immutable; use {@link #builder()} or {@link #toBuilder()} to make or change one.
 * {@link #parse(String)} applies every rule of the schema and reports all the problems it finds at once.
 */
public final class CrateManifest {

    /** The only spec version this library writes and reads. */
    public static final String SPEC_VERSION = "1.0";
    /** The manifest's name inside the zip. */
    public static final String FILE_NAME = "rbi-crate.json";

    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Set<String> TOP_LEVEL = Set.of(
            "specVersion", "kind", "id", "name", "description", "created", "modified",
            "createdBy", "tags", "meta", "entries");
    private static final Set<String> ENTRY_FIELDS = Set.of("path", "size", "sha256", "mtime", "mediaType");

    private final String specVersion;
    private final CrateKind kind;
    private final String id;
    private final String name;
    private final String description;
    private final String created;
    private final String modified;
    private final Map<String, Object> createdBy;
    private final List<String> tags;
    private final Map<String, Object> meta;
    private final List<CrateEntry> entries;

    private CrateManifest(Builder b) {
        this.specVersion = SPEC_VERSION;
        this.kind = b.kind == null ? CrateKind.GENERIC : b.kind;
        this.id = b.id == null ? UUID.randomUUID().toString() : b.id;
        if (b.name == null || b.name.isBlank()) throw new IllegalArgumentException("A crate needs a name");
        this.name = b.name;
        this.description = b.description;
        this.created = b.created == null ? Timestamps.now() : Timestamps.require(b.created, "created");
        this.modified = b.modified == null ? null : Timestamps.require(b.modified, "modified");
        this.createdBy = b.createdBy == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(b.createdBy));
        this.tags = b.tags == null ? null : List.copyOf(new LinkedHashSet<>(b.tags));
        this.meta = b.meta == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(b.meta));
        Set<String> seen = new HashSet<>();
        for (CrateEntry e : b.entries) {
            if (!seen.add(e.path())) throw new IllegalArgumentException("Path listed twice: " + e.path());
        }
        this.entries = List.copyOf(b.entries);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** A builder holding this manifest's values. */
    public Builder toBuilder() {
        Builder b = new Builder();
        b.kind = kind;
        b.id = id;
        b.name = name;
        b.description = description;
        b.created = created;
        b.modified = modified;
        b.createdBy = createdBy == null ? null : new LinkedHashMap<>(createdBy);
        b.tags = tags == null ? null : new ArrayList<>(tags);
        b.meta = meta == null ? null : new LinkedHashMap<>(meta);
        b.entries.addAll(entries);
        return b;
    }

    public String specVersion() { return specVersion; }
    public CrateKind kind() { return kind; }
    public String id() { return id; }
    public String name() { return name; }
    /** May be {@code null}. */
    public String description() { return description; }
    public String created() { return created; }
    /** May be {@code null}. */
    public String modified() { return modified; }
    /** {@code tool}, {@code version}, {@code author} and anything else; may be {@code null}. */
    public Map<String, Object> createdBy() { return createdBy; }
    /** May be {@code null}. */
    public List<String> tags() { return tags; }
    /** Kind-specific metadata; may be {@code null}. */
    public Map<String, Object> meta() { return meta; }
    public List<CrateEntry> entries() { return entries; }

    /** A string value from {@code meta}, or {@code null}. */
    public String metaString(String key) {
        return meta != null && meta.get(key) instanceof String s ? s : null;
    }

    /** A string value from {@code createdBy}, or {@code null}. */
    public String createdByString(String key) {
        return createdBy != null && createdBy.get(key) instanceof String s ? s : null;
    }

    /** The entry with this crate path ({@code files/...}), or {@code null}. */
    public CrateEntry entry(String path) {
        for (CrateEntry e : entries) {
            if (e.path().equals(path)) return e;
        }
        return null;
    }

    /** Sum of every entry's size. */
    public long totalSize() {
        long t = 0;
        for (CrateEntry e : entries) t += e.size();
        return t;
    }

    /** The manifest as a JSON object, fields in spec order. */
    public Map<String, Object> toJsonObject() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("specVersion", specVersion);
        m.put("kind", kind.id());
        m.put("id", id);
        m.put("name", name);
        if (description != null) m.put("description", description);
        m.put("created", created);
        if (modified != null) m.put("modified", modified);
        if (createdBy != null) m.put("createdBy", createdBy);
        if (tags != null) m.put("tags", tags);
        if (meta != null) m.put("meta", meta);
        List<Object> list = new ArrayList<>();
        for (CrateEntry e : entries) list.add(e.toJson());
        m.put("entries", list);
        return m;
    }

    /** The manifest as indented JSON text (UTF-8 when written; never with a byte order mark). */
    public String toJson() {
        return CrateJson.write(toJsonObject());
    }

    @Override
    public String toString() {
        return "CrateManifest[" + kind.id() + " \"" + name + "\", " + entries.size() + " entries]";
    }

    // ------------------------------------------------------------------------------------------------ parsing

    /** Thrown when a manifest breaks the schema; {@link #problems()} lists every rule broken. */
    public static final class InvalidManifestException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private final transient List<String> problems;

        InvalidManifestException(List<String> problems) {
            super("Invalid rbi-crate.json: " + String.join("; ", problems));
            this.problems = List.copyOf(problems);
        }

        public List<String> problems() {
            return problems;
        }
    }

    /** Parses and validates manifest text against the v1.0 schema. */
    public static CrateManifest parse(String json) {
        Object root;
        try {
            root = CrateJson.parse(json);
        } catch (CrateJson.JsonException e) {
            throw new InvalidManifestException(List.of("not valid JSON: " + e.getMessage()));
        }
        if (!(root instanceof Map<?, ?> obj)) {
            throw new InvalidManifestException(List.of("the manifest must be a JSON object"));
        }
        List<String> p = new ArrayList<>();
        for (Object k : obj.keySet()) {
            if (!TOP_LEVEL.contains(k)) p.add("unknown field \"" + k + "\"");
        }
        for (String req : List.of("specVersion", "kind", "id", "name", "created", "entries")) {
            if (!obj.containsKey(req)) p.add("missing required field \"" + req + "\"");
        }
        Builder b = new Builder();

        Object sv = obj.get("specVersion");
        if (sv != null && !SPEC_VERSION.equals(sv)) p.add("specVersion must be \"1.0\" (found " + CrateJson.writeCompact(sv) + ")");

        Object kind = obj.get("kind");
        if (kind instanceof String ks) {
            CrateKind.fromId(ks).ifPresentOrElse(k -> b.kind = k,
                    () -> p.add("unknown kind \"" + ks + "\" (expected one of: " + CrateKind.idList() + ")"));
            if (b.kind != null && !b.kind.id().equals(ks)) p.add("kind must be written in lower case: \"" + b.kind.id() + "\"");
        } else if (obj.containsKey("kind")) {
            p.add("kind must be a string");
        }

        Object id = obj.get("id");
        if (id instanceof String ids) {
            if (!UUID_PATTERN.matcher(ids).matches()) p.add("id must be a UUID");
            b.id = ids;
        } else if (obj.containsKey("id")) {
            p.add("id must be a string");
        }

        Object name = obj.get("name");
        if (name instanceof String ns) {
            if (ns.isEmpty()) p.add("name must not be empty");
            else b.name = ns;
        } else if (obj.containsKey("name")) {
            p.add("name must be a string");
        }

        b.description = optionalString(obj, "description", p);
        String created = optionalString(obj, "created", p);
        if (created != null && !Timestamps.isValid(created)) p.add("created must be an ISO-8601 date-time");
        else b.created = created;
        String modified = optionalString(obj, "modified", p);
        if (modified != null && !Timestamps.isValid(modified)) p.add("modified must be an ISO-8601 date-time");
        else b.modified = modified;

        Object cb = obj.get("createdBy");
        if (cb instanceof Map<?, ?> cbm) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : cbm.entrySet()) {
                String k = (String) e.getKey();
                if (Set.of("tool", "version", "author").contains(k) && !(e.getValue() instanceof String)) {
                    p.add("createdBy." + k + " must be a string");
                }
                copy.put(k, e.getValue());
            }
            b.createdBy = copy;
        } else if (obj.containsKey("createdBy")) {
            p.add("createdBy must be an object");
        }

        Object tags = obj.get("tags");
        if (tags instanceof List<?> tl) {
            List<String> t = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Object o : tl) {
                if (o instanceof String s) {
                    if (!seen.add(s)) p.add("tag \"" + s + "\" is listed twice");
                    t.add(s);
                } else {
                    p.add("tags must all be strings");
                }
            }
            b.tags = t;
        } else if (obj.containsKey("tags")) {
            p.add("tags must be an array");
        }

        Object meta = obj.get("meta");
        if (meta instanceof Map<?, ?> mm) {
            Map<String, Object> copy = new LinkedHashMap<>();
            mm.forEach((k, v) -> copy.put((String) k, v));
            b.meta = copy;
        } else if (obj.containsKey("meta")) {
            p.add("meta must be an object");
        }

        Object entries = obj.get("entries");
        if (entries instanceof List<?> el) {
            Set<String> paths = new HashSet<>();
            int i = 0;
            for (Object o : el) {
                String where = "entries[" + i++ + "]";
                if (!(o instanceof Map<?, ?> em)) {
                    p.add(where + " must be an object");
                    continue;
                }
                CrateEntry e = parseEntry(em, where, p);
                if (e != null) {
                    if (!paths.add(e.path())) p.add(where + ": path " + e.path() + " is listed twice");
                    else b.entries.add(e);
                }
            }
        } else if (obj.containsKey("entries")) {
            p.add("entries must be an array");
        }

        if (!p.isEmpty()) throw new InvalidManifestException(p);
        return b.build();
    }

    private static CrateEntry parseEntry(Map<?, ?> em, String where, List<String> p) {
        int before = p.size();
        for (Object k : em.keySet()) {
            if (!ENTRY_FIELDS.contains(k)) p.add(where + ": unknown field \"" + k + "\"");
        }
        String path = em.get("path") instanceof String s ? s : null;
        if (path == null) {
            p.add(where + ": path is required and must be a string");
        } else {
            String problem = CratePaths.problem(path);
            if (problem != null) p.add(where + ": unsafe path \"" + path + "\" (" + problem + ")");
        }
        long size = -1;
        if (em.get("size") instanceof Long l) {
            size = l;
            if (l < 0) p.add(where + ": size must be 0 or more");
        } else {
            p.add(where + ": size is required and must be a whole number");
        }
        String sha = em.get("sha256") instanceof String s ? s : null;
        if (sha == null || !CrateEntry.SHA256.matcher(sha).matches()) {
            p.add(where + ": sha256 must be 64 lowercase hex digits");
        }
        String mtime = null;
        if (em.containsKey("mtime")) {
            if (em.get("mtime") instanceof String s && Timestamps.isValid(s)) mtime = s;
            else p.add(where + ": mtime must be an ISO-8601 date-time");
        }
        String mediaType = null;
        if (em.containsKey("mediaType")) {
            if (em.get("mediaType") instanceof String s) mediaType = s;
            else p.add(where + ": mediaType must be a string");
        }
        if (p.size() != before) return null;
        return new CrateEntry(path, size, sha, mtime, mediaType);
    }

    private static String optionalString(Map<?, ?> obj, String key, List<String> p) {
        if (!obj.containsKey(key)) return null;
        if (obj.get(key) instanceof String s) return s;
        p.add(key + " must be a string");
        return null;
    }

    // ------------------------------------------------------------------------------------------------ builder

    /** Collects manifest values; {@link #build()} fills in a fresh id and creation time if none were given. */
    public static final class Builder {
        private CrateKind kind = CrateKind.GENERIC;
        private String id;
        private String name;
        private String description;
        private String created;
        private String modified;
        private Map<String, Object> createdBy;
        private List<String> tags;
        private Map<String, Object> meta;
        private final List<CrateEntry> entries = new ArrayList<>();

        private Builder() {
        }

        public Builder kind(CrateKind kind) { this.kind = kind; return this; }
        public Builder id(String id) { this.id = id; return this; }
        /** A new random UUIDv4, as every re-sealed revision gets. */
        public Builder newId() { this.id = UUID.randomUUID().toString(); return this; }
        public Builder name(String name) { this.name = name; return this; }
        public Builder description(String description) { this.description = blankToNull(description); return this; }
        public Builder created(String created) { this.created = created; return this; }
        public Builder modified(String modified) { this.modified = modified; return this; }
        public Builder createdBy(Map<String, Object> createdBy) { this.createdBy = createdBy; return this; }

        /** Sets {@code createdBy} from the usual three fields (nulls are left out). */
        public Builder createdBy(String tool, String version, String author) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (tool != null) m.put("tool", tool);
            if (version != null) m.put("version", version);
            if (author != null) m.put("author", author);
            this.createdBy = m.isEmpty() ? null : m;
            return this;
        }

        public Builder tags(List<String> tags) {
            this.tags = tags == null || tags.isEmpty() ? null : new ArrayList<>(tags);
            return this;
        }

        public Builder meta(Map<String, Object> meta) {
            this.meta = meta == null || meta.isEmpty() ? null : new LinkedHashMap<>(meta);
            return this;
        }

        public Builder putMeta(String key, Object value) {
            if (meta == null) meta = new LinkedHashMap<>();
            meta.put(key, value);
            return this;
        }

        public Builder entries(List<CrateEntry> entries) {
            this.entries.clear();
            this.entries.addAll(entries);
            return this;
        }

        public Builder addEntry(CrateEntry e) { entries.add(e); return this; }

        public CrateKind kind() { return kind; }
        public String name() { return name; }

        public CrateManifest build() {
            return new CrateManifest(this);
        }

        private static String blankToNull(String s) {
            return s == null || s.isBlank() ? null : s;
        }
    }
}
