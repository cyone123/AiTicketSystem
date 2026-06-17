import request from '@/utils/http'

export const getModelListAPI = () => {
  return request({
    url: 'modelConfig',
    method: 'GET'
  })
}

export const getDefaultModelAPI = () => {
  return request({
    url: 'modelConfig/default',
    method: 'GET'
  })
}

export const getModelDetailAPI = (id) => {
  return request({
    url: `modelConfig/detail/${id}`,
    method: 'GET'
  })
}

export const addNewModelAPI = ({type, apiKey, modelName, baseUrl, modelId}) => {
  return request({
    url: 'modelConfig',
    method: 'POST',
    data: {
      type,
      apiKey,
      modelId,
      modelName,
      baseUrl,
    }
  })
}

export const updateModelAPI = ({id, type, apiKey, modelName, baseUrl, modelId, status}) => {
  return request({
    url: 'modelConfig',
    method: 'PUT',
    data: {
      id,
      type,
      apiKey,
      modelId,
      modelName,
      baseUrl,
      status
    }
  })
}

export const enableOrNotModelAPI = (modelId, status) => {
  return request({
    url: `modelConfig/startOrNot`,
    method: 'PUT',
    params: {
      modelId,
      status
    }
  })
}

export const deleteModelAPI = (modelId) => {
  return request({
    url: `modelConfig`,
    method: 'DELETE',
    params: {
      modelId
    }
  })
}