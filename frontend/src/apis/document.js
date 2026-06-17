import request from '@/utils/http'

export const getDocuments = ({ pageSize, currentPage }) => {
  return request({
    url: 'document/list',
    method: 'POST',
    data: {
      pageSize,
      currentPage
    }
  })
}

export const ingestDocument = (id) => {
  return request({
    url: 'document/ingest',
    method: 'GET',
    params: {
      documentId: id
    }
  })
}

export const deleteDocument = (id) => {
  return request({
    url: 'document/delete',
    method: 'GET',
    params: {
      documentId: id
    }
  })
}