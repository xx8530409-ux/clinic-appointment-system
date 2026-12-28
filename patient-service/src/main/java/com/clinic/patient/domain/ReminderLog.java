package com.clinic.patient.domain;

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
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;

@Entity
@Table(name = "reminder_log")  // 提醒紀錄
public class ReminderLog extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    /** Cross-service appointment identifier only; no foreign key to appointment-service. */
    @Column(name = "appointment_id", nullable = false)
    private Long appointmentId; // 提醒的是哪一筆預約

    /** Event identifier; unique so the stage-5 RabbitMQ consumer can stay idempotent. */
    @Column(name = "event_id", nullable = false, unique = true, length = 255)
    private String eventId; // 這次事件的唯一編號，不小心送來兩次，系統也只建立一筆提醒，不能重複建立- RabbitMQ「冪等」

    @Enumerated(EnumType.STRING)
    @Column(name = "reminder_type", nullable = false, length = 30)
    private ReminderType reminderType; // 提醒類型，成功或取消，寫在ReminderType

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReminderStatus status; // 提醒目前狀態，等待或送出或失敗，寫在ReminderStatus

    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt; // 預計什麼時候提醒

    @Column(name = "sent_at")
    private LocalDateTime sentAt; // 實際什麼時候送出；還沒送就是空的

    @Column(name = "message", length = 500)
    private String message; // 提醒內容摘要，可以不填

    @Min(0)
    @Column(name = "retry_count", nullable = false)
    private int retryCount; // 已經重試幾次，不能小於 0

    /**
     * Why sending this reminder failed (e.g. send timeout, invalid contact
     * format, retries exhausted). Booking failures such as a full slot are
     * appointment failures, not reminder failures, and create no ReminderLog.
     */
    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    protected ReminderLog() {
    }

    public ReminderLog(Patient patient, Long appointmentId, String eventId, ReminderType reminderType,
                       ReminderStatus status, LocalDateTime scheduledAt, LocalDateTime sentAt,
                       String message, int retryCount, String failureReason) {
        this.patient = patient;
        this.appointmentId = appointmentId;
        this.eventId = eventId;
        this.reminderType = reminderType;
        this.status = status;
        this.scheduledAt = scheduledAt;
        this.sentAt = sentAt;
        this.message = message;
        this.retryCount = retryCount;
        this.failureReason = failureReason;
    }

    public Long getId() {
        return id;
    }

    public Patient getPatient() {
        return patient;
    }

    public Long getAppointmentId() {
        return appointmentId;
    }

    public String getEventId() {
        return eventId;
    }

    public ReminderType getReminderType() {
        return reminderType;
    }

    public ReminderStatus getStatus() {
        return status;
    }

    public LocalDateTime getScheduledAt() {
        return scheduledAt;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }

    public String getMessage() {
        return message;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
