package com.transacsim.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * JSON ↔ Stream Converter.
 *
 * Converts transactions stored as JSON in the database to raw wire-format
 * streams ready for transmission to the host.
 *
 * Also supports the reverse: parse a raw stream back into JSON.
 */
public class JsonStreamConverter {

    private static final Logger log = LogManager.getLogger(JsonStreamConverter.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    /**
     * Convert a JSON string (transaction fields map) to a raw protocol stream.
     *
     * @param jsonPayload  JSON string with field map e.g. {"MTI":"0200","DE2":"4111..."}
     * @param protocol     Protocol name: ISO8583, SPDH, HPDH, PSTM, STM
     * @return raw message string ready to send
     */
    public String jsonToStream(String jsonPayload, String protocol) throws Exception {
        // Parse JSON into a field map
        @SuppressWarnings("unchecked")
        Map<String, String> fields = mapper.readValue(jsonPayload, Map.class);

        // Build a Transaction from the fields
        Transaction tx = new Transaction();
        tx.setProtocol(Transaction.Protocol.valueOf(protocol));
        tx.setFields(fields);

        // Determine message type
        String mti = fields.get("MTI");
        if (mti == null) mti = fields.get("MSG_TYPE");
        if (mti == null) mti = fields.get("MSG_CLASS");
        tx.setMessageType(mti != null ? mti : "0200");

        // Use the parser to build the stream
        MessageParser parser = ParserRegistry.getParser(protocol);
        String stream = parser.build(tx);
        log.debug("JSON→Stream [{}]: {} chars", protocol, stream.length());
        return stream;
    }

    /**
     * Convert a JSON Transaction model (full object) to stream.
     */
    public String transactionToStream(Transaction transaction) throws Exception {
        MessageParser parser = ParserRegistry.getParser(transaction.getProtocol());
        return parser.build(transaction);
    }

    /**
     * Convert a raw stream to JSON.
     *
     * @param rawStream  Raw protocol message string
     * @param protocol   Protocol name
     * @return JSON string with field map
     */
    public String streamToJson(String rawStream, String protocol) throws Exception {
        MessageParser parser = ParserRegistry.getParser(protocol);
        Transaction tx = parser.parse(rawStream);
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(tx.getFields());
    }

    /**
     * Convert a raw stream to a Transaction object.
     */
    public Transaction streamToTransaction(String rawStream, String protocol) throws Exception {
        MessageParser parser = ParserRegistry.getParser(protocol);
        return parser.parse(rawStream);
    }

    /**
     * Build the full framed payload including length header.
     *
     * @param messageStream  Raw message string
     * @param lengthFormat   ASCII_4, ASCII_2, BINARY_2, BINARY_4, NONE
     * @return byte array with [length_header][message]
     */
    public byte[] buildFramedPayload(String messageStream,
                                     com.transacsim.model.ConnectionProfile.LengthFormat lengthFormat) {
        byte[] payload = messageStream.getBytes(StandardCharsets.UTF_8);
        byte[] header = buildLengthHeader(payload.length, lengthFormat);

        byte[] framed = new byte[header.length + payload.length];
        System.arraycopy(header, 0, framed, 0, header.length);
        System.arraycopy(payload, 0, framed, header.length, payload.length);
        return framed;
    }

    private byte[] buildLengthHeader(int length,
                                     com.transacsim.model.ConnectionProfile.LengthFormat format) {
        return switch (format) {
            case ASCII_4 -> String.format("%04d", length).getBytes(StandardCharsets.UTF_8);
            case ASCII_2 -> String.format("%02d", length).getBytes(StandardCharsets.UTF_8);
            case BINARY_2 -> new byte[]{(byte)((length >> 8) & 0xFF), (byte)(length & 0xFF)};
            case BINARY_4 -> new byte[]{
                (byte)((length >> 24) & 0xFF), (byte)((length >> 16) & 0xFF),
                (byte)((length >> 8) & 0xFF),  (byte)(length & 0xFF)
            };
            case NONE -> new byte[0];
        };
    }

    /**
     * Convert a batch of JSON transactions to streams.
     *
     * @param jsonList  List of JSON strings
     * @param protocol  Protocol name
     * @return List of raw stream strings
     */
    public List<String> batchJsonToStream(List<String> jsonList, String protocol) {
        List<String> streams = new ArrayList<>();
        for (int i = 0; i < jsonList.size(); i++) {
            try {
                streams.add(jsonToStream(jsonList.get(i), protocol));
            } catch (Exception e) {
                log.warn("Failed to convert JSON[{}] to stream: {}", i, e.getMessage());
                streams.add(null); // null marks a failed conversion
            }
        }
        return streams;
    }

    /**
     * Validate that a JSON payload can be converted to a valid stream.
     * Returns null if valid, or error description if not.
     */
    public String validateJsonPayload(String jsonPayload, String protocol) {
        try {
            String stream = jsonToStream(jsonPayload, protocol);
            MessageParser parser = ParserRegistry.getParser(protocol);
            String validationError = parser.validate(stream);
            if (validationError != null) return "Stream validation failed: " + validationError;
            return null; // valid
        } catch (Exception e) {
            return "Conversion error: " + e.getMessage();
        }
    }

    /**
     * Format a JSON payload as a pretty-printed display string.
     */
    public String prettyPrintJson(String jsonPayload) {
        try {
            Object obj = mapper.readValue(jsonPayload, Object.class);
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj);
        } catch (Exception e) {
            return jsonPayload;
        }
    }
}
