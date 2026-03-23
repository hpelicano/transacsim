package com.transacsim.protocol.spdh;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.*;

/**
 * SPDH (Secure Point-of-Sale Device Hardware) Protocol Parser
 * Used in NCR/Diebold ATM communication protocol
 * Format: Header + Subfields in TLV-like structure
 */
public class SPDHParser implements MessageParser {

    private static final Logger log = LogManager.getLogger(SPDHParser.class);

    // SPDH field definitions
    private static final Map<String, FieldDescriptor> FIELD_DEFS = new LinkedHashMap<>();

    static {
        FIELD_DEFS.put("MSG_CLASS",    new FieldDescriptor("Message Class",       "Message classification",            "an", 1,  true));
        FIELD_DEFS.put("MSG_SUBCLASS", new FieldDescriptor("Message Subclass",    "Message subclassification",         "an", 1,  true));
        FIELD_DEFS.put("REVERSAL",     new FieldDescriptor("Reversal Indicator",  "Y/N reversal flag",                 "a",  1,  false));
        FIELD_DEFS.put("STAN",         new FieldDescriptor("STAN",               "System Trace Audit Number",          "n",  6,  true));
        FIELD_DEFS.put("DATE_TIME",    new FieldDescriptor("Date/Time",           "Transaction date and time YYMMDDHHMMSS", "n", 12, true));
        FIELD_DEFS.put("PAN",          new FieldDescriptor("PAN",                "Primary Account Number",             "n",  19, false));
        FIELD_DEFS.put("EXPIRY",       new FieldDescriptor("Expiry Date",        "Card expiry YYMM",                   "n",  4,  false));
        FIELD_DEFS.put("TRACK2",       new FieldDescriptor("Track 2",            "Track 2 data",                       "ans",37, false));
        FIELD_DEFS.put("PIN_BLOCK",    new FieldDescriptor("PIN Block",          "Encrypted PIN block",                "b",  16, false));
        FIELD_DEFS.put("AMOUNT",       new FieldDescriptor("Amount",             "Transaction amount in cents",        "n",  12, false));
        FIELD_DEFS.put("SURCHARGE",    new FieldDescriptor("Surcharge",          "Surcharge amount",                   "n",  12, false));
        FIELD_DEFS.put("TERMINAL_ID",  new FieldDescriptor("Terminal ID",        "ATM/POS terminal identifier",        "ans",8,  true));
        FIELD_DEFS.put("BANK_ID",      new FieldDescriptor("Bank ID",            "Bank/Institution identifier",        "n",  6,  true));
        FIELD_DEFS.put("SEQ_NUM",      new FieldDescriptor("Sequence Number",    "Transaction sequence number",        "n",  6,  false));
        FIELD_DEFS.put("RESPONSE_CODE",new FieldDescriptor("Response Code",      "Host response code",                 "an", 3,  false));
        FIELD_DEFS.put("AUTH_CODE",    new FieldDescriptor("Auth Code",          "Authorization code",                 "ans",6,  false));
        FIELD_DEFS.put("CURRENCY",     new FieldDescriptor("Currency",           "Currency code ISO 4217",             "a",  3,  false));
        FIELD_DEFS.put("EMV_DATA",     new FieldDescriptor("EMV Data",           "ICC/EMV chip data",                  "b",  999,false));
        FIELD_DEFS.put("BALANCE",      new FieldDescriptor("Balance",            "Account balance",                    "n",  12, false));
    }

    @Override
    public Transaction parse(String rawMessage) throws Exception {
        if (rawMessage == null || rawMessage.length() < 4) {
            throw new Exception("SPDH message too short");
        }

        Transaction tx = new Transaction();
        tx.setProtocol(Transaction.Protocol.SPDH);
        tx.setRawPayload(rawMessage);

        int pos = 0;

        // SPDH Header: MSG_CLASS (1) + MSG_SUBCLASS (1) + STAN (6) + DATE_TIME (12) = 20 chars
        if (rawMessage.length() >= 1) {
            tx.setField("MSG_CLASS", String.valueOf(rawMessage.charAt(pos)));
            pos++;
        }
        if (rawMessage.length() >= 2) {
            tx.setField("MSG_SUBCLASS", String.valueOf(rawMessage.charAt(pos)));
            pos++;
        }

        // Set MTI-equivalent from class/subclass
        String msgClass = tx.getField("MSG_CLASS");
        String msgSubclass = tx.getField("MSG_SUBCLASS");
        tx.setMessageType("SPDH-" + msgClass + msgSubclass);

        if (rawMessage.length() >= pos + 6) {
            tx.setField("STAN", rawMessage.substring(pos, pos + 6));
            pos += 6;
        }
        if (rawMessage.length() >= pos + 12) {
            tx.setField("DATE_TIME", rawMessage.substring(pos, pos + 12));
            pos += 12;
        }

        // Parse remaining as delimited fields (SPDH uses FS - field separator 0x1C)
        String remaining = rawMessage.substring(pos);
        String[] parts = remaining.split("\u001C");

        // Map known positions
        String[] fieldOrder = {
            "TERMINAL_ID", "BANK_ID", "PAN", "EXPIRY", "TRACK2",
            "AMOUNT", "SURCHARGE", "PIN_BLOCK", "CURRENCY",
            "RESPONSE_CODE", "AUTH_CODE", "BALANCE", "EMV_DATA"
        };

        for (int i = 0; i < parts.length && i < fieldOrder.length; i++) {
            if (!parts[i].isBlank()) {
                tx.setField(fieldOrder[i], parts[i]);
            }
        }

        return tx;
    }

    @Override
    public String build(Transaction transaction) throws Exception {
        StringBuilder sb = new StringBuilder();
        Map<String, String> fields = transaction.getFields();

        // Header
        sb.append(fields.getOrDefault("MSG_CLASS", "1"));
        sb.append(fields.getOrDefault("MSG_SUBCLASS", "0"));
        sb.append(String.format("%-6s", fields.getOrDefault("STAN", "000001")));
        sb.append(String.format("%-12s", fields.getOrDefault("DATE_TIME", "000000000000")));

        // Delimited fields
        String[] fieldOrder = {
            "TERMINAL_ID", "BANK_ID", "PAN", "EXPIRY", "TRACK2",
            "AMOUNT", "SURCHARGE", "PIN_BLOCK", "CURRENCY",
            "RESPONSE_CODE", "AUTH_CODE", "BALANCE", "EMV_DATA"
        };

        boolean first = true;
        for (String key : fieldOrder) {
            if (!first) sb.append("\u001C");
            sb.append(fields.getOrDefault(key, ""));
            first = false;
        }

        return sb.toString();
    }

    @Override
    public Map<String, FieldDescriptor> getFieldDescriptors() {
        return FIELD_DEFS;
    }

    @Override
    public String validate(String rawMessage) {
        if (rawMessage == null || rawMessage.length() < 20) return "Message too short";
        try { parse(rawMessage); return null; }
        catch (Exception e) { return e.getMessage(); }
    }

    @Override
    public String format(String rawMessage) {
        try {
            Transaction tx = parse(rawMessage);
            StringBuilder sb = new StringBuilder();
            sb.append("=== SPDH Message ===\n");
            sb.append(String.format("%-20s %-35s %s\n", "Field", "Name", "Value"));
            sb.append("-".repeat(90)).append("\n");
            for (Map.Entry<String, String> e : tx.getFields().entrySet()) {
                FieldDescriptor desc = FIELD_DEFS.get(e.getKey());
                String name = desc != null ? desc.description() : e.getKey();
                sb.append(String.format("%-20s %-35s %s\n", e.getKey(), name, e.getValue()));
            }
            return sb.toString();
        } catch (Exception e) {
            return "SPDH parse error: " + e.getMessage();
        }
    }

    @Override
    public String getProtocolName() { return "SPDH"; }
}
