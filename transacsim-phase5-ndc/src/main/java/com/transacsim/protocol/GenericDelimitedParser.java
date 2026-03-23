package com.transacsim.protocol;

import com.transacsim.model.Transaction;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.*;

/**
 * Generic parser for delimiter-based protocols (HPDH, PSTM, STM).
 * Uses FS (0x1C) as field separator.
 * Field definitions are passed at construction.
 */
public class GenericDelimitedParser implements MessageParser {

    private static final Logger log = LogManager.getLogger(GenericDelimitedParser.class);
    private static final char FS = '\u001C';

    private final String protocolName;
    private final List<String[]> fieldDefs; // [name, description, type, maxLen]
    private final Map<String, FieldDescriptor> descriptors;

    public GenericDelimitedParser(String protocolName, String[][] defs) {
        this.protocolName = protocolName;
        this.fieldDefs = Arrays.asList(defs);
        this.descriptors = new LinkedHashMap<>();
        for (String[] def : defs) {
            descriptors.put(def[0], new FieldDescriptor(
                def[0], def[1], def[2], Integer.parseInt(def[3]), false
            ));
        }
    }

    @Override
    public Transaction parse(String rawMessage) throws Exception {
        if (rawMessage == null || rawMessage.isBlank()) {
            throw new Exception(protocolName + " message is empty");
        }

        Transaction tx = new Transaction();
        tx.setProtocol(Transaction.Protocol.valueOf(protocolName));
        tx.setRawPayload(rawMessage);

        String[] parts = rawMessage.split(String.valueOf(FS), -1);

        for (int i = 0; i < parts.length && i < fieldDefs.size(); i++) {
            String[] def = fieldDefs.get(i);
            String value = parts[i];
            if (!value.isBlank()) {
                tx.setField(def[0], value);
            }
        }

        // Set message type from first field if available
        if (!fieldDefs.isEmpty()) {
            String firstField = fieldDefs.get(0)[0];
            tx.setMessageType(protocolName + "-" + tx.getField(firstField));
        }

        return tx;
    }

    @Override
    public String build(Transaction transaction) throws Exception {
        Map<String, String> fields = transaction.getFields();
        StringBuilder sb = new StringBuilder();
        boolean first = true;

        for (String[] def : fieldDefs) {
            if (!first) sb.append(FS);
            sb.append(fields.getOrDefault(def[0], ""));
            first = false;
        }
        return sb.toString();
    }

    @Override
    public Map<String, FieldDescriptor> getFieldDescriptors() {
        return descriptors;
    }

    @Override
    public String validate(String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) return "Empty message";
        return null;
    }

    @Override
    public String format(String rawMessage) {
        try {
            Transaction tx = parse(rawMessage);
            StringBuilder sb = new StringBuilder();
            sb.append("=== ").append(protocolName).append(" Message ===\n");
            sb.append(String.format("%-20s %-35s %s\n", "Field", "Description", "Value"));
            sb.append("-".repeat(90)).append("\n");
            for (Map.Entry<String, String> e : tx.getFields().entrySet()) {
                FieldDescriptor desc = descriptors.get(e.getKey());
                String description = desc != null ? desc.description() : e.getKey();
                sb.append(String.format("%-20s %-35s %s\n", e.getKey(), description, e.getValue()));
            }
            return sb.toString();
        } catch (Exception e) {
            return protocolName + " parse error: " + e.getMessage();
        }
    }

    @Override
    public String getProtocolName() { return protocolName; }
}
