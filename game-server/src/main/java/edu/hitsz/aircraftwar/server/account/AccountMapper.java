package edu.hitsz.aircraftwar.server.account;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AccountMapper {

    // 不接收密码、哈希或账号状态；XML 固定写入无凭据的 DISABLED 记录。
    int insertWithoutCredentials(
            @Param("playerId") String playerId,
            @Param("username") String username,
            @Param("nickname") String nickname,
            @Param("createdAt") LocalDateTime createdAt);

    AccountRow selectByUsername(@Param("username") String username);

    AccountRow selectByPlayerId(@Param("playerId") String playerId);
}
