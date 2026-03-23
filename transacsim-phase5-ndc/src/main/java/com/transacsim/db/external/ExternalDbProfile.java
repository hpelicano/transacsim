package com.transacsim.db.external;

import java.util.UUID;

/**
 * Connection profile for external databases.
 * Supports HP NonStop SQL/MP, SQL/MX, Trafodion, and generic JDBC sources.
 */
public class ExternalDbProfile {

    private String id;
    private String name;
    private String host;
    private int port;
    private String username;
    private String password;
    private NonStopConnector.DriverType driverType;
    private String catalog;
    private String schema;
    private String serverDataSource;   // NonStop T4JDBC: DSN name
    private String customJdbcUrl;      // Override auto-built URL
    private int poolSize;
    private int connectTimeoutMs;
    private int queryTimeoutSec;
    private String testQuery;
    private String description;

    public ExternalDbProfile() {
        this.id = UUID.randomUUID().toString();
        this.port = 18650;             // Default NonStop T4JDBC port
        this.driverType = NonStopConnector.DriverType.NONSTOP_T4JDBC;
        this.poolSize = 5;
        this.connectTimeoutMs = 10000;
        this.queryTimeoutSec = 60;
        this.testQuery = "SELECT 1 FROM DUAL";
    }

    // Preset for NonStop SQL/MP
    public static ExternalDbProfile nonStopDefault(String name, String host, int port) {
        ExternalDbProfile p = new ExternalDbProfile();
        p.name = name;
        p.host = host;
        p.port = port;
        p.driverType = NonStopConnector.DriverType.NONSTOP_T4JDBC;
        p.testQuery = "SELECT * FROM SYSTEM_.SYSTEM_DEFAULTS WHERE ROWNUM <= 1";
        return p;
    }

    // Preset for Trafodion/SQL/MX
    public static ExternalDbProfile trafodionDefault(String name, String host, int port) {
        ExternalDbProfile p = new ExternalDbProfile();
        p.name = name;
        p.host = host;
        p.port = port;
        p.driverType = NonStopConnector.DriverType.TRAFODION;
        p.testQuery = "SELECT COUNT(*) FROM TRAFODION.\"_MD_\".OBJECTS";
        return p;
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

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public NonStopConnector.DriverType getDriverType() { return driverType; }
    public void setDriverType(NonStopConnector.DriverType driverType) { this.driverType = driverType; }

    public String getCatalog() { return catalog; }
    public void setCatalog(String catalog) { this.catalog = catalog; }

    public String getSchema() { return schema; }
    public void setSchema(String schema) { this.schema = schema; }

    public String getServerDataSource() { return serverDataSource; }
    public void setServerDataSource(String serverDataSource) { this.serverDataSource = serverDataSource; }

    public String getCustomJdbcUrl() { return customJdbcUrl; }
    public void setCustomJdbcUrl(String customJdbcUrl) { this.customJdbcUrl = customJdbcUrl; }

    public int getPoolSize() { return poolSize; }
    public void setPoolSize(int poolSize) { this.poolSize = poolSize; }

    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }

    public int getQueryTimeoutSec() { return queryTimeoutSec; }
    public void setQueryTimeoutSec(int queryTimeoutSec) { this.queryTimeoutSec = queryTimeoutSec; }

    public String getTestQuery() { return testQuery; }
    public void setTestQuery(String testQuery) { this.testQuery = testQuery; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @Override
    public String toString() {
        return String.format("%s [%s:%d] %s", name, host, port, driverType.displayName);
    }
}
