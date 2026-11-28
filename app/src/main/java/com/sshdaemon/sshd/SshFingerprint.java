package com.sshdaemon.sshd;

import org.apache.sshd.common.digest.BuiltinDigests;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.util.Base64;

public class SshFingerprint {

    private static final char[] HEX_ARRAY = "0123456789abcdef".toCharArray();

    private static String bytesToHex(byte[] bytes) {
        var hexChars = new char[bytes.length * 2];
        for (var j = 0; j < bytes.length; j++) {
            var value = bytes[j] & 0xFF;
            hexChars[j * 2] = HEX_ARRAY[value >>> 4];
            hexChars[j * 2 + 1] = HEX_ARRAY[value & 0x0F];
        }
        return new String(hexChars);
    }

    public static String fingerprintMD5(PublicKey publicKey) throws NoSuchAlgorithmException {
        return fingerprintMD5(encode(publicKey));
    }

    public static String fingerprintSHA256(PublicKey publicKey) throws NoSuchAlgorithmException {
        return fingerprintSHA256(encode(publicKey));
    }

    public static String fingerprintMD5(byte[] keyBlob) throws NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance(BuiltinDigests.Constants.MD5).digest(keyBlob);
        return bytesToHex(digest).replaceAll("(.{2})(?!$)", "$1:");
    }

    public static String fingerprintSHA256(byte[] keyBlob) throws NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance(BuiltinDigests.Constants.SHA256).digest(keyBlob);
        return new String(Base64.getEncoder().encode(digest), StandardCharsets.US_ASCII);
    }

    private static byte[] encode(PublicKey key) {
        var buffer = new ByteArrayBuffer();
        buffer.putRawPublicKey(key);
        return buffer.getCompactData();
    }

    public enum DIGESTS {
        MD5,
        SHA256
    }
}
