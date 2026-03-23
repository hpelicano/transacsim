package com.transacsim.protocol;

import com.transacsim.model.Transaction;

import java.util.Map;

/**
 * Common interface for all protocol parsers.
 */
public interface MessageParser {

    /**
     * Parse a raw string into a Transaction with structured fields.
     */
    Transaction parse(String rawMessage) throws Exception;

    /**
     * Build a raw message string from a Transaction's fields.
     */
    String build(Transaction transaction) throws Exception;

    /**
     * Get a human-readable description of each field.
     */
    Map<String, FieldDescriptor> getFieldDescriptors();

    /**
     * Validate the structure of a raw message.
     * Returns null if valid, or error description if invalid.
     */
    String validate(String rawMessage);

    /**
     * Convert raw payload to a formatted string for display.
     */
    String format(String rawMessage);

    /**
     * Protocol name identifier.
     */
    String getProtocolName();

    record FieldDescriptor(
        String name,
        String description,
        String format,      // e.g. "n", "ans", "b"
        int maxLength,
        boolean mandatory
    ) {}
}
