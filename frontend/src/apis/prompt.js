import request from '@/utils/http'

export const getPromptListAPI = () => {
  return request({
    url: 'prompt',
    method: 'GET'
  })
}

export const addOrUpdatePromptAPI = (id, title, content) => {
  return request({
    url: 'prompt',
    method: 'PUT',
    data: {
      id,
      title,
      content
    }
  })
}

export const enableOrNotPromtAPI = (id, status) => {
  return request({
    url: `prompt/enableOrNot`,
    method: 'PUT',
    params: {
      id,
      status
    }
  })
}

export const deletePromptAPI = (id) => {
  return request({
    url: `prompt`,
    method: 'DELETE',
    params: {
      id
    }
  })
}