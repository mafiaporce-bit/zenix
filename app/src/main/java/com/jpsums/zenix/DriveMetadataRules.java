package com.jpsums.zenix;

final class DriveMetadataRules {
    private DriveMetadataRules() {}
    static String filenameQuery(String input) {
        String s = input.trim();
        if (s.isEmpty() || s.length()>120 || s.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Enter a filename prefix of 1–120 characters.");
        }
        return "trashed = false and name contains '" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
    static boolean isSafeFileId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,180}");
    }
}
