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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(
        name = "schedule_slot",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_schedule_slot_doctor_date_start",
                columnNames = {"doctor_id", "slot_date", "start_time"}))
public class ScheduleSlot extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @Column(name = "slot_date", nullable = false)
    private LocalDate slotDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Min(0) // 不能為負
    @Column(name = "capacity", nullable = false)
    private int capacity; //這個時段最多收幾位病人

    @Min(0) // 不能為負
    @Column(name = "reserved_count", nullable = false)
    private int reservedCount;//目前已經預約幾位

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ScheduleSlotStatus status;

    @Version //樂觀鎖 - 之後處理「最後一個名額被兩個人同時搶」時使用
    @Column(name = "version")
    private Long version;

    protected ScheduleSlot() {
    }

    public ScheduleSlot(Doctor doctor, LocalDate slotDate, LocalTime startTime, LocalTime endTime,
                        int capacity, int reservedCount, ScheduleSlotStatus status) {
        this.doctor = doctor;
        this.slotDate = slotDate;
        this.startTime = startTime;
        this.endTime = endTime;
        this.capacity = capacity;
        this.reservedCount = reservedCount;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public Doctor getDoctor() {
        return doctor;
    }

    public LocalDate getSlotDate() {
        return slotDate;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getReservedCount() {
        return reservedCount;
    }

    public ScheduleSlotStatus getStatus() {
        return status;
    }

    public Long getVersion() {
        return version;
    }

    /**
     * Reserves one seat. Throws if the slot is already full so callers can
     * never over-reserve through this method; optimistic locking (@Version)
     * additionally guards concurrent transactions.
     */
    public void reserve() {
        if (reservedCount >= capacity) {
            throw new IllegalStateException("schedule slot is full");
        }
        reservedCount++;
    }

    /**
     * Releases one previously reserved seat.
     *
     * @return {@code true} if a seat was released; {@code false} when
     *         {@code reservedCount} was already 0 (data anomaly — caller
     *         should log a warning and keep the count at 0, never negative)
     */
    public boolean release() {
        if (reservedCount <= 0) {
            return false;
        }
        reservedCount--;
        return true;
    }
}
