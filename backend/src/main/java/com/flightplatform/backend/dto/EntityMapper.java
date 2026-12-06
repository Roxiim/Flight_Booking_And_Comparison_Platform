package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.*;

public final class EntityMapper {
    private EntityMapper() { }

    public static Airline airline(AirlineDtos.Request request) {
        Airline value = new Airline(); value.setName(request.name()); value.setCode(request.code()); value.setCountry(request.country());
        value.setWebsite(request.website()); value.setSupportEmail(request.supportEmail()); return value;
    }
    public static User user(UserDtos.CreateRequest request) {
        User value = new User(); value.setFirstName(request.firstName()); value.setLastName(request.lastName()); value.setEmail(request.email());
        value.setPassword(request.password()); value.setPhoneNumber(request.phoneNumber()); value.setRole(request.role()); value.setAirline(airlineRef(request.airlineId())); value.setActive(request.active()); return value;
    }
    public static User user(UserDtos.UpdateRequest request) {
        User value = new User(); value.setFirstName(request.firstName()); value.setLastName(request.lastName()); value.setEmail(request.email());
        value.setPassword(request.password()); value.setPhoneNumber(request.phoneNumber()); value.setRole(request.role()); value.setAirline(airlineRef(request.airlineId())); value.setActive(request.active()); return value;
    }
    public static Airport airport(AirportDtos.Request request) {
        Airport value = new Airport(); value.setName(request.name()); value.setIataCode(request.iataCode()); value.setCity(request.city());
        value.setCountry(request.country()); value.setTimezone(request.timezone()); value.setCountryCode(request.countryCode()); return value;
    }
    public static Aircraft aircraft(AircraftDtos.Request request) {
        Aircraft value = new Aircraft(); value.setAirline(airlineRef(request.airlineId())); value.setModel(request.model());
        value.setRegistrationNumber(request.registrationNumber()); value.setTotalSeats(request.totalSeats());
        value.setAisleAfterColumns(request.aisleAfterColumns()); value.setStandardSeatPrice(request.standardSeatPrice()); return value;
    }
    public static AircraftSeat aircraftSeat(AircraftSeatDtos.Request request) {
        AircraftSeat value = new AircraftSeat(); value.setSeatNumber(request.seatNumber()); value.setCabinClass(request.cabinClass());
        value.setSeatType(request.seatType()); value.setSeatCategory(request.category());
        value.setAdditionalPrice(request.additionalPrice()); value.setRowNumber(request.rowNumber() == null ? 0 : request.rowNumber());
        value.setSeatColumn(request.seatColumn()); return value;
    }
    public static Flight flight(FlightDtos.Request request) {
        Flight value = new Flight(); value.setAirline(airlineRef(request.airlineId())); value.setAircraft(aircraftRef(request.aircraftId()));
        value.setOriginAirport(airportRef(request.originAirportId())); value.setDestinationAirport(airportRef(request.destinationAirportId()));
        value.setFlightNumber(request.flightNumber()); value.setDepartureTime(request.departureTime()); value.setArrivalTime(request.arrivalTime());
        value.setNumberOfStops(request.numberOfStops()); value.setStatus(request.status());
        if (request.segments() != null) {
            value.setSegments(request.segments().stream().map(EntityMapper::flightSegment).collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new)));
        }
        return value;
    }
    private static FlightSegment flightSegment(FlightDtos.SegmentRequest request) {
        FlightSegment value = new FlightSegment(); value.setSequenceNumber(request.sequenceNumber());
        value.setAirline(airlineRef(request.airlineId())); value.setAircraft(aircraftRef(request.aircraftId()));
        value.setOriginAirport(airportRef(request.originAirportId())); value.setDestinationAirport(airportRef(request.destinationAirportId()));
        value.setFlightNumber(request.flightNumber()); value.setDepartureTime(request.departureTime()); value.setArrivalTime(request.arrivalTime());
        return value;
    }
    public static FlightFare fare(FlightFareDtos.Request request) {
        FlightFare value = new FlightFare(); value.setFareName(request.fareName()); value.setPrice(request.price()); value.setCurrency(request.currency());
        value.setPersonalItemIncluded(request.personalItemIncluded()); value.setCabinBagIncluded(request.cabinBagIncluded());
        value.setCheckedBagsIncluded(request.checkedBagsIncluded()); value.setCheckedBagWeightKg(request.checkedBagWeightKg());
        value.setChangesAllowed(request.changesAllowed()); value.setRefundAllowed(request.refundAllowed()); return value;
    }
    public static com.flightplatform.backend.entity.Service service(ServiceDtos.Request request) {
        com.flightplatform.backend.entity.Service value = new com.flightplatform.backend.entity.Service();
        value.setName(request.name()); value.setDescription(request.description()); return value;
    }
    public static Passenger passenger(PassengerDtos.Request request) {
        Passenger value = new Passenger(); value.setFirstName(request.firstName()); value.setLastName(request.lastName()); value.setDateOfBirth(request.dateOfBirth());
        value.setPassportNumber(request.passportNumber()); value.setNationality(request.nationality());
        value.setPhoneNumber(request.phoneNumber()); return value;
    }
    public static Addon addon(AddonDtos.Request request) {
        Addon value = new Addon(); value.setName(request.name()); value.setDescription(request.description()); value.setPrice(request.price());
        value.setCurrency(request.currency()); value.setAddonType(request.addonType()); value.setBaggageWeightKg(request.baggageWeightKg()); return value;
    }

    private static Airline airlineRef(Long id) { if (id == null) return null; Airline value = new Airline(); value.setId(id); return value; }
    private static Aircraft aircraftRef(Long id) { if (id == null) return null; Aircraft value = new Aircraft(); value.setId(id); return value; }
    private static Airport airportRef(Long id) { if (id == null) return null; Airport value = new Airport(); value.setId(id); return value; }
}
