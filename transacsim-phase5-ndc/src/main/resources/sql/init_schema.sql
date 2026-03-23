-- TransacSim Database Schema
-- MySQL 8.0+
-- Run once to initialize the database

CREATE DATABASE IF NOT EXISTS transacsim
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE transacsim;

-- Transactions (template storage)
CREATE TABLE IF NOT EXISTS transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(200),
    description TEXT,
    protocol VARCHAR(20) NOT NULL COMMENT 'ISO8583, SPDH, HPDH, PSTM, STM',
    message_type VARCHAR(10) COMMENT 'MTI for ISO8583',
    fields_json MEDIUMTEXT COMMENT 'JSON map of field key->value',
    raw_payload MEDIUMTEXT COMMENT 'Original raw string',
    batch_name VARCHAR(100) COMMENT 'Group/batch identifier',
    batch_order INT DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_protocol (protocol),
    INDEX idx_batch (batch_name),
    INDEX idx_message_type (message_type)
) ENGINE=InnoDB;

-- Validation cases
CREATE TABLE IF NOT EXISTS validation_cases (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description TEXT,
    transaction_id BIGINT,
    expected_fields_json TEXT COMMENT 'JSON map of expected field->value in response',
    last_result VARCHAR(20) COMMENT 'PASS, FAIL, ERROR',
    last_run DATETIME,
    run_count INT DEFAULT 0,
    pass_count INT DEFAULT 0,
    fail_count INT DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (transaction_id) REFERENCES transactions(id) ON DELETE SET NULL,
    INDEX idx_result (last_result)
) ENGINE=InnoDB;

-- Validation run history
CREATE TABLE IF NOT EXISTS validation_runs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    case_id BIGINT NOT NULL,
    run_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    result VARCHAR(20),
    response_time_ms BIGINT,
    request_payload MEDIUMTEXT,
    response_payload MEDIUMTEXT,
    failed_fields_json TEXT COMMENT 'JSON list of {field, expected, actual}',
    error_message TEXT,
    FOREIGN KEY (case_id) REFERENCES validation_cases(id) ON DELETE CASCADE,
    INDEX idx_case_result (case_id, result)
) ENGINE=InnoDB;

-- Connection profiles
CREATE TABLE IF NOT EXISTS connection_profiles (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    host VARCHAR(200) NOT NULL,
    port INT NOT NULL,
    mode VARCHAR(20) NOT NULL COMMENT 'EMITTER, ACQUIRER',
    protocol VARCHAR(20) NOT NULL,
    length_format VARCHAR(20) DEFAULT 'ASCII_4',
    connect_timeout_ms INT DEFAULT 5000,
    read_timeout_ms INT DEFAULT 30000,
    auto_reconnect BOOLEAN DEFAULT FALSE,
    description TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- Stress test results
CREATE TABLE IF NOT EXISTS stress_test_results (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    test_name VARCHAR(200),
    start_time DATETIME,
    end_time DATETIME,
    target_tps INT,
    actual_tps DOUBLE,
    total_sent BIGINT,
    total_success BIGINT,
    total_error BIGINT,
    total_timeout BIGINT,
    avg_response_ms DOUBLE,
    min_response_ms BIGINT,
    max_response_ms BIGINT,
    p95_response_ms BIGINT,
    p99_response_ms BIGINT,
    connection_profile_id VARCHAR(36),
    notes TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- Sample data: ISO8583 authorization template
INSERT INTO transactions (name, description, protocol, message_type, fields_json, batch_name, batch_order)
VALUES (
    'ISO8583 Auth Request',
    'Standard authorization 0200 template',
    'ISO8583',
    '0200',
    '{"MTI":"0200","DE2":"4111111111111111","DE3":"000000","DE4":"000000010000","DE7":"1012125600","DE11":"000001","DE12":"125600","DE13":"1012","DE14":"2512","DE18":"5411","DE22":"051","DE25":"00","DE32":"12345","DE35":"4111111111111111=2512","DE37":"123456789012","DE41":"TERM0001","DE42":"MERCHANT001    ","DE43":"TEST MERCHANT           CITY   AR","DE49":"840"}',
    'Sample_Auth',
    1
);

INSERT INTO transactions (name, description, protocol, message_type, fields_json, batch_name, batch_order)
VALUES (
    'ISO8583 Echo Test',
    'Network echo / sign-on test 0800',
    'ISO8583',
    '0800',
    '{"MTI":"0800","DE7":"1012125600","DE11":"000001","DE70":"001"}',
    'Sample_Auth',
    2
);

INSERT INTO transactions (name, description, protocol, message_type, fields_json, batch_name, batch_order)
VALUES (
    'SPDH Cash Withdrawal',
    'ATM cash withdrawal SPDH message',
    'SPDH',
    'SPDH-10',
    '{"MSG_CLASS":"1","MSG_SUBCLASS":"0","STAN":"000001","DATE_TIME":"260321140000","TERMINAL_ID":"ATM00001","BANK_ID":"000001","PAN":"4111111111111111","EXPIRY":"2512","AMOUNT":"000000050000","CURRENCY":"USD"}',
    'Sample_SPDH',
    1
);
