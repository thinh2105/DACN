package dacn.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Passwords {
    private Passwords() { }
    static String salt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt);
    }
    static String hash(char[] password, String salt) {
        PBEKeySpec spec = new PBEKeySpec(password, Base64.getDecoder().decode(salt), 120000, 256);
        try {
            return Base64.getEncoder().encodeToString(
                    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không thể mã hóa mật khẩu.", ex);
        } finally { spec.clearPassword(); }
    }
    static boolean matches(char[] password, String salt, String expected) {
        byte[] actual = Base64.getDecoder().decode(hash(password, salt));
        try { return MessageDigest.isEqual(actual, Base64.getDecoder().decode(expected)); }
        finally { Arrays.fill(actual, (byte) 0); }
    }
}
