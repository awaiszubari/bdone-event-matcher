package com.bdone.matcher;

import com.bdone.matcher.MatchResult.CanonicalEvent;
import com.bdone.matcher.MatchResult.Member;
import com.bdone.matcher.MatchResult.ReviewItem;

/** Plain-text version of the result, printed on startup so the grouping can be read without curl. */
public final class Report {

    private Report() {}

    public static String render(MatchResult r) {
        StringBuilder sb = new StringBuilder();
        MatchResult.Summary s = r.summary();
        sb.append("\n================ EVENT MATCH REPORT ================\n");
        sb.append(String.format("%d listings -> %d canonical events (%d auto-merged, %d need review, %d singletons), %d review items%n",
                s.listings(), s.events(), s.autoMerged(), s.needsReview(), s.singletons(), s.reviewItems()));
        sb.append(String.format("Auto-merge >= %.2f, review >= %.2f, below that = unrelated%n", s.autoMergeThreshold(), s.reviewThreshold()));

        for (CanonicalEvent e : r.events()) {
            sb.append("\n").append(e.eventId()).append("  ").append(e.decision())
                    .append(e.confidence() == null ? "" : String.format("  confidence %.2f", e.confidence())).append('\n');
            sb.append("  ").append(e.title()).append(e.league() == null ? "" : " [" + e.league() + "]").append('\n');
            sb.append("  ").append(e.venue()).append(" | ").append(e.startLocal()).append(" | ").append(e.startUtc())
                    .append(" | ").append(e.status()).append('\n');
            for (Member m : e.members()) {
                sb.append(String.format("    - %-12s %-8s %-55s %s%s%n", m.feed(), m.id(), '"' + m.rawTitle() + '"',
                        m.rawStart(), m.timeZoneInferred() ? "  (time zone inferred)" : ""));
                for (String n : m.notes()) {
                    sb.append("        . ").append(n).append('\n');
                }
            }
            for (String n : e.notes()) {
                sb.append("    * ").append(n).append('\n');
            }
        }

        sb.append("\n---------------- REVIEW QUEUE ----------------\n");
        if (r.reviewQueue().isEmpty()) {
            sb.append("(empty)\n");
        }
        for (ReviewItem ri : r.reviewQueue()) {
            sb.append(String.format("%s  %s  %s <-> %s  score %.2f%n", ri.reviewId(), ri.kind(), ri.eventA(), ri.eventB(), ri.score()));
            sb.append("  Q: ").append(ri.question()).append('\n');
            for (String p : ri.pairReasons()) {
                sb.append("    ").append(p).append('\n');
            }
        }
        sb.append("====================================================\n");
        return sb.toString();
    }
}
