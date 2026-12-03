package dev.voldechse.replayframework.core.inspect.remote;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The end-to-end encryption between a browser and this server; the viewer has
 * its counterpart. Frames are
 *
 * <pre>
 * version 1 byte (1)
 * type    1 byte   1 hello: the browser's 16 byte salt
 *                  2 welcome: the server's 16 byte salt
 *                  3 sealed: AES-256-GCM over a gzipped JSON message
 * </pre>
 *
 * <p>Each direction has its own key, derived with HKDF-SHA256 from the key of
 * the link, both salts and the session. The nonce counts the messages of a
 * direction and is not sent, so a dropped, repeated or reordered message
 * fails to open. An instance is not thread safe.</p>
 */
final class SecureChannel {

    static final byte VERSION = 1;
    static final byte HELLO = 1;
    static final byte WELCOME = 2;
    static final byte SEALED = 3;
    static final int KEY_BYTES = 32;
    static final int SALT_BYTES = 16;

    private static final byte[] HEADER = {VERSION, SEALED};
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    /** The side of a channel. */
    enum Role { BROWSER, SERVER }

    private final SecretKey sendKey;
    private final SecretKey receiveKey;
    private final int maxMessageBytes;
    private long sent;
    private long received;

    private SecureChannel(SecretKey sendKey, SecretKey receiveKey, int maxMessageBytes) {
        this.sendKey = sendKey;
        this.receiveKey = receiveKey;
        this.maxMessageBytes = maxMessageBytes;
    }

    /**
     * Derives the keys of one connection.
     *
     * @param key the key of the link
     * @param session the session at the relay
     * @param browserSalt salt of the hello frame
     * @param serverSalt salt of the welcome frame
     * @param role which side this is
     * @param maxMessageBytes most bytes of a received message
     * @return the channel
     */
    static SecureChannel create(
            byte[] key, String session, byte[] browserSalt, byte[] serverSalt, Role role, int maxMessageBytes) {
        Objects.requireNonNull(session, "session");
        if (key.length != KEY_BYTES || browserSalt.length != SALT_BYTES || serverSalt.length != SALT_BYTES) {
            throw new IllegalArgumentException("a key or salt has the wrong length");
        }
        byte[] salt = ByteBuffer.allocate(2 * SALT_BYTES).put(browserSalt).put(serverSalt).array();
        SecretKey toServer = derive(key, salt, session, "to-server");
        SecretKey toBrowser = derive(key, salt, session, "to-browser");
        return role == Role.SERVER
                ? new SecureChannel(toBrowser, toServer, maxMessageBytes)
                : new SecureChannel(toServer, toBrowser, maxMessageBytes);
    }

    static byte[] saltFrame(byte type, byte[] salt) {
        return ByteBuffer.allocate(2 + salt.length).put(VERSION).put(type).put(salt).array();
    }

    static byte[] readSalt(byte[] frame, byte type) throws IOException {
        checkHeader(frame, type);
        if (frame.length != 2 + SALT_BYTES) {
            throw new IOException("the handshake has the wrong length");
        }
        return Arrays.copyOfRange(frame, 2, frame.length);
    }

    /**
     * Encrypts the next message.
     *
     * @param message the message
     * @param maxFrameBytes largest frame the relay forwards
     * @return the frame, to be sent in the order of the calls; empty, and
     *         nothing counted, when it would be larger
     */
    Optional<byte[]> seal(String message, int maxFrameBytes) {
        byte[] compressed = gzip(message.getBytes(StandardCharsets.UTF_8));
        if (HEADER.length + compressed.length + TAG_BITS / 8 > maxFrameBytes) {
            return Optional.empty();
        }
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, sendKey, sent++).doFinal(compressed);
            return Optional.of(ByteBuffer.allocate(HEADER.length + encrypted.length)
                    .put(HEADER)
                    .put(encrypted)
                    .array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("every Java runtime has AES-256-GCM", exception);
        }
    }

    /**
     * Decrypts the next message.
     *
     * @param frame the frame, given in the order of arrival
     * @return the message
     * @throws IOException when the frame is not the next message of the other
     *                     side, or the message is too large
     */
    String open(byte[] frame) throws IOException {
        checkHeader(frame, SEALED);
        byte[] compressed;
        try {
            compressed = cipher(Cipher.DECRYPT_MODE, receiveKey, received++)
                    .doFinal(frame, HEADER.length, frame.length - HEADER.length);
        } catch (GeneralSecurityException exception) {
            throw new IOException("the message does not open with the key of this session", exception);
        }
        try (InputStream input = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] message = input.readNBytes(maxMessageBytes + 1);
            if (message.length > maxMessageBytes) {
                throw new IOException("the message is larger than " + maxMessageBytes + " bytes");
            }
            return new String(message, StandardCharsets.UTF_8);
        }
    }

    private static void checkHeader(byte[] frame, byte type) throws IOException {
        if (frame.length < 2 || frame[0] != VERSION || frame[1] != type) {
            throw new IOException("not the expected frame of inspector version " + VERSION);
        }
    }

    private static SecretKey derive(byte[] key, byte[] salt, String session, String direction) {
        byte[] info = ("replay-inspect/" + VERSION + "|" + session + "|" + direction)
                .getBytes(StandardCharsets.UTF_8);
        try {
            byte[] derived = KDF.getInstance("HKDF-SHA256").deriveData(HKDFParameterSpec.ofExtract()
                    .addIKM(key)
                    .addSalt(salt)
                    .thenExpand(info, KEY_BYTES));
            return new SecretKeySpec(derived, "AES");
        } catch (NoSuchAlgorithmException | InvalidAlgorithmParameterException exception) {
            throw new IllegalStateException("every Java runtime has HKDF-SHA256", exception);
        }
    }

    private static Cipher cipher(int mode, SecretKey key, long sequence) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        byte[] nonce = ByteBuffer.allocate(NONCE_BYTES).putInt(0).putLong(sequence).array();
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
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
