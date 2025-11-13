package com.example.queuectl;

import java.time.Instant;

public class Job {
    public enum State { pending, processing, completed, failed, dead }

    public String id;
    public String command;
    public State state;
    public int attempts;
    public int maxRetries;
    public Instant createdAt;
    public Instant updatedAt;
    public Instant nextRunAt; // nullable
    public String lastError;
    public Integer exitCode;

    public Job() {}

    public Job(String id, String command, int maxRetries) {
        this.id = id;
        this.command = command;
        this.state = State.pending;
        this.attempts = 0;
        this.maxRetries = maxRetries;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.nextRunAt = Instant.now();
    }

    public boolean isEligible() {
        return state == State.pending && (nextRunAt == null || !nextRunAt.isAfter(Instant.now()));
    }
}
