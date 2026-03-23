package com.transacsim.network;

import com.transacsim.model.ConnectionProfile;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Manages multiple simultaneous HostConnections.
 * Supports opening different Emitter/Acquirer connections to different ports.
 */
public class ConnectionManager {

    private static final Logger log = LogManager.getLogger(ConnectionManager.class);
    private static ConnectionManager instance;

    private final Map<String, HostConnection> connections = new ConcurrentHashMap<>();
    private final List<Consumer<ConnectionEvent>> listeners = new ArrayList<>();

    private ConnectionManager() {}

    public static ConnectionManager getInstance() {
        if (instance == null) instance = new ConnectionManager();
        return instance;
    }

    public HostConnection openConnection(ConnectionProfile profile) {
        String key = buildKey(profile);
        if (connections.containsKey(key)) {
            log.warn("Connection already exists for key: {}", key);
            return connections.get(key);
        }

        HostConnection conn = new HostConnection(profile);
        conn.setOnConnectionEvent(event -> {
            notifyListeners(new ConnectionEvent(profile, event));
            if (event.startsWith("DISCONNECTED")) {
                connections.remove(key);
            }
        });
        conn.setOnError(err -> log.error("Connection error [{}]: {}", key, err));

        if (conn.connect()) {
            connections.put(key, conn);
            log.info("Connection opened: {}", key);
            return conn;
        }
        return null;
    }

    public void closeConnection(String connectionId) {
        HostConnection conn = connections.remove(connectionId);
        if (conn != null) {
            conn.disconnect();
            log.info("Connection closed: {}", connectionId);
        }
    }

    public void closeAll() {
        connections.values().forEach(HostConnection::disconnect);
        connections.clear();
    }

    public HostConnection getConnection(String connectionId) {
        return connections.get(connectionId);
    }

    public Collection<HostConnection> getAllConnections() {
        return connections.values();
    }

    public int getActiveCount() { return connections.size(); }

    public boolean hasActiveConnections() { return !connections.isEmpty(); }

    private String buildKey(ConnectionProfile profile) {
        return profile.getId();
    }

    public void addListener(Consumer<ConnectionEvent> listener) {
        listeners.add(listener);
    }

    private void notifyListeners(ConnectionEvent event) {
        listeners.forEach(l -> l.accept(event));
    }

    public record ConnectionEvent(ConnectionProfile profile, String event) {}
}
