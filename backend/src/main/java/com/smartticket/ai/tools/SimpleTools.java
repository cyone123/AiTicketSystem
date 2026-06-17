package com.smartticket.ai.tools;

import com.smartticket.constant.TicketConstant;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.mapper.TicketMapper;
import com.smartticket.service.TicketWorkflowService;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.invocation.InvocationParameters;
import io.micrometer.observation.annotation.Observed;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SimpleTools {

    @Resource
    private TicketWorkflowService ticketWorkflowService;

    @Observed
    @Tool(name = "创建工单", value = "当用户遇到问题，并且你不能很好地基于提供信息进行回答时，帮用户创建一个工单")
    Ticket createTicket(@P("工单标题") String title, @P("工单内容，请严格基于用户信息生成工单内容，不要自己发散") String content, InvocationParameters invocationParameters){
        Long userId = invocationParameters.get("userId");
        log.info("想要创建工单的用户Id为：" + userId);
        NewTicketDTO newTicketDTO = new NewTicketDTO();
        newTicketDTO.setTitle(title);
        newTicketDTO.setContent(content);
        return ticketWorkflowService.create(newTicketDTO, userId);
    }

}
