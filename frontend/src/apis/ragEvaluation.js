import request from '@/utils/http'

export const pageEvalDatasetsAPI = ({ pageSize, currentPage, status }) => {
  return request({
    url: 'rag-evaluation/datasets/page',
    method: 'POST',
    data: { pageSize, currentPage, status }
  })
}

export const createEvalDatasetAPI = (data) => {
  return request({
    url: 'rag-evaluation/datasets',
    method: 'POST',
    data
  })
}

export const updateEvalDatasetAPI = (data) => {
  return request({
    url: 'rag-evaluation/datasets',
    method: 'PUT',
    data
  })
}

export const pageEvalCasesAPI = ({ pageSize, currentPage, datasetId, reviewStatus }) => {
  return request({
    url: 'rag-evaluation/cases/page',
    method: 'POST',
    data: { pageSize, currentPage, datasetId, reviewStatus }
  })
}

export const saveEvalCaseAPI = (data) => {
  return request({
    url: 'rag-evaluation/cases',
    method: 'POST',
    data
  })
}

export const disableEvalCaseAPI = (caseId) => {
  return request({
    url: `rag-evaluation/cases/${caseId}/disable`,
    method: 'PUT'
  })
}

export const listEvalDocumentsAPI = () => {
  return request({
    url: 'rag-evaluation/documents',
    method: 'GET'
  })
}

export const listEvalDocumentChunksAPI = (documentId) => {
  return request({
    url: `rag-evaluation/documents/${documentId}/chunks`,
    method: 'GET'
  })
}

export const promoteTraceAPI = (data) => {
  return request({
    url: 'rag-evaluation/cases/promote-trace',
    method: 'POST',
    data
  })
}

export const createEvalRunAPI = (data) => {
  return request({
    url: 'rag-evaluation/runs',
    method: 'POST',
    data
  })
}

export const pageEvalRunsAPI = ({ pageSize, currentPage, datasetId, status }) => {
  return request({
    url: 'rag-evaluation/runs/page',
    method: 'POST',
    data: { pageSize, currentPage, datasetId, status }
  })
}

export const pageEvalResultsAPI = ({ pageSize, currentPage, runId }) => {
  return request({
    url: 'rag-evaluation/results/page',
    method: 'POST',
    data: { pageSize, currentPage, runId }
  })
}

export const compareEvalRunsAPI = (baselineRunId, candidateRunId) => {
  return request({
    url: 'rag-evaluation/runs/compare',
    method: 'GET',
    params: { baselineRunId, candidateRunId }
  })
}

export const pageRagTracesAPI = ({ pageSize, currentPage, status }) => {
  return request({
    url: 'rag-evaluation/traces/page',
    method: 'POST',
    data: { pageSize, currentPage, status }
  })
}

export const getRagTraceAPI = (traceId) => {
  return request({
    url: `rag-evaluation/traces/${traceId}`,
    method: 'GET'
  })
}
