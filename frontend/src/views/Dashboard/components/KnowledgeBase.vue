<template>
  <div class="knowledge-page">
    <el-card shadow="never" class="catalog-card">
      <template #header>
        <div class="section-header">
          <div>
            <strong>知识库目录</strong>
            <span class="section-tip">路由器会根据名称和描述自动选择相关知识库</span>
          </div>
          <el-button type="primary" :icon="Plus" @click="openKnowledgeBaseDialog()">新建知识库</el-button>
        </div>
      </template>

      <el-empty
        v-if="!catalogLoading && knowledgeBases.length === 0"
        description="暂无知识库，请先创建一个知识库"
      />
      <div v-else class="catalog-grid" v-loading="catalogLoading">
        <article
          v-for="item in knowledgeBases"
          :key="item.id"
          class="knowledge-card"
          :class="{ selected: String(item.id) === selectedKnowledgeBaseId }"
          @click="selectKnowledgeBase(item)"
        >
          <div class="knowledge-card__header">
            <div class="knowledge-title">
              <span>{{ item.name }}</span>
              <el-tag :type="item.status === 1 ? 'success' : 'info'" size="small">
                {{ item.status === 1 ? '启用' : '停用' }}
              </el-tag>
            </div>
            <el-switch
              :model-value="item.status"
              :active-value="1"
              :inactive-value="0"
              @click.stop
              @change="status => handleStatusChange(item, status)"
            />
          </div>
          <p class="knowledge-description">{{ item.description }}</p>
          <div class="knowledge-stats">
            <span>文档 {{ item.documentCount || 0 }}</span>
            <span>已就绪 {{ item.readyDocumentCount || 0 }}</span>
          </div>
          <div class="knowledge-actions">
            <el-button link type="primary" :icon="Edit" @click.stop="openKnowledgeBaseDialog(item)">编辑</el-button>
            <el-popconfirm
              :title="`确定删除知识库“${item.name}”吗？仅空知识库可删除。`"
              @confirm="handleKnowledgeBaseDelete(item)"
            >
              <template #reference>
                <el-button link type="danger" :icon="Delete" @click.stop>删除</el-button>
              </template>
            </el-popconfirm>
          </div>
        </article>
      </div>
    </el-card>

    <el-card v-if="selectedKnowledgeBase" shadow="never" class="document-card">
      <template #header>
        <div class="section-header">
          <div>
            <strong>{{ selectedKnowledgeBase.name }} · 文档</strong>
            <el-tag v-if="selectedKnowledgeBase.status !== 1" type="info" size="small" class="disabled-tag">
              已停用，只允许查看和删除
            </el-tag>
          </div>
          <div class="header-actions">
            <el-button
              type="success"
              :loading="batchSubmitting"
              :disabled="selectedKnowledgeBase.status !== 1 || selectedIngestibleRows.length === 0"
              @click="handleBatchIngest"
            >
              批量开始索引<span v-if="selectedIngestibleRows.length">（{{ selectedIngestibleRows.length }}）</span>
            </el-button>
            <el-upload
              action="/api/document/upload"
              :data="{ knowledgeBaseId: selectedKnowledgeBase.id }"
              :disabled="selectedKnowledgeBase.status !== 1"
              :before-upload="beforeUpload"
              :on-success="handleUploadSuccess"
              :on-error="handleUploadError"
              :show-file-list="false"
              :headers="{ Authorization: userStore.userInfo?.token }"
              accept=".pdf,.doc,.docx,.txt"
            >
              <el-button
                type="primary"
                :icon="Upload"
                :disabled="selectedKnowledgeBase.status !== 1"
              >
                上传新文档
              </el-button>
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
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="50" :selectable="isRowSelectable" />
        <el-table-column prop="title" label="文档名称" min-width="260" />
        <el-table-column prop="status" label="处理状态" width="210">
          <template #default="{ row }">
            <div class="status-cell">
              <el-tag :type="getStatusTagType(row)">{{ formatStatus(row) }}</el-tag>
              <el-progress
                v-if="isJobActive(row) && getProgressPercent(row) !== null"
                :percentage="getProgressPercent(row)"
                :stroke-width="6"
                :show-text="false"
                class="ingest-progress"
              />
              <span v-if="isJobActive(row)" class="status-detail">{{ formatProgress(row) }}</span>
              <el-tooltip v-else-if="row.ingestErrorMessage" :content="row.ingestErrorMessage" placement="top">
                <span class="status-error">{{ row.ingestErrorMessage }}</span>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间" width="180" />
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" @click="handleViewDetail(row)">详情</el-button>
            <el-button
              size="small"
              type="success"
              :loading="isJobActive(row)"
              :disabled="selectedKnowledgeBase.status !== 1 || batchSubmitting || isJobActive(row)"
              @click="handleIngest(row)"
            >
              {{ isJobActive(row) ? '索引中' : '开始索引' }}
            </el-button>
            <el-popconfirm title="确定删除该文档吗？" @confirm="handleDelete(row)">
              <template #reference>
                <el-button size="small" type="danger" :disabled="batchSubmitting || isJobActive(row)">
                  删除
                </el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="当前知识库暂无文档" :image-size="72" />
        </template>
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
    </el-card>

    <el-dialog v-model="knowledgeDialogVisible" :title="editingKnowledgeBaseId ? '编辑知识库' : '新建知识库'" width="520px">
      <el-form ref="knowledgeFormRef" :model="knowledgeForm" :rules="knowledgeRules" label-width="90px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="knowledgeForm.name" maxlength="128" show-word-limit />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input
            v-model="knowledgeForm.description"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="说明该知识库覆盖的业务范围，供智能路由使用"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="knowledgeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="knowledgeSaving" @click="saveKnowledgeBase">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailVisible" :title="`文档切片预览：${detailTitle}`" width="min(92vw, 860px)">
      <el-table :data="detailChunks" v-loading="detailLoading" stripe max-height="60vh">
        <el-table-column prop="chunkId" label="Chunk ID" width="200" show-overflow-tooltip />
        <el-table-column prop="textPreview" label="内容预览" min-width="400">
          <template #default="{ row }"><div class="chunk-preview">{{ row.textPreview }}</div></template>
        </el-table-column>
        <template #empty><el-empty description="暂无切片：文档尚未完成索引或索引失败" :image-size="70" /></template>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { Delete, Edit, Plus, Upload } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/userStore'
import {
  getDocuments,
  ingestDocument,
  ingestDocuments,
  getIngestJob,
  deleteDocument
} from '@/apis/document'
import {
  createKnowledgeBase,
  deleteKnowledgeBase,
  getKnowledgeBases,
  updateKnowledgeBase,
  updateKnowledgeBaseStatus
} from '@/apis/knowledgeBase'
import { listEvalDocumentChunksAPI } from '@/apis/ragEvaluation'

const userStore = useUserStore()
const knowledgeBases = ref([])
const selectedKnowledgeBaseId = ref('')
const catalogLoading = ref(false)
const knowledgeDialogVisible = ref(false)
const knowledgeSaving = ref(false)
const editingKnowledgeBaseId = ref('')
const knowledgeFormRef = ref()
const knowledgeForm = reactive({ name: '', description: '' })
const knowledgeRules = {
  name: [{ required: true, message: '请输入知识库名称', trigger: 'blur' }],
  description: [{ required: true, message: '请输入知识库描述', trigger: 'blur' }]
}

const selectedKnowledgeBase = computed(() =>
  knowledgeBases.value.find(item => String(item.id) === selectedKnowledgeBaseId.value)
)

const documentList = ref([])
const totalDocuments = ref(0)
const pageSize = ref(10)
const currentPage = ref(1)
const tableRef = ref()
const selectedRows = ref([])
const batchSubmitting = ref(false)
const listLoading = ref(false)
const pollingTimers = new Map()
const ACTIVE_JOB_STATUSES = new Set(['PENDING', 'RUNNING', 'RETRY_WAITING'])
const selectedIngestibleRows = computed(() =>
  selectedRows.value.filter(row => !isJobActive(row))
)

onMounted(loadKnowledgeBases)
onUnmounted(clearAllPolling)

const loadKnowledgeBases = async (preferredId = selectedKnowledgeBaseId.value) => {
  catalogLoading.value = true
  try {
    const res = await getKnowledgeBases()
    knowledgeBases.value = res.data || []
    const preferred = knowledgeBases.value.find(item => String(item.id) === String(preferredId))
    const next = preferred || knowledgeBases.value[0]
    if (next) {
      await selectKnowledgeBase(next)
    } else {
      clearAllPolling()
      selectedKnowledgeBaseId.value = ''
      documentList.value = []
      totalDocuments.value = 0
    }
  } finally {
    catalogLoading.value = false
  }
}

const selectKnowledgeBase = async item => {
  const nextId = String(item.id)
  if (selectedKnowledgeBaseId.value !== nextId) {
    clearAllPolling()
    selectedRows.value = []
    tableRef.value?.clearSelection()
    currentPage.value = 1
  }
  selectedKnowledgeBaseId.value = nextId
  await fetchDocumentList()
}

const openKnowledgeBaseDialog = item => {
  editingKnowledgeBaseId.value = item ? String(item.id) : ''
  knowledgeForm.name = item?.name || ''
  knowledgeForm.description = item?.description || ''
  knowledgeDialogVisible.value = true
}

const saveKnowledgeBase = async () => {
  await knowledgeFormRef.value?.validate()
  knowledgeSaving.value = true
  try {
    const payload = { name: knowledgeForm.name.trim(), description: knowledgeForm.description.trim() }
    let res
    if (editingKnowledgeBaseId.value) {
      res = await updateKnowledgeBase(editingKnowledgeBaseId.value, payload)
    } else {
      res = await createKnowledgeBase(payload)
    }
    knowledgeDialogVisible.value = false
    ElMessage.success(editingKnowledgeBaseId.value ? '知识库已更新' : '知识库已创建')
    await loadKnowledgeBases(res.data?.id || editingKnowledgeBaseId.value)
  } finally {
    knowledgeSaving.value = false
  }
}

const handleStatusChange = async (item, status) => {
  const previous = item.status
  item.status = status
  try {
    await updateKnowledgeBaseStatus(item.id, status)
    ElMessage.success(status === 1 ? '知识库已启用' : '知识库已停用')
    await loadKnowledgeBases(item.id)
  } catch {
    item.status = previous
  }
}

const handleKnowledgeBaseDelete = async item => {
  await deleteKnowledgeBase(item.id)
  ElMessage.success('知识库已删除')
  await loadKnowledgeBases()
}

const fetchDocumentList = async () => {
  if (!selectedKnowledgeBaseId.value) return
  listLoading.value = true
  try {
    const res = await getDocuments({
      knowledgeBaseId: selectedKnowledgeBaseId.value,
      pageSize: pageSize.value,
      currentPage: currentPage.value
    })
    totalDocuments.value = res.data.totalCount
    documentList.value = res.data.results || []
    documentList.value.forEach(row => {
      if (shouldResumePolling(row)) startPollingJob(row, row.currentIngestJobId, false)
    })
  } finally {
    listLoading.value = false
  }
}

const formatStatus = row => {
  if (row.ingestJobStatus === 'PENDING') return '排队中'
  if (row.ingestJobStatus === 'RUNNING') return '索引中'
  if (row.ingestJobStatus === 'RETRY_WAITING') return '等待重试'
  if (row.ingestJobStatus === 'SUCCEEDED') return '索引完成'
  if (row.ingestJobStatus === 'FAILED') return row.status === 2 ? '上次索引失败' : '处理失败'
  return ({ 0: '待处理', 1: '解析中', 2: '索引完成', 3: '处理失败' })[row.status] || '未知'
}

const getStatusTagType = row => {
  if (row.ingestJobStatus === 'SUCCEEDED') return 'success'
  if (row.ingestJobStatus === 'FAILED') return row.status === 2 ? 'warning' : 'danger'
  if (isJobActive(row)) return 'warning'
  return ({ 1: '', 2: 'success', 3: 'danger' })[row.status] || 'info'
}

const handleUploadSuccess = (response, file) => {
  if (response?.code !== 1) {
    ElMessage.error(`文件 ${file.name} 上传失败: ${response?.message || '未知错误'}`)
    return
  }
  ElMessage.success(`文件 ${file.name} 上传成功`)
  fetchDocumentList()
  loadKnowledgeBases(selectedKnowledgeBaseId.value)
}

const handleUploadError = err => ElMessage.error(`文件上传失败: ${err.message}`)
const beforeUpload = file => {
  if (file.size > 50 * 1024 * 1024) {
    ElMessage.error('文件大小不能超过 50MB')
    return false
  }
  return true
}

const handleDelete = async row => {
  await deleteDocument(row.id)
  ElMessage.success('删除成功')
  await fetchDocumentList()
  await loadKnowledgeBases(selectedKnowledgeBaseId.value)
}

const handleIngest = async row => {
  if (isJobActive(row)) return
  row.status = 1
  row.ingestJobStatus = 'PENDING'
  row.ingestPhase = 'SUBMITTED'
  row.ingestProgressCurrent = 0
  row.ingestProgressTotal = 0
  row.ingestErrorMessage = ''
  const res = await ingestDocument(row.id)
  if (res.code === 1) {
    applyJobToRow(row, res.data)
    ElMessage.success(`文档: ${row.title} 索引任务已提交`)
    startPollingJob(row, res.data.id, true)
  }
}

const handleBatchIngest = async () => {
  const rows = [...selectedIngestibleRows.value]
  if (!rows.length) return
  batchSubmitting.value = true
  try {
    const res = await ingestDocuments(rows.map(row => row.id))
    const rowMap = new Map(rows.map(row => [String(row.id), row]))
    for (const item of res.data?.results || []) {
      const row = rowMap.get(String(item.documentId))
      if (!row || !item.success || !item.job) continue
      applyJobToRow(row, item.job)
      startPollingJob(row, item.job.id, true)
    }
    if (res.data?.failedCount > 0) {
      ElMessage.warning(`已提交 ${res.data.submittedCount} 个文档，${res.data.failedCount} 个提交失败`)
    } else {
      ElMessage.success(`已提交 ${res.data?.submittedCount || 0} 个文档的索引任务`)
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
const handleViewDetail = async row => {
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

const handlePageChange = page => {
  currentPage.value = page
  fetchDocumentList()
}
const shouldResumePolling = row => normalizeJobId(row.currentIngestJobId) && ACTIVE_JOB_STATUSES.has(row.ingestJobStatus)
const isJobActive = row => ACTIVE_JOB_STATUSES.has(row.ingestJobStatus)
const isRowSelectable = row => selectedKnowledgeBase.value?.status === 1 && !batchSubmitting.value && !isJobActive(row)
const handleSelectionChange = rows => { selectedRows.value = rows }

const startPollingJob = (row, jobId, immediate) => {
  const normalizedJobId = normalizeJobId(jobId)
  if (!normalizedJobId) return
  stopPollingJob(normalizedJobId)
  const poll = async () => {
    try {
      const res = await getIngestJob(normalizedJobId)
      if (res.code !== 1 || !res.data) return stopPollingJob(normalizedJobId)
      applyJobToRow(row, res.data)
      if (res.data.status === 'SUCCEEDED' || res.data.status === 'FAILED') {
        stopPollingJob(normalizedJobId)
        await fetchDocumentList()
        await loadKnowledgeBases(selectedKnowledgeBaseId.value)
      }
    } catch {
      stopPollingJob(normalizedJobId)
    }
  }
  if (immediate) poll()
  pollingTimers.set(normalizedJobId, window.setInterval(poll, 2000))
}
const stopPollingJob = jobId => {
  const timer = pollingTimers.get(jobId)
  if (timer) window.clearInterval(timer)
  pollingTimers.delete(jobId)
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
  if (ACTIVE_JOB_STATUSES.has(job.status)) row.status = 1
  else if (job.status === 'SUCCEEDED') row.status = 2
  else if (job.status === 'FAILED' && !row.readyIngestVersion) row.status = 3
}
const normalizeJobId = jobId => jobId === null || jobId === undefined || jobId === '' ? '' : String(jobId)
const getProgressPercent = row => row.ingestProgressTotal
  ? Math.min(100, Math.round((row.ingestProgressCurrent / row.ingestProgressTotal) * 100))
  : null
const formatProgress = row => row.ingestProgressTotal
  ? `${formatPhase(row.ingestPhase)} ${row.ingestProgressCurrent}/${row.ingestProgressTotal}`
  : formatPhase(row.ingestPhase)
const formatPhase = phase => ({
  SUBMITTED: '已提交', PARSING: '解析', PREPROCESSING: '预处理', EMBEDDING: '向量化',
  VECTOR_INDEXING: '写入向量库', BM25_INDEXING: '写入全文索引', PUBLISHING: '发布',
  CLEANUP: '清理旧版本', SUCCEEDED: '完成', FAILED: '失败'
})[phase] || '处理中'
</script>

<style scoped>
.knowledge-page { display: flex; flex-direction: column; gap: 18px; }
.section-header, .header-actions, .knowledge-card__header, .knowledge-title, .knowledge-stats, .knowledge-actions {
  display: flex; align-items: center;
}
.section-header { justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.section-tip { margin-left: 12px; color: #909399; font-size: 13px; font-weight: normal; }
.header-actions { gap: 12px; flex-wrap: wrap; }
.catalog-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 14px; min-height: 80px; }
.knowledge-card { border: 1px solid #e4e7ed; border-radius: 8px; padding: 16px; cursor: pointer; transition: .18s ease; background: #fff; }
.knowledge-card:hover { border-color: #a7d8cf; box-shadow: 0 5px 16px rgb(18 47 43 / 8%); }
.knowledge-card.selected { border-color: #20a98b; background: #f1fbf8; box-shadow: 0 0 0 1px #20a98b inset; }
.knowledge-card__header { justify-content: space-between; gap: 12px; }
.knowledge-title { gap: 8px; font-weight: 600; min-width: 0; }
.knowledge-title > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.knowledge-description { height: 42px; margin: 14px 0; color: #606266; font-size: 13px; line-height: 1.6; overflow: hidden; }
.knowledge-stats { gap: 18px; color: #909399; font-size: 12px; }
.knowledge-actions { justify-content: flex-end; margin-top: 10px; }
.disabled-tag { margin-left: 10px; }
.pagination-area { margin-top: 20px; display: flex; justify-content: flex-end; }
.status-cell { display: flex; flex-direction: column; gap: 6px; min-height: 32px; justify-content: center; }
.ingest-progress { width: 150px; }
.status-detail, .status-error { max-width: 180px; font-size: 12px; color: #606266; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.status-error { color: #c45656; }
.chunk-preview { white-space: pre-wrap; word-break: break-word; font-size: 13px; line-height: 1.5; }
@media (max-width: 720px) {
  .section-tip { display: block; margin: 5px 0 0; }
  .catalog-grid { grid-template-columns: 1fr; }
}
</style>
