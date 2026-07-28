import request from '@/utils/http'

export const getKnowledgeBases = () => request({
  url: 'knowledge-base',
  method: 'GET'
})

export const createKnowledgeBase = (data) => request({
  url: 'knowledge-base',
  method: 'POST',
  data
})

export const updateKnowledgeBase = (id, data) => request({
  url: `knowledge-base/${id}`,
  method: 'PUT',
  data
})

export const updateKnowledgeBaseStatus = (id, status) => request({
  url: `knowledge-base/${id}/status`,
  method: 'PUT',
  data: { status }
})

export const deleteKnowledgeBase = (id) => request({
  url: `knowledge-base/${id}`,
  method: 'DELETE'
})
