package com.bdone.matcher;

import java.util.List;

/**
 * Score for one pair of listings.
 *
 * @param blocked   a hard rule says these are different events; score is 0
 * @param reschedule same teams + venue, different date, one side postponed / make-up:
 *                   a "possible reschedule" link for a human, never a merge
 */
public record PairScore(String a, String b, double score, boolean blocked, boolean reschedule, List<String> reasons) {

    public String describe() {
        return a + " ~ " + b + " " + String.format("%.2f", score) + ": " + String.join("; ", reasons);
    }
}
