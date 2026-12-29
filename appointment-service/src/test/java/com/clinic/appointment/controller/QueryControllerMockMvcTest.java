package com.clinic.appointment.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.DepartmentResponse;
import com.clinic.appointment.dto.DoctorResponse;
import com.clinic.appointment.dto.ScheduleSlotResponse;
import com.clinic.appointment.service.AppointmentQueryService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// Full-context MockMvc (test profile, H2) instead of the @WebMvcTest slice:
// the slice cannot load because @EnableJpaAuditing on the main app needs the
// JPA mapping context, which slice tests exclude. Service is mocked either way.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QueryControllerMockMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AppointmentQueryService queryService;

    @Test
    void listDepartmentsReturnsOkEnvelopeWithDtoFieldsOnly() throws Exception {
        when(queryService.listDepartments())
                .thenReturn(List.of(new DepartmentResponse(1L, "FAMILY", "家醫科")));

        mockMvc.perform(get("/api/v1/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].code").value("FAMILY"))
                .andExpect(jsonPath("$.data[0].name").value("家醫科"))
                .andExpect(jsonPath("$.data[0].active").doesNotExist())
                .andExpect(jsonPath("$.data[0].createdAt").doesNotExist());
    }

    @Test
    void listDoctorsWithDepartmentReturnsDoctorsWithDepartmentInfo() throws Exception {
        when(queryService.listDoctors(1L)).thenReturn(List.of(
                new DoctorResponse(11L, "Dr. Lin", 1L, "FAMILY", "家醫科")));

        mockMvc.perform(get("/api/v1/doctors").param("departmentId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].departmentCode").value("FAMILY"))
                .andExpect(jsonPath("$.data[0].department").doesNotExist());
    }

    @Test
    void listDoctorsWithUnknownDepartmentReturns404WithCode() throws Exception {
        when(queryService.listDoctors(999L))
                .thenThrow(new NotFoundException("DEPARTMENT_NOT_FOUND", "科別不存在"));

        mockMvc.perform(get("/api/v1/doctors").param("departmentId", "999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void listScheduleSlotsReturnsDataAndPageMetadata() throws Exception {
        ScheduleSlotResponse slot = new ScheduleSlotResponse(
                101L, 1L, "FAMILY", "家醫科", 11L, "Dr. Lin",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(9, 30),
                1, 0, 1, ScheduleSlotStatus.OPEN);
        when(queryService.listScheduleSlots(isNull(), isNull(), isNull(), eq(0), eq(20), isNull()))
                .thenReturn(new PageImpl<>(List.of(slot), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/schedule-slots"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].remainingCount").value(1))
                .andExpect(jsonPath("$.data[0].capacity").value(1))
                .andExpect(jsonPath("$.data[0].doctor").doesNotExist())
                .andExpect(jsonPath("$.page.page").value(0))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.page.totalPages").value(1));
    }

    @Test
    void listScheduleSlotsWithInvalidPagingReturns400() throws Exception {
        when(queryService.listScheduleSlots(isNull(), isNull(), isNull(), eq(-1), eq(20), isNull()))
                .thenThrow(new BadRequestException("INVALID_PARAMETER", "分頁參數不正確"));

        mockMvc.perform(get("/api/v1/schedule-slots").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void listScheduleSlotsWithMalformedDateReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/schedule-slots").param("date", "2026-13-40"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void getScheduleSlotReturnsSingleResponse() throws Exception {
        ScheduleSlotResponse slot = new ScheduleSlotResponse(
                101L, 1L, "FAMILY", "家醫科", 11L, "Dr. Lin",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 3, 7, ScheduleSlotStatus.OPEN);
        when(queryService.getScheduleSlot(101L)).thenReturn(slot);

        mockMvc.perform(get("/api/v1/schedule-slots/101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.remainingCount").value(7))
                .andExpect(jsonPath("$.data.doctorName").value("Dr. Lin"));
    }

    @Test
    void getScheduleSlotWithUnknownIdReturns404WithCode() throws Exception {
        when(queryService.getScheduleSlot(999L))
                .thenThrow(new NotFoundException("SCHEDULE_SLOT_NOT_FOUND", "排班時段不存在"));

        mockMvc.perform(get("/api/v1/schedule-slots/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SCHEDULE_SLOT_NOT_FOUND"));
    }

    @Test
    void getScheduleSlotWithNonNumericIdReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/schedule-slots/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void unexpectedErrorReturns500WithoutLeakingInternals() throws Exception {
        when(queryService.listDepartments())
                .thenThrow(new RuntimeException("sensitive-internal-detail-must-not-leak"));

        mockMvc.perform(get("/api/v1/departments"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("sensitive-internal-detail-must-not-leak"))))
                .andExpect(content().string(not(containsString("RuntimeException"))));
    }
}
