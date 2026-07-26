<template>
  <div class="knowledge-base-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>RAG 知识库文档列表</span>
          <div class="header-actions">
            <el-button
              type="success"
              :loading="batchSubmitting"
              :disabled="selectedIngestibleRows.length === 0"
              @click="handleBatchIngest"
            >
              批量开始索引<span v-if="selectedIngestibleRows.length">（{{ selectedIngestibleRows.length }}）</span>
            </el-button>
            <el-upload
              action="/api/document/upload"
              :before-upload="beforeUpload"
              :on-success="handleUploadSuccess"
              :on-error="handleUploadError"
              :show-file-list="false"
              :headers="{ Authorization: userStore.userInfo?.token }"
              accept=".pdf,.doc,.docx,.txt"
            >
              <el-button type="primary" :icon="Upload">上传新文档</el-button>
            </el-upload>
          </div>
        </div>
      </template>

      <el-table
        ref="tableRef"
        :data="documentList"
        v-loading="listLoading"
        row-key="id"
        stripe
        style="width: 100%"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="50" :selectable="isRowSelectable" />
        <el-table-column prop="title" label="文档名称" width="350" />
        <el-table-column prop="chunkCount" label="切片数量" width="100" />
        <el-table-column prop="status" label="处理状态" width="200">
          <template #default="scope">
            <div class="status-cell">
              <el-tag :type="getStatusTagType(scope.row)">
                {{ formatStatus(scope.row) }}
              </el-tag>
              <el-progress
                v-if="isJobActive(scope.row) && getProgressPercent(scope.row) !== null"
                :percentage="getProgressPercent(scope.row)"
                :stroke-width="6"
                :show-text="false"
                class="ingest-progress"
              />
              <span v-if="isJobActive(scope.row)" class="status-detail">
                {{ formatProgress(scope.row) }}
              </span>
              <el-tooltip
                v-else-if="scope.row.ingestErrorMessage"
                :content="scope.row.ingestErrorMessage"
                placement="top"
              >
                <span class="status-error">{{ scope.row.ingestErrorMessage }}</span>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间"/>
        <el-table-column label="操作" width="250">
          <template #default="scope">
            <el-button size="small" type="primary" @click="handleViewDetail(scope.row)">详情</el-button>
            <el-button
              size="small"
              type="success"
              :loading="isJobActive(scope.row)"
              :disabled="batchSubmitting || isJobActive(scope.row)"
              @click="handleIngest(scope.row)"
            >
              {{ isJobActive(scope.row) ? '索引中' : '开始索引' }}
            </el-button>
            <el-popconfirm title="确定删除该文档吗？" @confirm="handleDelete(scope.row)">
              <template #reference>
                <el-button
                  size="small"
                  type="danger"
                  :disabled="batchSubmitting || isJobActive(scope.row)"
                >
                  删除
                </el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-area">
        <el-pagination
          layout="total, prev, pager, next"
          :total="totalDocuments"
          :page-size="pageSize"
          :current-page="currentPage"
          @current-change="handlePageChange"
        />
      </div>

      <el-dialog v-model="detailVisible" :title="`文档切片预览：${detailTitle}`" width="min(92vw, 860px)">
        <el-table :data="detailChunks" v-loading="detailLoading" stripe max-height="60vh">
          <el-table-column prop="chunkId" label="Chunk ID" width="200" show-overflow-tooltip />
          <el-table-column prop="textPreview" label="内容预览" min-width="400">
            <template #default="{ row }">
              <div class="chunk-preview">{{ row.textPreview }}</div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="暂无切片：文档尚未完成索引或索引失败" :image-size="70" />
          </template>
        </el-table>
      </el-dialog>
    </el-card>
  </div>
</template>

<script setup>
import { computed, ref, onMounted, onUnmounted } from 'vue';
import { Upload } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { useUserStore } from '@/stores/userStore';
import {
  getDocuments,
  ingestDocument,
  ingestDocuments,
  getIngestJob,
  deleteDocument
} from '@/apis/document';
import { listEvalDocumentChunksAPI } from '@/apis/ragEvaluation';

// 模拟数据结构，对应数据库的 kb_document 表
const documentList = ref([]);

const totalDocuments = ref(0);
const pageSize = ref(10);
const currentPage = ref(1);
const userStore = useUserStore()
const pollingTimers = new Map()
const tableRef = ref()
const selectedRows = ref([])
const batchSubmitting = ref(false)
const listLoading = ref(false)

const ACTIVE_JOB_STATUSES = new Set(['PENDING', 'RUNNING', 'RETRY_WAITING'])
const selectedIngestibleRows = computed(() => selectedRows.value.filter(row => !isJobActive(row)))

onMounted(() => {
  fetchDocumentList();
});

onUnmounted(() => {
  clearAllPolling()
})

const fetchDocumentList = async () => {
  listLoading.value = true
  try {
    const res = await getDocuments({ pageSize: pageSize.value, currentPage: currentPage.value})
    totalDocuments.value = res.data.totalCount
    documentList.value = res.data.results || []
    documentList.value.forEach(row => {
      if (shouldResumePolling(row)) {
        startPollingJob(row, row.currentIngestJobId, false)
      }
    })
  } finally {
    listLoading.value = false
  }
};

const formatStatus = (row) => {
  if (row.ingestJobStatus === 'PENDING') return '排队中'
  if (row.ingestJobStatus === 'RUNNING') return '索引中'
  if (row.ingestJobStatus === 'RETRY_WAITING') return '等待重试'
  if (row.ingestJobStatus === 'SUCCEEDED') return '索引完成'
  if (row.ingestJobStatus === 'FAILED') return row.status === 2 ? '上次索引失败' : '处理失败'

  const statusMap = {
    0: '待处理',
    1: '解析中',
    2: '索引完成', // 可用
    3: '处理失败',
  };
  return statusMap[row.status] || '未知';
};

const getStatusTagType = (row) => {
  if (row.ingestJobStatus === 'SUCCEEDED') return 'success'
  if (row.ingestJobStatus === 'FAILED') return row.status === 2 ? 'warning' : 'danger'
  if (isJobActive(row)) return 'warning'

  const typeMap = {
    1: '',        // 解析中（蓝色）
    2: 'success', // 索引完成（绿色）
    3: 'danger',  // 处理失败（红色）
  };
  return typeMap[row.status] || 'info';
};

const handleUploadSuccess = (response, file) => {
  // HTTP 200 但业务失败（code=0）也会走到 on-success，必须检查业务码
  if (response?.code !== 1) {
    ElMessage.error(`文件 ${file.name} 上传失败: ${response?.message || '未知错误'}`);
    return;
  }
  ElMessage.success(`文件 ${file.name} 上传成功`);

  // 重新加载列表，更新状态
  fetchDocumentList();
};

const handleUploadError = (err) => {
  ElMessage.error(`文件上传失败: ${err.message}`);
};

const MAX_UPLOAD_MB = 50;

const beforeUpload = (file) => {
  if (file.size > MAX_UPLOAD_MB * 1024 * 1024) {
    ElMessage.error(`文件大小不能超过 ${MAX_UPLOAD_MB}MB`);
    return false;
  }
  return true;
};

const handleDelete = async (row) => {
  // 实际项目中：调用后端 API 删除文档
  await deleteDocument(row.id)
  ElMessage.success('删除成功')
  fetchDocumentList()
  
};

const handleIngest = async (row) => {
  if (isJobActive(row)) {
    return
  }
  row.status = 1
  row.ingestJobStatus = 'PENDING'
  row.ingestPhase = 'SUBMITTED'
  row.ingestProgressCurrent = 0
  row.ingestProgressTotal = 0
  row.ingestErrorMessage = ''
  const res = await ingestDocument(row.id)
  if (res.code === 1){
    const job = res.data
    applyJobToRow(row, job)
    ElMessage.success(`文档: ${row.title} 索引任务已提交`)
    startPollingJob(row, job.id, true)
  }else {
    ElMessage.error(`文档: ${row.title} 索引任务提交失败`)
    row.ingestJobStatus = 'FAILED'
    row.status = 3
  }
}

const handleBatchIngest = async () => {
  const rows = [...selectedIngestibleRows.value]
  if (rows.length === 0) {
    ElMessage.warning('请先选择需要索引的文档')
    return
  }

  batchSubmitting.value = true
  try {
    const res = await ingestDocuments(rows.map(row => row.id))
    if (res.code !== 1 || !res.data) {
      ElMessage.error('批量索引任务提交失败')
      return
    }

    const rowMap = new Map(rows.map(row => [String(row.id), row]))
    for (const item of res.data.results || []) {
      const row = rowMap.get(String(item.documentId))
      if (!row || !item.success || !item.job) {
        continue
      }
      applyJobToRow(row, item.job)
      startPollingJob(row, item.job.id, true)
    }

    if (res.data.failedCount > 0) {
      ElMessage.warning(`已提交 ${res.data.submittedCount} 个文档，${res.data.failedCount} 个提交失败`)
    } else {
      ElMessage.success(`已提交 ${res.data.submittedCount} 个文档的索引任务`)
    }
    tableRef.value?.clearSelection()
  } finally {
    batchSubmitting.value = false
  }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailTitle = ref('')
const detailChunks = ref([])

const handleViewDetail = async (row) => {
  detailTitle.value = row.title
  detailChunks.value = []
  detailVisible.value = true
  detailLoading.value = true
  try {
    const res = await listEvalDocumentChunksAPI(row.id)
    detailChunks.value = res.data || []
  } finally {
    detailLoading.value = false
  }
}

const handlePageChange = (page) => {
  currentPage.value = page;
  fetchDocumentList();
};

const shouldResumePolling = (row) => {
  return normalizeJobId(row.currentIngestJobId) && ACTIVE_JOB_STATUSES.has(row.ingestJobStatus)
}

const isJobActive = (row) => {
  return ACTIVE_JOB_STATUSES.has(row.ingestJobStatus)
}

const isRowSelectable = (row) => {
  return !batchSubmitting.value && !isJobActive(row)
}

const handleSelectionChange = (rows) => {
  selectedRows.value = rows
}

const startPollingJob = (row, jobId, immediate) => {
  const normalizedJobId = normalizeJobId(jobId)
  if (!normalizedJobId) {
    return
  }
  if (pollingTimers.has(normalizedJobId)) {
    stopPollingJob(normalizedJobId)
  }

  const poll = async () => {
    try {
      const res = await getIngestJob(normalizedJobId)
      if (res.code !== 1 || !res.data) {
        stopPollingJob(normalizedJobId)
        return
      }

      applyJobToRow(row, res.data)
      if (res.data.status === 'SUCCEEDED') {
        stopPollingJob(normalizedJobId)
        ElMessage.success(`文档: ${row.title} 已索引完成`)
        fetchDocumentList()
      } else if (res.data.status === 'FAILED') {
        stopPollingJob(normalizedJobId)
        row.status = row.readyIngestVersion ? 2 : 3
        ElMessage.error(`文档: ${row.title} 索引失败`)
        fetchDocumentList()
      }
    } catch {
      stopPollingJob(normalizedJobId)
    }
  }

  if (immediate) {
    poll()
  }
  pollingTimers.set(normalizedJobId, window.setInterval(poll, 2000))
}

const stopPollingJob = (jobId) => {
  const timer = pollingTimers.get(jobId)
  if (timer) {
    window.clearInterval(timer)
    pollingTimers.delete(jobId)
  }
}

const clearAllPolling = () => {
  pollingTimers.forEach(timer => window.clearInterval(timer))
  pollingTimers.clear()
}

const applyJobToRow = (row, job) => {
  row.currentIngestJobId = normalizeJobId(job.id)
  row.ingestJobStatus = job.status
  row.ingestPhase = job.phase
  row.ingestProgressCurrent = job.progressCurrent || 0
  row.ingestProgressTotal = job.progressTotal || 0
  row.ingestErrorMessage = job.errorMessage || ''
  if (ACTIVE_JOB_STATUSES.has(job.status)) {
    row.status = 1
  } else if (job.status === 'SUCCEEDED') {
    row.status = 2
  } else if (job.status === 'FAILED' && !row.readyIngestVersion) {
    row.status = 3
  }
}

const normalizeJobId = (jobId) => {
  if (jobId === null || jobId === undefined || jobId === '') {
    return ''
  }
  return String(jobId)
}

const getProgressPercent = (row) => {
  if (!row.ingestProgressTotal) {
    return null
  }
  return Math.min(100, Math.round((row.ingestProgressCurrent / row.ingestProgressTotal) * 100))
}

const formatProgress = (row) => {
  const phase = formatPhase(row.ingestPhase)
  if (!row.ingestProgressTotal) {
    return phase
  }
  return `${phase} ${row.ingestProgressCurrent}/${row.ingestProgressTotal}`
}

const formatPhase = (phase) => {
  const phaseMap = {
    SUBMITTED: '已提交',
    PARSING: '解析',
    PREPROCESSING: '预处理',
    EMBEDDING: '向量化',
    VECTOR_INDEXING: '写入向量库',
    BM25_INDEXING: '写入全文索引',
    PUBLISHING: '发布',
    CLEANUP: '清理旧版本',
    SUCCEEDED: '完成',
    FAILED: '失败'
  }
  return phaseMap[phase] || '处理中'
}
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  font-weight: bold;
}

.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.pagination-area {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

.status-cell {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-height: 32px;
  justify-content: center;
}

.ingest-progress {
  width: 150px;
}

.status-detail,
.status-error {
  max-width: 170px;
  font-size: 12px;
  line-height: 1.4;
  color: #606266;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status-error {
  color: #c45656;
}

.chunk-preview {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.5;
}
</style>
