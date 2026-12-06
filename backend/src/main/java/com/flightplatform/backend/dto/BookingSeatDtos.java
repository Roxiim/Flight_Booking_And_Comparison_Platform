package com.flightplatform.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.entity.SeatType;
import java.util.List;

public final class BookingSeatDtos {
    private BookingSeatDtos() { }
    public record Request(@NotNull Long passengerId, @NotNull Long aircraftSeatId,
                          @DecimalMin("0.00") BigDecimal seatPrice) { }
    public record Response(Long id, Long bookingFlightId, Long flightId, Long flightSegmentId,
                           Integer segmentSequenceNumber, Long passengerId,
                           String passengerName, Long aircraftSeatId, String seatNumber,
                           BigDecimal seatPrice, com.flightplatform.backend.entity.SeatType seatType,
                           com.flightplatform.backend.entity.SeatCategory category) { }
    public record SeatMapResponse(Long flightId, Long segmentId, Integer sequenceNumber,
                                  Long aircraftId, String aircraftModel, String aisleAfterColumns,
                                  List<SeatAvailability> seats) {
        public SeatMapResponse(Long flightId, Long segmentId, Integer sequenceNumber, Long aircraftId,
                               List<SeatAvailability> seats) {
            this(flightId, segmentId, sequenceNumber, aircraftId, null, "C", seats);
        }
    }
    public record SeatAvailability(Long aircraftSeatId, String seatNumber, CabinClass cabinClass,
                                   SeatType seatType, boolean available, Integer rowNumber, String seatColumn,
                                   com.flightplatform.backend.entity.SeatCategory category,
                                   BigDecimal additionalPrice, BigDecimal price, BigDecimal surcharge,
                                   BigDecimal priorityPrice) {
        /** V13: {@code price} = aircraft standard seat price + {@code surcharge}; with Priority Boarding only the surcharge. */
        public SeatAvailability(Long aircraftSeatId, String seatNumber, CabinClass cabinClass, SeatType seatType, boolean available) {
            this(aircraftSeatId, seatNumber, cabinClass, seatType, available, null, null,
                    com.flightplatform.backend.entity.SeatCategory.STANDARD, BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }
}
