package com.jpsums.zenix;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.LinkedHashSet;
import java.util.Locale;

final class DraftApprovalRules {
    private static final String ADDRESS = "[A-Za-z0-9_+%.'-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private DraftApprovalRules() {}

    static String[] recipients(String value) {
        if (value == null || value.isEmpty() || value.length() > 2048 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) return null;
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String raw : value.split(",", -1)) {
            String address = raw.trim();
            if (address.length() > 254 || address.contains("..") || address.startsWith(".") ||
                    address.contains(".@") || !address.matches(ADDRESS)) return null;
            result.add(address);
            if (result.size() > 10) return null;
        }
        return result.toArray(new String[0]);
    }

    /** No guessed or extracted address from a complex, malformed, or multiple-address header. */
    static String simpleMailbox(String value) {
        if (value == null || value.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) return "";
        String text = value.trim();
        int open = text.indexOf('<');
        if (open >= 0) {
            String display = text.substring(0, open);
            if (display.indexOf('@') >= 0 || display.indexOf(',') >= 0 || display.indexOf('>') >= 0 ||
                    !text.endsWith(">") || text.indexOf('<', open + 1) >= 0) return "";
            text = text.substring(open + 1, text.length() - 1).trim();
        }
        String[] one = recipients(text);
        return one == null || one.length != 1 ? "" : one[0];
    }

    static boolean safeText(String text, int max, boolean multiline) {
        return text != null && text.length() <= max && text.codePoints().noneMatch(c ->
            (Character.isISOControl(c) && !(multiline && (c == '\n' || c == '\t'))) ||
            Character.getType(c) == Character.FORMAT);
    }

    static Long exactLocalTime(String text, ZoneId zone) {
        try {
            LocalDateTime time = LocalDateTime.parse(text.trim(), DATE);
            if (time.getYear() < 1970 || time.getYear() > 2100) return null;
            java.util.List<java.time.ZoneOffset> offsets = zone.getRules().getValidOffsets(time);
            return offsets.size() == 1 ? time.toInstant(offsets.get(0)).toEpochMilli() : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
