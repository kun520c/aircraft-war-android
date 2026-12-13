package edu.hitsz.aircraftwar.server.guest;

import edu.hitsz.aircraftwar.server.http.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class GuestService {
    private static final Pattern BEARER = Pattern.compile("Bearer ([A-Za-z0-9_-]{43})", Pattern.CASE_INSENSITIVE);
    private final SecureRandom random = new SecureRandom();
    private final GuestMapper mapper;

    GuestService(GuestMapper mapper) {
        this.mapper = mapper;
    }

    public record Created(UUID playerId, String nickname, String guestToken) {
        @Override public String toString() { return "Created[playerId=" + playerId + "]"; }
    }

    public Created create(String rawNickname) {
        String nickname;
        try {
            nickname = Nickname.normalize(rawNickname);
        } catch (IllegalArgumentException invalid) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID();
        mapper.insert(id.toString(), nickname, hash(token));
        return new Created(id, nickname, token);
    }

    /** HTTP 保留同名请求头的全部值，和 WebSocket 握手一样拒绝缺失或重复的凭据。 */
    public Guest require(HttpServletRequest request) {
        return require(Collections.list(request.getHeaders("Authorization")));
    }

    /** 服务端按凭据摘要确定玩家，昵称和客户端提供的玩家编号都不能用来认领席位或成绩。 */
    public Guest require(List<String> authorization) {
        if (authorization == null || authorization.size() != 1) throw unauthorized();
        var bearer = BEARER.matcher(authorization.getFirst());
        if (!bearer.matches()) throw unauthorized();
        Guest guest = mapper.byHash(hash(bearer.group(1)));
        if (guest == null) throw unauthorized();
        return guest;
    }

    private static ApiException unauthorized() {
        return new ApiException(ApiException.Code.UNAUTHENTICATED);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }
}
