import request from '@/utils/http'

export const sendFeedbackAPI = (userId, sessionId, messageIndex, feedback) => {
  return request({
    url: 'messageFeedback',
    params: {
      userId,
      sessionId,
      messageIndex,
      feedback
    }
  })
}

export const getStatisticsAPI = () => {
  return request({
    url: 'modelCallLog'
  })
}