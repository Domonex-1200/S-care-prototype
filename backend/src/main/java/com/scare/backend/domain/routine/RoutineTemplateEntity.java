package com.scare.backend.domain.routine;

import com.scare.backend.domain.routine.dto.RoutineWriteRequest;
import jakarta.persistence.*;
import java.util.*;

/** Content is supplied by a reviewed DB import; no automatic production/demo seeding. */
@Entity
@Table(name = "routine_templates")
public class RoutineTemplateEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Version private Long revision;
    @Column(nullable = false, length = 100) private String name;
    @Column(nullable = false) private boolean published;
    @ElementCollection
    @CollectionTable(name = "routine_template_items", joinColumns = @JoinColumn(name = "template_id"),
            uniqueConstraints = @UniqueConstraint(name = "uk_template_item", columnNames = {"template_id", "item_id"}))
    @OrderBy("position ASC")
    private List<RoutineItem> items = new ArrayList<>();

    protected RoutineTemplateEntity() {}
    public RoutineTemplateEntity(String name, boolean published, List<RoutineWriteRequest.Item> items) {
        RoutineInput.name(name);
        this.name = name;
        this.published = published;
        this.items.addAll(RoutineInput.items(items, Set.of()));
    }
    public Long getId() { return id; }
    public Long getRevision() { return revision; }
    public String getName() { return name; }
    public boolean isPublished() { return published; }
    public List<RoutineItem> getItems() { return Collections.unmodifiableList(items); }
}
