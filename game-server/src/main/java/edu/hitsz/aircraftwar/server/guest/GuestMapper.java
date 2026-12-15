package edu.hitsz.aircraftwar.server.guest;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GuestMapper {
    void insert(@Param("id") String id, @Param("nickname") String nickname, @Param("hash") String hash);
    Guest byHash(@Param("hash") String hash);
    int updateNickname(@Param("id") String id, @Param("nickname") String nickname);
}
