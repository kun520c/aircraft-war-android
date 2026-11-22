package edu.hitsz.aircraftwar.server.auth;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Mapper
public interface AuthMapper {
    CredentialUser credentialsByUsername(@Param("username") String username);

    @Transactional
    int register(@Param("playerId") String playerId, @Param("username") String username,
            @Param("nickname") String nickname, @Param("passwordHash") String passwordHash,
            @Param("now") LocalDateTime now);

    // Return only after the account write commits, including when called from an outer transaction.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int recordLoginIfActive(@Param("playerId") String playerId, @Param("passwordHash") String passwordHash,
            @Param("now") LocalDateTime now);

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int disablePlayer(@Param("playerId") String playerId);
}
