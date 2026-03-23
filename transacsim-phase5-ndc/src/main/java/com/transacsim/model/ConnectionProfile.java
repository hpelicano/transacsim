package com.transacsim.model;

import java.util.UUID;

/**
 * Represents a host connection profile
 */
public class ConnectionProfile {

    public enum Mode { EMITTER, ACQUIRER }
    public enum Protocol { ISO8583, SPDH, HPDH, PSTM, STM }
    public enum LengthFormat { ASCII_4, ASCII_2, BINARY_2, BINARY_4, NONE }

    private String id;
    private String name;
    private String host;
    private int port;
    private Mode mode;
    private Protocol protocol;
    private LengthFormat lengthFormat;
    private int connectTimeoutMs;
    private int readTimeoutMs;
    private boolean autoReconnect;
    private String description;

    public ConnectionProfile() {
        this.id = UUID.randomUUID().toString();
        this.connectTimeoutMs = 5000;
        this.readTimeoutMs = 30000;
        this.autoReconnect = false;
        this.lengthFormat = LengthFormat.ASCII_4;
        this.protocol = Protocol.ISO8583;
        this.mode = Mode.EMITTER;
    }

    public ConnectionProfile(String name, String host, int port, Mode mode, Protocol protocol) {
        this();
        this.name = name;
        this.host = host;
        this.port = port;
        this.mode = mode;
        this.protocol = protocol;
    }

    // Getters & Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }

    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }

    public Mode getMode() { return mode; }
    public void setMode(Mode mode) { this.mode = mode; }

    public Protocol getProtocol() { return protocol; }
    public void setProtocol(Protocol protocol) { this.protocol = protocol; }

    public LengthFormat getLengthFormat() { return lengthFormat; }
    public void setLengthFormat(LengthFormat lengthFormat) { this.lengthFormat = lengthFormat; }

    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }

    public int getReadTimeoutMs() { return readTimeoutMs; }
    public void setReadTimeoutMs(int readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }

    public boolean isAutoReconnect() { return autoReconnect; }
    public void setAutoReconnect(boolean autoReconnect) { this.autoReconnect = autoReconnect; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @Override
    public String toString() {
        return String.format("%s [%s:%d] %s/%s", name, host, port, mode, protocol);
    }
}
