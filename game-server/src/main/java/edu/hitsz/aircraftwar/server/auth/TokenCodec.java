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

    public String generate() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return "aw_at_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public boolean valid(String token) {
        if (token == null || token.length() != 49 || !token.startsWith("aw_at_")) {
            return false;
        }

        try {
            String encoded = token.substring(6);
            byte[] decoded = Base64.getUrlDecoder().decode(encoded);

            // 拒绝末尾非规范 padding bits，保证一个随机值只有一种文本形式。
            return decoded.length == 32
                    && Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(encoded);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("运行环境缺少 SHA-256");
        }
    }
}
