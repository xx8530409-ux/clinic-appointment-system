package com.clinic.appointment.service;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.DepartmentResponse;
import com.clinic.appointment.dto.DoctorResponse;
import com.clinic.appointment.dto.ScheduleSlotResponse;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only query rules for departments, doctors and schedule slots.
 * Controllers only bind parameters; all validation/filtering lives here.
 * "Now" always comes from the injected clinic {@link Clock} (Asia/Taipei),
 * never from the JVM default zone.
 */
@Service
@Transactional(readOnly = true)
public class AppointmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentQueryService.class);

    static final int MAX_PAGE_SIZE = 100;

    /** Only these entity properties may be used for sorting; anything else is HTTP 400. */
    private static final Set<String> SORTABLE_FIELDS = Set.of("slotDate", "startTime", "endTime", "capacity", "id");

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("slotDate"), Sort.Order.asc("startTime"), Sort.Order.asc("id"));

    private final DepartmentRepository departmentRepository;
    private final DoctorRepository doctorRepository;
    private final ScheduleSlotRepository scheduleSlotRepository;
    private final Clock clock;

    public AppointmentQueryService(DepartmentRepository departmentRepository,
                                   DoctorRepository doctorRepository,
                                   ScheduleSlotRepository scheduleSlotRepository,
                                   Clock clock) {
        this.departmentRepository = departmentRepository;
        this.doctorRepository = doctorRepository;
        this.scheduleSlotRepository = scheduleSlotRepository;
        this.clock = clock;
    }

    /** Active departments only, id ascending. Empty result is an empty list, never 404. */
    public List<DepartmentResponse> listDepartments() {
        return departmentRepository.findByActiveTrueOrderByIdAsc().stream()
                .map(DepartmentResponse::from)
                .toList();
    }

    /**
     * Active doctors of active departments, department fetched together (no N+1).
     * A given departmentId must exist and be active (404 DEPARTMENT_NOT_FOUND
     * otherwise, including inactive); an active department without active
     * doctors yields an empty list.
     */
    public List<DoctorResponse> listDoctors(Long departmentId) {
        if (departmentId == null) {
            return doctorRepository.findByActiveTrueAndDepartmentActiveTrueOrderByIdAsc().stream()
                    .map(DoctorResponse::from)
                    .toList();
        }
        requireActiveDepartment(departmentId);
        return doctorRepository
                .findByDepartmentIdAndDepartmentActiveTrueAndActiveTrueOrderByIdAsc(departmentId).stream()
                .map(DoctorResponse::from)
                .toList();
    }

    /**
     * OPEN slots of active doctors in active departments that start strictly
     * after now (clinic clock): future dates always, today only later start
     * times. Optionally filtered by department/doctor/exact date; an explicit
     * past date yields an empty page. A doctor that does not belong to the
     * given department simply matches nothing (empty page).
     */
    public Page<ScheduleSlotResponse> listScheduleSlots(
            Long departmentId, Long doctorId, LocalDate date, int page, int size, String sort) {
        Pageable pageable = toPageable(page, size, sort);
        if (departmentId != null) {
            requireActiveDepartment(departmentId);
        }
        if (doctorId != null) {
            requireActiveDoctor(doctorId);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        if (date != null && date.isBefore(today)) {
            // Explicit past date: empty list (no past/CLOSED slots ever leak into results).
            return new PageImpl<>(List.of(), pageable, 0);
        }
        Page<ScheduleSlot> result = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, departmentId, doctorId, date, today, now.toLocalTime(), pageable);
        return result.map(this::toResponse);
    }

    /** Single slot with doctor+department fetched via the repository EntityGraph. */
    public ScheduleSlotResponse getScheduleSlot(Long id) {
        ScheduleSlot slot = scheduleSlotRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("SCHEDULE_SLOT_NOT_FOUND", "排班時段不存在"));
        return toResponse(slot);
    }

    private ScheduleSlotResponse toResponse(ScheduleSlot slot) {
        if (slot.getReservedCount() > slot.getCapacity()) {
            // Data anomaly: DTO reports remainingCount=0; flag it, never silently fix DB.
            log.warn("Schedule slot {} has reservedCount={} greater than capacity={}",
                    slot.getId(), slot.getReservedCount(), slot.getCapacity());
        }
        return ScheduleSlotResponse.from(slot);
    }

    /** Unknown or inactive department is reported identically as not found (404). */
    private void requireActiveDepartment(Long departmentId) {
        departmentRepository.findById(departmentId)
                .filter(Department::isActive)
                .orElseThrow(() -> new NotFoundException("DEPARTMENT_NOT_FOUND", "科別不存在"));
    }

    /** Unknown or inactive doctor is reported identically as not found (404). */
    private void requireActiveDoctor(Long doctorId) {
        doctorRepository.findById(doctorId)
                .filter(Doctor::isActive)
                .orElseThrow(() -> new NotFoundException("DOCTOR_NOT_FOUND", "醫師不存在"));
    }

    private Pageable toPageable(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PARAMETER",
                    "分頁參數不正確：page 須 >= 0、size 須介於 1 與 " + MAX_PAGE_SIZE + " 之間");
        }
        return PageRequest.of(page, size, parseSort(sort));
    }

    /**
     * Parses {@code field[,asc|desc]} clauses separated by {@code ;} against a
     * whitelist and appends {@code id asc} as a stable tiebreaker when absent.
     * User input is never concatenated into JPQL — it only selects whitelisted
     * entity properties/directions in the {@link Pageable} sort.
     */
    private Sort parseSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return DEFAULT_SORT;
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (String clause : sort.split(";")) {
            String trimmed = clause.trim();
            if (trimmed.isEmpty()) {
                throw invalidSort();
            }
            String[] parts = trimmed.split(",", -1);
            if (parts.length > 2) {
                throw invalidSort();
            }
            String field = parts[0].trim();
            if (!SORTABLE_FIELDS.contains(field)) {
                throw invalidSort();
            }
            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length == 2) {
                String dir = parts[1].trim().toLowerCase(Locale.ROOT);
                if (dir.equals("desc")) {
                    direction = Sort.Direction.DESC;
                } else if (!dir.equals("asc")) {
                    throw invalidSort();
                }
            }
            orders.add(new Sort.Order(direction, field));
        }
        if (orders.stream().noneMatch(order -> order.getProperty().equals("id"))) {
            orders.add(Sort.Order.asc("id"));
        }
        return Sort.by(orders);
    }

    private BadRequestException invalidSort() {
        return new BadRequestException("INVALID_SORT",
                "不支援的排序參數，僅允許欄位：slotDate、startTime、endTime、capacity、id"
                        + "，格式為 field[,asc|desc]，多欄位以 ; 分隔");
    }
}
