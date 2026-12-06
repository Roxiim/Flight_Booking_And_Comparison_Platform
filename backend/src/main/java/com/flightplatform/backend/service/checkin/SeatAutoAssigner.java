package com.flightplatform.backend.service.checkin;

import java.math.BigDecimal;
import java.util.*;

/**
 * §4.6 / D-CI-7: picks free seats for the passengers of one booking who have none on a segment. Pure function.
 * <ol>
 *   <li>STANDARD seats only, keeping the group together: adjacent seats in one row without crossing an aisle,
 *       otherwise one row, otherwise the fewest neighbouring rows (which ends in "anywhere");</li>
 *   <li>when there are not enough STANDARD seats, the rest get the cheapest free special seats (a free upgrade).</li>
 * </ol>
 * Returns fewer seats than asked only when the cabin has no more free seats.
 */
public final class SeatAutoAssigner {
    private SeatAutoAssigner() { }

    /** A free seat of the cabin; {@code surcharge} orders the special seats for the upgrade. */
    public record Candidate(long seatId, int row, String column, boolean standard, BigDecimal surcharge) { }

    /**
     * @param columns every seat column of the aircraft in cabin order (adjacency is by position, so a skipped letter
     *                such as I does not split H and J)
     * @param aisleAfterColumns columns followed by an aisle
     */
    public static List<Candidate> assign(List<Candidate> free, int count, List<String> columns, Set<String> aisleAfterColumns) {
        if (count <= 0 || free.isEmpty()) return List.of();
        Comparator<Candidate> byPosition = Comparator.comparingInt(Candidate::row).thenComparingInt(c -> position(columns, c.column()));
        List<Candidate> standard = free.stream().filter(Candidate::standard).sorted(byPosition).toList();
        if (standard.size() >= count) return group(standard, count, columns, aisleAfterColumns);
        List<Candidate> result = new ArrayList<>(standard);
        free.stream().filter(c -> !c.standard())
                .sorted(Comparator.comparing(Candidate::surcharge, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(byPosition))
                .limit(count - standard.size()).forEach(result::add);
        return List.copyOf(result);
    }

    private static List<Candidate> group(List<Candidate> seats, int count, List<String> columns, Set<String> aisles) {
        TreeMap<Integer, List<Candidate>> rows = new TreeMap<>();
        seats.forEach(seat -> rows.computeIfAbsent(seat.row(), ignored -> new ArrayList<>()).add(seat));
        // 1. adjacent seats in one row, on one side of an aisle
        for (List<Candidate> row : rows.values()) {
            List<Candidate> run = new ArrayList<>();
            for (Candidate seat : row) {
                if (!run.isEmpty() && !adjacent(run.getLast(), seat, columns, aisles)) run = new ArrayList<>();
                run.add(seat);
                if (run.size() == count) return List.copyOf(run);
            }
        }
        // 2. one row; 3. the fewest neighbouring rows (the widest span is "anywhere")
        int span = rows.lastKey() - rows.firstKey() + 1;
        for (int width = 1; width <= span; width++) {
            for (int first : rows.keySet()) {
                List<Candidate> window = new ArrayList<>();
                rows.subMap(first, true, first + width - 1, true).values().forEach(window::addAll);
                if (window.size() >= count) return List.copyOf(window.subList(0, count));
            }
        }
        return List.copyOf(seats.subList(0, Math.min(count, seats.size())));
    }

    private static boolean adjacent(Candidate left, Candidate right, List<String> columns, Set<String> aisles) {
        return position(columns, right.column()) == position(columns, left.column()) + 1 && !aisles.contains(left.column());
    }

    private static int position(List<String> columns, String column) {
        int index = columns.indexOf(column);
        return index >= 0 ? index : columns.size() + column.hashCode() % 1000;
    }
}
