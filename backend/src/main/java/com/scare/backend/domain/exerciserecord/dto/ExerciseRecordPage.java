package com.scare.backend.domain.exerciserecord.dto;
import java.util.List;
public record ExerciseRecordPage(List<ExerciseRecordResponse> content, int page, int size,
        long totalElements, int totalPages) {}
