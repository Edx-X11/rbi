package xyz.etworks.rbicrate;

import java.util.Map;
import java.util.Set;

/** Media type hints for manifest entries, guessed from the file extension. */
public final class MediaTypes {

    private static final Map<String, String> BY_EXTENSION = Map.ofEntries(
            Map.entry("txt", "text/plain"), Map.entry("md", "text/markdown"), Map.entry("markdown", "text/markdown"),
            Map.entry("json", "application/json"), Map.entry("xml", "application/xml"), Map.entry("html", "text/html"),
            Map.entry("htm", "text/html"), Map.entry("css", "text/css"), Map.entry("js", "text/javascript"),
            Map.entry("csv", "text/csv"), Map.entry("yml", "application/yaml"), Map.entry("yaml", "application/yaml"),
            Map.entry("toml", "application/toml"), Map.entry("properties", "text/plain"), Map.entry("java", "text/x-java"),
            Map.entry("cs", "text/x-csharp"), Map.entry("py", "text/x-python"), Map.entry("sh", "application/x-sh"),
            Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"), Map.entry("bmp", "image/bmp"), Map.entry("webp", "image/webp"),
            Map.entry("svg", "image/svg+xml"), Map.entry("ico", "image/vnd.microsoft.icon"),
            Map.entry("pdf", "application/pdf"), Map.entry("zip", "application/zip"), Map.entry("jar", "application/java-archive"),
            Map.entry("gz", "application/gzip"), Map.entry("rbicrate", "application/x-rbicrate"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("doc", "application/msword"), Map.entry("rtf", "application/rtf"),
            Map.entry("mp3", "audio/mpeg"), Map.entry("ogg", "audio/ogg"), Map.entry("wav", "audio/wav"),
            Map.entry("mp4", "video/mp4"), Map.entry("webm", "video/webm"),
            Map.entry("ttf", "font/ttf"), Map.entry("otf", "font/otf"), Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"),
            Map.entry("prefab", "application/x-unity-yaml"), Map.entry("mat", "application/x-unity-yaml"),
            Map.entry("unity", "application/x-unity-yaml"), Map.entry("asset", "application/x-unity-yaml"),
            Map.entry("meta", "application/x-unity-yaml"), Map.entry("nbt", "application/x-minecraft-nbt"),
            Map.entry("mca", "application/x-minecraft-region"));

    /** Formats that are already compressed: the packer stores these instead of deflating them again. */
    private static final Set<String> COMPRESSED = Set.of(
            "png", "jpg", "jpeg", "gif", "webp", "zip", "jar", "gz", "xz", "bz2", "7z", "rar", "zst", "docx", "xlsx",
            "pptx", "odt", "epub", "mp3", "ogg", "opus", "mp4", "webm", "mkv", "woff", "woff2", "rbicrate", "mca", "unitypackage");

    /** Formats shown as text in previews. */
    private static final Set<String> TEXT = Set.of(
            "txt", "md", "markdown", "json", "xml", "html", "htm", "css", "js", "ts", "csv", "yml", "yaml", "toml",
            "properties", "java", "kt", "kts", "gradle", "cs", "py", "sh", "bash", "zsh", "fish", "c", "h", "cpp", "hpp",
            "rs", "go", "lua", "ini", "cfg", "conf", "log", "gitignore", "prefab", "mat", "unity", "asset", "meta",
            "shader", "hlsl", "cginc", "asmdef", "svg", "bat", "ps1", "mcmeta", "desktop", "service", "rasi", "kdl",
            "lock", "env", "editorconfig", "sql", "tex", "rst", "adoc", "quill");

    private MediaTypes() {
    }

    /** A media type for this file name, or {@code null} when unknown. */
    public static String guess(String name) {
        String ext = CratePaths.extension(name);
        if (name.endsWith(".quill.json")) return "application/vnd.edx.quill+json";
        return BY_EXTENSION.get(ext);
    }

    public static boolean isCompressed(String name) {
        return COMPRESSED.contains(CratePaths.extension(name));
    }

    /** Whether previews should treat the file as text, judging by its name. */
    public static boolean isText(String name) {
        String n = CratePaths.fileName(name);
        if (n.startsWith(".") && !n.substring(1).contains(".")) return true; // .gitignore, .bashrc, ...
        if (n.equals("Makefile") || n.equals("Dockerfile") || n.equals("LICENSE") || n.equals("README")) return true;
        return TEXT.contains(CratePaths.extension(name));
    }

    public static boolean isImage(String name) {
        return Set.of("png", "jpg", "jpeg", "gif", "bmp").contains(CratePaths.extension(name));
    }
}
