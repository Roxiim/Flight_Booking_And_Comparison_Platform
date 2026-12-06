package com.flightplatform.backend.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

public final class FlightCalendarDtos {
    private FlightCalendarDtos() { }
    public record DayPrice(LocalDate date, BigDecimal cheapestPrice, String currency, int availableItineraries) { }
    public record CalendarResponse(String origin, String destination, YearMonth month, int passengers,
                                   String cabinClass, LocalDate cheapestDate, List<DayPrice> days) { }
    public record AlternativeDate(LocalDate date, BigDecimal cheapestPrice, String currency, int availableItineraries,
                                  List<FlightSearchDtos.ItineraryResponse> itineraries) { }
    public record AlternativesResponse(String origin, String destination, LocalDate requestedDate, int passengers,
                                       List<AlternativeDate> alternatives) { }
}
