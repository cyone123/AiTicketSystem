import request from "@/utils/http"

export const startNewSessionAPI = ({id, userId}) => {
  return request({
    url: 'session/new',
    method: 'POST',
    data: {
      id,
      userId
    }
  })
}

export const getHistorySessionsAPI = (userId) => {
  return request({
    url: 'session/getSessionList',
    params: {
      userId
    }
  })
}

export const getSessionMessagesAPI = (userId, sessionId) => {
  return request({
    url: 'session/getMessages',
    params: {
      userId,
      sessionId
    }
  })
}

export const deleteSessionAPI = (userId, sessionId) => {
  return request({
    url: 'session/delete',
    params: {
      userId,
      sessionId
    }
  })
}

export const updateSessionTitleAPI = (userId, sessionId, title) => {
  return request({
    url: 'session/updateTitle',
    method: 'POST',
    params: {
      userId,
      sessionId,
      title
    }
  })
}

export const updateSessionTimeAPI = (userId, sessionId) => {
  return request({
    url: 'session/updateTime',
    params: {
      userId,
      sessionId
    }
  })
}

export const getSessionsAPI = ({pageSize, currentPage}) => {
  return request({
    url: 'session/pageQuerySessions',
    method: 'POST',
    data: {
      pageSize,
      currentPage
    }
  })
} 