package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.Session;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SessionMapper extends BaseMapper<Session> {

    @Delete("delete from session where session.id = #{sessionId} and user_id = #{userId}")
    void deleteByIdAndUserId(Long userId, String sessionId);
}
