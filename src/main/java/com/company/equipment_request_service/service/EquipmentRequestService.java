package com.company.equipment_request_service.service;

import com.company.equipment_request_service.dto.*;
import com.company.equipment_request_service.entity.*;
import com.company.equipment_request_service.event.RequestStatusChangedEvent;
import com.company.equipment_request_service.lifecycle.RequestLifecyclePolicy;
import com.company.equipment_request_service.outbox.OutboxRecorder;
import com.company.equipment_request_service.repository.EquipmentRequestRepository;
import com.company.equipment_request_service.repository.RequestStatusHistoryRepository;
import com.company.equipment_request_service.repository.UserRepository;
import com.company.equipment_request_service.security.CurrentUser;
import com.company.equipment_request_service.security.CurrentUserProvider;
import com.company.equipment_request_service.web.error.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.company.equipment_request_service.specification.EquipmentRequestSpecifications;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import java.time.Instant;

@Service
public class EquipmentRequestService {

    private final EquipmentRequestRepository requestRepo;
    private final UserRepository userRepo;
    private final RequestStatusHistoryRepository historyRepo;
    private final CurrentUserProvider currentUserProvider;
    private final OutboxRecorder outbox;

    public EquipmentRequestService(
            EquipmentRequestRepository requestRepo,
            UserRepository userRepo,
            RequestStatusHistoryRepository historyRepo,
            CurrentUserProvider currentUserProvider,
            OutboxRecorder outbox
    ) {
        this.requestRepo = requestRepo;
        this.userRepo = userRepo;
        this.historyRepo = historyRepo;
        this.currentUserProvider = currentUserProvider;
        this.outbox = outbox;
    }

    private void assertVisibleToUser(EquipmentRequest r, CurrentUser cu) {
        if (cu.role() == UserRole.EMPLOYEE && !r.getAuthor().getId().equals(cu.id())) {
            throw new RequestNotFoundException(r.getId());
        }
    }

    @Transactional
    public RequestDetailDto create(CreateRequestDto dto) {
        CurrentUser cu = currentUserProvider.currentUser();

        User author = userRepo.findById(cu.id())
                .orElseThrow(() -> new CurrentUserNotFoundException(cu.id()));

        EquipmentRequest r = new EquipmentRequest();
        r.setAuthor(author);
        r.setEquipmentName(dto.equipmentName());
        r.setQuantity(dto.quantity());
        r.setJustification(dto.justification());
        r.setStatus(RequestStatus.DRAFT);

        Instant now = Instant.now();
        r.setCreatedAt(now);
        r.setUpdatedAt(now);

        EquipmentRequest saved = requestRepo.save(r);
        recordStatusHistory(saved, author, null, RequestStatus.DRAFT, null);

        return RequestDetailDto.from(saved);
    }

    @Transactional(readOnly = true)
    public RequestDetailDto getById(Long id) {
        EquipmentRequest r = requestRepo.findById(id)
                .orElseThrow(() -> new RequestNotFoundException(id));

        CurrentUser cu = currentUserProvider.currentUser();
        assertVisibleToUser(r, cu);
        return RequestDetailDto.from(r);
    }

    @Transactional
    public RequestDetailDto update(Long id, UpdateRequestDto dto) {
        EquipmentRequest r = loadAndCheckVersion(id, dto.version());

        CurrentUser cu = currentUserProvider.currentUser();
        assertVisibleToUser(r, cu);
        if (cu.role() == UserRole.APPROVER && !r.getAuthor().getId().equals(cu.id())) {
            throw new ForbiddenException("Ответственный не может редактировать чужую заявку");
        }

        RequestLifecyclePolicy.assertAllowed(RequestLifecyclePolicy.Action.EDIT, r.getStatus());
        if (dto.equipmentName() != null && !dto.equipmentName().isBlank()) r.setEquipmentName(dto.equipmentName());
        if (dto.quantity() != null) r.setQuantity(dto.quantity());
        if (dto.justification() != null && !dto.justification().isBlank()) r.setJustification(dto.justification());
        r.setUpdatedAt(Instant.now());

        try {
            EquipmentRequest saved = requestRepo.saveAndFlush(r);
            return RequestDetailDto.from(saved);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new VersionConflictException(
                    "Заявка была изменена другим пользователем. Обновите данные и повторите.");
        }
    }

    @Transactional(readOnly = true)
    public PageResponseDto<RequestListItemDto> list(RequestSearchCriteria c) {

        Specification<EquipmentRequest> spec = Specification.where(null);

        CurrentUser cu = currentUserProvider.currentUser();
        if (cu.role() == UserRole.EMPLOYEE) {
            spec = spec.and(EquipmentRequestSpecifications.byAuthor(cu.id()));
        } else {
            String scope = (c.scope() == null || c.scope().isBlank()) ? "all" : c.scope().trim().toLowerCase();
            switch (scope) {
                case "all"     -> { }
                case "mine"    -> spec = spec.and(EquipmentRequestSpecifications.byAuthor(cu.id()));
                case "pending" -> spec = spec.and(EquipmentRequestSpecifications.pendingFor(cu.id()));
                default -> throw new BadRequestException("INVALID_SCOPE",
                        "Неизвестное значение scope: '" + c.scope() + "'",
                        List.of(new FieldErrorDto("scope", "допустимо: all, mine, pending")));
            }
        }

        if (c.status() != null && !c.status().isBlank()) {
            RequestStatus status;
            try {
                status = RequestStatus.valueOf(c.status().trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("INVALID_STATUS",
                        "Неизвестный статус: '" + c.status() + "'",
                        List.of(new FieldErrorDto("status",
                                "допустимо: DRAFT, UNDER_REVIEW, APPROVED, REJECTED, CANCELLED")));
            }
            spec = spec.and(EquipmentRequestSpecifications.byStatus(status));
        }

        Instant from = parseInstantOrThrow(c.from(), "from");
        Instant to   = parseInstantOrThrow(c.to(),   "to");
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("INVALID_DATE_RANGE",
                    "Начало диапазона не позже окончания: from=" + c.from() + ", to=" + c.to(),
                    List.of(new FieldErrorDto("from", "from не может быть позже to")));
        }
        if (from != null && to != null) {
            spec = spec.and(EquipmentRequestSpecifications.byCreatedBetween(from, to));
        } else if (from != null) {
            spec = spec.and(EquipmentRequestSpecifications.byCreatedBetween(from, Instant.MAX));
        } else if (to != null) {
            spec = spec.and(EquipmentRequestSpecifications.byCreatedBetween(Instant.MIN, to));
        }

        int page = (c.page() == null) ? 0 : c.page();
        int size = (c.size() == null) ? 20 : c.size();
        List<FieldErrorDto> pageErrors = new ArrayList<>();
        if (page < 0) pageErrors.add(new FieldErrorDto("page", "номер страницы не может быть отрицательным"));
        if (size < 1 || size > 100) pageErrors.add(new FieldErrorDto("size", "размер страницы от 1 до 100"));
        if (!pageErrors.isEmpty()) {
            throw new BadRequestException("VALIDATION_ERROR",
                    pageErrors.stream().map(f -> f.field() + ": " + f.message())
                            .collect(java.util.stream.Collectors.joining("; ")),
                    pageErrors);
        }

        Sort sort = buildSort(c.sort());
        Pageable pageable = PageRequest.of(page, size, sort);

        Page<EquipmentRequest> result = requestRepo.findAll(spec, pageable);

        Page<RequestListItemDto> mapped = result.map(RequestListItemDto::from);
        return PageResponseDto.of(mapped);
    }

    @Transactional
    public RequestDetailDto submit(Long id, ActionVersionDto dto) {
        return changeStatus(id, dto.version(), RequestLifecyclePolicy.Action.SUBMIT, null);
    }

    @Transactional
    public RequestDetailDto approve(Long id, ActionVersionDto dto) {
        return changeStatus(id, dto.version(), RequestLifecyclePolicy.Action.APPROVE, null);
    }

    @Transactional
    public RequestDetailDto reject(Long id, RejectRequestDto dto) {
        return changeStatus(id, dto.version(), RequestLifecyclePolicy.Action.REJECT, dto.comment());
    }

    @Transactional
    public RequestDetailDto cancel(Long id, ActionVersionDto dto) {
        return changeStatus(id, dto.version(), RequestLifecyclePolicy.Action.CANCEL, null);
    }

    @Transactional(readOnly = true)
    public List<HistoryItemDto> getHistory(Long requestId) {
        EquipmentRequest r = requestRepo.findById(requestId)
                .orElseThrow(() -> new RequestNotFoundException(requestId));
        CurrentUser cu = currentUserProvider.currentUser();
        assertVisibleToUser(r, cu);
        return historyRepo.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)
                .stream()
                .map(HistoryItemDto::from)
                .toList();
    }

    private Instant parseInstantOrThrow(String value, String field) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new BadRequestException("INVALID_DATE_FORMAT",
                    "Некорректный формат даты в параметре " + field + ": '" + value + "'",
                    List.of(new FieldErrorDto(field, "ожидался ISO 8601 UTC, напр. 2026-10-12T15:30:00Z")));
        }
    }

    private Sort buildSort(String sortParam) {
        Set<String> allowed = Set.of("createdAt", "id");
        Sort base;

        if (sortParam == null || sortParam.isBlank()) {
            base = Sort.by(Sort.Direction.DESC, "createdAt");
        } else {
            String[] parts = sortParam.trim().split(",", -1);

            if (parts.length > 2) {
                throw new BadRequestException("INVALID_SORT",
                        "Некорректный параметр сортировки: '" + sortParam + "'",
                        List.of(new FieldErrorDto("sort", "ожидалось: поле,asc|desc")));
            }

            String field = parts[0].trim();
            if (!allowed.contains(field)) {
                throw new BadRequestException("INVALID_SORT",
                        "Неизвестное поле сортировки: '" + field + "'",
                        List.of(new FieldErrorDto("sort", "допустимо: createdAt, id")));
            }

            Sort.Direction dir = Sort.Direction.DESC;
            if (parts.length == 2) {
                String d = parts[1].trim().toLowerCase();
                if (d.equals("asc")) {
                    dir = Sort.Direction.ASC;
                } else if (d.equals("desc")) {
                    dir = Sort.Direction.DESC;
                } else {
                    throw new BadRequestException("INVALID_SORT",
                            "Неизвестное направление сортировки: '" + parts[1] + "'",
                            List.of(new FieldErrorDto("sort", "допустимо: asc, desc")));
                }
            }
            base = Sort.by(dir, field);
        }

        boolean hasId = base.stream().anyMatch(o -> "id".equals(o.getProperty()));
        return hasId ? base : base.and(Sort.by(Sort.Direction.ASC, "id"));
    }

    private EquipmentRequest loadAndCheckVersion(Long id, Integer requestedVersion) {
        EquipmentRequest r = requestRepo.findById(id)
                .orElseThrow(() -> new RequestNotFoundException(id));

        if (requestedVersion == null) {
            throw new BadRequestException(
                    "VALIDATION_ERROR",
                    "Поле version обязательно для изменения",
                    List.of(new FieldErrorDto("version", "обязательно"))
            );
        }

        if (!requestedVersion.equals(r.getVersion())) {
            throw new VersionConflictException(
                    "Заявка была изменена другим пользователем. Обновите данные и повторите."
            );
        }

        return r;
    }

    private void recordStatusHistory(
            EquipmentRequest request,
            User changedBy,
            RequestStatus previousStatus,
            RequestStatus newStatus,
            String comment
    ) {
        RequestStatusHistory h = new RequestStatusHistory();
        h.setRequest(request);
        h.setChangedBy(changedBy);
        h.setPreviousStatus(previousStatus);
        h.setNewStatus(newStatus);
        h.setComment(comment);
        h.setCreatedAt(Instant.now());
        historyRepo.save(h);
    }

    private RequestDetailDto changeStatus(
            Long id,
            Integer requestedVersion,
            RequestLifecyclePolicy.Action action,
            String comment
    ) {
        EquipmentRequest r = loadAndCheckVersion(id, requestedVersion);

        RequestStatus previousStatus = r.getStatus();

        CurrentUser cu = currentUserProvider.currentUser();
        assertVisibleToUser(r, cu);

        switch (action) {
            case SUBMIT, CANCEL -> {
                if (!r.getAuthor().getId().equals(cu.id())) {
                    throw new ForbiddenException("Отправлять и отменять может только создатель заявки");
                }
            }
            case APPROVE, REJECT -> {
                if (cu.role() != UserRole.APPROVER) {
                    throw new ForbiddenException("Решение принимает только ответственный");
                }
                if (r.getAuthor().getId().equals(cu.id())) {
                    throw new ForbiddenException("Ответственный не может рассматривать собственную заявку");
                }
            }
            case EDIT -> { }
        }

        RequestLifecyclePolicy.assertAllowed(action, previousStatus);

        RequestStatus nextStatus = RequestLifecyclePolicy.targetStatus(action);

        User changedBy = userRepo.findById(cu.id())
                .orElseThrow(() -> new CurrentUserNotFoundException(cu.id()));

        r.setStatus(nextStatus);
        r.setUpdatedAt(Instant.now());
        if (action == RequestLifecyclePolicy.Action.REJECT) {
            r.setDecisionComment(comment);
        }

        try {
            EquipmentRequest saved = requestRepo.saveAndFlush(r);
            recordStatusHistory(saved, changedBy, previousStatus, nextStatus, comment);

            // НЕДЕЛЯ 10: событие в outbox — в ТОЙ ЖЕ транзакции, что статус и история.
            // Запрещённый переход выше уже бросил исключение, сюда не дошли.
            // Откат транзакции откатит и эту запись.
            outbox.record(RequestStatusChangedEvent.of(
                    saved.getId(),
                    saved.getAuthor().getId(),
                    previousStatus.name(),
                    nextStatus.name()));

            return RequestDetailDto.from(saved);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new VersionConflictException(
                    "Заявка была изменена другим пользователем. Обновите данные и повторите.");
        }
    }
}