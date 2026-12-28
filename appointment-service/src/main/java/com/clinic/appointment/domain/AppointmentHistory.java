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
import java.time.LocalDateTime;

@Entity
@Table(name = "appointment_history")
public class AppointmentHistory extends BaseEntity {  // 狀態變更紀錄

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false)
    private Appointment appointment;

    /** Null for the first history row, when the appointment is initially booked. */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private AppointmentStatus fromStatus; // 原本狀態。第一次建立預約時沒有前一狀態，所以可以是空的

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private AppointmentStatus toStatus; // 目前狀態，寫在AppointmentStatus，在Appointment也有寫

    /** Operator identifier or role description, e.g. PATIENT:1001 or RECEPTIONIST. */
    @Column(name = "changed_by", nullable = false, length = 255)
    private String changedBy; // 誰改的，例如病人本人、櫃台人員

    @Column(name = "reason", length = 500)
    private String reason; // 變更原因，可以不填

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt; // 什麼時候變更

    protected AppointmentHistory() {
    }

    public AppointmentHistory(Appointment appointment, AppointmentStatus fromStatus, AppointmentStatus toStatus,
                              String changedBy, String reason, LocalDateTime changedAt) {
        this.appointment = appointment;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedBy = changedBy;
        this.reason = reason;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public Appointment getAppointment() {
        return appointment;
    }

    public AppointmentStatus getFromStatus() {
        return fromStatus;
    }

    public AppointmentStatus getToStatus() {
        return toStatus;
    }

    public String getChangedBy() {
        return changedBy;
    }

    public String getReason() {
        return reason;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }
}
