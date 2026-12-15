package edu.hitsz.aircraftwar.server.guest;

import edu.hitsz.aircraftwar.server.http.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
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

    /** 服务端按凭据摘要确定玩家，昵称和客户端提供的玩家编号都不能用来认领席位或成绩。 */
    public Guest require(List<String> authorization) {
        if (authorization == null || authorization.size() != 1) throw unauthorized();
        var bearer = BEARER.matcher(authorization.getFirst());
        if (!bearer.matches()) throw unauthorized();
        Guest guest = mapper.byHash(hash(bearer.group(1)));
        if (guest == null) throw unauthorized();
        return guest;
    }

    /** 改昵称：沿用同一套校验规则；榜单与历史按 guest_player 里的昵称实时展示，改完历史成绩也显示新名字。 */
    public Guest rename(Guest guest, String rawNickname) {
        String nickname;
        try {
            nickname = Nickname.normalize(rawNickname);
        } catch (IllegalArgumentException invalid) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST);
        }
        mapper.updateNickname(guest.playerId().toString(), nickname);
        return new Guest(guest.playerId(), nickname);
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
