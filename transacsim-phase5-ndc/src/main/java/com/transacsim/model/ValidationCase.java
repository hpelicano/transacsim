package com.transacsim.model;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Represents a test case: a transaction + expected response fields.
 */
public class ValidationCase {

    public enum Result { PASS, FAIL, ERROR, PENDING }

    private Long id;
    private String name;
    private String description;
    private Long transactionId;
    private Transaction transaction;           // loaded lazily
    private Map<String, String> expectedFields; // field -> expected value
    private Result lastResult;
    private LocalDateTime lastRun;
    private int runCount;
    private int passCount;
    private int failCount;
    private LocalDateTime createdAt;

    // Runtime (not persisted)
    private List<FieldMismatch> lastMismatches = new ArrayList<>();
    private String lastErrorMessage;
    private long lastResponseTimeMs;

    public ValidationCase() {
        this.expectedFields = new LinkedHashMap<>();
        this.lastResult = Result.PENDING;
        this.createdAt = LocalDateTime.now();
    }

    public record FieldMismatch(String field, String fieldName, String expected, String actual) {}

    // Getters & Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Long getTransactionId() { return transactionId; }
    public void setTransactionId(Long transactionId) { this.transactionId = transactionId; }

    public Transaction getTransaction() { return transaction; }
    public void setTransaction(Transaction transaction) { this.transaction = transaction; }

    public Map<String, String> getExpectedFields() { return expectedFields; }
    public void setExpectedFields(Map<String, String> expectedFields) { this.expectedFields = expectedFields; }

    public Result getLastResult() { return lastResult; }
    public void setLastResult(Result lastResult) { this.lastResult = lastResult; }

    public LocalDateTime getLastRun() { return lastRun; }
    public void setLastRun(LocalDateTime lastRun) { this.lastRun = lastRun; }

    public int getRunCount() { return runCount; }
    public void setRunCount(int runCount) { this.runCount = runCount; }

    public int getPassCount() { return passCount; }
    public void setPassCount(int passCount) { this.passCount = passCount; }

    public int getFailCount() { return failCount; }
    public void setFailCount(int failCount) { this.failCount = failCount; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public List<FieldMismatch> getLastMismatches() { return lastMismatches; }
    public void setLastMismatches(List<FieldMismatch> lastMismatches) { this.lastMismatches = lastMismatches; }

    public String getLastErrorMessage() { return lastErrorMessage; }
    public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }

    public long getLastResponseTimeMs() { return lastResponseTimeMs; }
    public void setLastResponseTimeMs(long lastResponseTimeMs) { this.lastResponseTimeMs = lastResponseTimeMs; }

    public double getPassRate() {
        return runCount == 0 ? 0.0 : (passCount * 100.0 / runCount);
    }

    @Override
    public String toString() { return name; }
}
