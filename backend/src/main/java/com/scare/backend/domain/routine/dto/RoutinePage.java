package com.scare.backend.domain.routine.dto;

import java.util.List;

public record RoutinePage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}
