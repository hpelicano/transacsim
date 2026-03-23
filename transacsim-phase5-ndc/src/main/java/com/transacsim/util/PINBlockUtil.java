package com.transacsim.util;

import org.apache.commons.codec.binary.Hex;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;

/**
 * PIN Block Encryption Utility.
 *
 * Supports:
 * - ISO 9564-1 Format 0 (ANSI) PIN block construction
 * - 3DES/DES encryption with ZPK (Zone PIN Key)
 * - DUKPT (Derived Unique Key Per Transaction) key derivation (simplified)
 * - PIN block decryption for testing
 */
public class PINBlockUtil {

    private static final Logger log = LogManager.getLogger(PINBlockUtil.class);

    public enum PINBlockFormat {
        FORMAT_0,  // ANSI X9.8 (most common)
        FORMAT_1,  // VISA-1
        FORMAT_3,  // ISO Format 3
        FORMAT_4   // ISO Format 4 (AES)
    }

    // ---- PIN Block Construction ----

    /**
     * Build an ISO 9564-1 Format 0 PIN block.
     *
     * @param pin     Clear PIN (digits only, 4-12 chars)
     * @param pan     PAN (card number, 12 rightmost digits excluding check digit used)
     * @return 8-byte PIN block as hex string (16 chars)
     */
    public static String buildPINBlock(String pin, String pan) {
        return buildPINBlock(pin, pan, PINBlockFormat.FORMAT_0);
    }

    public static String buildPINBlock(String pin, String pan, PINBlockFormat format) {
        switch (format) {
            case FORMAT_0: return buildFormat0(pin, pan);
            case FORMAT_1: return buildFormat1(pin);
            case FORMAT_3: return buildFormat3(pin, pan);
            default: return buildFormat0(pin, pan);
        }
    }

    /**
     * Format 0: PIN block = XOR(PIN_field, PAN_field)
     * PIN field: 0 | PIN_len | PIN | F padding
     * PAN field: 0000 | 12 rightmost PAN digits (excl check digit)
     */
    private static String buildFormat0(String pin, String pan) {
        // Build PIN field
        StringBuilder pinField = new StringBuilder();
        pinField.append("0");
        pinField.append(String.format("%X", pin.length()));
        pinField.append(pin);
        while (pinField.length() < 16) pinField.append("F");

        // Build PAN field: 0000 + 12 rightmost digits of PAN excluding check digit
        String panDigits = pan.replaceAll("[^0-9]", "");
        if (panDigits.length() > 1) {
            // Remove check digit (last digit)
            panDigits = panDigits.substring(0, panDigits.length() - 1);
        }
        // Take rightmost 12 digits
        int start = Math.max(0, panDigits.length() - 12);
        String panField = "0000" + String.format("%-12s", panDigits.substring(start)).replace(' ', '0');

        // XOR
        byte[] pinBytes = hexToBytes(pinField.toString());
        byte[] panBytes = hexToBytes(panField);
        byte[] result = new byte[8];
        for (int i = 0; i < 8; i++) result[i] = (byte)(pinBytes[i] ^ panBytes[i]);

        return Hex.encodeHexString(result).toUpperCase();
    }

    /**
     * Format 1: PIN field with random fill, no PAN XOR.
     */
    private static String buildFormat1(String pin) {
        StringBuilder pb = new StringBuilder();
        pb.append("1");
        pb.append(String.format("%X", pin.length()));
        pb.append(pin);
        // Random padding
        SecureRandom rnd = new SecureRandom();
        while (pb.length() < 16) pb.append(String.format("%X", rnd.nextInt(16)));
        return pb.toString().toUpperCase();
    }

    /**
     * Format 3: Similar to Format 0 but uses random rather than 'F' padding.
     */
    private static String buildFormat3(String pin, String pan) {
        SecureRandom rnd = new SecureRandom();
        StringBuilder pinField = new StringBuilder();
        pinField.append("3");
        pinField.append(String.format("%X", pin.length()));
        pinField.append(pin);
        while (pinField.length() < 16) pinField.append(String.format("%X", rnd.nextInt(16)));

        String panDigits = pan.replaceAll("[^0-9]", "");
        if (panDigits.length() > 1) panDigits = panDigits.substring(0, panDigits.length() - 1);
        int start = Math.max(0, panDigits.length() - 12);
        String panField = "0000" + String.format("%-12s", panDigits.substring(start)).replace(' ', '0');

        byte[] pinBytes = hexToBytes(pinField.toString());
        byte[] panBytes = hexToBytes(panField);
        byte[] result = new byte[8];
        for (int i = 0; i < 8; i++) result[i] = (byte)(pinBytes[i] ^ panBytes[i]);

        return Hex.encodeHexString(result).toUpperCase();
    }

    // ---- Encryption ----

    /**
     * Encrypt a PIN block with a ZPK (Zone PIN Key) using 3DES.
     *
     * @param pinBlockHex  Clear PIN block (16 hex chars)
     * @param zpkHex       Zone PIN Key (32 or 48 hex chars for double/triple length)
     * @return Encrypted PIN block (16 hex chars)
     */
    public static String encryptWithZPK(String pinBlockHex, String zpkHex) throws Exception {
        byte[] pinBlock = hexToBytes(pinBlockHex);
        byte[] zpk = hexToBytes(zpkHex);

        // 3DES ECB
        SecretKey key = buildTripleDESKey(zpk);
        Cipher cipher = Cipher.getInstance("DESede/ECB/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] encrypted = cipher.doFinal(pinBlock);

        return Hex.encodeHexString(encrypted).toUpperCase();
    }

    /**
     * Decrypt an encrypted PIN block with a ZPK.
     */
    public static String decryptWithZPK(String encryptedPinBlockHex, String zpkHex) throws Exception {
        byte[] encrypted = hexToBytes(encryptedPinBlockHex);
        byte[] zpk = hexToBytes(zpkHex);

        SecretKey key = buildTripleDESKey(zpk);
        Cipher cipher = Cipher.getInstance("DESede/ECB/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key);
        byte[] decrypted = cipher.doFinal(encrypted);

        return Hex.encodeHexString(decrypted).toUpperCase();
    }

    /**
     * Full pipeline: Build PIN block + encrypt with ZPK.
     *
     * @return Encrypted PIN block ready for DE52 in ISO8583
     */
    public static String buildAndEncryptPINBlock(String pin, String pan, String zpkHex) throws Exception {
        String pinBlock = buildPINBlock(pin, pan);
        log.debug("Clear PIN block: {}", pinBlock);
        String encrypted = encryptWithZPK(pinBlock, zpkHex);
        log.debug("Encrypted PIN block: {}", encrypted);
        return encrypted;
    }

    /**
     * Simplified DUKPT key derivation.
     * In production, full DUKPT (ANSI X9.24) requires a Hardware Security Module (HSM).
     * This provides a software approximation for testing purposes only.
     *
     * @param baseDerivationKey  BDK as hex (32 chars = 16 bytes)
     * @param ksn               Key Serial Number as hex (20 chars = 10 bytes)
     * @return Derived IPEK (Initial PIN Encryption Key) as hex
     */
    public static String dukptDeriveIPEK(String baseDerivationKey, String ksn) throws Exception {
        byte[] bdk = hexToBytes(baseDerivationKey);
        byte[] ksnBytes = hexToBytes(ksn);

        // Use first 8 bytes of KSN (masked)
        byte[] ksnLeft = new byte[8];
        System.arraycopy(ksnBytes, 0, ksnLeft, 0, Math.min(8, ksnBytes.length));
        // Clear last 21 bits (counter)
        ksnLeft[7] &= (byte) 0xE0;

        // IPEK left = 3DES(BDK, KSN[0:8] with cleared counter)
        SecretKey key = buildTripleDESKey(bdk);
        Cipher cipher = Cipher.getInstance("DESede/ECB/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] ipekLeft = cipher.doFinal(ksnLeft);

        // IPEK right: XOR BDK with mask C0C0C0C000000000C0C0C0C000000000
        byte[] bdkMasked = bdk.clone();
        byte[] mask = hexToBytes("C0C0C0C000000000C0C0C0C000000000");
        for (int i = 0; i < bdkMasked.length && i < mask.length; i++) {
            bdkMasked[i] ^= mask[i];
        }

        SecretKey keyMasked = buildTripleDESKey(bdkMasked);
        cipher.init(Cipher.ENCRYPT_MODE, keyMasked);
        byte[] ipekRight = cipher.doFinal(ksnLeft);

        byte[] ipek = new byte[16];
        System.arraycopy(ipekLeft, 0, ipek, 0, 8);
        System.arraycopy(ipekRight, 0, ipek, 8, 8);

        return Hex.encodeHexString(ipek).toUpperCase();
    }

    /**
     * Extract the clear PIN from a decrypted PIN block.
     * Supports Format 0.
     */
    public static String extractPINFromBlock(String pinBlockHex) {
        // Assumes clear (unencrypted) PIN block in Format 0
        // First nibble = format (0), second = PIN length
        int pinLen = Integer.parseInt(pinBlockHex.substring(1, 2), 16);
        return pinBlockHex.substring(2, 2 + pinLen);
    }

    // ---- Helpers ----

    private static SecretKey buildTripleDESKey(byte[] keyBytes) throws Exception {
        // 3DES needs 24 bytes (168-bit or 112-bit with repetition)
        byte[] key24 = new byte[24];
        if (keyBytes.length >= 24) {
            System.arraycopy(keyBytes, 0, key24, 0, 24);
        } else if (keyBytes.length == 16) {
            System.arraycopy(keyBytes, 0, key24, 0, 16);
            System.arraycopy(keyBytes, 0, key24, 16, 8); // repeat first 8 bytes
        } else {
            throw new IllegalArgumentException("Key must be 16 or 24 bytes. Got: " + keyBytes.length);
        }
        return new SecretKeySpec(key24, "DESede");
    }

    private static byte[] hexToBytes(String hex) {
        try {
            return Hex.decodeHex(hex.replaceAll("\\s+", ""));
        } catch (org.apache.commons.codec.DecoderException e) {
            throw new IllegalArgumentException("Invalid HEX string: " + hex, e);
        }
    }

    /**
     * Generate a random test ZPK for development/testing.
     */
    public static String generateTestZPK() {
        byte[] zpk = new byte[16];
        new SecureRandom().nextBytes(zpk);
        return Hex.encodeHexString(zpk).toUpperCase();
    }
}
