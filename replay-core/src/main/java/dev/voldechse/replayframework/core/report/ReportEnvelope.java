package dev.voldechse.replayframework.core.report;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The {@code .replayreport} format, also the body uploaded to a report store:
 *
 * <pre>
 * "RFR1"   4 bytes  magic
 * 1        1 byte   version
 * nonce   12 bytes
 * rest              AES-256-GCM over the gzipped report JSON, tag included;
 *                   magic and version are authenticated with it
 * </pre>
 *
 * <p>The key travels apart from the bytes, as base64url without padding.
 * The viewer reads the same format with the browser's Web Crypto API.</p>
 */
public final class ReportEnvelope {

    private static final byte[] HEADER = {'R', 'F', 'R', '1', 1};
    private static final int NONCE_BYTES = 12;
    private static final int KEY_BYTES = 32;
    private static final int TAG_BITS = 128;
    private static final int MAX_REPORT_BYTES = 256 * 1024 * 1024;

    private final SecureRandom random = new SecureRandom();

    /** Creates an envelope with a secure random source. */
    public ReportEnvelope() {
    }

    /**
     * An encrypted report and its key.
     *
     * @param bytes the envelope
     * @param key the key as base64url
     */
    public record Sealed(byte[] bytes, String key) {
        @Override
        public String toString() {
            return "Sealed[" + bytes.length + " bytes]";
        }
    }

    /**
     * Compresses and encrypts a report with a new key.
     *
     * @param report report JSON
     * @return envelope and key
     */
    public Sealed seal(byte[] report) {
        Objects.requireNonNull(report, "report");
        byte[] key = new byte[KEY_BYTES];
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(key);
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(gzip(report));
            byte[] bytes = ByteBuffer.allocate(HEADER.length + NONCE_BYTES + encrypted.length)
                    .put(HEADER)
                    .put(nonce)
                    .put(encrypted)
                    .array();
            return new Sealed(bytes, Base64.getUrlEncoder().withoutPadding().encodeToString(key));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("every Java runtime has AES-256-GCM", exception);
        }
    }

    /**
     * Decrypts a report.
     *
     * @param envelope the envelope
     * @param key the key as base64url
     * @return report JSON
     * @throws IOException when the bytes are no report or the key does not fit
     */
    public byte[] open(byte[] envelope, String key) throws IOException {
        Objects.requireNonNull(envelope, "envelope");
        Objects.requireNonNull(key, "key");
        if (envelope.length < HEADER.length + NONCE_BYTES
                || !Arrays.equals(envelope, 0, HEADER.length, HEADER, 0, HEADER.length)) {
            throw new IOException("not a replay report of version " + HEADER[HEADER.length - 1]);
        }
        int offset = HEADER.length + NONCE_BYTES;
        byte[] nonce = Arrays.copyOfRange(envelope, HEADER.length, offset);
        byte[] compressed;
        try {
            byte[] secret = Base64.getUrlDecoder().decode(key);
            if (secret.length != KEY_BYTES) {
                throw new IOException("the key has the wrong length");
            }
            compressed = cipher(Cipher.DECRYPT_MODE, secret, nonce)
                    .doFinal(envelope, offset, envelope.length - offset);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IOException("the key does not open this report", exception);
        }
        try (InputStream input = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] report = input.readNBytes(MAX_REPORT_BYTES + 1);
            if (report.length > MAX_REPORT_BYTES) {
                throw new IOException("the report is larger than " + MAX_REPORT_BYTES + " bytes");
            }
            return report;
        }
    }

    private static Cipher cipher(int mode, byte[] key, byte[] nonce) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(HEADER);
        return cipher;
    }

    private static byte[] gzip(byte[] bytes) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(bytes);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return output.toByteArray();
    }
}
