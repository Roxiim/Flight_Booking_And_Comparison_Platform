package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.entity.SeatType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;

public final class AircraftSeatDtos {
    private AircraftSeatDtos() { }
    public record Request(@NotBlank @Size(max = 10) String seatNumber,
                          @NotNull CabinClass cabinClass, SeatType seatType,
                          com.flightplatform.backend.entity.SeatCategory category,
                          @DecimalMin("0.00") @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) java.math.BigDecimal additionalPrice,
                          @Positive Integer rowNumber,
                          @Pattern(regexp = "[A-Z]{1,3}", message = "Seat column must contain one to three letters") String seatColumn) {
        public Request(String seatNumber, CabinClass cabinClass, SeatType seatType,
                       com.flightplatform.backend.entity.SeatCategory category,
                       java.math.BigDecimal additionalPrice) {
            this(seatNumber, cabinClass, seatType, category, additionalPrice, null, null);
        }
        public Request(String seatNumber, CabinClass cabinClass, SeatType seatType) {
            this(seatNumber, cabinClass, seatType, com.flightplatform.backend.entity.SeatCategory.STANDARD, java.math.BigDecimal.ZERO, null, null);
        }
    }
    public record Response(Long id, Long aircraftId, String seatNumber, CabinClass cabinClass, SeatType seatType,
                           Integer rowNumber, String seatColumn, com.flightplatform.backend.entity.SeatCategory category,
                           java.math.BigDecimal additionalPrice) {
        public Response(Long id, Long aircraftId, String seatNumber, CabinClass cabinClass, SeatType seatType) {
            this(id, aircraftId, seatNumber, cabinClass, seatType, null, null,
                    com.flightplatform.backend.entity.SeatCategory.STANDARD, java.math.BigDecimal.ZERO);
        }
    }
}
