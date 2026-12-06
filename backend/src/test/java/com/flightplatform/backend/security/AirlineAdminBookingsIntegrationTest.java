package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Airline booking access tests use persisted entities and the real JWT security filter chain. */
@SpringBootTest
@AutoConfigureMockMvc
class AirlineAdminBookingsIntegrationTest {
    private static final String RAW_PASSWORD = "ValidPassword123!";
    private static final AtomicInteger AIRPORT_SEQUENCE = new AtomicInteger((int) (System.nanoTime() % 17_576));

    @Autowired MockMvc mvc;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired UserService userService;
    @Autowired AirlineService airlineService;
    @Autowired AircraftService aircraftService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired FlightFareService fareService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightSegmentRepository flightSegmentRepository;
    @Autowired BookingRepository bookingRepository;
    @Autowired BookingFlightRepository bookingFlightRepository;
    @Autowired PassengerRepository passengerRepository;
    @Autowired BookingSeatRepository bookingSeatRepository;
    @Autowired BookingAddonRepository bookingAddonRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired ServiceRepository serviceRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Value("${spring.application.name}") String issuer;

    @Test
    void airlineAdminsOnlySeeSegmentsOperatedByTheirAirlineForMixedConnectionsAndRoundTrips() throws Exception {
        Airline tarom = createAirline("mixed-tarom");
        Airline lufthansa = createAirline("mixed-lufthansa");
        Aircraft taromAircraft = createAircraft(tarom, "TRM");
        Aircraft lufthansaAircraft = createAircraft(lufthansa, "DLH");
        User customer = createUser(UserRole.CUSTOMER, null);
        User taromAdmin = createUser(UserRole.AIRLINE_ADMIN, tarom);
        User lufthansaAdmin = createUser(UserRole.AIRLINE_ADMIN, lufthansa);

        Airport cluj = createAirport("Cluj");
        Airport frankfurt = createAirport("Frankfurt");
        Airport newYork = createAirport("New York");
        Airport rome = createAirport("Rome");
        Airport london = createAirport("London");
        LocalDateTime base = LocalDateTime.now().plusDays(50).withSecond(0).withNano(0);

        Flight connecting = createFlight(List.of(
                segment(1, tarom, taromAircraft, cluj, frankfurt, "RO901", base, base.plusHours(2)),
                segment(2, lufthansa, lufthansaAircraft, frankfurt, newYork, "LH902", base.plusHours(3), base.plusHours(12))));
        Booking mixedConnection = createBooking(customer, "MIX" + UUID.randomUUID().toString().substring(0, 10),
                List.of(connecting), List.of("1A"));

        Flight outbound = createFlight(List.of(segment(1, tarom, taromAircraft, cluj, rome,
                "RO903", base.plusDays(2), base.plusDays(2).plusHours(2))));
        Flight returning = createFlight(List.of(segment(1, lufthansa, lufthansaAircraft, london, cluj,
                "LH904", base.plusDays(9), base.plusDays(9).plusHours(2))));
        Booking mixedRoundTrip = createBooking(customer, "RT" + UUID.randomUUID().toString().substring(0, 12),
                List.of(outbound, returning), List.of("2A", "3A"));

        String taromToken = login(taromAdmin);
        String lufthansaToken = login(lufthansaAdmin);

        mvc.perform(get("/api/v1/airline-admin/bookings").header("Authorization", bearer(taromToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookings.content[?(@.bookingReference == '%s')]".formatted(mixedConnection.getBookingReference())).isNotEmpty())
                .andExpect(jsonPath("$.bookings.content[?(@.bookingReference == '%s')]".formatted(mixedRoundTrip.getBookingReference())).isNotEmpty())
                .andExpect(jsonPath("$.bookings.content[?(@.bookingReference == '%s')].flights.length()".formatted(mixedConnection.getBookingReference())).value(1));

        mvc.perform(get("/api/v1/airline-admin/bookings/{id}", mixedConnection.getId()).header("Authorization", bearer(taromToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.flights[0].segments.length()").value(1))
                .andExpect(jsonPath("$.booking.flights[0].segments[0].flightNumber").value("RO901"))
                .andExpect(jsonPath("$.passengers[0].seats[0].flightNumber").value("RO901"))
                .andExpect(jsonPath("$.booking.totalAmount").doesNotExist());

        mvc.perform(get("/api/v1/airline-admin/bookings/{id}", mixedConnection.getId()).header("Authorization", bearer(lufthansaToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.flights[0].segments.length()").value(1))
                .andExpect(jsonPath("$.booking.flights[0].segments[0].flightNumber").value("LH902"))
                .andExpect(jsonPath("$.passengers[0].seats[0].flightNumber").value("LH902"));

        mvc.perform(get("/api/v1/airline-admin/bookings/{id}", mixedRoundTrip.getId()).header("Authorization", bearer(taromToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.flights.length()").value(1))
                .andExpect(jsonPath("$.booking.flights[0].segments[0].flightNumber").value("RO903"))
                .andExpect(jsonPath("$.payments.length()").value(0));
        mvc.perform(get("/api/v1/airline-admin/bookings/{id}", mixedRoundTrip.getId()).header("Authorization", bearer(lufthansaToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.flights.length()").value(1))
                .andExpect(jsonPath("$.booking.flights[0].segments[0].flightNumber").value("LH904"));
    }

    @Test
    void airlineServiceCatalogEnforcesOwnershipAndAllowsSameNameAcrossAirlines() throws Exception {
        Airline airlineA = createAirline("service-owner-a");
        Airline airlineB = createAirline("service-owner-b");
        User adminA = createUser(UserRole.AIRLINE_ADMIN, airlineA);
        User adminB = createUser(UserRole.AIRLINE_ADMIN, airlineB);
        User customer = createUser(UserRole.CUSTOMER, null);
        String tokenA = login(adminA), tokenB = login(adminB), customerToken = login(customer);
        String sameName = "Onboard Wi-Fi " + UUID.randomUUID().toString().substring(0, 8);

        String responseA = mvc.perform(post("/api/v1/airline-admin/services")
                        .header("Authorization", bearer(tokenA)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", sameName, "description", "Connectivity on Airline A"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Long serviceAId = objectMapper.readTree(responseA).get("id").asLong();
        String responseB = mvc.perform(post("/api/v1/airline-admin/services")
                        .header("Authorization", bearer(tokenB)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", sameName, "description", "Connectivity on Airline B"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Long serviceBId = objectMapper.readTree(responseB).get("id").asLong();

        mvc.perform(put("/api/v1/airline-admin/services/{id}", serviceAId)
                        .header("Authorization", bearer(tokenA)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", sameName + " updated", "description", "Updated by Airline A"))))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/airline-admin/services/{id}", serviceBId)
                        .header("Authorization", bearer(tokenA)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Hijacked", "description", "Not allowed"))))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/airline-admin/services/{id}", serviceBId).header("Authorization", bearer(tokenA)))
                .andExpect(status().isForbidden());

        com.flightplatform.backend.entity.Service shared = new com.flightplatform.backend.entity.Service();
        shared.setName("Shared " + UUID.randomUUID()); shared.setDescription("Global service");
        shared = serviceRepository.saveAndFlush(shared);
        mvc.perform(put("/api/v1/airline-admin/services/{id}", shared.getId())
                        .header("Authorization", bearer(tokenA)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Changed shared", "description", "Not allowed"))))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/airline-admin/services/{id}", shared.getId()).header("Authorization", bearer(tokenA)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/airline-admin/services").header("Authorization", bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Customer service", "description", "Not allowed"))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/airline-admin/services").header("Authorization", bearer(tokenA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.airlineServices[*].name").value(hasItem(sameName + " updated")))
                .andExpect(jsonPath("$.airlineServices[*].name").value(org.hamcrest.Matchers.not(hasItem(sameName))))
                .andExpect(jsonPath("$.sharedServices[*].name").value(hasItem(shared.getName())));
    }

    @Test
    void airlinePricingIsScopedAndAddonPriceChangesPreserveExistingBookingSnapshots() throws Exception {
        Airline airlineA = createAirline("pricing-a");
        Airline airlineB = createAirline("pricing-b");
        Aircraft aircraftA = createAircraft(airlineA, "PRICE-A");
        Aircraft aircraftB = createAircraft(airlineB, "PRICE-B");
        Airport origin = createAirport("Pricing origin");
        Airport destination = createAirport("Pricing destination");
        LocalDateTime departure = LocalDateTime.now().plusDays(65).withSecond(0).withNano(0);
        Flight flightA = createFlight(List.of(segment(1, airlineA, aircraftA, origin, destination,
                "PA101", departure, departure.plusHours(2))));
        Flight flightB = createFlight(List.of(segment(1, airlineB, aircraftB, origin, destination,
                "PB101", departure.plusDays(1), departure.plusDays(1).plusHours(2))));
        User customer = createUser(UserRole.CUSTOMER, null);
        User adminA = createUser(UserRole.AIRLINE_ADMIN, airlineA);
        Addon checkedBag = new Addon();
        checkedBag.setName("Pricing bag " + UUID.randomUUID()); checkedBag.setDescription("Test baggage option");
        checkedBag.setPrice(new BigDecimal("10.00")); checkedBag.setCurrency("EUR");
        checkedBag.setAddonType(AddonType.BAGGAGE); checkedBag.setBaggageWeightKg(20);
        checkedBag = addonRepository.save(checkedBag);

        Booking booking = createBooking(customer, "PR" + UUID.randomUUID().toString().substring(0, 12),
                List.of(flightA, flightB), List.of("4A", "5A"));
        BookingFlight bookingFlight = bookingFlightRepository.findByBooking_Id(booking.getId()).stream()
                .filter(row -> row.getFlight().getId().equals(flightA.getId())).findFirst().orElseThrow();
        Passenger passenger = passengerRepository.findByBooking_Id(booking.getId()).getFirst();
        // This row represents the historical booking snapshot independently of the current flight offer.
        BookingAddon snapshot = new BookingAddon(); snapshot.setBookingFlight(bookingFlight); snapshot.setPassenger(passenger);
        snapshot.setAddon(checkedBag); snapshot.setQuantity(1); snapshot.setPriceAtBooking(new BigDecimal("18.00"));
        bookingAddonRepository.save(snapshot);
        String token = login(adminA);
        String ownPath = "/api/v1/airline-admin/flights/" + flightA.getId() + "/addon-prices";
        mvc.perform(get("/api/v1/airline-admin/flights").header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flights.content[?(@.id == %d)]".formatted(flightA.getId())).isNotEmpty())
                .andExpect(jsonPath("$.flights.content[?(@.id == %d)]".formatted(flightB.getId())).isEmpty());
        Long fareId = bookingFlight.getFare().getId();
        // DA-7 (audit 03): airline admins edit the base fare through /airline-admin/flights/{id}/fare.
        mvc.perform(put("/api/v1/airline-admin/flights/" + flightA.getId() + "/fare").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("price", 145.00, "changesAllowed", false, "refundAllowed", false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(145.0)).andExpect(jsonPath("$.id").value(fareId));
        assertEquals(new BigDecimal("125.00"), bookingFlightRepository.findById(bookingFlight.getId()).orElseThrow().getPriceAtBooking());
        mvc.perform(put(ownPath + "/" + checkedBag.getId()).header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 18.00, "currency", "EUR"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(18.0));
        // A-08 (audit 03): add-on offers are read per flight; another airline's flight is refused.
        mvc.perform(get(ownPath).header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.addonId == %d)]".formatted(checkedBag.getId())).isNotEmpty());
        mvc.perform(get("/api/v1/airline-admin/flights/" + flightB.getId() + "/addon-prices").header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
        mvc.perform(put(ownPath + "/" + checkedBag.getId()).header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 24.50, "currency", "EUR"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(24.5));
        mvc.perform(post("/api/v1/airline-admin/flights/" + flightB.getId() + "/addon-prices")
                        .header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 12.00, "currency", "EUR"))))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/airline-admin/flights/" + flightB.getId() + "/addon-prices/" + checkedBag.getId())
                        .header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 12.00, "currency", "EUR"))))
                .andExpect(status().isForbidden());
        mvc.perform(put(ownPath + "/" + checkedBag.getId()).header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", -1.00, "currency", "EUR"))))
                .andExpect(status().isBadRequest());
        mvc.perform(put(ownPath + "/" + checkedBag.getId()).header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 24.50, "currency", "USD"))))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(new BigDecimal("18.00"), bookingAddonRepository.findByBookingFlight_Id(bookingFlight.getId()).getFirst().getPriceAtBooking());
        mvc.perform(get("/api/v1/flights/" + flightA.getId() + "/addons"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].price").value(24.5));
        mvc.perform(get("/api/v1/flights/" + flightB.getId() + "/addons"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].price").value(10.0));
        String tokenB = login(createUser(UserRole.AIRLINE_ADMIN, airlineB));
        mvc.perform(put("/api/v1/airline-admin/flights/" + flightB.getId() + "/addon-prices/" + checkedBag.getId())
                        .header("Authorization", bearer(tokenB)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addonId", checkedBag.getId(), "price", 12.00, "currency", "EUR"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(12.0));
        mvc.perform(get("/api/v1/flights/" + flightB.getId() + "/addons"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].price").value(12.0));
    }

    @Test
    void airlineAdminCannotReadForeignOnlyBookingOrExportAnotherAirlinesManifest() throws Exception {
        Airline airlineA = createAirline("private-a");
        Airline airlineB = createAirline("private-b");
        Aircraft aircraftB = createAircraft(airlineB, "B");
        User customer = createUser(UserRole.CUSTOMER, null);
        User adminA = createUser(UserRole.AIRLINE_ADMIN, airlineA);
        Airport origin = createAirport("Private origin");
        Airport destination = createAirport("Private destination");
        LocalDateTime departure = LocalDateTime.now().plusDays(30).withSecond(0).withNano(0);
        Flight foreignFlight = createFlight(List.of(segment(1, airlineB, aircraftB, origin, destination,
                "FX101", departure, departure.plusHours(2))));
        Booking foreignBooking = createBooking(customer, "OWN" + UUID.randomUUID().toString().substring(0, 10),
                List.of(foreignFlight), List.of("3A"));
        String token = login(adminA);

        mvc.perform(get("/api/v1/airline-admin/bookings/{id}", foreignBooking.getId()).header("Authorization", bearer(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(foreignFlight.getId()))
                        .header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/airline-admin/manifest/export").param("segmentId",
                        String.valueOf(foreignFlight.getSegments().getFirst().getId())).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
    }

    @Test
    void airlineManifestReturnsOnlyPassengerSeatsOnOwnedSegmentsAndSupportsCsvExport() throws Exception {
        Airline a = createAirline("manifest-a");
        Airline b = createAirline("manifest-b");
        Aircraft aircraftA = createAircraft(a, "MA");
        Aircraft aircraftB = createAircraft(b, "MB");
        User customer = createUser(UserRole.CUSTOMER, null);
        User adminA = createUser(UserRole.AIRLINE_ADMIN, a);
        Airport origin = createAirport("Manifest origin");
        Airport connection = createAirport("Manifest connection");
        Airport destination = createAirport("Manifest destination");
        LocalDateTime departure = LocalDateTime.now().plusDays(25).withSecond(0).withNano(0);
        Flight mixed = createFlight(List.of(segment(1, a, aircraftA, origin, connection, "MA101", departure, departure.plusHours(1)),
                segment(2, b, aircraftB, connection, destination, "MB202", departure.plusHours(2), departure.plusHours(4))));
        createBooking(customer, "MAN" + UUID.randomUUID().toString().substring(0, 10), List.of(mixed), List.of("4A"));
        String token = login(adminA);
        Long ownedSegment = mixed.getSegments().getFirst().getId();
        Long foreignSegment = mixed.getSegments().getLast().getId();

        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(mixed.getId()))
                        .header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.passengers.content.length()").value(1))
                .andExpect(jsonPath("$.passengers.content[0].flightNumber").value("MA101"))
                .andExpect(jsonPath("$.passengers.content[0].seatNumber").value("4A"));
        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(mixed.getId()))
                        .param("segmentId", String.valueOf(foreignSegment)).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/airline-admin/manifest/export").param("flightId", String.valueOf(mixed.getId()))
                        .param("segmentId", String.valueOf(ownedSegment)).header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentTypeCompatibleWith("text/csv"));
    }

    private Booking createBooking(User user, String reference, List<Flight> flights, List<String> seatNumbers) {
        Booking booking = new Booking(); booking.setUser(user); booking.setBookingReference(reference.toUpperCase());
        booking.setStatus(BookingStatus.CONFIRMED); booking.setCurrency("EUR"); booking.setTotalPrice(new BigDecimal("512.00"));
        booking = bookingRepository.save(booking);
        Passenger passenger = new Passenger(); passenger.setBooking(booking); passenger.setFirstName("Test");
        passenger.setLastName("Passenger"); passenger.setDateOfBirth(LocalDate.of(1990, 1, 1));
        passenger.setPassportNumber("DO-NOT-EXPOSE"); passenger = passengerRepository.save(passenger);
        for (int i = 0; i < flights.size(); i++) {
            Flight flight = flights.get(i);
            FlightFare fare = createFare(flight);
            BookingFlight row = new BookingFlight(); row.setBooking(booking); row.setFlight(flight); row.setFare(fare);
            row.setPriceAtBooking(fare.getPrice()); row = bookingFlightRepository.save(row);
            for (FlightSegment segment : flight.getSegments()) {
                AircraftSeat seat = new AircraftSeat(); seat.setAircraft(segment.getAircraft());
                seat.setSeatNumber(seatNumbers.get(i)); seat.setCabinClass(CabinClass.ECONOMY); seat.setSeatType(SeatType.WINDOW);
                seat.setRowNumber(Integer.parseInt(seatNumbers.get(i).replaceAll("\\D", "")));
                seat.setSeatColumn(seatNumbers.get(i).replaceAll("\\d", "")); seat.setSeatCategory(SeatCategory.STANDARD);
                seat.setAdditionalPrice(BigDecimal.ZERO); seat = aircraftSeatRepository.save(seat);
                BookingSeat bookingSeat = new BookingSeat(); bookingSeat.setBookingFlight(row); bookingSeat.setFlight(flight);
                bookingSeat.setFlightSegment(segment); bookingSeat.setPassenger(passenger); bookingSeat.setAircraftSeat(seat);
                bookingSeat.setSeatPrice(BigDecimal.ZERO); bookingSeatRepository.save(bookingSeat);
            }
        }
        Payment payment = new Payment(); payment.setBooking(booking); payment.setAmount(booking.getTotalPrice());
        payment.setCurrency("EUR"); payment.setPaymentMethod(PaymentMethod.CARD); payment.setStatus(PaymentStatus.COMPLETED);
        payment.setTransactionReference("PAY-" + UUID.randomUUID()); payment.setPaymentDate(LocalDateTime.now());
        paymentRepository.save(payment);
        return booking;
    }

    private Flight createFlight(List<FlightSegment> segments) {
        Flight flight = new Flight(); flight.setSegments(segments); flight.setStatus(FlightStatus.SCHEDULED);
        return flightService.create(flight);
    }

    private FlightFare createFare(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Base demo fare"); fare.setPrice(new BigDecimal("125.00"));
        fare.setCurrency("EUR"); fare.setPersonalItemIncluded(true); fare.setPersonalItemLengthCm(40);
        fare.setPersonalItemWidthCm(30); fare.setPersonalItemHeightCm(20); fare.setCabinBagIncluded(false);
        fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return fareService.create(flight.getId(), fare);
    }

    private FlightSegment segment(int sequence, Airline airline, Aircraft aircraft, Airport from, Airport to,
            String number, LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(sequence); segment.setAirline(airline);
        segment.setAircraft(aircraft); segment.setOriginAirport(from); segment.setDestinationAirport(to);
        segment.setFlightNumber(number); segment.setDepartureTime(departure); segment.setArrivalTime(arrival); return segment;
    }

    private Airline createAirline(String suffix) {
        Airline airline = new Airline(); airline.setName("Bookings " + suffix + " " + UUID.randomUUID());
        airline.setCode("B" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase());
        airline.setCountry("Romania"); return airlineService.create(airline);
    }

    private Aircraft createAircraft(Airline airline, String suffix) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Aircraft " + suffix);
        aircraft.setRegistrationNumber("B" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        aircraft.setTotalSeats(120); return aircraftService.create(aircraft);
    }

    private Airport createAirport(String name) {
        int n = AIRPORT_SEQUENCE.getAndIncrement() % (26 * 26 * 26);
        Airport airport = new Airport(); airport.setName(name + " " + UUID.randomUUID());
        airport.setIataCode("" + (char)('A' + n / 676) + (char)('A' + n / 26 % 26) + (char)('A' + n % 26));
        airport.setCity(name); airport.setCountry("Test"); airport.setTimezone("UTC"); return airportRepository.save(airport);
    }

    private User createUser(UserRole role, Airline airline) {
        User user = new User(); user.setFirstName("Airline"); user.setLastName(role.name());
        user.setEmail("airline-booking-" + UUID.randomUUID() + "@example.com"); user.setPassword(RAW_PASSWORD);
        user.setRole(role); user.setAirline(airline); return userService.create(user);
    }

    private String login(User user) throws Exception {
        String response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", user.getEmail(), "password", RAW_PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(response, "$.accessToken");
    }

    private static String bearer(String token) { return "Bearer " + token; }
}
