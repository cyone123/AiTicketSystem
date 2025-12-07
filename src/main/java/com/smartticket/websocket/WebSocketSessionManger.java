package com.smartticket.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

@Component
public class WebSocketSessionManger {

    public static final Map<String, WebSocketSession> sessions = new HashMap<>();

    public void addSession(WebSocketSession session){
        sessions.put(session.getId(), session);
    }

    public void removeSession(WebSocketSession session){
        sessions.remove(session.getId());
    }

    public void sendMessage(String message) throws IOException {
        Collection<WebSocketSession> webSocketSessions = sessions.values();
        for (WebSocketSession session : webSocketSessions){
            session.sendMessage(new TextMessage(message));
        }
    }
}
