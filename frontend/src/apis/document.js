import request from '@/utils/http'

export const getDocuments = ({ knowledgeBaseId, pageSize, currentPage }) => {
  return request({
    url: 'document/list',
    method: 'POST',
    data: {
      knowledgeBaseId,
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

export const ingestDocuments = (documentIds) => {
  return request({
    url: 'document/ingest/batch',
    method: 'POST',
    data: {
      documentIds
    }
  })
}

export const getIngestJob = (jobId) => {
  return request({
    url: 'document/ingest/job',
    method: 'GET',
    params: {
      jobId
    }
  })
}

export const getActiveIngestJob = (documentId) => {
  return request({
    url: 'document/ingest/active',
    method: 'GET',
    params: {
      documentId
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
