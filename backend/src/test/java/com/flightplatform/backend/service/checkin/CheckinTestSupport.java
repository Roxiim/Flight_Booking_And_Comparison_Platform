package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fixtures for the check-in phase 2 tests (every flight offers Priority Boarding at 15 €): UTC airports with ISO country codes, a 3-3 aircraft (row 1 front row +12 €,
 * row 2 extra legroom +17 €, the rest standard; standard seat 8 €), flights departing a given number of hours from now,
 * confirmed (paid) bookings and JWT logins through the real security filter.
 */
abstract class CheckinTestSupport {
    static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(31_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository addonPriceRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired BookingService bookingService;
    @Autowired PaymentService paymentService;
    @Autowired PassengerRepository passengerRepository;
    @Autowired BookingSeatRepository bookingSeatRepository;
    @Autowired BookingAddonRepository bookingAddonRepository;
    @Autowired BookingFlightRepository bookingFlightRepository;
    @Autowired PaymentRepository paymentRepository;
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    // ---------- reference data

    record Trip(Flight flight, FlightFare fare, Aircraft aircraft) {
        FlightSegment segment(int index) { return flight.getSegments().get(index); }
    }

    Airline airline() {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Checkin " + sfx); airline.setCode("K" + sfx); airline.setCountry("Romania");
        return airlineRepository.save(airline);
    }

    Airport airport(String countryCode) {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Checkin " + code); a.setIataCode(code.toString()); a.setCity("City " + code);
        a.setCountry("Country " + countryCode); a.setCountryCode(countryCode); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    /** {@code rows} rows of A–F, aisle after C. */
    Aircraft aircraft(Airline airline, int rows) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Checkin A320");
        aircraft.setRegistrationNumber("K" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase());
        aircraft.setTotalSeats(rows * 6); aircraft.setAisleAfterColumns("C");
        aircraft = aircraftRepository.save(aircraft);
        for (int row = 1; row <= rows; row++) {
            for (String column : List.of("A", "B", "C", "D", "E", "F")) {
                AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber(row + column);
                seat.setRowNumber(row); seat.setSeatColumn(column); seat.setCabinClass(CabinClass.ECONOMY);
                seat.setSeatCategory(row == 1 ? SeatCategory.FRONT_ROW : row == 2 ? SeatCategory.EXTRA_LEGROOM : SeatCategory.STANDARD);
                seat.setAdditionalPrice(new BigDecimal(row == 1 ? "12.00" : row == 2 ? "17.00" : "0.00"));
                aircraftSeatRepository.save(seat);
            }
        }
        return aircraft;
    }

    /** A direct flight (or a connection when {@code via} is given) leaving {@code hoursFromNow} from now. */
    Trip trip(Airport origin, Airport destination, long hoursFromNow, int rows, Airport... via) {
        Airline airline = airline();
        Aircraft aircraft = aircraft(airline, rows);
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursFromNow).truncatedTo(ChronoUnit.MINUTES);
        List<FlightSegment> segments = new ArrayList<>();
        Airport from = origin;
        LocalDateTime at = departure;
        List<Airport> stops = new ArrayList<>(List.of(via));
        stops.add(destination);
        int sequence = 1;
        for (Airport to : stops) {
            FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(sequence++); segment.setAirline(airline);
            segment.setAircraft(aircraft); segment.setOriginAirport(from); segment.setDestinationAirport(to);
            segment.setFlightNumber("KC" + CODES.incrementAndGet()); segment.setDepartureTime(at); segment.setArrivalTime(at.plusHours(2));
            segments.add(segment);
            from = to;
            at = at.plusHours(3);
        }
        Flight flight = new Flight(); flight.setSegments(segments); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(true);
        Trip trip = new Trip(flight, fareService.create(flight.getId(), fare), aircraft);
        offer(trip, priorityAddon(), "15.00");
        return trip;
    }

    Addon priorityAddon() {
        return addonRepository.findAll().stream().filter(a -> AddonCodes.PRIORITY_BOARDING.equals(a.getCode())).findFirst().orElseGet(() -> {
            Addon addon = new Addon(); addon.setName("Priority boarding"); addon.setDescription("Board first");
            addon.setAddonType(AddonType.SERVICE); addon.setPrice(new BigDecimal("15.00")); addon.setCurrency("EUR");
            addon.setCode(AddonCodes.PRIORITY_BOARDING);
            return addonRepository.save(addon);
        });
    }

    Addon baggageAddon() {
        Addon addon = new Addon(); addon.setName("Checked bag 23 kg " + UUID.randomUUID()); addon.setDescription("bag");
        addon.setAddonType(AddonType.BAGGAGE); addon.setBaggageWeightKg(23); addon.setPrice(new BigDecimal("30.00")); addon.setCurrency("EUR");
        return addonRepository.save(addon);
    }

    void offer(Trip trip, Addon addon, String price) {
        FlightAddonPrice offer = addonPriceRepository.findByFlight_IdAndAddon_Id(trip.flight().getId(), addon.getId()).orElseGet(FlightAddonPrice::new);
        offer.setFlight(trip.flight()); offer.setAddon(addon);
        offer.setPrice(new BigDecimal(price)); offer.setCurrency("EUR");
        addonPriceRepository.save(offer);
    }

    // ---------- accounts and bookings

    User user(UserRole role) {
        User u = new User(); u.setFirstName("Checkin"); u.setLastName("User"); u.setEmail("ci-" + UUID.randomUUID() + "@example.com");
        u.setPassword(PASSWORD); u.setRole(role); return userService.create(u);
    }

    String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("accessToken").asText();
    }

    static PassengerDtos.Request traveller(String firstName) {
        return new PassengerDtos.Request(firstName, "Tester", LocalDate.now().minusYears(30), "AB1234567", "RO", "+40712345678");
    }

    /** A paid, confirmed booking; {@code priorityFor} are passenger indexes that buy Priority Boarding. */
    Booking confirmedBooking(User customer, int passengers, List<Trip> trips, Map<Trip, List<Integer>> priorityFor) {
        List<PassengerDtos.Request> people = new ArrayList<>();
        for (int i = 0; i < passengers; i++) people.add(traveller("P" + i));
        List<BookingDtos.ItinerarySelection> selections = new ArrayList<>();
        for (Trip trip : trips) {
            List<BookingDtos.AddonSelection> addons = priorityFor.getOrDefault(trip, List.of()).stream()
                    .map(index -> new BookingDtos.AddonSelection(priorityAddon().getId(), index, 1)).toList();
            selections.add(new BookingDtos.ItinerarySelection(trip.flight().getId(), trip.fare().getId(), List.of(), addons));
        }
        Booking booking = bookingService.createBooking(customer.getId(), new BookingDtos.CreateRequest(people, selections));
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        paymentService.processSimulatedPayment(payment.getId(), true);
        return bookingService.getById(booking.getId());
    }

    Booking confirmedBooking(User customer, int passengers, Trip trip) {
        return confirmedBooking(customer, passengers, List.of(trip), Map.of());
    }

    List<Passenger> passengersOf(Booking booking) {
        return passengerRepository.findByBooking_Id(booking.getId()).stream().sorted(Comparator.comparing(Passenger::getId)).toList();
    }

    BookingFlight direction(Booking booking, Trip trip) {
        return bookingFlightRepository.findByBooking_Id(booking.getId()).stream()
                .filter(bf -> bf.getFlight().getId().equals(trip.flight().getId())).findFirst().orElseThrow();
    }

    Long seatId(Trip trip, String seatNumber) {
        return aircraftSeatRepository.findByAircraft_Id(trip.aircraft().getId()).stream()
                .filter(seat -> seat.getSeatNumber().equals(seatNumber)).findFirst().orElseThrow().getId();
    }

    // ---------- API helpers

    ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(request);
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Starts the check-in of one direction and returns the session id. */
    long start(String token, Booking booking, Trip trip) throws Exception {
        JsonNode session = read(call(post("/api/v1/bookings/{id}/checkins", booking.getId()), token,
                Map.of("bookingFlightId", direction(booking, trip).getId())));
        if (!session.hasNonNull("id")) throw new AssertionError("Check-in did not start: " + session);
        return session.get("id").asLong();
    }

    /** Confirms every passenger (with a valid passport when the direction is international). */
    void confirmAll(String token, long checkinId, Booking booking, boolean withDocument) throws Exception {
        for (Passenger p : passengersOf(booking)) {
            Map<String, Object> body = new HashMap<>(Map.of("confirmed", true));
            if (withDocument) body.put("document", passport(LocalDate.now().plusYears(5)));
            call(put("/api/v1/checkins/{id}/passengers/{pid}", checkinId, p.getId()), token, body).andExpect(status().isOk());
        }
    }

    static Map<String, Object> passport(LocalDate expiry) {
        return Map.of("type", "PASSPORT", "number", "X1234567", "nationality", "RO", "issuingCountry", "RO", "expiryDate", expiry.toString());
    }

    static Map<String, Object> declarations() {
        return Map.of("dangerousGoodsDeclared", true, "termsAccepted", true, "noRefundAcknowledged", true);
    }
}
