package com.clinic.appointment.controller;

import com.clinic.appointment.api.ApiResponse;
import com.clinic.appointment.dto.DepartmentResponse;
import com.clinic.appointment.service.AppointmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/departments")
@Tag(name = "科別查詢", description = "唯讀查詢啟用中的科別")
public class DepartmentController {

    private final AppointmentQueryService queryService;

    public DepartmentController(AppointmentQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(
            summary = "查詢科別清單",
            description = "僅回傳 active=true 的科別，依 id 升序排列；沒有資料時回傳空清單。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "查詢成功，回傳科別清單（data 為陣列，可能為空）")
    })
    public ApiResponse<List<DepartmentResponse>> listDepartments() {
        return ApiResponse.ok(queryService.listDepartments());
    }
}
