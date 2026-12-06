package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.entity.Booking;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.service.BookingService;
import com.flightplatform.backend.service.PassengerService;
import com.flightplatform.backend.service.TicketQrService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.flightplatform.backend.security.AuthorizationService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = BookingController.class)
@AutoConfigureMockMvc(addFilters = false)
class BookingControllerTest {
 @Autowired MockMvc mvc;
 @MockitoBean BookingService bookingService;
 @MockitoBean PassengerService passengerService;
 @MockitoBean AuthorizationService authorization;
 @MockitoBean TicketQrService ticketQrService;

 @WithMockUser(roles = "CUSTOMER")
 @Test void createsBookingAndReturnsLocationAndSummary() throws Exception {
  Booking booking=new Booking(); booking.setId(21L); booking.setUser(new com.flightplatform.backend.entity.User());
  booking.getUser().setId(8L); booking.setBookingReference("ABC12345"); booking.setStatus(BookingStatus.PENDING);
  booking.setTotalPrice(new BigDecimal("125.00")); booking.setCurrency("EUR"); booking.setCreatedAt(LocalDateTime.now());
  when(bookingService.createBooking(eq(8L),any(BookingDtos.CreateRequest.class))).thenReturn(booking);
  when(authorization.currentUserId()).thenReturn(8L);
  when(bookingService.summary(booking)).thenReturn(com.flightplatform.backend.dto.DtoMapper.booking(booking, true, null));
  mvc.perform(post("/api/v1/bookings").contentType("application/json")
      .content("{\"passengers\":[{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1815-12-10\",\"phoneNumber\":\"+44 7700 900123\"}],\"itineraries\":[{\"flightId\":3,\"fareId\":4,\"segments\":[{\"segmentId\":5,\"seats\":[{\"passengerIndex\":0,\"aircraftSeatId\":6}]}]}]}"))
    .andExpect(status().isCreated()).andExpect(header().string("Location",org.hamcrest.Matchers.endsWith("/api/v1/bookings/21")))
    .andExpect(jsonPath("$.bookingReference").value("ABC12345"))
    .andExpect(jsonPath("$.totalPrice").value(125.00));
  verify(bookingService).createBooking(eq(8L),any(BookingDtos.CreateRequest.class));
 }

 @WithMockUser(roles = "CUSTOMER")
 @Test void rejectsPassengerWithoutPhoneNumberBeforeCreatingBooking() throws Exception {
  mvc.perform(post("/api/v1/bookings").contentType("application/json")
      .content("{\"passengers\":[{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1815-12-10\"}],\"itineraries\":[{\"flightId\":3,\"fareId\":4,\"segments\":[{\"segmentId\":5,\"seats\":[{\"passengerIndex\":0,\"aircraftSeatId\":6}]}]}]}"))
    .andExpect(status().isBadRequest())
    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
  verifyNoInteractions(bookingService);
 }

 @WithMockUser(roles = "CUSTOMER")
 @Test void rejectsImpossiblePassengerCalendarDate() throws Exception {
  mvc.perform(post("/api/v1/bookings").contentType("application/json")
      .content("{\"passengers\":[{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\",\"dateOfBirth\":\"1815-02-31\",\"phoneNumber\":\"+447700900123\"}],\"itineraries\":[{\"flightId\":3,\"fareId\":4,\"segments\":[{\"segmentId\":5,\"seats\":[{\"passengerIndex\":0,\"aircraftSeatId\":6}]}]}]}"))
    .andExpect(status().isBadRequest());
  verifyNoInteractions(bookingService);
 }
}
