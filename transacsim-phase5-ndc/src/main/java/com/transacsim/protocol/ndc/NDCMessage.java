package com.transacsim.protocol.ndc;

import java.util.*;

/**
 * NDC (NCR Direct Connect) Protocol Message Model.
 *
 * NDC is the primary protocol used by NCR ATMs to communicate with the host.
 * Messages are fixed-format ASCII strings with field separators (FS = 0x1C, GS = 0x1D, RS = 0x1E, US = 0x1F).
 *
 * Message structure: [MessageClass][MessageSubClass][FieldSeparators...][Data...]
 *
 * Reference: NCR ATM NDC/DDC Host Interface Reference Manual
 */
public class NDCMessage {

    // ── Field separators ────────────────────────────────────────
    public static final char FS = '\u001C';  // Field Separator
    public static final char GS = '\u001D';  // Group Separator
    public static final char RS = '\u001E';  // Record Separator
    public static final char US = '\u001F';  // Unit Separator
    public static final char STX = '\u0002'; // Start of Text
    public static final char ETX = '\u0003'; // End of Text

    // ── Message Classes ─────────────────────────────────────────
    public enum MessageClass {
        TERMINAL_COMMAND   ('1', "Terminal Command"),
        DATA_COMMAND       ('2', "Data Command"),
        TRANSACTION_REPLY  ('4', "Transaction Reply / Solicited Status"),
        UNSOLICITED_STATUS ('5', "Unsolicited Status"),
        SOLICITED_STATUS   ('6', "Solicited Status"),
        ENCRYPTION_KEY     ('7', "Encryption Key Exchange"),
        EXTENDED_ENCRYPTION('8', "Extended Encryption Key"),
        UNKNOWN            ('?', "Unknown");

        public final char code;
        public final String description;

        MessageClass(char code, String description) {
            this.code = code;
            this.description = description;
        }

        public static MessageClass fromCode(char code) {
            for (MessageClass mc : values())
                if (mc.code == code) return mc;
            return UNKNOWN;
        }
    }

    // ── Terminal Commands (Class 1) ──────────────────────────────
    public enum TerminalCommand {
        GO_OUT_OF_SERVICE  ('A', "Go Out of Service"),
        SEND_CONFIGURATION ('B', "Send Configuration Info"),
        SEND_SUPPLY_COUNTERS('C', "Send Supply Counters"),
        SEND_ERROR_LOG     ('D', "Send Error Log"),
        SEND_DATE_TIME     ('F', "Send Date/Time"),
        SEND_CONFIG_ID     ('I', "Send Configuration ID"),
        UNKNOWN            ('?', "Unknown");

        public final char code;
        public final String description;

        TerminalCommand(char code, String description) {
            this.code = code;
            this.description = description;
        }

        public static TerminalCommand fromCode(char code) {
            for (TerminalCommand tc : values())
                if (tc.code == code) return tc;
            return UNKNOWN;
        }
    }

    // ── Transaction Types ────────────────────────────────────────
    public enum TransactionType {
        WITHDRAWAL          ("01", "Cash Withdrawal"),
        TRANSFER            ("04", "Account Transfer"),
        BALANCE_INQUIRY     ("05", "Balance Inquiry"),
        DEPOSIT             ("09", "Deposit"),
        MINI_STATEMENT      ("13", "Mini Statement"),
        FAST_CASH           ("14", "Fast Cash"),
        PIN_CHANGE          ("18", "PIN Change"),
        PAYMENT             ("21", "Payment"),
        REVERSAL            ("22", "Reversal"),
        ADMIN_TRANSACTION   ("40", "Administrative Transaction"),
        NETWORK_MANAGEMENT  ("70", "Network Management"),
        UNKNOWN             ("??", "Unknown");

        public final String code;
        public final String description;

        TransactionType(String code, String description) {
            this.code = code;
            this.description = description;
        }

        public static TransactionType fromCode(String code) {
            for (TransactionType t : values())
                if (t.code.equals(code)) return t;
            return UNKNOWN;
        }
    }

    // ── Screen/Response Codes ────────────────────────────────────
    public enum ScreenNumber {
        WELCOME         ("000", "Welcome Screen"),
        ENTER_CARD      ("001", "Please Insert Card"),
        ENTER_PIN       ("002", "Please Enter PIN"),
        SELECT_TXN      ("003", "Select Transaction"),
        SELECT_ACCOUNT  ("004", "Select Account Type"),
        ENTER_AMOUNT    ("005", "Enter Amount"),
        PROCESSING      ("006", "Processing Please Wait"),
        TAKE_CARD       ("007", "Please Take Your Card"),
        TAKE_CASH       ("008", "Please Take Your Cash"),
        RECEIPT_OPTION  ("009", "Would You Like a Receipt?"),
        BALANCE_SCREEN  ("010", "Account Balance"),
        OUT_OF_SERVICE  ("020", "Out of Service"),
        TXN_DECLINED    ("030", "Transaction Not Completed"),
        CALL_ATTENDANT  ("040", "Please Call Attendant"),
        GENERIC_ERROR   ("999", "Error Screen");

        public final String number;
        public final String description;

        ScreenNumber(String number, String description) {
            this.number = number;
            this.description = description;
        }
    }

    // ── NDC Message structure ────────────────────────────────────

    private MessageClass messageClass;
    private char         messageSubClass;
    private String       rawMessage;
    private Map<String, String> fields;

    // Common fields across message types
    private String terminalId;
    private String logicalId;
    private String messageSequenceNumber;
    private String transactionSequenceNumber;
    private String localTransactionDate;    // DDMMYY
    private String localTransactionTime;    // HHMMSS
    private String track1Data;
    private String track2Data;
    private String track3Data;
    private String pinBlock;
    private String bufferB;               // Amount buffer
    private String bufferC;               // Additional amounts
    private String operationCode;
    private String screenNumber;
    private String statusDescriptor;
    private String transactionType;
    private String accountType;           // 00=Default,01=Savings,02=Checking,03=Credit
    private String amount;
    private String surchargeAmount;
    private String responseCode;
    private String authorizationCode;
    private String customerReceiptData;
    private String journalData;

    // ── Constructor ─────────────────────────────────────────────

    public NDCMessage() {
        this.fields = new LinkedHashMap<>();
    }

    public NDCMessage(MessageClass msgClass, char subClass) {
        this();
        this.messageClass    = msgClass;
        this.messageSubClass = subClass;
    }

    // ── Static factories for common NDC messages ─────────────────

    /**
     * Create a Transaction Request message (ATM → Host).
     * Class 1, Subclass 1 — most common NDC transaction.
     */
    public static NDCMessage transactionRequest() {
        NDCMessage msg = new NDCMessage(MessageClass.TERMINAL_COMMAND, '1');
        msg.setField("MSG_CLASS",    "1");
        msg.setField("MSG_SUBCLASS", "1");
        msg.setField("MSG_TYPE",     "Transaction Request");
        return msg;
    }

    /**
     * Create a Solicited Status message (ATM → Host, response to terminal command).
     */
    public static NDCMessage solicitedStatus(String terminalId, String status) {
        NDCMessage msg = new NDCMessage(MessageClass.SOLICITED_STATUS, '1');
        msg.setField("MSG_CLASS",    "6");
        msg.setField("MSG_SUBCLASS", "1");
        msg.setField("TERMINAL_ID",  terminalId);
        msg.setField("STATUS",       status);
        msg.setField("MSG_TYPE",     "Solicited Status");
        return msg;
    }

    /**
     * Create an Unsolicited Status message (ATM → Host, spontaneous).
     */
    public static NDCMessage unsolicitedStatus(String terminalId, String statusDescriptor) {
        NDCMessage msg = new NDCMessage(MessageClass.UNSOLICITED_STATUS, '2');
        msg.setField("MSG_CLASS",       "5");
        msg.setField("MSG_SUBCLASS",    "2");
        msg.setField("TERMINAL_ID",     terminalId);
        msg.setField("STATUS_DESC",     statusDescriptor);
        msg.setField("MSG_TYPE",        "Unsolicited Status");
        return msg;
    }

    /**
     * Create a Host Transaction Reply (Host → ATM).
     */
    public static NDCMessage transactionReply(String nextState, String screenNumber,
                                               String responseCode, String authCode) {
        NDCMessage msg = new NDCMessage(MessageClass.TRANSACTION_REPLY, '1');
        msg.setField("MSG_CLASS",    "4");
        msg.setField("MSG_SUBCLASS", "1");
        msg.setField("NEXT_STATE",   nextState);
        msg.setField("SCREEN_NO",    screenNumber);
        msg.setField("RESP_CODE",    responseCode);
        msg.setField("AUTH_CODE",    authCode);
        msg.setField("MSG_TYPE",     "Transaction Reply");
        return msg;
    }

    // ── Field map access ─────────────────────────────────────────

    public void setField(String key, String value) {
        if (value != null) fields.put(key, value);
    }

    public String getField(String key) {
        return fields.getOrDefault(key, "");
    }

    public Map<String, String> getFields() { return fields; }
    public void setFields(Map<String, String> fields) { this.fields = fields; }

    // ── Standard field definitions for UI ────────────────────────

    public static List<FieldDef> getTransactionRequestFields() {
        return List.of(
            new FieldDef("MSG_CLASS",               "Message Class",              "1",      "n",  1,  true,  "1=Terminal Cmd, 2=Data Cmd"),
            new FieldDef("MSG_SUBCLASS",             "Message Sub-Class",          "1",      "n",  1,  true,  "1=Transaction Request"),
            new FieldDef("TERMINAL_ID",              "Logical Unit / Terminal ID", "00000001","an", 8,  true,  "ATM terminal identifier"),
            new FieldDef("MESSAGE_SEQ_NO",           "Message Sequence Number",    "001",    "n",  3,  true,  "001–999, wraps to 001"),
            new FieldDef("TRANSACTION_SEQ_NO",       "Transaction Sequence No.",   "000001", "n",  6,  true,  "000001–999999"),
            new FieldDef("LOCAL_DATE",               "Local Transaction Date",     "210326", "n",  6,  true,  "DDMMYY format"),
            new FieldDef("LOCAL_TIME",               "Local Transaction Time",     "120000", "n",  6,  true,  "HHMMSS format"),
            new FieldDef("OPERATION_CODE",           "ATM Operation Code",         "001",    "n",  3,  true,  "001=Withdrawal, 004=Transfer, etc."),
            new FieldDef("AMOUNT_BUFFER",            "Amount Buffer",              "000000010000","n",12,false,"Amount in cents, 12 digits"),
            new FieldDef("TRACK2_DATA",              "Track 2 Data",               "",       "z",  37, false, "Card track 2 data from magnetic strip"),
            new FieldDef("TRACK1_DATA",              "Track 1 Data",               "",       "ans",76, false, "Card track 1 data (optional)"),
            new FieldDef("TRACK3_DATA",              "Track 3 Data",               "",       "n",  104,false, "Card track 3 data (optional)"),
            new FieldDef("PIN_BUFFER",               "PIN Block (Encrypted)",      "",       "b",  16, false, "8-byte encrypted PIN block in HEX"),
            new FieldDef("BUFFER_B",                 "Buffer B (Supplemental)",    "",       "an", 255,false, "Additional transaction data"),
            new FieldDef("BUFFER_C",                 "Buffer C (Supplemental)",    "",       "an", 255,false, "Extra amounts / account data"),
            new FieldDef("ACCOUNT_TYPE_FROM",        "Account Type (From)",        "00",     "n",  2,  false, "00=Default,01=Savings,02=Checking,03=Credit"),
            new FieldDef("ACCOUNT_TYPE_TO",          "Account Type (To)",          "00",     "n",  2,  false, "For transfers only"),
            new FieldDef("NOTES_DISPENSED",          "Notes Requested",            "000000", "n",  6,  false, "Number of notes per denomination"),
            new FieldDef("TIMEOUT_SCREEN",           "Timeout / Screen Number",    "000",    "n",  3,  false, "Screen active when timeout occurred")
        );
    }

    public static List<FieldDef> getTransactionReplyFields() {
        return List.of(
            new FieldDef("MSG_CLASS",          "Message Class",           "4",      "n",  1,  true,  "4=Transaction Reply"),
            new FieldDef("MSG_SUBCLASS",        "Message Sub-Class",       "1",      "n",  1,  true,  "1=Reply"),
            new FieldDef("LOGICAL_ID",          "Logical ATM ID",          "00000001","n", 8,  true,  "Target ATM identifier"),
            new FieldDef("SEQUENCE_NO",         "Sequence Number",         "001",    "n",  3,  true,  "Matches request sequence"),
            new FieldDef("NEXT_STATE",          "Next ATM State",          "360",    "n",  3,  true,  "State table entry for ATM FSM"),
            new FieldDef("SCREEN_NUMBER",       "Screen to Display",       "003",    "n",  3,  false, "Screen number from ATM config"),
            new FieldDef("GOOD_NOTES_LIST",     "Good Notes to Dispense",  "",       "n",  255,false, "Cassette notes to dispense"),
            new FieldDef("RESPONSE_CODE",       "Host Response Code",      "000",    "n",  3,  false, "000=Approved, 001+=Declined"),
            new FieldDef("AUTH_CODE",           "Authorization Code",      "",       "an", 12, false, "Authorization code if approved"),
            new FieldDef("CARDHOLDER_RECEIPT",  "Cardholder Receipt Data", "",       "an", 255,false, "Data to print on receipt"),
            new FieldDef("JOURNAL_DATA",        "Journal Print Data",      "",       "an", 255,false, "Data to print on journal"),
            new FieldDef("CAMERA_DATA",         "Camera / Event Flag",     "",       "an", 10, false, "Camera trigger / event data"),
            new FieldDef("BUFFER_POSITIONS",    "Buffer Positions Used",   "",       "an", 10, false, "Which buffers ATM should update"),
            new FieldDef("DISPENSED_AMOUNT",    "Amount to Dispense",      "0",      "n",  12, false, "Actual amount to dispense"),
            new FieldDef("SURCHARGE",           "Surcharge Amount",        "0",      "n",  12, false, "ATM surcharge to apply")
        );
    }

    public static List<FieldDef> getUnsolicitedStatusFields() {
        return List.of(
            new FieldDef("MSG_CLASS",        "Message Class",          "5",      "n",  1, true,  "5=Unsolicited Status"),
            new FieldDef("MSG_SUBCLASS",      "Message Sub-Class",      "2",      "n",  1, true,  "2=Status"),
            new FieldDef("TERMINAL_ID",       "Terminal ID",            "00000001","an",8, true,  "ATM terminal identifier"),
            new FieldDef("STATUS_DESC",       "Status Descriptor",      "8",      "an", 1, true,  "Status code: 0=Ready,3=Supervisor,8=Out of Svc"),
            new FieldDef("SUPPLIES_DATA",     "Supplies Status",        "",       "an",255,false, "Cassette fill levels, receipt paper etc."),
            new FieldDef("HARDWARE_ERROR",    "Hardware Error Code",    "",       "an", 10,false, "HW error code if status = fault"),
            new FieldDef("SENSOR_DATA",       "Sensor Status",          "",       "an", 50,false, "Individual sensor states"),
            new FieldDef("CONFIG_ID",         "Config ID",              "",       "an", 10,false, "Terminal configuration ID"),
            new FieldDef("DATE_TIME",         "Terminal Date/Time",     "",       "n",  12,false, "DDMMYYHHMMSS"),
            new FieldDef("COUNTER_DATA",      "Transaction Counter",    "",       "n",  6, false, "Total transaction count since reset")
        );
    }

    // ── Getters / Setters ────────────────────────────────────────

    public MessageClass getMessageClass()           { return messageClass; }
    public void setMessageClass(MessageClass c)     { this.messageClass = c; }
    public char getMessageSubClass()                { return messageSubClass; }
    public void setMessageSubClass(char c)          { this.messageSubClass = c; }
    public String getRawMessage()                   { return rawMessage; }
    public void setRawMessage(String raw)           { this.rawMessage = raw; }
    public String getTerminalId()                   { return terminalId; }
    public void setTerminalId(String id)            { this.terminalId = id; setField("TERMINAL_ID", id); }
    public String getMessageSequenceNumber()        { return messageSequenceNumber; }
    public void setMessageSequenceNumber(String n)  { this.messageSequenceNumber = n; setField("MESSAGE_SEQ_NO", n); }
    public String getTransactionType()              { return transactionType; }
    public void setTransactionType(String t)        { this.transactionType = t; setField("OPERATION_CODE", t); }
    public String getAmount()                       { return amount; }
    public void setAmount(String a)                 { this.amount = a; setField("AMOUNT_BUFFER", a); }
    public String getTrack2Data()                   { return track2Data; }
    public void setTrack2Data(String t)             { this.track2Data = t; setField("TRACK2_DATA", t); }
    public String getPinBlock()                     { return pinBlock; }
    public void setPinBlock(String p)               { this.pinBlock = p; setField("PIN_BUFFER", p); }
    public String getResponseCode()                 { return responseCode; }
    public void setResponseCode(String rc)          { this.responseCode = rc; setField("RESPONSE_CODE", rc); }
    public String getAuthorizationCode()            { return authorizationCode; }
    public void setAuthorizationCode(String ac)     { this.authorizationCode = ac; setField("AUTH_CODE", ac); }
    public String getScreenNumber()                 { return screenNumber; }
    public void setScreenNumber(String sn)          { this.screenNumber = sn; setField("SCREEN_NUMBER", sn); }
    public String getOperationCode()                { return operationCode; }
    public void setOperationCode(String oc)         { this.operationCode = oc; setField("OPERATION_CODE", oc); }

    @Override
    public String toString() {
        return String.format("[NDC] Class:%s SubClass:%c TID:%s",
            messageClass, messageSubClass, getField("TERMINAL_ID"));
    }

    // ── Field definition record ──────────────────────────────────

    public record FieldDef(
        String key,
        String name,
        String defaultValue,
        String format,
        int    maxLength,
        boolean mandatory,
        String hint
    ) {}
}
