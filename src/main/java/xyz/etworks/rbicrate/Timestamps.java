package xyz.etworks.rbicrate;

import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** ISO-8601 timestamps as the manifest writes them: UTC, whole seconds, e.g. {@code 2026-12-13T09:30:00Z}. */
public final class Timestamps {

    private Timestamps() {
    }

    /** Now, to the second. */
    public static String now() {
        return format(Instant.now());
    }

    public static String format(Instant t) {
        return t.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    public static String format(FileTime t) {
        return format(t.toInstant());
    }

    /** Whether {@code s} is an RFC 3339 date-time (what JSON Schema's {@code date-time} format means). */
    public static boolean isValid(String s) {
        if (s == null) return false;
        try {
            OffsetDateTime.parse(s);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    /** Parses an RFC 3339 timestamp. */
    public static Instant parse(String s) {
        return OffsetDateTime.parse(s).toInstant();
    }

    static String require(String s, String what) {
        if (!isValid(s)) throw new IllegalArgumentException("Bad " + what + ": \"" + s + "\" is not an ISO-8601 date-time");
        return s;
    }
}
