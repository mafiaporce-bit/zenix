package com.jpsums.zenix;
final class ShiftBriefingRules {
    private ShiftBriefingRules() {}
    static boolean overlaps(long start, long end, long a, long b) {
        return start < end && a < b && start < b && a < end;
    }
}
