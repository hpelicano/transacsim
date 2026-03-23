package com.transacsim.protocol.iso8583;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import org.apache.commons.codec.binary.Hex;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.*;

/**
 * ISO8583 Message Parser
 * Supports MTIs: 01xx, 02xx, 04xx, 08xx families
 * Handles primary and secondary bitmaps
 */
public class ISO8583Parser implements MessageParser {

    private static final Logger log = LogManager.getLogger(ISO8583Parser.class);

    // ISO8583 field definitions: bit -> (name, type, length_type, length)
    // Types: n=numeric, ans=alphanumeric, b=binary, z=track
    // Length types: F=fixed, LLVAR, LLLVAR
    private static final Map<Integer, FieldDef> FIELD_DEFS = new LinkedHashMap<>();

    static {
        FIELD_DEFS.put(1,  new FieldDef("Secondary Bitmap",          "b",   "F",      8));
        FIELD_DEFS.put(2,  new FieldDef("Primary Account Number",    "n",   "LLVAR",  19));
        FIELD_DEFS.put(3,  new FieldDef("Processing Code",           "n",   "F",      6));
        FIELD_DEFS.put(4,  new FieldDef("Transaction Amount",        "n",   "F",      12));
        FIELD_DEFS.put(5,  new FieldDef("Settlement Amount",         "n",   "F",      12));
        FIELD_DEFS.put(6,  new FieldDef("Cardholder Billing Amount", "n",   "F",      12));
        FIELD_DEFS.put(7,  new FieldDef("Transmission Date & Time", "n",   "F",      10));
        FIELD_DEFS.put(8,  new FieldDef("Cardholder Billing Fee",   "n",   "F",      8));
        FIELD_DEFS.put(9,  new FieldDef("Settlement Conv. Rate",     "n",   "F",      8));
        FIELD_DEFS.put(10, new FieldDef("Cardholder Conv. Rate",     "n",   "F",      8));
        FIELD_DEFS.put(11, new FieldDef("STAN",                      "n",   "F",      6));
        FIELD_DEFS.put(12, new FieldDef("Local Time",                "n",   "F",      6));
        FIELD_DEFS.put(13, new FieldDef("Local Date",                "n",   "F",      4));
        FIELD_DEFS.put(14, new FieldDef("Expiry Date",               "n",   "F",      4));
        FIELD_DEFS.put(15, new FieldDef("Settlement Date",           "n",   "F",      4));
        FIELD_DEFS.put(16, new FieldDef("Currency Conv. Date",       "n",   "F",      4));
        FIELD_DEFS.put(17, new FieldDef("Capture Date",              "n",   "F",      4));
        FIELD_DEFS.put(18, new FieldDef("Merchant Type / MCC",       "n",   "F",      4));
        FIELD_DEFS.put(19, new FieldDef("Acquirer Country Code",     "n",   "F",      3));
        FIELD_DEFS.put(20, new FieldDef("PAN Extended Country",      "n",   "F",      3));
        FIELD_DEFS.put(21, new FieldDef("Forwarding Country Code",   "n",   "F",      3));
        FIELD_DEFS.put(22, new FieldDef("Point of Service Entry",    "n",   "F",      3));
        FIELD_DEFS.put(23, new FieldDef("Card Sequence Number",      "n",   "F",      3));
        FIELD_DEFS.put(24, new FieldDef("Function Code / NII",       "n",   "F",      3));
        FIELD_DEFS.put(25, new FieldDef("POS Condition Code",        "n",   "F",      2));
        FIELD_DEFS.put(26, new FieldDef("POS PIN Capture Code",      "n",   "F",      2));
        FIELD_DEFS.put(27, new FieldDef("Auth ID Response Length",   "n",   "F",      1));
        FIELD_DEFS.put(28, new FieldDef("Transaction Fee",           "an",  "F",      9));
        FIELD_DEFS.put(29, new FieldDef("Settlement Fee",            "an",  "F",      9));
        FIELD_DEFS.put(30, new FieldDef("Transaction Proc. Fee",     "an",  "F",      9));
        FIELD_DEFS.put(31, new FieldDef("Settlement Proc. Fee",      "an",  "F",      9));
        FIELD_DEFS.put(32, new FieldDef("Acquiring Inst. ID Code",   "n",   "LLVAR",  11));
        FIELD_DEFS.put(33, new FieldDef("Forwarding Inst. ID Code",  "n",   "LLVAR",  11));
        FIELD_DEFS.put(34, new FieldDef("PAN Extended",              "ans", "LLVAR",  28));
        FIELD_DEFS.put(35, new FieldDef("Track 2 Data",              "z",   "LLVAR",  37));
        FIELD_DEFS.put(36, new FieldDef("Track 3 Data",              "z",   "LLLVAR", 104));
        FIELD_DEFS.put(37, new FieldDef("Retrieval Reference Number","an",  "F",      12));
        FIELD_DEFS.put(38, new FieldDef("Authorization ID Response", "an",  "F",      6));
        FIELD_DEFS.put(39, new FieldDef("Response Code",             "an",  "F",      2));
        FIELD_DEFS.put(40, new FieldDef("Service Restriction Code",  "n",   "F",      3));
        FIELD_DEFS.put(41, new FieldDef("Card Acceptor Terminal ID", "ans", "F",      8));
        FIELD_DEFS.put(42, new FieldDef("Card Acceptor ID Code",     "ans", "F",      15));
        FIELD_DEFS.put(43, new FieldDef("Card Acceptor Name/Loc",    "ans", "F",      40));
        FIELD_DEFS.put(44, new FieldDef("Additional Response Data",  "an",  "LLVAR",  25));
        FIELD_DEFS.put(45, new FieldDef("Track 1 Data",              "ans", "LLVAR",  76));
        FIELD_DEFS.put(46, new FieldDef("Additional Data (ISO)",     "ans", "LLLVAR", 999));
        FIELD_DEFS.put(47, new FieldDef("Additional Data (National)","ans", "LLLVAR", 999));
        FIELD_DEFS.put(48, new FieldDef("Additional Data (Private)", "ans", "LLLVAR", 999));
        FIELD_DEFS.put(49, new FieldDef("Currency Code Transaction", "a",   "F",      3));
        FIELD_DEFS.put(50, new FieldDef("Currency Code Settlement",  "a",   "F",      3));
        FIELD_DEFS.put(51, new FieldDef("Currency Code Cardholder",  "a",   "F",      3));
        FIELD_DEFS.put(52, new FieldDef("PIN Data",                  "b",   "F",      8));
        FIELD_DEFS.put(53, new FieldDef("Security Related Control",  "n",   "F",      16));
        FIELD_DEFS.put(54, new FieldDef("Additional Amounts",        "an",  "LLLVAR", 120));
        FIELD_DEFS.put(55, new FieldDef("ICC Data / EMV",            "b",   "LLLVAR", 999));
        FIELD_DEFS.put(56, new FieldDef("Reserved (ISO)",            "ans", "LLLVAR", 999));
        FIELD_DEFS.put(57, new FieldDef("Reserved (National)",       "ans", "LLLVAR", 999));
        FIELD_DEFS.put(58, new FieldDef("Reserved (National)",       "ans", "LLLVAR", 999));
        FIELD_DEFS.put(59, new FieldDef("Reserved (National)",       "ans", "LLLVAR", 999));
        FIELD_DEFS.put(60, new FieldDef("Reserved (Private)",        "ans", "LLLVAR", 999));
        FIELD_DEFS.put(61, new FieldDef("Reserved (Private)",        "ans", "LLLVAR", 999));
        FIELD_DEFS.put(62, new FieldDef("Reserved (Private)",        "ans", "LLLVAR", 999));
        FIELD_DEFS.put(63, new FieldDef("Reserved (Private)",        "ans", "LLLVAR", 999));
        FIELD_DEFS.put(64, new FieldDef("MAC / Message Auth Code",   "b",   "F",      8));
        FIELD_DEFS.put(65, new FieldDef("Extended Bitmap Indicator", "b",   "F",      1));
        FIELD_DEFS.put(66, new FieldDef("Settlement Code",           "n",   "F",      1));
        FIELD_DEFS.put(70, new FieldDef("Network Mgmt Info Code",    "n",   "F",      3));
        FIELD_DEFS.put(90, new FieldDef("Original Data Elements",    "n",   "F",      42));
        FIELD_DEFS.put(95, new FieldDef("Replacement Amounts",       "an",  "F",      42));
        FIELD_DEFS.put(96, new FieldDef("Message Security Code",     "b",   "F",      8));
        FIELD_DEFS.put(100,new FieldDef("Receiving Inst. ID Code",   "n",   "LLVAR",  11));
        FIELD_DEFS.put(102,new FieldDef("Account ID-1",              "ans", "LLVAR",  28));
        FIELD_DEFS.put(103,new FieldDef("Account ID-2",              "ans", "LLVAR",  28));
        FIELD_DEFS.put(128,new FieldDef("MAC (Secondary)",           "b",   "F",      8));
    }

    @Override
    public Transaction parse(String rawMessage) throws Exception {
        if (rawMessage == null || rawMessage.length() < 20) {
            throw new Exception("Message too short for ISO8583");
        }

        Transaction tx = new Transaction();
        tx.setProtocol(Transaction.Protocol.ISO8583);
        tx.setRawPayload(rawMessage);

        int pos = 0;

        // Parse MTI (4 chars)
        if (rawMessage.length() < 4) throw new Exception("Missing MTI");
        String mti = rawMessage.substring(0, 4);
        tx.setMessageType(mti);
        tx.setField("MTI", mti);
        pos = 4;

        // Parse Primary Bitmap (16 hex chars = 8 bytes = 64 bits)
        if (rawMessage.length() < pos + 16) throw new Exception("Missing primary bitmap");
        String primaryBitmapHex = rawMessage.substring(pos, pos + 16);
        pos += 16;
        byte[] primaryBitmap = Hex.decodeHex(primaryBitmapHex);
        tx.setField("BITMAP_PRIMARY", primaryBitmapHex);

        // Check if secondary bitmap exists (bit 1 set)
        boolean hasSecondary = (primaryBitmap[0] & 0x80) != 0;
        byte[] secondaryBitmap = null;

        if (hasSecondary) {
            if (rawMessage.length() < pos + 16) throw new Exception("Missing secondary bitmap");
            String secondaryBitmapHex = rawMessage.substring(pos, pos + 16);
            pos += 16;
            secondaryBitmap = Hex.decodeHex(secondaryBitmapHex);
            tx.setField("BITMAP_SECONDARY", secondaryBitmapHex);
        }

        // Determine which bits are set
        List<Integer> presentBits = getPresentBits(primaryBitmap, secondaryBitmap);

        // Parse each field
        for (int bit : presentBits) {
            if (bit == 1) continue; // secondary bitmap itself
            FieldDef def = FIELD_DEFS.get(bit);
            if (def == null) {
                log.warn("Unknown field bit: {}", bit);
                continue;
            }
            try {
                ParseResult result = parseField(rawMessage, pos, def);
                tx.setField("DE" + bit, result.value);
                pos = result.nextPos;
            } catch (Exception e) {
                log.warn("Error parsing field DE{}: {}", bit, e.getMessage());
                break;
            }
        }

        return tx;
    }

    private List<Integer> getPresentBits(byte[] primary, byte[] secondary) {
        List<Integer> bits = new ArrayList<>();
        for (int byteIdx = 0; byteIdx < 8; byteIdx++) {
            for (int bitIdx = 7; bitIdx >= 0; bitIdx--) {
                if ((primary[byteIdx] & (1 << bitIdx)) != 0) {
                    bits.add(byteIdx * 8 + (8 - bitIdx));
                }
            }
        }
        if (secondary != null) {
            for (int byteIdx = 0; byteIdx < 8; byteIdx++) {
                for (int bitIdx = 7; bitIdx >= 0; bitIdx--) {
                    if ((secondary[byteIdx] & (1 << bitIdx)) != 0) {
                        bits.add(64 + byteIdx * 8 + (8 - bitIdx));
                    }
                }
            }
        }
        return bits;
    }

    private ParseResult parseField(String msg, int pos, FieldDef def) throws Exception {
        String value;
        int nextPos;

        switch (def.lengthType) {
            case "F": {
                if (pos + def.length > msg.length()) throw new Exception("Truncated field");
                value = msg.substring(pos, pos + def.length);
                nextPos = pos + def.length;
                break;
            }
            case "LLVAR": {
                if (pos + 2 > msg.length()) throw new Exception("Truncated LLVAR length");
                int len = Integer.parseInt(msg.substring(pos, pos + 2));
                pos += 2;
                if (pos + len > msg.length()) throw new Exception("Truncated LLVAR value");
                value = msg.substring(pos, pos + len);
                nextPos = pos + len;
                break;
            }
            case "LLLVAR": {
                if (pos + 3 > msg.length()) throw new Exception("Truncated LLLVAR length");
                int len = Integer.parseInt(msg.substring(pos, pos + 3));
                pos += 3;
                if (pos + len > msg.length()) throw new Exception("Truncated LLLVAR value");
                value = msg.substring(pos, pos + len);
                nextPos = pos + len;
                break;
            }
            default:
                throw new Exception("Unknown length type: " + def.lengthType);
        }
        return new ParseResult(value, nextPos);
    }

    @Override
    public String build(Transaction transaction) throws Exception {
        StringBuilder sb = new StringBuilder();
        Map<String, String> fields = transaction.getFields();

        // MTI
        String mti = fields.getOrDefault("MTI", "0200");
        sb.append(mti);

        // Build field list (collect which DEs are present)
        Map<Integer, String> deFields = new TreeMap<>();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("DE")) {
                try {
                    int bit = Integer.parseInt(key.substring(2));
                    deFields.put(bit, entry.getValue());
                } catch (NumberFormatException ignored) {}
            }
        }

        // Build bitmaps
        boolean[] bits = new boolean[129];
        for (int bit : deFields.keySet()) bits[bit] = true;

        boolean hasSecondary = false;
        for (int i = 65; i <= 128; i++) {
            if (bits[i]) { hasSecondary = true; break; }
        }
        if (hasSecondary) bits[1] = true;

        // Primary bitmap
        byte[] primaryBitmap = new byte[8];
        for (int i = 1; i <= 64; i++) {
            if (bits[i]) {
                int byteIdx = (i - 1) / 8;
                int bitIdx = 7 - ((i - 1) % 8);
                primaryBitmap[byteIdx] |= (1 << bitIdx);
            }
        }
        sb.append(Hex.encodeHexString(primaryBitmap).toUpperCase());

        // Secondary bitmap
        if (hasSecondary) {
            byte[] secondaryBitmap = new byte[8];
            for (int i = 65; i <= 128; i++) {
                if (bits[i]) {
                    int byteIdx = (i - 65) / 8;
                    int bitIdx = 7 - ((i - 65) % 8);
                    secondaryBitmap[byteIdx] |= (1 << bitIdx);
                }
            }
            sb.append(Hex.encodeHexString(secondaryBitmap).toUpperCase());
        }

        // Append field values
        for (Map.Entry<Integer, String> entry : deFields.entrySet()) {
            int bit = entry.getKey();
            String value = entry.getValue();
            FieldDef def = FIELD_DEFS.get(bit);
            if (def == null) continue;

            switch (def.lengthType) {
                case "F":
                    sb.append(String.format("%-" + def.length + "s", value));
                    break;
                case "LLVAR":
                    sb.append(String.format("%02d", value.length())).append(value);
                    break;
                case "LLLVAR":
                    sb.append(String.format("%03d", value.length())).append(value);
                    break;
            }
        }

        return sb.toString();
    }

    @Override
    public Map<String, FieldDescriptor> getFieldDescriptors() {
        Map<String, FieldDescriptor> descriptors = new LinkedHashMap<>();
        descriptors.put("MTI", new FieldDescriptor("Message Type Indicator", "4-digit message type", "n", 4, true));
        for (Map.Entry<Integer, FieldDef> entry : FIELD_DEFS.entrySet()) {
            FieldDef d = entry.getValue();
            descriptors.put("DE" + entry.getKey(),
                new FieldDescriptor(d.name, d.name, d.type, d.length, false));
        }
        return descriptors;
    }

    @Override
    public String validate(String rawMessage) {
        try {
            parse(rawMessage);
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    @Override
    public String format(String rawMessage) {
        try {
            Transaction tx = parse(rawMessage);
            StringBuilder sb = new StringBuilder();
            sb.append("=== ISO8583 Message ===\n");
            sb.append(String.format("%-5s %-35s %s\n", "Field", "Name", "Value"));
            sb.append("-".repeat(80)).append("\n");
            for (Map.Entry<String, String> entry : tx.getFields().entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                String name = "";
                if (key.startsWith("DE")) {
                    try {
                        int bit = Integer.parseInt(key.substring(2));
                        FieldDef def = FIELD_DEFS.get(bit);
                        if (def != null) name = def.name;
                    } catch (Exception ignored) {}
                }
                sb.append(String.format("%-5s %-35s %s\n", key, name, value));
            }
            return sb.toString();
        } catch (Exception e) {
            return "Parse error: " + e.getMessage();
        }
    }

    @Override
    public String getProtocolName() { return "ISO8583"; }

    // ---- Utility records ----

    private record FieldDef(String name, String type, String lengthType, int length) {}
    private record ParseResult(String value, int nextPos) {}
}
