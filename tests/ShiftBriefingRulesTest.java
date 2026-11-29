package com.jpsums.zenix;
public final class ShiftBriefingRulesTest {
    public static void main(String[] args) {
        boolean[] outcomes = {
            ShiftBriefingRules.overlaps(10,20,0,11),
            ShiftBriefingRules.overlaps(10,20,11,19),
            ShiftBriefingRules.overlaps(10,20,19,30),
            ShiftBriefingRules.overlaps(10,20,0,30),
            !ShiftBriefingRules.overlaps(10,20,0,10),
            !ShiftBriefingRules.overlaps(10,20,20,30),
            !ShiftBriefingRules.overlaps(10,20,12,12),
            !ShiftBriefingRules.overlaps(20,10,0,30)
        };
        for(boolean v:outcomes) if(!v) throw new AssertionError("Invalid overlap");
        System.out.println("Eight shift calendar overlap cases passed.");
    }
}
