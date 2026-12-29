package com.clinic.appointment.seed;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Idempotent demo seed: departments are keyed by fixed code, doctors by
 * department+name, and slots by the unique doctor+date+startTime natural key.
 * Slots are seeded only when no future OPEN slot exists at all (clinic clock):
 * once any future OPEN demo slot is present, the whole batch is skipped, so
 * restarts on later days never accumulate extra slots. When none exists
 * (empty DB, or only past/CLOSED slots), exactly 10 future OPEN slots are created.
 * Disabled in the test profile and when app.seed.enabled=false (SEED_ENABLED).
 */
@Component
@Profile("!test")
@ConditionalOnProperty(prefix = "app.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AppointmentSeedInitializer implements ApplicationRunner {

    private final DepartmentRepository departmentRepository;
    private final DoctorRepository doctorRepository;
    private final ScheduleSlotRepository scheduleSlotRepository;
    private final Clock clock;

    public AppointmentSeedInitializer(DepartmentRepository departmentRepository,
                                      DoctorRepository doctorRepository,
                                      ScheduleSlotRepository scheduleSlotRepository,
                                      Clock clock) {
        this.departmentRepository = departmentRepository;
        this.doctorRepository = doctorRepository;
        this.scheduleSlotRepository = scheduleSlotRepository;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    public void seed() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();

        Department familyMedicine = findOrCreateDepartment("FAMILY", "家醫科", "Family medicine (demo seed)");
        Department internalMedicine = findOrCreateDepartment("IM", "內科", "Internal medicine (demo seed)");
        Department dermatology = findOrCreateDepartment("DERM", "皮膚科", "Dermatology (demo seed)");

        Doctor familyDoctor = findOrCreateDoctor(familyMedicine, "Demo Dr. Lin", "Family Physician");
        Doctor internalDoctor = findOrCreateDoctor(internalMedicine, "Demo Dr. Wang", "Internist");
        Doctor dermatologyDoctor = findOrCreateDoctor(dermatology, "Demo Dr. Chen", "Dermatologist");

        if (scheduleSlotRepository.countFutureOpenSlots(
                ScheduleSlotStatus.OPEN, today, now.toLocalTime()) > 0) {
            // Future OPEN demo slots already exist: skip the whole batch (no cross-day accumulation).
            return;
        }

        // One deliberately small slot (capacity 1) for a later concurrency demo; no fake appointments.
        findOrCreateSlot(familyDoctor, today.plusDays(1), LocalTime.of(9, 0), 1);
        findOrCreateSlot(familyDoctor, today.plusDays(1), LocalTime.of(10, 0), 10);
        findOrCreateSlot(familyDoctor, today.plusDays(3), LocalTime.of(14, 0), 10);
        findOrCreateSlot(familyDoctor, today.plusDays(7), LocalTime.of(9, 0), 10);

        findOrCreateSlot(internalDoctor, today.plusDays(1), LocalTime.of(9, 0), 10);
        findOrCreateSlot(internalDoctor, today.plusDays(2), LocalTime.of(14, 0), 10);
        findOrCreateSlot(internalDoctor, today.plusDays(5), LocalTime.of(10, 0), 10);

        findOrCreateSlot(dermatologyDoctor, today.plusDays(2), LocalTime.of(9, 0), 5);
        findOrCreateSlot(dermatologyDoctor, today.plusDays(4), LocalTime.of(14, 0), 5);
        findOrCreateSlot(dermatologyDoctor, today.plusDays(7), LocalTime.of(15, 0), 5);
    }

    private Department findOrCreateDepartment(String code, String name, String description) {
        return departmentRepository.findByCode(code)
                .orElseGet(() -> departmentRepository.save(new Department(code, name, description, true)));
    }

    private Doctor findOrCreateDoctor(Department department, String name, String title) {
        return doctorRepository.findByDepartmentIdAndActiveTrue(department.getId()).stream()
                .filter(doctor -> doctor.getName().equals(name))
                .findFirst()
                .orElseGet(() -> doctorRepository.save(new Doctor(department, name, title, true)));
    }

    private void findOrCreateSlot(Doctor doctor, LocalDate slotDate, LocalTime startTime, int capacity) {
        if (!scheduleSlotRepository.existsByDoctorIdAndSlotDateAndStartTime(doctor.getId(), slotDate, startTime)) {
            scheduleSlotRepository.save(new ScheduleSlot(
                    doctor, slotDate, startTime, startTime.plusMinutes(30),
                    capacity, 0, ScheduleSlotStatus.OPEN));
        }
    }
}
