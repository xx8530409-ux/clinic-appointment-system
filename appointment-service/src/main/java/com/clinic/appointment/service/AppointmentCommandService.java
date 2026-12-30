package com.clinic.appointment.service;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ConflictException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentHistory;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.repository.AppointmentHistoryRepository;
import com.clinic.appointment.repository.AppointmentRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Write rules for the patient booking flow (stage 3B): create, cancel,
 * check-in and complete. Every multi-step change runs in a single
 * transaction, so a failure rolls back everything (seat count, appointment
 * and history stay consistent).
 *
 * <p>Patient identity in stage 3B comes from the temporary
 * {@code X-Patient-Id} header (see controller) — a local-demo stand-in only,
 * not real authentication. Stage 5 must replace it with the Keycloak JWT
 * {@code sub} mapped to {@code Patient.keycloakSubject}, then to patientId;
 * a patientId sent by the client in body/query must never be trusted.
 * This service does not cross databases to patient-service and does not
 * verify that patientId exists in patient_db (stage 5 login mapping);
 * there is intentionally no cross-database foreign key.
 *
 * <p>"Now" always comes from the injected Asia/Taipei {@link Clock}.
 * Seat contention uses the existing {@code @Version} optimistic locking on
 * ScheduleSlot/Appointment; conflicts surface as 409 BOOKING_CONFLICT via
 * the global handler. Concurrency tests and the final locking decision
 * belong to stage 4.
 */
@Service
@Transactional
public class AppointmentCommandService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentCommandService.class);

    static final int MAX_REASON_LENGTH = 500;

    private final AppointmentRepository appointmentRepository;
    private final AppointmentHistoryRepository historyRepository;
    private final ScheduleSlotRepository scheduleSlotRepository;
    private final Clock clock;

    public AppointmentCommandService(AppointmentRepository appointmentRepository,
                                     AppointmentHistoryRepository historyRepository,
                                     ScheduleSlotRepository scheduleSlotRepository,
                                     Clock clock) {
        this.appointmentRepository = appointmentRepository;
        this.historyRepository = historyRepository;
        this.scheduleSlotRepository = scheduleSlotRepository;
        this.clock = clock;
    }

    /**
     * Creates a BOOKED appointment in one transaction: slot checks, seat
     * reservation, appointment and first history row (fromStatus = null).
     * Check order is contractual: not-bookable, already-started, duplicate,
     * full — see stage 3B spec.
     */
    public AppointmentResponse createAppointment(Long patientId, Long scheduleSlotId) {
        if (scheduleSlotId == null || scheduleSlotId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "scheduleSlotId 必填且必須大於 0");
        }
        ScheduleSlot slot = scheduleSlotRepository.findById(scheduleSlotId)
                .orElseThrow(() -> new NotFoundException("SCHEDULE_SLOT_NOT_FOUND", "排班時段不存在"));
        Doctor doctor = slot.getDoctor();
        Department department = doctor.getDepartment();
        if (slot.getStatus() != ScheduleSlotStatus.OPEN || !doctor.isActive() || !department.isActive()) {
            throw new ConflictException("SCHEDULE_SLOT_NOT_BOOKABLE", "此排班時段目前不可掛號");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime slotStart = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
        if (!slotStart.isAfter(now)) {
            throw new ConflictException("SCHEDULE_SLOT_ALREADY_STARTED", "此排班時段已開始或已過去，不可掛號");
        }
        boolean duplicate = appointmentRepository.existsByPatientIdAndScheduleSlotIdAndStatusIn(
                patientId, scheduleSlotId,
                List.of(AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN));
        if (duplicate) {
            throw new ConflictException("DUPLICATE_APPOINTMENT", "您已在此排班時段掛號，不可重複掛號");
        }
        if (slot.getReservedCount() >= slot.getCapacity()) {
            throw new ConflictException("SCHEDULE_SLOT_FULL", "此排班時段已額滿");
        }

        slot.reserve();
        Appointment appointment = new Appointment(
                slot, patientId, AppointmentStatus.BOOKED,
                department.getName(), doctor.getName(),
                slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(),
                now, null);
        Appointment saved = appointmentRepository.save(appointment);
        historyRepository.save(new AppointmentHistory(
                saved, null, AppointmentStatus.BOOKED, "PATIENT:" + patientId, null, now));
        return AppointmentResponse.from(saved);
    }

    /**
     * Cancels the patient's own BOOKED appointment in one transaction:
     * status change, cancelledAt, seat release and history. A repeated
     * cancel is rejected with 409 and never releases a second seat.
     */
    public AppointmentResponse cancelAppointment(Long patientId, Long appointmentId, String reason) {
        String normalizedReason = normalizeReason(reason);
        Appointment appointment = requireAppointment(appointmentId);
        requireOwner(appointment, patientId);
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已預約（BOOKED）狀態的預約可以取消");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        appointment.cancel(now);
        releaseSeat(appointment);
        historyRepository.save(new AppointmentHistory(
                appointment, AppointmentStatus.BOOKED, AppointmentStatus.CANCELLED,
                "PATIENT:" + patientId, normalizedReason, now));
        return AppointmentResponse.from(appointment);
    }

    /**
     * Reception check-in: BOOKED -&gt; CHECKED_IN. Role enforcement
     * (RECEPTIONIST) is deferred to stage 5; no patient header is required.
     */
    public AppointmentResponse checkInAppointment(Long appointmentId, String reason) {
        String normalizedReason = normalizeReason(reason);
        Appointment appointment = requireAppointment(appointmentId);
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已預約（BOOKED）狀態的預約可以報到");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        appointment.checkIn();
        historyRepository.save(new AppointmentHistory(
                appointment, AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN,
                "RECEPTIONIST", normalizedReason, now));
        return AppointmentResponse.from(appointment);
    }

    /**
     * Doctor completes the visit: CHECKED_IN -&gt; COMPLETED. Role enforcement
     * (DOCTOR, and responsible-doctor check) is deferred to stages 4/5;
     * no patient header is required. changedBy uses the slot's doctor id.
     */
    public AppointmentResponse completeAppointment(Long appointmentId, String reason) {
        String normalizedReason = normalizeReason(reason);
        Appointment appointment = requireAppointment(appointmentId);
        if (appointment.getStatus() != AppointmentStatus.CHECKED_IN) {
            throw new ConflictException("INVALID_APPOINTMENT_STATUS", "只有已報到（CHECKED_IN）狀態的預約可以完成看診");
        }
        Long doctorId = appointment.getScheduleSlot().getDoctor().getId();
        LocalDateTime now = LocalDateTime.now(clock);
        appointment.complete();
        historyRepository.save(new AppointmentHistory(
                appointment, AppointmentStatus.CHECKED_IN, AppointmentStatus.COMPLETED,
                "DOCTOR:" + doctorId, normalizedReason, now));
        return AppointmentResponse.from(appointment);
    }

    private Appointment requireAppointment(Long appointmentId) {
        return appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
    }

    private void requireOwner(Appointment appointment, Long patientId) {
        if (!patientId.equals(appointment.getPatientId())) {
            // 403 without any appointment content.
            throw new ForbiddenException("FORBIDDEN", "無權操作此預約");
        }
    }

    private void releaseSeat(Appointment appointment) {
        ScheduleSlot slot = appointment.getScheduleSlot();
        if (!slot.release()) {
            // Data anomaly (count already 0): keep 0, flag it, never fake-fix the DB.
            log.warn("Appointment {} cancelled but schedule slot {} reservedCount was already 0; kept at 0",
                    appointment.getId(), slot.getId());
        }
    }

    /** Trims reason; blank becomes null; trimmed length over 500 is HTTP 400. */
    static String normalizeReason(String reason) {
        if (reason == null) {
            return null;
        }
        String trimmed = reason.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_REASON_LENGTH) {
            throw new BadRequestException("INVALID_PARAMETER", "reason 長度不可超過 500 字");
        }
        return trimmed;
    }
}
