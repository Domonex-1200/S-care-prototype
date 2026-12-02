package com.scare.backend.domain.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "meal_diaries")
class MealDiary {
    @Id
    @Column(name = "user_id")
    private Long userId;
    private long revision;
    @Column(nullable = false, columnDefinition = "text")
    private String payload;
    @Column(name = "applied_imports", nullable = false, columnDefinition = "text")
    private String appliedImports;

    protected MealDiary() {}

    MealDiary(long userId) {
        this.userId = userId;
        this.appliedImports = "[]";
    }

    long revision() { return revision; }
    String payload() { return payload; }
    String appliedImports() { return appliedImports; }

    void replace(String payload, String appliedImports) {
        this.payload = payload;
        this.appliedImports = appliedImports;
        revision++;
    }
}
