package com.scare.backend.domain.routine;

import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.persistence.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class RoutineService {
    private final RoutineRepository routines;
    private final RoutineTemplateRepository templates;
    private final EntityManager em;
    private final List<RoutineDeletionGuard> deletionGuards;

    public RoutineService(RoutineRepository routines, RoutineTemplateRepository templates, EntityManager em,
                          List<RoutineDeletionGuard> deletionGuards) {
        this.routines = routines;
        this.templates = templates;
        this.em = em;
        this.deletionGuards = deletionGuards;
    }
    @Transactional
    public RoutineResponse create(JwtPrincipal principal, RoutineWriteRequest request) {
        UserEntity user = currentUser(principal, true);
        if (request == null || request.expectedRevision() != null) RoutineInput.invalid();
        RoutineInput.name(request.name());
        var items = RoutineInput.items(request.items(), Set.of());
        return response(routines.saveAndFlush(new RoutineEntity(user, request.name(), items, null, null)));
    }
    public RoutineResponse detail(JwtPrincipal principal, long id) {
        return response(owned(currentUser(principal, false).getId(), id));
    }
    public RoutinePage<RoutineResponse> list(JwtPrincipal principal, int page, int size) {
        var user = currentUser(principal, false);
        var result = routines.findByOwnerIdAndDeletedAtIsNull(user.getId(), pageable(page, size));
        return new RoutinePage<>(result.stream().map(this::response).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
    @Transactional
    public RoutineResponse update(JwtPrincipal principal, long id, RoutineWriteRequest request) {
        var user = currentUser(principal, true);
        var routine = owned(user.getId(), id);
        if (request == null) RoutineInput.invalid();
        expectedRevision(routine, request.expectedRevision());
        RoutineInput.name(request.name());
        var ids = routine.getItems().stream().map(RoutineItem::getItemId).collect(Collectors.toSet());
        var items = RoutineInput.items(request.items(), ids);
        routine.replace(request.name(), items);
        em.flush(); // Expose the committed revision candidate, never the pre-update version.
        return response(routine);
    }
    @Transactional
    public void delete(JwtPrincipal principal, long id, Long expectedRevision) {
        var user = currentUser(principal, true);
        var routine = owned(user.getId(), id);
        expectedRevision(routine, expectedRevision);
        for (var guard : deletionGuards) guard.checkDeletable(user.getId(), id);
        routine.delete();
        em.flush();
    }
    public RoutinePage<RoutineTemplateResponse> templates(JwtPrincipal principal, int page, int size) {
        currentUser(principal, false);
        var result = templates.findByPublishedTrue(pageable(page, size));
        return new RoutinePage<>(result.stream().map(this::templateResponse).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
    public RoutineTemplateResponse template(JwtPrincipal principal, long id) {
        currentUser(principal, false);
        return templateResponse(templates.findByIdAndPublishedTrue(id).orElseThrow(RoutineService::templateMissing));
    }
    @Transactional
    public RoutineResponse copy(JwtPrincipal principal, long templateId, RoutineCopyRequest request) {
        var user = currentUser(principal, true);
        // Lock the template too, so publication/revision cannot change during the copy.
        var template = em.find(RoutineTemplateEntity.class, templateId, LockModeType.PESSIMISTIC_READ);
        if (template == null || !template.isPublished()) throw templateMissing();
        if (request == null) RoutineInput.invalid();
        RoutineInput.name(request.name());
        RoutineInput.revision(request.sourceRevision());
        if (!Objects.equals(template.getRevision(), request.sourceRevision())) throw revisionConflict();
        var items = new ArrayList<RoutineItem>();
        for (var item : template.getItems()) items.add(item.copyFor(items.size() + 1));
        return response(routines.saveAndFlush(new RoutineEntity(user, request.name(), items,
                template.getId(), template.getRevision())));
    }
    private RoutineEntity owned(Long ownerId, long id) {
        return routines.findByIdAndOwnerIdAndDeletedAtIsNull(id, ownerId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ROUTINE_NOT_FOUND", "Routine not found."));
    }
    private UserEntity currentUser(JwtPrincipal principal, boolean lock) {
        if (principal == null || principal.userId() == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        var user = lock ? em.find(UserEntity.class, principal.userId(), LockModeType.PESSIMISTIC_WRITE)
                : em.find(UserEntity.class, principal.userId());
        if (user == null) throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        if (user.getStatus() == UserStatus.WITHDRAWN) throw new ApiException(ErrorCode.USER_WITHDRAWN);
        return user;
    }
    private static void expectedRevision(RoutineEntity routine, Long expected) {
        RoutineInput.revision(expected);
        if (!Objects.equals(routine.getRevision(), expected)) throw revisionConflict();
    }
    private static ApiException revisionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "ROUTINE_REVISION_CONFLICT", "Read the latest definition before editing.");
    }
    private static ApiException templateMissing() {
        return new ApiException(HttpStatus.NOT_FOUND, "ROUTINE_TEMPLATE_NOT_FOUND", "Routine template not found.");
    }
    private static Pageable pageable(int page, int size) {
        if (page < 0 || size < 1 || size > 100) RoutineInput.invalid();
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
    }
    private RoutineResponse response(RoutineEntity routine) {
        return new RoutineResponse(routine.getId(), routine.getRevision(), routine.getName(),
                routine.getSourceTemplateId(), routine.getSourceTemplateRevision(),
                routine.getItems().stream().map(RoutineItem::response).toList(), routine.getCreatedAt(), routine.getUpdatedAt());
    }
    private RoutineTemplateResponse templateResponse(RoutineTemplateEntity template) {
        return new RoutineTemplateResponse(template.getId(), template.getRevision(), template.getName(),
                template.getItems().stream().map(RoutineItem::response).toList());
    }
}
