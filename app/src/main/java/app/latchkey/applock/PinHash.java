package app.latchkey.applock;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** The PIN is only ever stored as a salted PBKDF2 hash. */
final class PinHash {
    private static final int ROUNDS = 100_000;

    private PinHash() {}

    static String create(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return ROUNDS + ":" + hex(salt) + ":" + hex(derive(pin, salt, ROUNDS));
    }

    static boolean matches(String pin, String stored) {
        if (stored == null) return false;
        String[] p = stored.split(":");
        if (p.length != 3) return false;
        byte[] actual = derive(pin, unhex(p[1]), Integer.parseInt(p[0]));
        return MessageDigest.isEqual(actual, unhex(p[2]));
    }

    private static byte[] derive(String pin, byte[] salt, int rounds) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, rounds, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
