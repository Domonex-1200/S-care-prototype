package com.scare.backend.domain.routine.dto;

import java.util.List;

public record RoutineTemplateResponse(Long templateId, long revision, String name, List<RoutineResponse.Item> items) {}
