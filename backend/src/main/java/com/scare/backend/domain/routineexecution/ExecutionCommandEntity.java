package com.scare.backend.domain.routineexecution;

import jakarta.persistence.*;

/** Durable receipt: effect and receipt commit in the same transaction. */
@Entity
@Table(name = "routine_execution_commands", uniqueConstraints = @UniqueConstraint(
        name = "uk_execution_command", columnNames = {"execution_id", "command_id"}))
public class ExecutionCommandEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "execution_id", nullable = false) private RoutineExecutionEntity execution;
    @Column(name = "command_id", nullable = false, length = 128) private String commandId;
    @Lob @Column(nullable = false) private String requestPayload;
    @Lob @Column(nullable = false) private String responsePayload;
    protected ExecutionCommandEntity() {}
    ExecutionCommandEntity(RoutineExecutionEntity execution, String commandId, String request, String response) {
        this.execution = execution; this.commandId = commandId;
        this.requestPayload = request; this.responsePayload = response;
    }
    public String getRequestPayload() { return requestPayload; }
    public String getResponsePayload() { return responsePayload; }
}
