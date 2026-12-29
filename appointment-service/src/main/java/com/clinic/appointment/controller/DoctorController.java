package com.clinic.appointment.controller;

import com.clinic.appointment.api.ApiResponse;
import com.clinic.appointment.dto.DoctorResponse;
import com.clinic.appointment.service.AppointmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/doctors")
@Tag(name = "醫師查詢", description = "唯讀查詢啟用中的醫師，可依科別篩選")
public class DoctorController {

    private final AppointmentQueryService queryService;

    public DoctorController(AppointmentQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(
            summary = "查詢醫師清單",
            description = "僅回傳 active=true 且科別 active=true 的醫師，依 id 升序並帶科別資訊。"
                    + "未提供 departmentId 時回傳全部啟用中醫師；科別不存在或停用回 404 DEPARTMENT_NOT_FOUND；"
                    + "科別存在且啟用但無啟用中醫師回空清單。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功，回傳醫師清單（data 為陣列，可能為空）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "查詢參數格式錯誤（INVALID_PARAMETER）"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "科別不存在（DEPARTMENT_NOT_FOUND）")
    })
    public ApiResponse<List<DoctorResponse>> listDoctors(
            @Parameter(description = "科別 ID（可選）；有提供時只回傳該科別的啟用中醫師", example = "1")
            @RequestParam(required = false) Long departmentId) {
        return ApiResponse.ok(queryService.listDoctors(departmentId));
    }
}
