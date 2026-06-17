package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.dto.NewSessionDTO;
import com.smartticket.dto.SessionPageQueryDTO;
import com.smartticket.entity.Session;
import com.smartticket.result.PageResult;
import com.smartticket.vo.MessageVO;
import com.smartticket.vo.SessionVO;

import java.util.List;

public interface ISessionService extends IService<Session> {

    List<SessionVO> getSessionList(Long userId);

    void createNewSession(NewSessionDTO newSessionDTO);

    List<MessageVO> getMessages(Long userId, String sessionId);

    void deleteSession(Long userId, String sessionId);

    PageResult<SessionVO> pageQueryAllSession(SessionPageQueryDTO sessionPageQueryDTO);
}
