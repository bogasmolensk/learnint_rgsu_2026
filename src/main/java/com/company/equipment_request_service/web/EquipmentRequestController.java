package com.company.equipment_request_service.web;

import com.company.equipment_request_service.dto.*;
import com.company.equipment_request_service.service.EquipmentRequestService;
import com.company.equipment_request_service.web.error.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/requests")
@Tag(name = "Заявки на оборудование",
        description = "Создание, редактирование, отправка, решение и история заявок")
public class EquipmentRequestController {

    private final EquipmentRequestService service;

    public EquipmentRequestController(EquipmentRequestService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Создать заявку",
            description = "Создаёт черновик: статус DRAFT, версия 0. " +
                    "Автор определяется по входу, поле authorId в теле игнорируется.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Заявка создана, в заголовке Location её адрес",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Ошибка валидации полей (VALIDATION_ERROR)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> create(@Valid @RequestBody CreateRequestDto dto) {

        RequestDetailDto created = service.create(dto);

        URI location = URI.create("/api/v1/requests/" + created.id());

        return ResponseEntity
                .status(HttpStatus.CREATED)  // HTTP 201
                .location(location)
                .body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить заявку",
            description = "Сотрудник видит только свои заявки: чужая возвращает 404, " +
                    "чтобы не раскрывать факт её существования. Ответственный видит любую.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Карточка заявки",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна текущему пользователю",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> getById(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id) {

        return ResponseEntity.ok(service.getById(id));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Редактировать заявку",
            description = "Частичное обновление, доступно только в статусе DRAFT. " +
                    "В теле обязательна версия, которую видел клиент: при несовпадении — конфликт. " +
                    "Сотрудник правит только свою заявку, ответственный чужую править не может.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Изменения применены, версия увеличена",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Ошибка валидации или отсутствует version",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Ответственный не может редактировать чужую заявку",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Конфликт версий (VERSION_CONFLICT) или запрещённый переход (INVALID_STATUS_TRANSITION)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> update(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody UpdateRequestDto dto
    ) {
        return ResponseEntity.ok(service.update(id, dto));
    }

    @GetMapping
    @Operation(summary = "Список заявок",
            description = "Сотрудник видит только свои заявки. Ответственный выбирает область через scope: " +
                    "all — все, mine — свои, pending — чужие на рассмотрении. " +
                    "Фильтры применяются совместно, пустой результат — это 200 с пустым массивом.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Страница списка",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = PageResponseDto.class))),
            @ApiResponse(responseCode = "400", description = "Неверные параметры: scope, status, даты, page, size или sort",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<PageResponseDto<RequestListItemDto>> list(
            @Parameter(description = "Область для ответственного: all, mine, pending", example = "pending")
            @RequestParam(required = false) String scope,

            @Parameter(description = "Фильтр по статусу: DRAFT, UNDER_REVIEW, APPROVED, REJECTED, CANCELLED", example = "UNDER_REVIEW")
            @RequestParam(required = false) String status,

            @Parameter(description = "Начало диапазона даты создания, ISO 8601 UTC", example = "2026-01-01T00:00:00Z")
            @RequestParam(required = false) String from,

            @Parameter(description = "Конец диапазона даты создания, ISO 8601 UTC", example = "2026-12-31T23:59:59Z")
            @RequestParam(required = false) String to,

            @Parameter(description = "Номер страницы, с нуля", example = "0")
            @RequestParam(required = false) Integer page,

            @Parameter(description = "Размер страницы, от 1 до 100", example = "20")
            @RequestParam(required = false) Integer size,

            @Parameter(description = "Сортировка: поле и направление, допустимы createdAt и id", example = "createdAt,desc")
            @RequestParam(required = false) String sort
    ) {
        RequestSearchCriteria criteria = new RequestSearchCriteria(scope, status, from, to, page, size, sort);
        return ResponseEntity.ok(service.list(criteria));
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "История переходов заявки",
            description = "Журнал смен статуса в хронологическом порядке: кто, когда, откуда и куда перевёл. " +
                    "Редактирование полей в журнал не попадает. Чужая история сотруднику возвращает 404.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Список записей истории",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = HistoryItemDto.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<List<HistoryItemDto>> history(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id) {
        return ResponseEntity.ok(service.getHistory(id));
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Отправить на рассмотрение",
            description = "Перевод DRAFT → UNDER_REVIEW. Выполняет только автор заявки. " +
                    "Требуется актуальная версия.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Заявка отправлена, статус UNDER_REVIEW",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Отсутствует version",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Отправлять может только создатель заявки",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Конфликт версий или запрещённый переход",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> submit(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody ActionVersionDto dto
    ) {
        return ResponseEntity.ok(service.submit(id, dto));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Одобрить заявку",
            description = "Перевод UNDER_REVIEW → APPROVED. Только роль APPROVER и только чужая заявка: " +
                    "рассматривать собственную запрещено.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Заявка одобрена",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Отсутствует version",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Нет роли ответственного или это собственная заявка",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Конфликт версий или запрещённый переход",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> approve(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody ActionVersionDto dto
    ) {
        return ResponseEntity.ok(service.approve(id, dto));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Отклонить заявку",
            description = "Перевод UNDER_REVIEW → REJECTED. Только роль APPROVER и только чужая заявка. " +
                    "Комментарий обязателен и сохраняется как причина отказа.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Заявка отклонена, причина сохранена",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Отсутствует комментарий или version",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Нет роли ответственного или это собственная заявка",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Конфликт версий или запрещённый переход",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> reject(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody RejectRequestDto dto
    ) {
        return ResponseEntity.ok(service.reject(id, dto));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Отменить заявку",
            description = "Перевод в CANCELLED из DRAFT или UNDER_REVIEW. Выполняет только автор заявки.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Заявка отменена",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = RequestDetailDto.class))),
            @ApiResponse(responseCode = "400", description = "Отсутствует version",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Нет входа",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Отменять может только создатель заявки",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Заявка не найдена или недоступна",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Конфликт версий или запрещённый переход",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<RequestDetailDto> cancel(
            @Parameter(description = "Идентификатор заявки", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody ActionVersionDto dto
    ) {
        return ResponseEntity.ok(service.cancel(id, dto));
    }
}