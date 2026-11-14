package edu.hitsz.aircraftwar.server.auth;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AuthMapper {

    CredentialUser credentialsByUsername(@Param("username") String username);

    CredentialUser lockPlayer(@Param("playerId") String playerId);

    int register(@Param("playerId") String playerId, @Param("username") String username,
            @Param("nickname") String nickname, @Param("passwordHash") String passwordHash,
            @Param("now") LocalDateTime now);

    int advanceLogin(@Param("playerId") String playerId, @Param("now") LocalDateTime now);

    int disablePlayer(@Param("playerId") String playerId);

    int advanceVersion(@Param("playerId") String playerId);

    int deleteSession(@Param("playerId") String playerId);

    int insertSession(@Param("session") AuthRows.Session session, @Param("accessHash") byte[] accessHash);

    int insertRefresh(@Param("hash") byte[] hash, @Param("sessionId") String sessionId,
            @Param("now") LocalDateTime now);

    String locateRefreshPlayer(@Param("hash") byte[] hash);

    AuthRows.Session lockSession(@Param("playerId") String playerId);

    AuthRows.Refresh lockRefresh(@Param("hash") byte[] hash);

    int consumeRefresh(@Param("hash") byte[] hash, @Param("now") LocalDateTime now);

    int rotateAccess(@Param("sessionId") String sessionId, @Param("hash") byte[] hash,
            @Param("expiresAt") LocalDateTime expiresAt);

    int revoke(@Param("sessionId") String sessionId, @Param("now") LocalDateTime now);

    AuthRows.Access access(@Param("hash") byte[] hash);
}
