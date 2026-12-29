package com.clinic.appointment.controller;

import com.clinic.appointment.api.ApiResponse;
import com.clinic.appointment.api.PageMetadata;
import com.clinic.appointment.dto.ScheduleSlotResponse;
import com.clinic.appointment.service.AppointmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/schedule-slots")
@Tag(name = "排班查詢", description = "唯讀查詢可掛號排班時段與剩餘名額")
public class ScheduleSlotController {

    private final AppointmentQueryService queryService;

    public ScheduleSlotController(AppointmentQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(
            summary = "查詢排班清單（分頁）",
            description = "預設只回傳 status=OPEN、醫師與科別皆啟用中、且開始時間晚於現在（Asia/Taipei）的排班"
                    + "（未來日期皆可；今天僅回開始時間晚於現在的時段），依 slotDate、startTime、id 升序。"
                    + "departmentId、doctorId、date 可單獨或組合篩選；明確指定過去日期回空清單；"
                    + "指定停用或不存在的科別／醫師回 404；醫師不屬於指定科別時回空清單。"
                    + "回應含分頁 metadata（page/size/totalElements/totalPages）。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功，data 為排班清單、page 為分頁 metadata"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "參數錯誤：日期格式、page/size 超出範圍或不支援的排序（INVALID_PARAMETER / INVALID_SORT）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "科別或醫師不存在（DEPARTMENT_NOT_FOUND / DOCTOR_NOT_FOUND）")
    })
    public ApiResponse<List<ScheduleSlotResponse>> listScheduleSlots(
            @Parameter(description = "科別 ID（可選）", example = "1")
            @RequestParam(required = false) Long departmentId,
            @Parameter(description = "醫師 ID（可選）", example = "1")
            @RequestParam(required = false) Long doctorId,
            @Parameter(description = "排班日期 yyyy-MM-dd（可選）；過去日期回空清單", example = "2027-01-05")
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Parameter(description = "頁碼，從 0 開始", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "每頁筆數，預設 20、最大 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "排序欄位，白名單：slotDate、startTime、endTime、capacity、id；"
                    + "格式 field[,asc|desc]，多欄位用 ; 分隔，如 startTime,desc。不支援的欄位回 400。未提供時依 slotDate、startTime、id 升序",
                    example = "slotDate,asc;startTime,asc")
            @RequestParam(required = false) String sort) {
        Page<ScheduleSlotResponse> result =
                queryService.listScheduleSlots(departmentId, doctorId, date, page, size, sort);
        return ApiResponse.ok(result.getContent(), PageMetadata.from(result));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "查詢單一排班時段",
            description = "依 id 回傳單一排班，包含 capacity、reservedCount 與計算後的 remainingCount。"
                    + "已過去或已關閉（CLOSED）的既有排班仍可查詳情，不會因狀態回 404。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "id 格式錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "排班不存在（SCHEDULE_SLOT_NOT_FOUND）")
    })
    public ApiResponse<ScheduleSlotResponse> getScheduleSlot(
            @Parameter(description = "排班時段 ID", example = "1")
            @PathVariable Long id) {
        return ApiResponse.ok(queryService.getScheduleSlot(id));
    }
}
