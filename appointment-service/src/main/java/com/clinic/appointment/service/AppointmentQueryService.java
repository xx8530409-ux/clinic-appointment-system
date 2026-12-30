package com.clinic.appointment.service;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.AppointmentHistoryResponse;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.dto.DepartmentResponse;
import com.clinic.appointment.dto.DoctorResponse;
import com.clinic.appointment.dto.ScheduleSlotResponse;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.repository.AppointmentHistoryRepository;
import com.clinic.appointment.repository.AppointmentRepository;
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
 * Read-only query rules: departments/doctors/schedule slots (stage 3A) and
 * the patient's own appointments + history (stage 3B).
 * Controllers only bind parameters; all validation/filtering lives here.
 * "Now" always comes from the injected clinic {@link Clock} (Asia/Taipei),
 * never from the JVM default zone.
 *
 * <p>Stage-3B patient identity is the temporary {@code X-Patient-Id}
 * header (local demo only, not real authentication; stage 5 must use the
 * Keycloak JWT {@code sub} -&gt; Patient.keycloakSubject mapping). This
 * service never trusts a client-supplied patientId from body/query and
 * never crosses databases to patient-service.
 */
@Service
@Transactional(readOnly = true)
public class AppointmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentQueryService.class);

    static final int MAX_PAGE_SIZE = 100;

    /** Only these schedule-slot properties may be used for sorting; anything else is HTTP 400. */
    private static final Set<String> SORTABLE_FIELDS = Set.of("slotDate", "startTime", "endTime", "capacity", "id");

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("slotDate"), Sort.Order.asc("startTime"), Sort.Order.asc("id"));

    /** Appointment sort whitelist for GET /appointments/me (stage 3B). */
    private static final Set<String> APPOINTMENT_SORTABLE_FIELDS =
            Set.of("bookedAt", "slotDateSnapshot", "startTimeSnapshot", "id");

    private static final Sort APPOINTMENT_DEFAULT_SORT = Sort.by(
            Sort.Order.asc("slotDateSnapshot"), Sort.Order.asc("startTimeSnapshot"), Sort.Order.asc("id"));

    private final DepartmentRepository departmentRepository;
    private final DoctorRepository doctorRepository;
    private final ScheduleSlotRepository scheduleSlotRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentHistoryRepository historyRepository;
    private final Clock clock;

    public AppointmentQueryService(DepartmentRepository departmentRepository,
                                   DoctorRepository doctorRepository,
                                   ScheduleSlotRepository scheduleSlotRepository,
                                   AppointmentRepository appointmentRepository,
                                   AppointmentHistoryRepository historyRepository,
                                   Clock clock) {
        this.departmentRepository = departmentRepository;
        this.doctorRepository = doctorRepository;
        this.scheduleSlotRepository = scheduleSlotRepository;
        this.appointmentRepository = appointmentRepository;
        this.historyRepository = historyRepository;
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

    /**
     * The patient's own appointments only (patientId from the header),
     * optionally filtered by status. Invalid status/page/size -&gt; 400
     * INVALID_PARAMETER; unsupported sort -&gt; 400 INVALID_SORT.
     * Default sort: slotDateSnapshot, startTimeSnapshot, id ascending.
     * Each row's slot is fetched via EntityGraph (no N+1).
     */
    public Page<AppointmentResponse> listMyAppointments(
            Long patientId, String status, int page, int size, String sort) {
        AppointmentStatus parsedStatus = parseStatus(status);
        Pageable pageable = toAppointmentPageable(page, size, sort);
        Page<Appointment> result = parsedStatus == null
                ? appointmentRepository.findByPatientId(patientId, pageable)
                : appointmentRepository.findByPatientIdAndStatus(patientId, parsedStatus, pageable);
        return result.map(AppointmentResponse::from);
    }

    /**
     * Single own appointment. Missing -&gt; 404 APPOINTMENT_NOT_FOUND;
     * another patient's -&gt; 403 FORBIDDEN without any appointment content.
     */
    public AppointmentResponse getMyAppointment(Long patientId, Long appointmentId) {
        return AppointmentResponse.from(requireOwnedAppointment(patientId, appointmentId));
    }

    /**
     * Status history of an own appointment, oldest first
     * (changedAt asc, id asc). Same 404/403 rules as the single query.
     * Only history rows are loaded; no other appointment association is fetched.
     */
    public List<AppointmentHistoryResponse> listMyAppointmentHistory(Long patientId, Long appointmentId) {
        requireOwnedAppointment(patientId, appointmentId);
        return historyRepository.findByAppointmentIdOrderByChangedAtAscIdAsc(appointmentId).stream()
                .map(history -> AppointmentHistoryResponse.from(history, appointmentId))
                .toList();
    }

    private Appointment requireOwnedAppointment(Long patientId, Long appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new NotFoundException("APPOINTMENT_NOT_FOUND", "預約不存在"));
        if (!patientId.equals(appointment.getPatientId())) {
            throw new ForbiddenException("FORBIDDEN", "無權存取此預約");
        }
        return appointment;
    }

    private AppointmentStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AppointmentStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_PARAMETER",
                    "status 只允許 BOOKED、CHECKED_IN、COMPLETED、CANCELLED");
        }
    }

    private Pageable toAppointmentPageable(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PARAMETER",
                    "分頁參數不正確：page 須 >= 0、size 須介於 1 與 " + MAX_PAGE_SIZE + " 之間");
        }
        return PageRequest.of(page, size, parseAppointmentSort(sort));
    }

    /** Same format/rules as the slot sort, against the appointment whitelist. */
    private Sort parseAppointmentSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return APPOINTMENT_DEFAULT_SORT;
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (String clause : sort.split(";")) {
            String trimmed = clause.trim();
            if (trimmed.isEmpty()) {
                throw invalidAppointmentSort();
            }
            String[] parts = trimmed.split(",", -1);
            if (parts.length > 2) {
                throw invalidAppointmentSort();
            }
            String field = parts[0].trim();
            if (!APPOINTMENT_SORTABLE_FIELDS.contains(field)) {
                throw invalidAppointmentSort();
            }
            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length == 2) {
                String dir = parts[1].trim().toLowerCase(Locale.ROOT);
                if (dir.equals("desc")) {
                    direction = Sort.Direction.DESC;
                } else if (!dir.equals("asc")) {
                    throw invalidAppointmentSort();
                }
            }
            orders.add(new Sort.Order(direction, field));
        }
        if (orders.stream().noneMatch(order -> order.getProperty().equals("id"))) {
            orders.add(Sort.Order.asc("id"));
        }
        return Sort.by(orders);
    }

    private BadRequestException invalidAppointmentSort() {
        return new BadRequestException("INVALID_SORT",
                "不支援的排序參數，僅允許欄位：bookedAt、slotDateSnapshot、startTimeSnapshot、id"
                        + "，格式為 field[,asc|desc]，多欄位以 ; 分隔");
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
