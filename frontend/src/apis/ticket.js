import request from '@/utils/http'

export const getAllTicketsAPI = (pageQueryDTO) => {
  return request({
    url: 'ticket/listByUser',
    method: 'POST',
    data: {
      pageSize: pageQueryDTO.pageSize,
      currentPage: pageQueryDTO.currentPage,
      userId: pageQueryDTO.userId,
      assigneeId: pageQueryDTO.assigneeId,
      status: pageQueryDTO.status,
      searchQuery: pageQueryDTO.searchQuery
    }
  })
}

export const createNewTicketAPI = (newTicket) => {
  return request({
    url: 'ticket/new',
    method: 'POST',
    data: {
      userId: newTicket.userId,
      title: newTicket.title,
      content: newTicket.content
    }
  })
}

export const getTicketDetailAPI = (ticketId) => {
  return request({
    url: 'ticket/detail',
    params: {
      ticketId
    }
  })
}

export const replyTicketAPI = (ticketId, replyContent, replyUserId) => {
  return request({
    url: `ticket/${ticketId}/reply`,
    method: 'POST',
    data: {
      ticketId,
      replyContent,
      replyUserId
    }
  
  })
}

export const assignTicketAPI = (ticketId, assigneeId, reason) => {
  return request({
    url: `ticket/${ticketId}/assign`,
    method: 'POST',
    data: {
      assigneeId,
      reason
    }
  })
}

export const reassignTicketAPI = (ticketId, assigneeId, reason) => {
  return request({
    url: `ticket/${ticketId}/reassign`,
    method: 'POST',
    data: {
      assigneeId,
      reason
    }
  })
}

export const resolveTicketAPI = (ticketId, reason) => {
  return request({
    url: `ticket/${ticketId}/resolve`,
    method: 'POST',
    data: {
      reason
    }
  })
}

export const cancelTicketAPI = (ticketId, reason) => {
  return request({
    url: `ticket/${ticketId}/cancel`,
    method: 'POST',
    data: {
      reason
    }
  })
}
