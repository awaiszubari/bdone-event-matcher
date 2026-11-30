package com.bdone.matcher;

/**
 * One raw row from a partner feed, mapped onto a common shape but NOT interpreted yet.
 *
 * @param feed     short feed code: A (TicketSource), B (SeatMart), C (GateList)
 * @param id       the partner's own id (TS-101, SM-4401, GL-17)
 * @param title    raw title / name / headline
 * @param venue    raw venue text
 * @param start    raw start time text, exactly as the partner sent it
 * @param zone     raw zone text (IANA name, short label, or blank)
 * @param status   raw status (blank when the feed has no status column)
 * @param flags    raw flags (blank when the feed has none)
 */
public record Listing(String feed, String id, String title, String venue,
                      String start, String zone, String status, String flags) {

    public String feedName() {
        return switch (feed) {
            case "A" -> "TicketSource";
            case "B" -> "SeatMart";
            case "C" -> "GateList";
            default -> feed;
        };
    }
}
