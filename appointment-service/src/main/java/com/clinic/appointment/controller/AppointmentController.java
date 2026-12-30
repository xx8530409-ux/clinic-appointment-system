package com.clinic.appointment.controller;

import com.clinic.appointment.api.ApiResponse;
import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.PageMetadata;
import com.clinic.appointment.dto.AppointmentActionRequest;
import com.clinic.appointment.dto.AppointmentHistoryResponse;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.dto.CreateAppointmentRequest;
import com.clinic.appointment.service.AppointmentCommandService;
import com.clinic.appointment.service.AppointmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Patient booking endpoints (stage 3B).
 *
 * <p>Temporary patient identity: {@code X-Patient-Id} header only. This is a
 * local-demo stand-in for stage 3B, <b>not</b> real authentication. Stage 5
 * must replace it with the Keycloak JWT {@code sub} mapped to
 * {@code Patient.keycloakSubject} and then to patientId; a patientId sent
 * by the client in body/query must never be trusted. Controllers only bind
 * parameters (including header parsing) — business rules live in services.
 */
@RestController
@RequestMapping("/api/v1/appointments")
@Tag(name = "病人掛號", description = "建立、查詢、取消自己的預約，以及櫃台報到與醫師完成看診（第三階段 B）")
public class AppointmentController {

    static final String PATIENT_ID_HEADER = "X-Patient-Id";

    private final AppointmentCommandService commandService;
    private final AppointmentQueryService queryService;

    public AppointmentController(AppointmentCommandService commandService,
                                 AppointmentQueryService queryService) {
        this.commandService = commandService;
        this.queryService = queryService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "建立預約",
            description = "以 X-Patient-Id 為病人身分（第三階段 B 本機 Demo 暫時身分，非正式驗證；第五階段改由 Keycloak JWT 的 sub 對應取得 patientId）"
                    + "對指定排班掛號。成功回 201 與 BOOKED 預約（含科別/醫師/日期時間快照）。"
                    + "排班不存在回 404；不可掛號（非 OPEN 或醫師/科別停用）、已開始、重複掛號、額滿回 409；併發衝突回 409 BOOKING_CONFLICT。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "201", description = "建立成功，data 為 AppointmentResponse",
                    content = @Content(schema = @Schema(implementation = AppointmentResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤：缺少/不合法 X-Patient-Id 或 scheduleSlotId（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "排班不存在（SCHEDULE_SLOT_NOT_FOUND）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "排班不可掛號/已開始/重複掛號/額滿/併發衝突（SCHEDULE_SLOT_NOT_BOOKABLE / SCHEDULE_SLOT_ALREADY_STARTED / DUPLICATE_APPOINTMENT / SCHEDULE_SLOT_FULL / BOOKING_CONFLICT）")
    })
    public ApiResponse<AppointmentResponse> createAppointment(
            @Parameter(description = "暫時病人身分標頭（第三階段 B 本機 Demo，非正式驗證；正整數）", example = "1", required = true)
            @RequestHeader(value = PATIENT_ID_HEADER, required = false) String patientIdHeader,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "只傳 scheduleSlotId；patientId 不可由 body 傳入", required = true)
            @Valid @RequestBody CreateAppointmentRequest request) {
        Long patientId = requirePatientId(patientIdHeader);
        return ApiResponse.ok(commandService.createAppointment(patientId, request.scheduleSlotId()));
    }

    @GetMapping("/me")
    @Operation(
            summary = "查自己的預約",
            description = "只回 X-Patient-Id 本人的預約。status 可省略（全部），只允許 BOOKED/CHECKED_IN/COMPLETED/CANCELLED。"
                    + "page 從 0 開始（預設 0）、size 預設 20 最大 100。sort 只允許 bookedAt、slotDateSnapshot、startTimeSnapshot、id，"
                    + "格式 field[,asc|desc]、多欄位以 ; 分隔；未提供時依 slotDateSnapshot、startTimeSnapshot、id 升序。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功，data 為清單、page 為分頁 metadata（無預約時 data 為空陣列）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER / INVALID_SORT）")
    })
    public ApiResponse<List<AppointmentResponse>> listMyAppointments(
            @Parameter(description = "暫時病人身分標頭（第三階段 B 本機 Demo，非正式驗證；正整數）", example = "1", required = true)
            @RequestHeader(value = PATIENT_ID_HEADER, required = false) String patientIdHeader,
            @Parameter(description = "狀態篩選（可選）：BOOKED、CHECKED_IN、COMPLETED、CANCELLED", example = "BOOKED")
            @RequestParam(required = false) String status,
            @Parameter(description = "頁碼，從 0 開始", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "每頁筆數，預設 20、最大 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "排序欄位，白名單：bookedAt、slotDateSnapshot、startTimeSnapshot、id；格式 field[,asc|desc]，多欄位以 ; 分隔",
                    example = "slotDateSnapshot,asc;startTimeSnapshot,asc")
            @RequestParam(required = false) String sort) {
        Long patientId = requirePatientId(patientIdHeader);
        Page<AppointmentResponse> result = queryService.listMyAppointments(patientId, status, page, size, sort);
        return ApiResponse.ok(result.getContent(), PageMetadata.from(result));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "查單一預約",
            description = "只可查自己的預約。不存在回 404；屬於別人的預約回 403 且不回傳內容。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403", description = "不是本人的預約（FORBIDDEN）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "預約不存在（APPOINTMENT_NOT_FOUND）")
    })
    public ApiResponse<AppointmentResponse> getAppointment(
            @Parameter(description = "暫時病人身分標頭（第三階段 B 本機 Demo，非正式驗證；正整數）", example = "1", required = true)
            @RequestHeader(value = PATIENT_ID_HEADER, required = false) String patientIdHeader,
            @Parameter(description = "預約 ID", example = "1")
            @PathVariable Long id) {
        Long patientId = requirePatientId(patientIdHeader);
        return ApiResponse.ok(queryService.getMyAppointment(patientId, id));
    }

    @GetMapping("/{id}/history")
    @Operation(
            summary = "查預約狀態歷史",
            description = "依 changedAt、id 由舊到新回傳狀態歷史。不存在回 404；不是本人回 403。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功，data 為歷史清單"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403", description = "不是本人的預約（FORBIDDEN）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "預約不存在（APPOINTMENT_NOT_FOUND）")
    })
    public ApiResponse<List<AppointmentHistoryResponse>> listAppointmentHistory(
            @Parameter(description = "暫時病人身分標頭（第三階段 B 本機 Demo，非正式驗證；正整數）", example = "1", required = true)
            @RequestHeader(value = PATIENT_ID_HEADER, required = false) String patientIdHeader,
            @Parameter(description = "預約 ID", example = "1")
            @PathVariable Long id) {
        Long patientId = requirePatientId(patientIdHeader);
        return ApiResponse.ok(queryService.listMyAppointmentHistory(patientId, id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(
            summary = "取消預約",
            description = "只有本人可取消，且只有 BOOKED 可取消。成功後狀態為 CANCELLED、寫入 cancelledAt、排班名額回補 1 並寫歷史。"
                    + "不是本人回 403；重複取消/已報到/已完成回 409 且不重複回補名額。body 可省略，或只傳 reason。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "取消成功"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403", description = "不是本人的預約（FORBIDDEN）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "預約不存在（APPOINTMENT_NOT_FOUND）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "狀態不可取消（INVALID_APPOINTMENT_STATUS）")
    })
    public ApiResponse<AppointmentResponse> cancelAppointment(
            @Parameter(description = "暫時病人身分標頭（第三階段 B 本機 Demo，非正式驗證；正整數）", example = "1", required = true)
            @RequestHeader(value = PATIENT_ID_HEADER, required = false) String patientIdHeader,
            @Parameter(description = "預約 ID", example = "1")
            @PathVariable Long id,
            @RequestBody(required = false) AppointmentActionRequest request) {
        Long patientId = requirePatientId(patientIdHeader);
        return ApiResponse.ok(commandService.cancelAppointment(patientId, id, reasonOf(request)));
    }

    @PostMapping("/{id}/check-in")
    @Operation(
            summary = "櫃台報到",
            description = "只有 BOOKED 可報到（CHECKED_IN），成功寫歷史（changedBy=RECEPTIONIST）。"
                    + "本階段尚未接角色權限，不要求 X-Patient-Id；第五階段才限制 RECEPTIONIST。body 可省略，或只傳 reason。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "報到成功"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "預約不存在（APPOINTMENT_NOT_FOUND）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "狀態不可報到（INVALID_APPOINTMENT_STATUS）")
    })
    public ApiResponse<AppointmentResponse> checkInAppointment(
            @Parameter(description = "預約 ID", example = "1")
            @PathVariable Long id,
            @RequestBody(required = false) AppointmentActionRequest request) {
        return ApiResponse.ok(commandService.checkInAppointment(id, reasonOf(request)));
    }

    @PostMapping("/{id}/complete")
    @Operation(
            summary = "醫師完成看診",
            description = "只有 CHECKED_IN 可完成（COMPLETED），成功寫歷史（changedBy=DOCTOR:{doctorId}，doctorId 取自排班醫師）。"
                    + "本階段尚未接角色權限，不要求 X-Patient-Id；第五階段才限制 DOCTOR，第四/五階段再檢查是否為負責醫師。body 可省略，或只傳 reason。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "完成成功"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "預約不存在（APPOINTMENT_NOT_FOUND）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "狀態不可完成（INVALID_APPOINTMENT_STATUS）")
    })
    public ApiResponse<AppointmentResponse> completeAppointment(
            @Parameter(description = "預約 ID", example = "1")
            @PathVariable Long id,
            @RequestBody(required = false) AppointmentActionRequest request) {
        return ApiResponse.ok(commandService.completeAppointment(id, reasonOf(request)));
    }

    /**
     * Parses the temporary stage-3B patient header. Missing, malformed or
     * non-positive values are HTTP 400 INVALID_PARAMETER. This is parameter
     * binding only; no business rule lives here.
     */
    private Long requirePatientId(String patientIdHeader) {
        if (patientIdHeader == null || patientIdHeader.isBlank()) {
            throw new BadRequestException("INVALID_PARAMETER", "缺少 X-Patient-Id 標頭");
        }
        final long patientId;
        try {
            patientId = Long.parseLong(patientIdHeader.trim());
        } catch (NumberFormatException ex) {
            throw new BadRequestException("INVALID_PARAMETER", "X-Patient-Id 必須是正整數");
        }
        if (patientId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "X-Patient-Id 必須是正整數");
        }
        return patientId;
    }

    private String reasonOf(AppointmentActionRequest request) {
        return request == null ? null : request.reason();
    }
}
