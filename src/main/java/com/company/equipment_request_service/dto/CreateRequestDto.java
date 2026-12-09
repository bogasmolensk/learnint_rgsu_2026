package com.company.equipment_request_service.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateRequestDto(

        @Schema(description = "Название оборудования", example = "Монитор Dell 27")
        @NotBlank(message = "Название оборудования обязательно")
        @Size(max = 200, message = "Название не длиннее 200 символов")
        String equipmentName,

        @Schema(description = "Количество, строго больше нуля", example = "1")
        @NotNull(message = "Количество обязательно")
        @Positive(message = "Количество должно быть больше нуля")
        Integer quantity,

        @Schema(description = "Обоснование потребности", example = "Старый монитор сломан")
        @NotBlank(message = "Обоснование обязательно")
        @Size(max = 2000, message = "Обоснование не длиннее 2000 символов")
        String justification
) {}