package com.cvp.core.pii;

import java.util.regex.Pattern;

/**
 * Masks Indian identifiers in free text (logs, error messages). Defence in depth: code should not log
 * PII in the first place.
 */
public final class PiiMasker {
    private static final Pattern AADHAAR = Pattern.compile("(?<![0-9A-Za-z])([2-9]\\d{3})[\\s-]?(\\d{4})[\\s-]?(\\d{4})(?![0-9A-Za-z])");
    private static final Pattern PAN = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{5}\\d{4}[A-Z](?![A-Za-z0-9])");
    private static final Pattern MOBILE = Pattern.compile("(?<![0-9A-Za-z])(?:\\+?91[\\s-]?)?[6-9]\\d{9}(?![0-9A-Za-z])");
    private static final Pattern ACCOUNT = Pattern.compile("(?<![0-9A-Za-z])\\d{11,18}(?![0-9A-Za-z])");
    private static final Pattern OPAQUE_ID = Pattern.compile("(?i)^(?:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|[0-9a-f]{32,})$");

    private PiiMasker() {}

    public static String mask(String s) {
        if (s == null) return null;
        String out = AADHAAR.matcher(s).replaceAll("XXXX-XXXX-$3");
        out = PAN.matcher(out).replaceAll("[PAN]");
        out = MOBILE.matcher(out).replaceAll("[MOBILE]");
        out = ACCOUNT.matcher(out).replaceAll("[ACCOUNT]");
        return out;
    }

    public static String maskAadhaar(String number) {
        String digits = number.replaceAll("\\D", "");
        if (digits.length() != 12) throw new IllegalArgumentException("Aadhaar must be 12 digits");
        return "XXXX-XXXX-" + digits.substring(8);
    }

    /**
     * True if any string value (recursively) looks like PII. UUIDs and hex digests are skipped so
     * random ids never trip the check.
     */
    public static boolean containsPiiInValues(Object v) {
        return switch (v) {
            case null -> false;
            case java.util.Map<?, ?> m -> m.values().stream().anyMatch(PiiMasker::containsPiiInValues);
            case java.util.Collection<?> c -> c.stream().anyMatch(PiiMasker::containsPiiInValues);
            case String s -> !OPAQUE_ID.matcher(s).matches() && containsPii(s);
            default -> false;
        };
    }

    public static boolean containsPii(String s) {
        return s != null && (AADHAAR.matcher(s).find() || PAN.matcher(s).find() || MOBILE.matcher(s).find());
    }
}
