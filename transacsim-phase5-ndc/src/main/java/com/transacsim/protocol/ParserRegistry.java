package com.transacsim.protocol;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.iso8583.ISO8583Parser;
import com.transacsim.protocol.spdh.SPDHParser;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.transacsim.protocol.ndc.NDCParser;

/**
 * Central registry for all protocol parsers.
 * Use getParser(protocol) to obtain the appropriate parser.
 */
public class ParserRegistry {

    private static final Map<String, MessageParser> parsers = new HashMap<>();

    static {
        register(new ISO8583Parser());
        register(new SPDHParser());
        register(createHPDHParser());
        register(createPSTMParser());
        register(createSTMParser());
        register(new NDCParser());
    }

    private static void register(MessageParser parser) {
        parsers.put(parser.getProtocolName(), parser);
    }

    public static MessageParser getParser(String protocolName) {
        return parsers.getOrDefault(protocolName, parsers.get("ISO8583"));
    }

    public static MessageParser getParser(Transaction.Protocol protocol) {
        return getParser(protocol.name());
    }

    public static Set<String> getSupportedProtocols() {
        return parsers.keySet();
    }

    // ---- Stub parsers for HPDH, PSTM, STM ----
    // These follow the same structure pattern as SPDH
    // Full implementations would be expanded with real field specs

    private static MessageParser createHPDHParser() {
        return new GenericDelimitedParser("HPDH", new String[][]{
            {"MSG_TYPE",    "Message Type",          "an", "2"},
            {"STAN",        "STAN",                  "n",  "6"},
            {"DATE_TIME",   "Date/Time",             "n",  "12"},
            {"TERMINAL_ID", "Terminal ID",           "ans","8"},
            {"PAN",         "PAN",                   "n",  "19"},
            {"AMOUNT",      "Amount",                "n",  "12"},
            {"RESPONSE",    "Response Code",         "an", "3"},
            {"AUTH_CODE",   "Authorization Code",    "ans","6"},
            {"PIN_BLOCK",   "PIN Block",             "b",  "16"},
            {"TRACK2",      "Track 2 Data",          "z",  "37"},
            {"EMV",         "EMV Data",              "b",  "999"},
        });
    }

    private static MessageParser createPSTMParser() {
        return new GenericDelimitedParser("PSTM", new String[][]{
            {"MSG_ID",      "Message ID",            "n",  "4"},
            {"SEQ",         "Sequence Number",       "n",  "8"},
            {"TIMESTAMP",   "Timestamp",             "n",  "14"},
            {"MERCHANT_ID", "Merchant ID",           "ans","15"},
            {"TERM_ID",     "Terminal ID",           "ans","8"},
            {"PAN",         "Card Number",           "n",  "19"},
            {"AMOUNT",      "Amount",                "n",  "12"},
            {"PROC_CODE",   "Processing Code",       "n",  "6"},
            {"AUTH",        "Authorization Code",    "ans","6"},
            {"RESP_CODE",   "Response Code",         "an", "2"},
            {"TRACK2",      "Track 2",               "z",  "37"},
        });
    }

    private static MessageParser createSTMParser() {
        return new GenericDelimitedParser("STM", new String[][]{
            {"MSG_TYPE",    "Message Type",          "n",  "2"},
            {"LENGTH",      "Message Length",        "n",  "6"},
            {"TRAN_ID",     "Transaction ID",        "n",  "8"},
            {"DATE",        "Date",                  "n",  "8"},
            {"TIME",        "Time",                  "n",  "6"},
            {"INSTITUTION", "Institution Code",      "n",  "6"},
            {"TERMINAL",    "Terminal Code",         "ans","8"},
            {"ACCOUNT",     "Account Number",        "n",  "20"},
            {"AMOUNT",      "Amount",                "n",  "12"},
            {"CURRENCY",    "Currency",              "a",  "3"},
            {"RESP_CODE",   "Response Code",         "an", "2"},
            {"AUTH_CODE",   "Authorization Code",    "ans","6"},
        });
    }
}
