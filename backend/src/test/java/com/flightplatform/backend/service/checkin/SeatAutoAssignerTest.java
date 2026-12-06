package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.service.checkin.SeatAutoAssigner.Candidate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** §4.6 and D-CI-7: free seats for the passengers of one booking who have none, keeping the group together. */
class SeatAutoAssignerTest {
    private static final List<String> COLUMNS = List.of("A", "B", "C", "D", "E", "F");
    private static final Set<String> AISLES = Set.of("C");

    private static Candidate standard(int row, String column) {
        return new Candidate(row * 10L + column.charAt(0), row, column, true, BigDecimal.ZERO);
    }

    private static Candidate special(int row, String column, String surcharge) {
        return new Candidate(row * 10L + column.charAt(0), row, column, false, new BigDecimal(surcharge));
    }

    private static List<String> seats(List<Candidate> chosen) {
        return chosen.stream().map(c -> c.row() + c.column()).toList();
    }

    @Test
    void aGroupGetsAdjacentSeatsInOneRowWithoutCrossingTheAisle() {
        // Row 3: C and D are free but split by the aisle; D, E, F are adjacent on the same side.
        List<Candidate> free = List.of(standard(3, "A"), standard(3, "C"), standard(3, "D"), standard(3, "E"), standard(3, "F"), standard(4, "A"));
        assertEquals(List.of("3D", "3E", "3F"), seats(SeatAutoAssigner.assign(free, 3, COLUMNS, AISLES)));
    }

    @Test
    void withoutAdjacentSeatsTheGroupStaysInOneRowThenInNeighbouringRows() {
        List<Candidate> sameRow = List.of(standard(2, "A"), standard(2, "C"), standard(2, "F"), standard(5, "A"));
        assertEquals(List.of("2A", "2C"), seats(SeatAutoAssigner.assign(sameRow, 2, COLUMNS, AISLES)));

        List<Candidate> neighbours = List.of(standard(2, "A"), standard(7, "A"), standard(8, "F"), standard(12, "B"));
        assertEquals(List.of("7A", "8F"), seats(SeatAutoAssigner.assign(neighbours, 2, COLUMNS, AISLES)));
    }

    @Test
    void aColumnLetterThatIsSkippedStillCountsAsAdjacent() {
        // Wide-body layout without column I: H and J are next to each other.
        List<String> wide = List.of("A", "B", "C", "D", "E", "F", "G", "H", "J", "K");
        List<Candidate> free = List.of(standard(9, "H"), standard(9, "J"), standard(9, "A"));
        assertEquals(List.of("9H", "9J"), seats(SeatAutoAssigner.assign(free, 2, wide, Set.of("C", "G"))));
    }

    @Test
    void withoutEnoughStandardSeatsTheRestGetTheCheapestSpecialSeatsForFree() {
        List<Candidate> free = new ArrayList<>(List.of(standard(10, "A"),
                special(1, "A", "24.00"), special(2, "B", "12.00"), special(3, "C", "17.00")));
        List<Candidate> chosen = SeatAutoAssigner.assign(free, 3, COLUMNS, AISLES);
        assertEquals(List.of("10A", "2B", "3C"), seats(chosen));
    }

    @Test
    void itReturnsFewerSeatsWhenTheCabinHasNoMoreFreeSeats() {
        assertEquals(1, SeatAutoAssigner.assign(List.of(standard(1, "A")), 2, COLUMNS, AISLES).size());
        assertTrue(SeatAutoAssigner.assign(List.of(), 1, COLUMNS, AISLES).isEmpty());
        assertTrue(SeatAutoAssigner.assign(List.of(standard(1, "A")), 0, COLUMNS, AISLES).isEmpty());
    }
}
