package edu.hitsz.aircraftwar.server.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;

@Component
public class TokenCodec {

    private final SecureRandom random = new SecureRandom();

    public String generate(String prefix) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public boolean valid(String token, String prefix) {
        if (token == null || token.length() != 49 || !token.startsWith(prefix)) {
            return false;
        }

        try {
            String encoded = token.substring(prefix.length());
            byte[] decoded = Base64.getUrlDecoder().decode(encoded);

            // 拒绝末尾非规范 padding bits，保证一个随机值只有一种文本形式。
            return decoded.length == 32
                    && Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(encoded);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("运行环境缺少 SHA-256");
        }
    }
}
