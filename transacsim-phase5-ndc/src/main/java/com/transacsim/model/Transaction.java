package com.transacsim.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Represents a financial transaction with all its fields
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Transaction {

    public enum Status { PENDING, SENT, APPROVED, DECLINED, ERROR, TIMEOUT }
    public enum Protocol { ISO8583, SPDH, HPDH, PSTM, STM }

    private Long id;
    private String name;
    private String description;
    private Protocol protocol;
    private String messageType;         // MTI for ISO8583, message type for others
    private Map<String, String> fields; // field number/name -> value
    private String rawPayload;          // original string payload
    private String jsonPayload;         // JSON representation
    private Status status;
    private LocalDateTime createdAt;
    private LocalDateTime sentAt;
    private LocalDateTime responseAt;
    private String responsePayload;
    private Map<String, String> responseFields;
    private long responseTimeMs;
    private String errorMessage;
    private String batchName;
    private int batchOrder;
    private boolean isSaved;

    public Transaction() {
        this.fields = new LinkedHashMap<>();
        this.responseFields = new LinkedHashMap<>();
        this.status = Status.PENDING;
        this.createdAt = LocalDateTime.now();
        this.protocol = Protocol.ISO8583;
    }

    public Transaction copy() {
        Transaction copy = new Transaction();
        copy.name = this.name + " (copy)";
        copy.description = this.description;
        copy.protocol = this.protocol;
        copy.messageType = this.messageType;
        copy.fields = new LinkedHashMap<>(this.fields);
        copy.rawPayload = this.rawPayload;
        copy.jsonPayload = this.jsonPayload;
        copy.batchName = this.batchName;
        return copy;
    }

    public String toJson() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(this);
        } catch (Exception e) {
            return "{}";
        }
    }

    // Getters & Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Protocol getProtocol() { return protocol; }
    public void setProtocol(Protocol protocol) { this.protocol = protocol; }

    public String getMessageType() { return messageType; }
    public void setMessageType(String messageType) { this.messageType = messageType; }

    public Map<String, String> getFields() { return fields; }
    public void setFields(Map<String, String> fields) { this.fields = fields; }

    public void setField(String key, String value) { this.fields.put(key, value); }
    public String getField(String key) { return this.fields.getOrDefault(key, ""); }

    public String getRawPayload() { return rawPayload; }
    public void setRawPayload(String rawPayload) { this.rawPayload = rawPayload; }

    public String getJsonPayload() { return jsonPayload; }
    public void setJsonPayload(String jsonPayload) { this.jsonPayload = jsonPayload; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getResponseAt() { return responseAt; }
    public void setResponseAt(LocalDateTime responseAt) { this.responseAt = responseAt; }

    public String getResponsePayload() { return responsePayload; }
    public void setResponsePayload(String responsePayload) { this.responsePayload = responsePayload; }

    public Map<String, String> getResponseFields() { return responseFields; }
    public void setResponseFields(Map<String, String> responseFields) { this.responseFields = responseFields; }

    public long getResponseTimeMs() { return responseTimeMs; }
    public void setResponseTimeMs(long responseTimeMs) { this.responseTimeMs = responseTimeMs; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getBatchName() { return batchName; }
    public void setBatchName(String batchName) { this.batchName = batchName; }

    public int getBatchOrder() { return batchOrder; }
    public void setBatchOrder(int batchOrder) { this.batchOrder = batchOrder; }

    public boolean isSaved() { return isSaved; }
    public void setSaved(boolean saved) { isSaved = saved; }

    @Override
    public String toString() {
        return String.format("[%s] %s - %s", protocol, messageType, name);
    }
}
