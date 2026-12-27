package com.clinic.appointment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(name = "appointment")
public class Appointment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "schedule_slot_id", nullable = false)
    private ScheduleSlot scheduleSlot;

    /** Cross-service identifier only; deliberately no foreign key to patient-service. */
    @Column(name = "patient_id", nullable = false)
    private Long patientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AppointmentStatus status;

    @Column(name = "department_name_snapshot", nullable = false, length = 100)
    private String departmentNameSnapshot;

    @Column(name = "doctor_name_snapshot", nullable = false, length = 100)
    private String doctorNameSnapshot;

    @Column(name = "slot_date_snapshot", nullable = false)
    private LocalDate slotDateSnapshot;

    @Column(name = "start_time_snapshot", nullable = false)
    private LocalTime startTimeSnapshot;

    @Column(name = "end_time_snapshot", nullable = false)
    private LocalTime endTimeSnapshot;

    @Column(name = "booked_at", nullable = false)
    private LocalDateTime bookedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Version
    @Column(name = "version")
    private Long version;

    protected Appointment() {
    }

    public Appointment(ScheduleSlot scheduleSlot, Long patientId, AppointmentStatus status,
                       String departmentNameSnapshot, String doctorNameSnapshot,
                       LocalDate slotDateSnapshot, LocalTime startTimeSnapshot, LocalTime endTimeSnapshot,
                       LocalDateTime bookedAt, LocalDateTime cancelledAt) {
        this.scheduleSlot = scheduleSlot;
        this.patientId = patientId;
        this.status = status;
        this.departmentNameSnapshot = departmentNameSnapshot;
        this.doctorNameSnapshot = doctorNameSnapshot;
        this.slotDateSnapshot = slotDateSnapshot;
        this.startTimeSnapshot = startTimeSnapshot;
        this.endTimeSnapshot = endTimeSnapshot;
        this.bookedAt = bookedAt;
        this.cancelledAt = cancelledAt;
    }

    public Long getId() {
        return id;
    }

    public ScheduleSlot getScheduleSlot() {
        return scheduleSlot;
    }

    public Long getPatientId() {
        return patientId;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    public String getDepartmentNameSnapshot() {
        return departmentNameSnapshot;
    }

    public String getDoctorNameSnapshot() {
        return doctorNameSnapshot;
    }

    public LocalDate getSlotDateSnapshot() {
        return slotDateSnapshot;
    }

    public LocalTime getStartTimeSnapshot() {
        return startTimeSnapshot;
    }

    public LocalTime getEndTimeSnapshot() {
        return endTimeSnapshot;
    }

    public LocalDateTime getBookedAt() {
        return bookedAt;
    }

    public LocalDateTime getCancelledAt() {
        return cancelledAt;
    }

    public Long getVersion() {
        return version;
    }
}
