# TransacSim — Financial Transaction Simulator

> Professional multi-protocol transaction simulator for ISO8583, SPDH, HPDH, PSTM, STM  
> Modes: **Emitter** (client) and **Acquirer** (server/responder)

---

## Features

| Module | Description |
|---|---|
| **Multi-Connection** | Open multiple simultaneous connections to different host ports |
| **Emitter Workspace** | Load transactions from DB, edit fields, send to host, inspect response |
| **Acquirer Workspace** | Auto-receive incoming messages, respond, log traffic |
| **Message Parser** | Parse any raw message string into a field-by-field breakdown |
| **Stress Test** | Configurable TPS (up to 5000+) with real-time metrics and live chart |
| **Validation Module** | *(next phase)* Configure expected responses, compare, log failures |
| **Regression Suite** | *(next phase)* Run ordered batches automatically |
| **PDF Reports** | *(next phase)* Export results as professional PDF reports |

---

## Prerequisites

- **Java 17+** (JDK, not JRE)
- **Maven 3.8+**
- **MySQL 8.0+**

---

## Quick Start

### 1. Clone and Build

```bash
git clone https://github.com/yourorg/transacsim.git
cd transacsim
mvn clean package -DskipTests
```

### 2. Initialize Database

```bash
mysql -u root -p < src/main/resources/sql/init_schema.sql
```

### 3. Run

```bash
java -jar target/transacsim-1.0.0.jar
```

On first launch, a `transacsim.properties` file is created in the current directory with default settings.

---

## Configuration

Edit `transacsim.properties` or use **Settings** dialog in the UI:

```properties
# Database
db.host=localhost
db.port=3306
db.name=transacsim
db.user=root
db.password=

# Network
net.default.host=localhost
net.default.port.emitter=6000
net.default.port.acquirer=7000
net.length.format=ASCII_4     # ASCII_4, ASCII_2, BINARY_2, BINARY_4, NONE

# Timeouts (ms)
net.timeout.connect=5000
net.timeout.read=30000

# Stress test
stress.default.tps=100
stress.max.tps=5000
```

---

## Message Format

TransacSim sends messages with a length header prefix:

```
[LENGTH_HEADER][PAYLOAD]
```

Length header formats:
- `ASCII_4`: 4 ASCII digits, e.g. `0128` means 128-byte payload
- `ASCII_2`: 2 ASCII digits
- `BINARY_2`: 2-byte big-endian binary length
- `BINARY_4`: 4-byte big-endian binary length
- `NONE`: no header, raw payload only

---

## Supported Protocols

| Protocol | Format | Used By |
|---|---|---|
| **ISO8583** | MTI + Bitmap + DE fields | Most payment networks |
| **SPDH** | Fixed header + FS-delimited | NCR/Diebold ATMs |
| **HPDH** | Fixed header + FS-delimited | HP/Hewlett-Packard ATM systems |
| **PSTM** | ID + sequence + FS-delimited | POS terminal messaging |
| **STM** | Type + length + FS-delimited | Generic terminal messaging |

---

## Project Structure

```
transacsim/
├── src/main/java/com/transacsim/
│   ├── TransacSimApp.java          # Entry point
│   ├── config/
│   │   └── AppConfig.java          # Properties-based config
│   ├── db/
│   │   ├── DatabaseManager.java    # HikariCP connection pool
│   │   └── TransactionDAO.java     # Transaction CRUD
│   ├── model/
│   │   ├── Transaction.java        # Core transaction model
│   │   └── ConnectionProfile.java  # Connection settings
│   ├── network/
│   │   ├── HostConnection.java     # Netty TCP connection
│   │   ├── MessageFrameDecoder.java # Length-header framing
│   │   └── ConnectionManager.java  # Multi-connection registry
│   ├── protocol/
│   │   ├── MessageParser.java      # Parser interface
│   │   ├── ParserRegistry.java     # Factory/registry
│   │   ├── GenericDelimitedParser.java
│   │   ├── iso8583/ISO8583Parser.java
│   │   └── spdh/SPDHParser.java
│   └── ui/
│       ├── UIConstants.java        # Colors, fonts, shared constants
│       ├── dashboard/
│       │   ├── MainDashboard.java
│       │   ├── ConnectionDialog.java
│       │   ├── ConnectionStatusCard.java
│       │   ├── DatabaseSettingsDialog.java
│       │   ├── SettingsDialog.java
│       │   ├── LogViewerDialog.java
│       │   └── StatusBar.java
│       ├── emitter/EmitterWindow.java
│       ├── acquirer/AcquirerWindow.java
│       ├── parser/ParserWindow.java
│       ├── stress/StressTestWindow.java
│       └── shared/
│           ├── TransactionListPanel.java
│           ├── FieldEditorPanel.java
│           └── MessageLogPanel.java
├── src/main/resources/
│   ├── log4j2.xml
│   └── sql/init_schema.sql
└── pom.xml
```

---

## Development Roadmap

### Phase 1 — Current ✅
- Core TCP/IP connectivity (Netty)
- ISO8583, SPDH, HPDH, PSTM, STM parsers
- Dashboard with multi-connection management
- Emitter & Acquirer workspaces
- Message Parser inspector
- Stress Test with real-time TPS chart

### Phase 2 — Next
- [ ] Validation module (expected vs actual field comparison)
- [ ] Regression test runner (ordered batch execution)
- [ ] PIN block encryption (DUKPT, ZPK)
- [ ] PTLF/FUP file integration

### Phase 3 — Future
- [ ] PDF report export (iText)
- [ ] Excel report export (Apache POI)
- [ ] Embedded REST API (trigger transactions from Postman/CI)
- [ ] Replay mode (reproduce historical transactions exactly)
- [ ] Mirror/echo Acquirer (auto-respond for Emitter testing)

---

## Tech Stack

| Library | Version | Purpose |
|---|---|---|
| Netty | 4.1.108 | Async TCP/IP |
| FlatLaf | 3.4.1 | Modern Swing UI (dark theme) |
| HikariCP | 5.1.0 | DB connection pooling |
| MySQL Connector | 8.3.0 | MySQL JDBC |
| Jackson | 2.17.1 | JSON parsing |
| JFreeChart | 1.5.4 | TPS/latency charts |
| iText 8 | 8.0.4 | PDF generation |
| Apache POI | 5.2.5 | Excel export |
| MigLayout | 11.3 | Swing layout |
| RSyntaxTextArea | 3.4.0 | Syntax-highlighted text |
| Log4j2 | 2.23.1 | Structured logging |

---

## License

Copyright © 2026 TransacSim Project. All rights reserved.
