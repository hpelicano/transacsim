package com.transacsim.protocol.ndc;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * NDC (NCR Direct Connect) Protocol Parser.
 *
 * NDC wire format:
 *   [Class][FS][SubClass][FS][TerminalID][FS][SeqNo][FS][TxnSeqNo][FS]
 *   [LocalDate][FS][LocalTime][FS][OperCode][FS][Track2][FS][Track1][FS]
 *   [Track3][FS][PINBlock][FS][BufferB][FS][BufferC]
 *
 * Field separator: 0x1C (FS)
 * Group separator: 0x1D (GS)
 * Record separator: 0x1E (RS)
 */
public class NDCParser implements MessageParser {

    private static final Logger log = LogManager.getLogger(NDCParser.class);
    private static final char FS = NDCMessage.FS;
    private static final char GS = NDCMessage.GS;
    private static final char RS = NDCMessage.RS;

    // ── MessageParser interface ──────────────────────────────────

    @Override
    public Transaction parse(String rawMessage) throws Exception {
        if (rawMessage == null || rawMessage.isBlank())
            throw new Exception("NDC message is empty");

        NDCMessage ndcMsg = parseNDC(rawMessage);
        Transaction tx = new Transaction();
        tx.setProtocol(Transaction.Protocol.valueOf("ISO8583")); // mapped to ISO8583 in enum; override via name
        tx.setRawPayload(rawMessage);
        tx.setMessageType("NDC-" + ndcMsg.getField("MSG_CLASS") + ndcMsg.getField("MSG_SUBCLASS"));
        tx.setFields(new LinkedHashMap<>(ndcMsg.getFields()));
        return tx;
    }

    @Override
    public String build(Transaction transaction) throws Exception {
        return buildFromFields(transaction.getFields());
    }

    @Override
    public Map<String, FieldDescriptor> getFieldDescriptors() {
        Map<String, FieldDescriptor> map = new LinkedHashMap<>();
        for (NDCMessage.FieldDef fd : NDCMessage.getTransactionRequestFields()) {
            map.put(fd.key(), new FieldDescriptor(fd.name(), fd.hint(), fd.format(), fd.maxLength(), fd.mandatory()));
        }
        return map;
    }

    @Override
    public String validate(String rawMessage) {
        try { parseNDC(rawMessage); return null; }
        catch (Exception e) { return e.getMessage(); }
    }

    @Override
    public String format(String rawMessage) {
        try {
            NDCMessage msg = parseNDC(rawMessage);
            StringBuilder sb = new StringBuilder();
            sb.append("=== NDC Message ===\n");
            sb.append(String.format("Class: %s (%s)\n",
                msg.getField("MSG_CLASS"),
                msg.getMessageClass() != null ? msg.getMessageClass().description : "?"));
            sb.append(String.format("SubClass: %s\n", msg.getField("MSG_SUBCLASS")));
            sb.append("-".repeat(72)).append("\n");
            sb.append(String.format("%-25s %-30s %s\n", "Field Key", "Field Name", "Value"));
            sb.append("-".repeat(72)).append("\n");
            for (Map.Entry<String, String> e : msg.getFields().entrySet()) {
                String name = getFieldDescriptors().containsKey(e.getKey())
                    ? getFieldDescriptors().get(e.getKey()).name() : e.getKey();
                sb.append(String.format("%-25s %-30s %s\n", e.getKey(), name, e.getValue()));
            }
            return sb.toString();
        } catch (Exception e) {
            return "NDC parse error: " + e.getMessage() + "\nRaw: " + rawMessage;
        }
    }

    @Override
    public String getProtocolName() { return "NDC"; }

    // ── NDC-specific parsing ─────────────────────────────────────

    /**
     * Parse a raw NDC wire message string into an NDCMessage object.
     */
    public NDCMessage parseNDC(String rawMessage) throws Exception {
        if (rawMessage == null || rawMessage.isBlank())
            throw new Exception("Empty NDC message");

        NDCMessage msg = new NDCMessage();
        msg.setRawMessage(rawMessage);

        // Split by FS
        String[] parts = rawMessage.split(String.valueOf(FS), -1);
        if (parts.length < 2)
            throw new Exception("NDC message missing field separators (expected FS=0x1C)");

        // Field 0: Message Class
        String msgClass = parts[0].trim();
        msg.setField("MSG_CLASS", msgClass);
        if (!msgClass.isBlank())
            msg.setMessageClass(NDCMessage.MessageClass.fromCode(msgClass.charAt(0)));

        // Field 1: Message Sub-Class
        String subClass = parts.length > 1 ? parts[1].trim() : "";
        msg.setField("MSG_SUBCLASS", subClass);
        if (!subClass.isBlank()) msg.setMessageSubClass(subClass.charAt(0));

        // Dispatch by class
        char cls = msgClass.isEmpty() ? '?' : msgClass.charAt(0);
        switch (cls) {
            case '1' -> parseTerminalCommand(msg, parts);
            case '2' -> parseDataCommand(msg, parts);
            case '4' -> parseTransactionReply(msg, parts);
            case '5' -> parseUnsolicitedStatus(msg, parts);
            case '6' -> parseSolicitedStatus(msg, parts);
            case '7', '8' -> parseEncryptionKey(msg, parts);
            default  -> parseGeneric(msg, parts);
        }

        log.debug("NDC parsed: class={} subclass={} tid={}",
            msgClass, subClass, msg.getField("TERMINAL_ID"));
        return msg;
    }

    /**
     * Class 1: Terminal Command / Transaction Request (ATM → Host)
     */
    private void parseTerminalCommand(NDCMessage msg, String[] p) {
        // Standard Transaction Request layout:
        // [1][FS][1][FS][LUN/TerminalID][FS][MsgSeqNo][FS][TxnSeqNo][FS]
        // [LocalDate][FS][LocalTime][FS][OperCode][FS][AmtBuf][FS][Track2]
        // [FS][Track1][FS][Track3][FS][PINBlock][FS][BufB][FS][BufC]
        // [FS][AcctTypeFrom][FS][AcctTypeTo][FS][Notes][FS][Timeout]
        safeSet(msg, p, 2,  "TERMINAL_ID");
        safeSet(msg, p, 3,  "MESSAGE_SEQ_NO");
        safeSet(msg, p, 4,  "TRANSACTION_SEQ_NO");
        safeSet(msg, p, 5,  "LOCAL_DATE");
        safeSet(msg, p, 6,  "LOCAL_TIME");
        safeSet(msg, p, 7,  "OPERATION_CODE");
        safeSet(msg, p, 8,  "AMOUNT_BUFFER");
        safeSet(msg, p, 9,  "TRACK2_DATA");
        safeSet(msg, p, 10, "TRACK1_DATA");
        safeSet(msg, p, 11, "TRACK3_DATA");
        safeSet(msg, p, 12, "PIN_BUFFER");
        safeSet(msg, p, 13, "BUFFER_B");
        safeSet(msg, p, 14, "BUFFER_C");
        safeSet(msg, p, 15, "ACCOUNT_TYPE_FROM");
        safeSet(msg, p, 16, "ACCOUNT_TYPE_TO");
        safeSet(msg, p, 17, "NOTES_DISPENSED");
        safeSet(msg, p, 18, "TIMEOUT_SCREEN");
        msg.setField("MSG_TYPE", "Transaction Request (ATM→Host)");
    }

    /**
     * Class 2: Data Command (ATM → Host — configuration data)
     */
    private void parseDataCommand(NDCMessage msg, String[] p) {
        safeSet(msg, p, 2,  "TERMINAL_ID");
        safeSet(msg, p, 3,  "MESSAGE_SEQ_NO");
        safeSet(msg, p, 4,  "DATA_TYPE");
        safeSet(msg, p, 5,  "DATA_PAYLOAD");
        msg.setField("MSG_TYPE", "Data Command (ATM→Host)");
    }

    /**
     * Class 4: Transaction Reply (Host → ATM)
     */
    private void parseTransactionReply(NDCMessage msg, String[] p) {
        safeSet(msg, p, 2,  "LOGICAL_ID");
        safeSet(msg, p, 3,  "SEQUENCE_NO");
        safeSet(msg, p, 4,  "NEXT_STATE");
        safeSet(msg, p, 5,  "SCREEN_NUMBER");
        safeSet(msg, p, 6,  "GOOD_NOTES_LIST");
        safeSet(msg, p, 7,  "RESPONSE_CODE");
        safeSet(msg, p, 8,  "AUTH_CODE");
        safeSet(msg, p, 9,  "CARDHOLDER_RECEIPT");
        safeSet(msg, p, 10, "JOURNAL_DATA");
        safeSet(msg, p, 11, "CAMERA_DATA");
        safeSet(msg, p, 12, "BUFFER_POSITIONS");
        safeSet(msg, p, 13, "DISPENSED_AMOUNT");
        safeSet(msg, p, 14, "SURCHARGE");
        msg.setField("MSG_TYPE", "Transaction Reply (Host→ATM)");
    }

    /**
     * Class 5: Unsolicited Status (ATM → Host — spontaneous status)
     */
    private void parseUnsolicitedStatus(NDCMessage msg, String[] p) {
        safeSet(msg, p, 2, "TERMINAL_ID");
        safeSet(msg, p, 3, "MESSAGE_SEQ_NO");
        safeSet(msg, p, 4, "STATUS_DESC");
        safeSet(msg, p, 5, "SUPPLIES_DATA");
        safeSet(msg, p, 6, "HARDWARE_ERROR");
        safeSet(msg, p, 7, "SENSOR_DATA");
        safeSet(msg, p, 8, "CONFIG_ID");
        safeSet(msg, p, 9, "DATE_TIME");
        safeSet(msg, p, 10,"COUNTER_DATA");
        msg.setField("MSG_TYPE", "Unsolicited Status (ATM→Host)");
    }

    /**
     * Class 6: Solicited Status (ATM → Host — response to command)
     */
    private void parseSolicitedStatus(NDCMessage msg, String[] p) {
        safeSet(msg, p, 2, "TERMINAL_ID");
        safeSet(msg, p, 3, "MESSAGE_SEQ_NO");
        safeSet(msg, p, 4, "STATUS_DESC");
        safeSet(msg, p, 5, "HARDWARE_STATUS");
        safeSet(msg, p, 6, "SUPPLIES_STATUS");
        safeSet(msg, p, 7, "CAMERA_STATUS");
        msg.setField("MSG_TYPE", "Solicited Status (ATM→Host)");
    }

    /**
     * Class 7/8: Encryption Key Exchange
     */
    private void parseEncryptionKey(NDCMessage msg, String[] p) {
        safeSet(msg, p, 2, "TERMINAL_ID");
        safeSet(msg, p, 3, "MESSAGE_SEQ_NO");
        safeSet(msg, p, 4, "KEY_TYPE");
        safeSet(msg, p, 5, "KEY_DATA");
        safeSet(msg, p, 6, "KEY_VARIANT");
        safeSet(msg, p, 7, "CHECK_VALUE");
        msg.setField("MSG_TYPE", "Encryption Key Exchange");
    }

    /**
     * Fallback: generic parse (unknown class)
     */
    private void parseGeneric(NDCMessage msg, String[] p) {
        for (int i = 2; i < p.length; i++) {
            if (!p[i].isBlank()) msg.setField("FIELD_" + i, p[i]);
        }
        msg.setField("MSG_TYPE", "Unknown NDC Message");
    }

    private void safeSet(NDCMessage msg, String[] parts, int idx, String key) {
        if (idx < parts.length && !parts[idx].isBlank())
            msg.setField(key, parts[idx]);
    }

    // ── NDC message builder ──────────────────────────────────────

    /**
     * Build a raw NDC wire message from a field map.
     * Determines the layout from MSG_CLASS.
     */
    public String buildFromFields(Map<String, String> fields) {
        String cls = fields.getOrDefault("MSG_CLASS", "1");
        return switch (cls) {
            case "1" -> buildTransactionRequest(fields);
            case "4" -> buildTransactionReply(fields);
            case "5" -> buildUnsolicitedStatus(fields);
            case "6" -> buildSolicitedStatus(fields);
            default  -> buildGeneric(fields);
        };
    }

    /** Build Transaction Request (ATM → Host, Class 1) */
    public String buildTransactionRequest(Map<String, String> f) {
        return join(
            f.getOrDefault("MSG_CLASS",            "1"),
            f.getOrDefault("MSG_SUBCLASS",          "1"),
            f.getOrDefault("TERMINAL_ID",           "00000001"),
            f.getOrDefault("MESSAGE_SEQ_NO",        "001"),
            f.getOrDefault("TRANSACTION_SEQ_NO",    "000001"),
            f.getOrDefault("LOCAL_DATE",            nowDate()),
            f.getOrDefault("LOCAL_TIME",            nowTime()),
            f.getOrDefault("OPERATION_CODE",        "001"),
            f.getOrDefault("AMOUNT_BUFFER",         "000000010000"),
            f.getOrDefault("TRACK2_DATA",           ""),
            f.getOrDefault("TRACK1_DATA",           ""),
            f.getOrDefault("TRACK3_DATA",           ""),
            f.getOrDefault("PIN_BUFFER",            ""),
            f.getOrDefault("BUFFER_B",              ""),
            f.getOrDefault("BUFFER_C",              ""),
            f.getOrDefault("ACCOUNT_TYPE_FROM",     "00"),
            f.getOrDefault("ACCOUNT_TYPE_TO",       ""),
            f.getOrDefault("NOTES_DISPENSED",       ""),
            f.getOrDefault("TIMEOUT_SCREEN",        "")
        );
    }

    /** Build Transaction Reply (Host → ATM, Class 4) */
    public String buildTransactionReply(Map<String, String> f) {
        return join(
            f.getOrDefault("MSG_CLASS",         "4"),
            f.getOrDefault("MSG_SUBCLASS",       "1"),
            f.getOrDefault("LOGICAL_ID",         "00000001"),
            f.getOrDefault("SEQUENCE_NO",        "001"),
            f.getOrDefault("NEXT_STATE",         "360"),
            f.getOrDefault("SCREEN_NUMBER",      "003"),
            f.getOrDefault("GOOD_NOTES_LIST",    ""),
            f.getOrDefault("RESPONSE_CODE",      "000"),
            f.getOrDefault("AUTH_CODE",          ""),
            f.getOrDefault("CARDHOLDER_RECEIPT", ""),
            f.getOrDefault("JOURNAL_DATA",       ""),
            f.getOrDefault("CAMERA_DATA",        ""),
            f.getOrDefault("BUFFER_POSITIONS",   ""),
            f.getOrDefault("DISPENSED_AMOUNT",   "0"),
            f.getOrDefault("SURCHARGE",          "0")
        );
    }

    /** Build Unsolicited Status (ATM → Host, Class 5) */
    public String buildUnsolicitedStatus(Map<String, String> f) {
        return join(
            f.getOrDefault("MSG_CLASS",     "5"),
            f.getOrDefault("MSG_SUBCLASS",   "2"),
            f.getOrDefault("TERMINAL_ID",   "00000001"),
            f.getOrDefault("MESSAGE_SEQ_NO","001"),
            f.getOrDefault("STATUS_DESC",   "8"),
            f.getOrDefault("SUPPLIES_DATA", ""),
            f.getOrDefault("HARDWARE_ERROR",""),
            f.getOrDefault("SENSOR_DATA",   ""),
            f.getOrDefault("CONFIG_ID",     ""),
            f.getOrDefault("DATE_TIME",     ""),
            f.getOrDefault("COUNTER_DATA",  "")
        );
    }

    /** Build Solicited Status (ATM → Host, Class 6) */
    public String buildSolicitedStatus(Map<String, String> f) {
        return join(
            f.getOrDefault("MSG_CLASS",      "6"),
            f.getOrDefault("MSG_SUBCLASS",    "1"),
            f.getOrDefault("TERMINAL_ID",    "00000001"),
            f.getOrDefault("MESSAGE_SEQ_NO", "001"),
            f.getOrDefault("STATUS_DESC",    "9"),
            f.getOrDefault("HARDWARE_STATUS",""),
            f.getOrDefault("SUPPLIES_STATUS",""),
            f.getOrDefault("CAMERA_STATUS",  "")
        );
    }

    private String buildGeneric(Map<String, String> f) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (String v : f.values()) {
            if (!first) sb.append(FS);
            sb.append(v);
            first = false;
        }
        return sb.toString();
    }

    private String join(String... parts) {
        return String.join(String.valueOf(FS), parts);
    }

    private String nowDate() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("ddMMyy"));
    }

    private String nowTime() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"));
    }

    // ── Utility ──────────────────────────────────────────────────

    /**
     * Decode the operation code to a human-readable transaction type.
     */
    public static String decodeOperationCode(String opCode) {
        if (opCode == null || opCode.isBlank()) return "Unknown";
        return switch (opCode.trim()) {
            case "001" -> "Cash Withdrawal";
            case "004" -> "Account Transfer";
            case "005" -> "Balance Inquiry";
            case "009" -> "Deposit";
            case "013" -> "Mini Statement";
            case "014" -> "Fast Cash";
            case "018" -> "PIN Change";
            case "021" -> "Payment";
            case "022" -> "Reversal";
            case "040" -> "Administrative Transaction";
            case "070" -> "Network Management / Sign-On";
            default    -> "Operation " + opCode;
        };
    }

    /**
     * Decode NDC response code (Class 4) to a description.
     */
    public static String decodeResponseCode(String rc) {
        if (rc == null || rc.isBlank()) return "Unknown";
        return switch (rc.trim()) {
            case "000" -> "Approved";
            case "001" -> "Declined — Do Not Honor";
            case "002" -> "Declined — Expired Card";
            case "003" -> "Declined — Stolen Card";
            case "004" -> "Declined — Restricted Card";
            case "005" -> "Declined — Insufficient Funds";
            case "006" -> "Declined — Exceeds Withdrawal Limit";
            case "007" -> "Declined — PIN Error";
            case "008" -> "Declined — PIN Tries Exceeded";
            case "009" -> "Declined — Invalid Amount";
            case "010" -> "Declined — Invalid Account";
            case "011" -> "Declined — Invalid Card";
            case "012" -> "Timeout — No Response from Host";
            case "013" -> "Error — Format Error";
            case "099" -> "Declined — General Error";
            default    -> "Response " + rc;
        };
    }

    /**
     * Decode status descriptor (Class 5/6).
     */
    public static String decodeStatusDescriptor(String sd) {
        if (sd == null || sd.isBlank()) return "Unknown";
        return switch (sd.trim()) {
            case "0" -> "In Service — Ready";
            case "1" -> "Waiting for Card Removal";
            case "2" -> "Supervisor Mode";
            case "3" -> "Supervisor Mode Active";
            case "4" -> "System Shutdown";
            case "5" -> "Shut Down Complete";
            case "6" -> "Powering Up";
            case "7" -> "Powering Up — Peripheral Init";
            case "8" -> "Out of Service — Hardware Fault";
            case "9" -> "In Service — Transaction Just Completed";
            case "A" -> "Out of Service — Cash Out";
            case "B" -> "Out of Service — Receipt Paper Out";
            case "C" -> "Out of Service — Journal Paper Out";
            default   -> "Status " + sd;
        };
    }
}
