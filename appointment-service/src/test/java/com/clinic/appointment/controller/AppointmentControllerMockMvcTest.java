package com.clinic.appointment.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ConflictException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.dto.AppointmentHistoryResponse;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.service.AppointmentCommandService;
import com.clinic.appointment.service.AppointmentQueryService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// Full-context MockMvc (test profile, H2) like QueryControllerMockMvcTest.
// Services are mocked; the controller's header parsing, @Valid body binding,
// optional-body handling and the global exception mapping are what's exercised here.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AppointmentControllerMockMvcTest {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AppointmentCommandService commandService;

    @MockitoBean
    private AppointmentQueryService queryService;

    private AppointmentResponse bookedResponse() {
        return new AppointmentResponse(
                201L, 101L, 1L, AppointmentStatus.BOOKED,
                "家醫科", "Dr. Lin",
                LocalDate.of(2027, 1, 5), LocalTime.of(9, 0), LocalTime.of(9, 30),
                LocalDateTime.of(2026, 12, 30, 11, 0), null,
                LocalDateTime.of(2026, 12, 30, 11, 0), LocalDateTime.of(2026, 12, 30, 11, 0));
    }

    private AppointmentResponse withStatus(AppointmentStatus status) {
        AppointmentResponse base = bookedResponse();
        return new AppointmentResponse(
                base.id(), base.scheduleSlotId(), base.patientId(), status,
                base.departmentNameSnapshot(), base.doctorNameSnapshot(),
                base.slotDateSnapshot(), base.startTimeSnapshot(), base.endTimeSnapshot(),
                base.bookedAt(),
                status == AppointmentStatus.CANCELLED ? LocalDateTime.of(2026, 12, 30, 12, 0) : null,
                base.createdAt(), base.updatedAt());
    }

    // ---------- create ----------

    @Test
    void createReturns201WithBookedResponseAndUsesHeaderPatientId() throws Exception {
        when(commandService.createAppointment(1L, 101L)).thenReturn(bookedResponse());

        // patientId in the body must not be trusted/used — identity is the header only.
        mockMvc.perform(post("/api/v1/appointments")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON)
                        .content("{\"scheduleSlotId\":101,\"patientId\":999}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.id").value(201))
                .andExpect(jsonPath("$.data.scheduleSlotId").value(101))
                .andExpect(jsonPath("$.data.patientId").value(1))
                .andExpect(jsonPath("$.data.status").value("BOOKED"))
                .andExpect(jsonPath("$.data.departmentNameSnapshot").value("家醫科"))
                .andExpect(jsonPath("$.data.doctorNameSnapshot").value("Dr. Lin"))
                .andExpect(jsonPath("$.data.slotDateSnapshot").value("2027-01-05"))
                .andExpect(jsonPath("$.data.bookedAt").value("2026-12-30T11:00:00"));

        verify(commandService).createAppointment(1L, 101L);
    }

    @Test
    void createWithMissingOrInvalidHeaderReturns400() throws Exception {
        // Missing header.
        mockMvc.perform(post("/api/v1/appointments")
                        .contentType(JSON).content("{\"scheduleSlotId\":101}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").exists());

        // Zero, negative and non-numeric header values.
        for (String bad : List.of("0", "-2", "abc", "1.5")) {
            mockMvc.perform(post("/api/v1/appointments")
                            .header("X-Patient-Id", bad)
                            .contentType(JSON).content("{\"scheduleSlotId\":101}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        }
        verify(commandService, never()).createAppointment(any(), any());
    }

    @Test
    void createWithInvalidScheduleSlotIdReturns400() throws Exception {
        for (String body : List.of("{}", "{\"scheduleSlotId\":0}", "{\"scheduleSlotId\":-3}")) {
            mockMvc.perform(post("/api/v1/appointments")
                            .header("X-Patient-Id", "1")
                            .contentType(JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        }
        verify(commandService, never()).createAppointment(any(), any());
    }

    @Test
    void createErrorsMapTo404And409EnvelopeWithoutLeakingInternals() throws Exception {
        when(commandService.createAppointment(1L, 999L))
                .thenThrow(new NotFoundException("SCHEDULE_SLOT_NOT_FOUND", "排班時段不存在"));
        mockMvc.perform(post("/api/v1/appointments")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"scheduleSlotId\":999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("SCHEDULE_SLOT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("排班時段不存在"));

        when(commandService.createAppointment(1L, 101L))
                .thenThrow(new ConflictException("SCHEDULE_SLOT_FULL", "此排班時段已額滿"));
        mockMvc.perform(post("/api/v1/appointments")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"scheduleSlotId\":101}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_SLOT_FULL"));

        when(commandService.createAppointment(1L, 102L))
                .thenThrow(new ConflictException("DUPLICATE_APPOINTMENT", "您已在此排班時段掛號，不可重複掛號"));
        mockMvc.perform(post("/api/v1/appointments")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"scheduleSlotId\":102}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_APPOINTMENT"));
    }

    @Test
    void createOptimisticLockConflictMapsTo409BookingConflictWithoutLeak() throws Exception {
        when(commandService.createAppointment(1L, 101L))
                .thenThrow(new ObjectOptimisticLockingFailureException("ScheduleSlot", 101L));

        mockMvc.perform(post("/api/v1/appointments")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"scheduleSlotId\":101}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("BOOKING_CONFLICT"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(content().string(not(containsString("ObjectOptimisticLockingFailureException"))))
                .andExpect(content().string(not(containsString("org.springframework"))))
                .andExpect(content().string(not(containsString("StackTrace"))));
    }

    // ---------- my appointments ----------

    @Test
    void listMyAppointmentsReturnsDataAndPageMetadata() throws Exception {
        when(queryService.listMyAppointments(eq(1L), isNull(), eq(0), eq(20), isNull()))
                .thenReturn(new PageImpl<>(List.of(bookedResponse()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/appointments/me").header("X-Patient-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].status").value("BOOKED"))
                .andExpect(jsonPath("$.page.page").value(0))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void listMyAppointmentsForwardsStatusAndPagingAndSort() throws Exception {
        when(queryService.listMyAppointments(eq(1L), eq("BOOKED"), eq(1), eq(5), eq("bookedAt,desc")))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 5), 0));

        mockMvc.perform(get("/api/v1/appointments/me")
                        .header("X-Patient-Id", "1")
                        .param("status", "BOOKED").param("page", "1").param("size", "5")
                        .param("sort", "bookedAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void listMyAppointmentsInvalidParamsReturn400() throws Exception {
        when(queryService.listMyAppointments(eq(1L), eq("FOO"), eq(0), eq(20), isNull()))
                .thenThrow(new BadRequestException("INVALID_PARAMETER", "status 只允許 BOOKED、CHECKED_IN、COMPLETED、CANCELLED"));
        mockMvc.perform(get("/api/v1/appointments/me")
                        .header("X-Patient-Id", "1").param("status", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        when(queryService.listMyAppointments(eq(1L), isNull(), eq(0), eq(20), eq("patientId")))
                .thenThrow(new BadRequestException("INVALID_SORT", "不支援的排序參數"));
        mockMvc.perform(get("/api/v1/appointments/me")
                        .header("X-Patient-Id", "1").param("sort", "patientId"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));

        // Missing header is also 400 (service not consulted).
        mockMvc.perform(get("/api/v1/appointments/me"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    // ---------- single / history ----------

    @Test
    void getMyAppointmentOwnerSucceedsOtherReturns403MissingReturns404() throws Exception {
        when(queryService.getMyAppointment(1L, 201L)).thenReturn(bookedResponse());
        mockMvc.perform(get("/api/v1/appointments/201").header("X-Patient-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(201));

        when(queryService.getMyAppointment(2L, 201L))
                .thenThrow(new ForbiddenException("FORBIDDEN", "無權存取此預約"));
        mockMvc.perform(get("/api/v1/appointments/201").header("X-Patient-Id", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(content().string(not(containsString("Dr. Lin"))))
                .andExpect(content().string(not(containsString("家醫科"))));

        when(queryService.getMyAppointment(1L, 999L))
                .thenThrow(new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
        mockMvc.perform(get("/api/v1/appointments/999").header("X-Patient-Id", "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
    }

    @Test
    void listHistoryReturnsRowsOtherReturns403MissingReturns404() throws Exception {
        var booked = new AppointmentHistoryResponse(301L, 201L, null, AppointmentStatus.BOOKED,
                "PATIENT:1", null, LocalDateTime.of(2026, 12, 30, 11, 0));
        var cancelled = new AppointmentHistoryResponse(302L, 201L, AppointmentStatus.BOOKED,
                AppointmentStatus.CANCELLED, "PATIENT:1", "臨時有事",
                LocalDateTime.of(2026, 12, 30, 12, 0));
        when(queryService.listMyAppointmentHistory(1L, 201L)).thenReturn(List.of(booked, cancelled));

        mockMvc.perform(get("/api/v1/appointments/201/history").header("X-Patient-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].toStatus").value("BOOKED"))
                .andExpect(jsonPath("$.data[0].fromStatus").doesNotExist())
                .andExpect(jsonPath("$.data[1].toStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.data[1].changedBy").value("PATIENT:1"));

        when(queryService.listMyAppointmentHistory(2L, 201L))
                .thenThrow(new ForbiddenException("FORBIDDEN", "無權存取此預約"));
        mockMvc.perform(get("/api/v1/appointments/201/history").header("X-Patient-Id", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        when(queryService.listMyAppointmentHistory(1L, 999L))
                .thenThrow(new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
        mockMvc.perform(get("/api/v1/appointments/999/history").header("X-Patient-Id", "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
    }

    // ---------- actions ----------

    @Test
    void cancelWithReasonAndWithoutBodyBothSucceed() throws Exception {
        when(commandService.cancelAppointment(1L, 201L, "臨時有事"))
                .thenReturn(withStatus(AppointmentStatus.CANCELLED));
        mockMvc.perform(post("/api/v1/appointments/201/cancel")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"reason\":\"臨時有事\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledAt").exists());

        // Body omitted entirely.
        when(commandService.cancelAppointment(1L, 201L, null))
                .thenReturn(withStatus(AppointmentStatus.CANCELLED));
        mockMvc.perform(post("/api/v1/appointments/201/cancel")
                        .header("X-Patient-Id", "1"))
                .andExpect(status().isOk());
        verify(commandService).cancelAppointment(1L, 201L, null);
    }

    @Test
    void cancelErrorsMapTo400403404409() throws Exception {
        when(commandService.cancelAppointment(2L, 201L, null))
                .thenThrow(new ForbiddenException("FORBIDDEN", "無權操作此預約"));
        mockMvc.perform(post("/api/v1/appointments/201/cancel").header("X-Patient-Id", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        when(commandService.cancelAppointment(1L, 999L, null))
                .thenThrow(new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
        mockMvc.perform(post("/api/v1/appointments/999/cancel").header("X-Patient-Id", "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));

        when(commandService.cancelAppointment(1L, 201L, null))
                .thenThrow(new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已預約（BOOKED）狀態的預約可以取消"));
        mockMvc.perform(post("/api/v1/appointments/201/cancel").header("X-Patient-Id", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATUS"));

        when(commandService.cancelAppointment(1L, 201L, "x".repeat(501)))
                .thenThrow(new BadRequestException("INVALID_PARAMETER", "reason 長度不可超過 500 字"));
        mockMvc.perform(post("/api/v1/appointments/201/cancel")
                        .header("X-Patient-Id", "1")
                        .contentType(JSON).content("{\"reason\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void checkInWithoutHeaderOrBodySucceedsAndConflictMaps409() throws Exception {
        when(commandService.checkInAppointment(201L, null))
                .thenReturn(withStatus(AppointmentStatus.CHECKED_IN));
        mockMvc.perform(post("/api/v1/appointments/201/check-in"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CHECKED_IN"));

        when(commandService.checkInAppointment(201L, "已到"))
                .thenReturn(withStatus(AppointmentStatus.CHECKED_IN));
        mockMvc.perform(post("/api/v1/appointments/201/check-in")
                        .contentType(JSON).content("{\"reason\":\"已到\"}"))
                .andExpect(status().isOk());

        when(commandService.checkInAppointment(202L, null))
                .thenThrow(new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已預約（BOOKED）狀態的預約可以報到"));
        mockMvc.perform(post("/api/v1/appointments/202/check-in"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATUS"));
    }

    @Test
    void completeWithoutHeaderOrBodySucceedsAndConflictMaps409() throws Exception {
        when(commandService.completeAppointment(201L, null))
                .thenReturn(withStatus(AppointmentStatus.COMPLETED));
        mockMvc.perform(post("/api/v1/appointments/201/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        when(commandService.completeAppointment(202L, null))
                .thenThrow(new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已報到（CHECKED_IN）狀態的預約可以完成看診"));
        mockMvc.perform(post("/api/v1/appointments/202/complete"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_APPOINTMENT_STATUS"));

        when(commandService.completeAppointment(999L, null))
                .thenThrow(new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
        mockMvc.perform(post("/api/v1/appointments/999/complete"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
    }
}
