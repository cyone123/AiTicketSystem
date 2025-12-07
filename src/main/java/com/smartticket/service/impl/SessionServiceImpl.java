package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.ai.utils.PersistentChatMemoryStore;
import com.smartticket.dto.NewSessionDTO;
import com.smartticket.dto.SessionPageQueryDTO;
import com.smartticket.entity.Session;
import com.smartticket.mapper.SessionMapper;
import com.smartticket.result.PageResult;
import com.smartticket.service.ISessionService;
import com.smartticket.vo.MessageVO;
import com.smartticket.vo.SessionVO;
import dev.langchain4j.data.message.*;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.DoubleStream;

@Service
public class SessionServiceImpl extends ServiceImpl<SessionMapper, Session> implements ISessionService {

    @Resource
    private PersistentChatMemoryStore chatMemoryStore;

    @Resource
    private SessionMapper sessionMapper;

    @Resource
    private MessageFeedbackServiceImpl messageFeedbackService;

    @Override
    public List<SessionVO> getSessionList(Long userId) {
        List<Session> sessions = this.query().eq("user_id", userId).orderByDesc("update_time").list();
        ArrayList<SessionVO> sessionVOS = new ArrayList<>();
        sessions.forEach( session -> {
            SessionVO sessionVO = new SessionVO();
            BeanUtils.copyProperties(session, sessionVO);
            sessionVOS.add(sessionVO);
        });
        return sessionVOS;
    }

    @Override
    public void createNewSession(NewSessionDTO newSessionDTO) {
        Session newSession = new Session();
        BeanUtils.copyProperties(newSessionDTO, newSession);
        newSession.setUpdateTime(LocalDateTime.now());
        newSession.setCreateTime(LocalDateTime.now());
        newSession.setTitle("新会话");
        this.save(newSession);
    }

    @Override
    public List<MessageVO> getMessages(Long userId, String sessionId) {
        String memoryId = userId + ":" + sessionId;
        List<ChatMessage> messages = chatMemoryStore.getMessages(memoryId);
        ArrayList<MessageVO> messageVOS = new ArrayList<>();

        Map<Integer, String> feedbackMap = messageFeedbackService.getMessageFeedbackMapByMemoryId(userId, sessionId);
        int aiMessageCounter = 0;

        for (ChatMessage message : messages){
            MessageVO messageVO = new MessageVO();
            if (message instanceof UserMessage userMessage) {
                messageVO.setRole("user");
                Content content = userMessage.contents().get(0);
                if (content instanceof TextContent textContent) {
                    String text = textContent.text();
                    //TODO 用户消息是否还需要去除回车
                    if (text.contains("\n")) {
                        text = text.substring(0, text.indexOf('\n'));
                    }
                    messageVO.setContent(text);
                    messageVOS.add(messageVO);
                }//只支持文本类型消息
            } else if (message instanceof AiMessage aiMessage) {
                String aiText = aiMessage.text();
                if (aiText == null) continue;
                messageVO.setRole("assistant");
                messageVO.setContent(aiText);
                messageVO.setAiMessageIndex(aiMessageCounter);
                messageVOS.add(messageVO);
                messageVO.setFeedback(feedbackMap.getOrDefault(aiMessageCounter, "NONE"));
                aiMessageCounter++;
            }
        }
        return messageVOS;
    }

    @Override
    public void deleteSession(Long userId, String sessionId) {
        String memoryId = userId + ":" + sessionId;
        sessionMapper.deleteByIdAndUserId(userId, sessionId);
        chatMemoryStore.deleteMessages(memoryId);
    }

    @Override
    public PageResult<SessionVO> pageQueryAllSession(SessionPageQueryDTO sessionPageQueryDTO) {
        Page<Session> page = sessionMapper.selectPage(Page.of(sessionPageQueryDTO.getCurrentPage(), sessionPageQueryDTO.getPageSize()), Wrappers.emptyWrapper());
        List<Session> sessions = page.getRecords();
        List<SessionVO> sessionVOS = new ArrayList<>();
        for (Session session : sessions) {
            SessionVO sessionVO = new SessionVO();
            //计算每个session会话的用户反馈有用率
            Map<Integer, String> messageFeedbackMap = messageFeedbackService.getMessageFeedbackMapByMemoryId(session.getUserId(), session.getId());
            Double feedbackRate = getFeedbackRate(messageFeedbackMap) * 100.00;
            String userFeedback;
            if (feedbackRate < 0) {
                userFeedback =  "未评价";
            }else if (feedbackRate == 0) {
                userFeedback = "0.0%";
            }else {
                userFeedback = feedbackRate.toString().substring(0, 4) + "%";
            }

            BeanUtils.copyProperties(session, sessionVO);
            sessionVO.setUserFeedback(userFeedback);
            sessionVOS.add(sessionVO);
        }
        PageResult<SessionVO> result = new PageResult<>();
        result.setResults(sessionVOS);
        result.setTotalCount(page.getTotal());
        return result;
    }

    private static double getFeedbackRate(Map<Integer, String> messageFeedbackMap) {
        Set<Map.Entry<Integer, String>> entries = messageFeedbackMap.entrySet();
        int helpfulCount = 0;
        int notHelpfulCount = 0;
        int noneCount = 0;
        double feedbackRate = 0;
        for (Map.Entry<Integer, String> entry: entries) {

            String feedback = entry.getValue();
            if (feedback.equals("HELPFUL")) {
                helpfulCount++;
            } else if (feedback.equals("NOT_HELPFUL")) {
                notHelpfulCount++;
            } else {
              noneCount++;
            }

            if (helpfulCount == 0 && notHelpfulCount == 0) {
                feedbackRate = -1.0;
            }else if (noneCount < entries.size()/3 ) {
                feedbackRate =  (double) helpfulCount / (helpfulCount + notHelpfulCount);
            }else {
                feedbackRate =  helpfulCount / (helpfulCount + notHelpfulCount + (double) noneCount / 3);
            }
        }
        return feedbackRate;
    }
}
