package com.transacsim.protocol.ndc;

import com.transacsim.metrics.MetricsCollector;
import com.transacsim.network.HostConnection;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * NDC Transaction Session Manager.
 *
 * Handles the full NDC dialog cycle:
 *   1. ATM sends Transaction Request (Class 1)
 *   2. Host responds with Transaction Reply (Class 4)
 *   3. ATM sends Solicited Status (Class 6) if required
 *   4. Host acknowledges (optional)
 *
 * Also supports:
 *   - Sending Unsolicited Status (Class 5)
 *   - Sign-On / Sign-Off (Network Management)
 *   - Automatic sequence number management
 *   - Retry on timeout
 */
public class NDCSession {

    private static final Logger log = LogManager.getLogger(NDCSession.class);

    private final HostConnection connection;
    private final NDCParser parser = new NDCParser();

    // Session state
    private int messageSequence = 1;
    private int transactionSequence = 1;
    private String terminalId = "00000001";
    private boolean signedOn = false;

    // Config
    private int maxRetries = 2;
    private long responseTimeoutMs = 30_000;
    private boolean sendSolicitedStatus = true; // send Class 6 after each txn

    // Listeners
    private Consumer<NDCMessage> onRequestSent;
    private Consumer<NDCMessage> onReplyReceived;
    private Consumer<String>     onError;
    private Consumer<String>     onStatusChange;

    public NDCSession(HostConnection connection) {
        this.connection = connection;
    }

    // ── Session lifecycle ────────────────────────────────────────

    /**
     * Sign-On to the host (Network Management request).
     * NDC Operation Code 070.
     */
    public NDCTransactionResult signOn() throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("MSG_CLASS",           "1");
        fields.put("MSG_SUBCLASS",        "1");
        fields.put("TERMINAL_ID",         terminalId);
        fields.put("MESSAGE_SEQ_NO",      nextMsgSeq());
        fields.put("TRANSACTION_SEQ_NO",  nextTxnSeq());
        fields.put("LOCAL_DATE",          nowDate());
        fields.put("LOCAL_TIME",          nowTime());
        fields.put("OPERATION_CODE",      "070");
        fields.put("AMOUNT_BUFFER",       "000000000000");
        fields.put("MSG_TYPE",            "Sign-On (Network Management)");

        NDCTransactionResult result = sendAndReceive(fields, "Sign-On");
        if (result.approved()) {
            signedOn = true;
            notifyStatus("Signed on to host");
            log.info("NDC Sign-On successful for terminal: {}", terminalId);
        }
        return result;
    }

    /**
     * Sign-Off from the host.
     */
    public NDCTransactionResult signOff() throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("MSG_CLASS",          "1");
        fields.put("MSG_SUBCLASS",       "1");
        fields.put("TERMINAL_ID",        terminalId);
        fields.put("MESSAGE_SEQ_NO",     nextMsgSeq());
        fields.put("TRANSACTION_SEQ_NO", nextTxnSeq());
        fields.put("LOCAL_DATE",         nowDate());
        fields.put("LOCAL_TIME",         nowTime());
        fields.put("OPERATION_CODE",     "071");
        fields.put("AMOUNT_BUFFER",      "000000000000");
        fields.put("MSG_TYPE",           "Sign-Off");

        NDCTransactionResult result = sendAndReceive(fields, "Sign-Off");
        signedOn = false;
        notifyStatus("Signed off from host");
        return result;
    }

    /**
     * Send Unsolicited Status (Class 5) — e.g. terminal going out of service.
     */
    public NDCTransactionResult sendUnsolicitedStatus(String statusDescriptor,
                                                       String suppliesData) throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("MSG_CLASS",      "5");
        fields.put("MSG_SUBCLASS",   "2");
        fields.put("TERMINAL_ID",    terminalId);
        fields.put("MESSAGE_SEQ_NO", nextMsgSeq());
        fields.put("STATUS_DESC",    statusDescriptor);
        fields.put("SUPPLIES_DATA",  suppliesData != null ? suppliesData : "");
        fields.put("DATE_TIME",      nowDate() + nowTime());
        fields.put("MSG_TYPE",       "Unsolicited Status");

        return sendAndReceive(fields, "Unsolicited Status (" + NDCParser.decodeStatusDescriptor(statusDescriptor) + ")");
    }

    /**
     * Send a complete transaction request and return the full result.
     * This is the main entry point for EMitter-mode NDC transactions.
     */
    public NDCTransactionResult sendTransaction(Map<String, String> fieldOverrides) throws Exception {
        // Build base transaction request fields
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("MSG_CLASS",           "1");
        fields.put("MSG_SUBCLASS",        "1");
        fields.put("TERMINAL_ID",         terminalId);
        fields.put("MESSAGE_SEQ_NO",      nextMsgSeq());
        fields.put("TRANSACTION_SEQ_NO",  nextTxnSeq());
        fields.put("LOCAL_DATE",          nowDate());
        fields.put("LOCAL_TIME",          nowTime());
        fields.put("OPERATION_CODE",      "001"); // default: withdrawal
        fields.put("AMOUNT_BUFFER",       "000000010000");
        fields.put("TRACK2_DATA",         "");
        fields.put("PIN_BUFFER",          "");
        fields.put("ACCOUNT_TYPE_FROM",   "00");

        // Apply overrides
        if (fieldOverrides != null) fields.putAll(fieldOverrides);

        String opCode = fields.getOrDefault("OPERATION_CODE", "001");
        String txType = NDCParser.decodeOperationCode(opCode);

        NDCTransactionResult result = sendAndReceive(fields, txType);

        // After a successful transaction, send Solicited Status (Class 6)
        if (result != null && sendSolicitedStatus && !result.timedOut()) {
            sendSolicitedStatusAck(result.reply());
        }

        return result;
    }

    // ── Core send/receive ────────────────────────────────────────

    private NDCTransactionResult sendAndReceive(Map<String, String> fields,
                                                 String txTypeName) throws Exception {
        String rawRequest = null;
        String rawReply = null;
        long responseTimeMs = 0;
        int attempts = 0;
        Exception lastError = null;

        while (attempts <= maxRetries) {
            attempts++;
            try {
                rawRequest = parser.buildFromFields(fields);
                NDCMessage requestMsg = parser.parseNDC(rawRequest);
                if (onRequestSent != null) onRequestSent.accept(requestMsg);

                log.debug("NDC SEND [{}] attempt {}: {}", txTypeName, attempts,
                    rawRequest.substring(0, Math.min(80, rawRequest.length())));

                long start = System.currentTimeMillis();
                rawReply = connection.sendAndReceive(rawRequest,
                    UUID.randomUUID().toString(), responseTimeoutMs);
                responseTimeMs = System.currentTimeMillis() - start;

                // Parse reply
                NDCMessage replyMsg = parser.parseNDC(rawReply);
                if (onReplyReceived != null) onReplyReceived.accept(replyMsg);

                // Record metrics
                String rc = replyMsg.getField("RESPONSE_CODE");
                boolean approved = "000".equals(rc) || rc.isBlank();
                MetricsCollector.getInstance().recordTransaction(responseTimeMs, approved, false);

                log.info("NDC {} — RC:{} ({}) in {}ms",
                    txTypeName, rc, NDCParser.decodeResponseCode(rc), responseTimeMs);

                return new NDCTransactionResult(
                    requestMsg, replyMsg, rawRequest, rawReply,
                    approved, false, responseTimeMs, rc,
                    replyMsg.getField("AUTH_CODE"), null, attempts
                );

            } catch (TimeoutException e) {
                lastError = e;
                MetricsCollector.getInstance().recordTransaction(0, false, true);
                log.warn("NDC timeout on attempt {} for {}", attempts, txTypeName);
                if (onError != null) onError.accept("Timeout (attempt " + attempts + "): " + txTypeName);
                if (attempts > maxRetries) {
                    return new NDCTransactionResult(null, null, rawRequest, null,
                        false, true, responseTimeoutMs, null, null,
                        "TIMEOUT after " + maxRetries + " retries", attempts);
                }
            } catch (Exception e) {
                lastError = e;
                MetricsCollector.getInstance().recordTransaction(0, false, false);
                log.error("NDC error on attempt {} for {}: {}", attempts, txTypeName, e.getMessage());
                if (onError != null) onError.accept("Error: " + e.getMessage());
                if (attempts > maxRetries) {
                    return new NDCTransactionResult(null, null, rawRequest, null,
                        false, false, 0, null, null, e.getMessage(), attempts);
                }
            }
        }

        return new NDCTransactionResult(null, null, rawRequest, null, false, false,
            0, null, null, lastError != null ? lastError.getMessage() : "Unknown error", attempts);
    }

    /**
     * Send Class 6 Solicited Status after a transaction reply.
     */
    private void sendSolicitedStatusAck(NDCMessage replyMsg) {
        try {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("MSG_CLASS",       "6");
            fields.put("MSG_SUBCLASS",    "1");
            fields.put("TERMINAL_ID",     terminalId);
            fields.put("MESSAGE_SEQ_NO",  nextMsgSeq());
            fields.put("STATUS_DESC",     "9"); // In service, transaction complete
            String payload = parser.buildSolicitedStatus(fields);
            connection.sendAsync(payload);
            log.debug("NDC Solicited Status (Class 6) sent");
        } catch (Exception e) {
            log.warn("Could not send Solicited Status: {}", e.getMessage());
        }
    }

    // ── Sequence numbers ─────────────────────────────────────────

    private String nextMsgSeq() {
        String seq = String.format("%03d", messageSequence);
        messageSequence = messageSequence >= 999 ? 1 : messageSequence + 1;
        return seq;
    }

    private String nextTxnSeq() {
        String seq = String.format("%06d", transactionSequence);
        transactionSequence = transactionSequence >= 999999 ? 1 : transactionSequence + 1;
        return seq;
    }

    private String nowDate() {
        return java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("ddMMyy"));
    }

    private String nowTime() {
        return java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("HHmmss"));
    }

    private void notifyStatus(String msg) {
        if (onStatusChange != null) onStatusChange.accept(msg);
    }

    // ── Getters / Setters ─────────────────────────────────────────

    public void setTerminalId(String id)              { this.terminalId = id; }
    public String getTerminalId()                     { return terminalId; }
    public void setMaxRetries(int r)                  { this.maxRetries = r; }
    public void setResponseTimeoutMs(long ms)         { this.responseTimeoutMs = ms; }
    public void setSendSolicitedStatus(boolean v)     { this.sendSolicitedStatus = v; }
    public boolean isSignedOn()                       { return signedOn; }
    public int getMessageSequence()                   { return messageSequence; }
    public int getTransactionSequence()               { return transactionSequence; }
    public void resetSequences()                      { messageSequence = 1; transactionSequence = 1; }

    public void setOnRequestSent(Consumer<NDCMessage> h)    { this.onRequestSent = h; }
    public void setOnReplyReceived(Consumer<NDCMessage> h)  { this.onReplyReceived = h; }
    public void setOnError(Consumer<String> h)              { this.onError = h; }
    public void setOnStatusChange(Consumer<String> h)       { this.onStatusChange = h; }

    // ── Result record ─────────────────────────────────────────────

    public record NDCTransactionResult(
        NDCMessage request,
        NDCMessage reply,
        String rawRequest,
        String rawReply,
        boolean approved,
        boolean timedOut,
        long responseTimeMs,
        String responseCode,
        String authCode,
        String errorMessage,
        int attempts
    ) {
        public boolean success() { return approved; }
        public String responseCodeDescription() {
            return NDCParser.decodeResponseCode(responseCode);
        }
    }
}
