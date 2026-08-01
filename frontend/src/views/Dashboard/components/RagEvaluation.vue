<template>
  <div class="rag-eval-page">
    <el-tabs v-model="activeTab" class="eval-tabs">
      <el-tab-pane label="数据集" name="datasets">
        <div class="toolbar">
          <el-button type="primary" :icon="Plus" @click="openDatasetDialog()">新建数据集</el-button>
        </div>

        <el-table :data="datasets" stripe>
          <el-table-column prop="name" label="名称" min-width="180" />
          <el-table-column prop="version" label="版本" width="90" />
          <el-table-column prop="caseCount" label="样例数" width="100" />
          <el-table-column prop="enabledCaseCount" label="启用样例" width="100" />
          <el-table-column prop="status" label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="updateTime" label="更新时间" min-width="180" />
          <el-table-column label="操作" width="280">
            <template #default="{ row }">
              <el-button link type="primary" @click="selectDataset(row)">样例</el-button>
              <el-button link type="primary" @click="openDatasetDialog(row)">编辑</el-button>
              <el-button link type="success" @click="openRunDialog(row)">运行评测</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pagination-area">
          <el-pagination layout="total, prev, pager, next" :total="datasetTotal" :page-size="pageSize"
            :current-page="datasetPage" @current-change="page => loadDatasets(page)" />
        </div>

        <div v-if="selectedDataset" class="section-band">
          <div class="section-title">
            <span>{{ selectedDataset.name }} 的样例</span>
            <el-button type="primary" :icon="Plus" @click="openCaseDialog()">新增样例</el-button>
          </div>
          <el-table :data="cases" stripe>
            <el-table-column prop="question" label="问题" min-width="260" show-overflow-tooltip />
            <el-table-column prop="expectedRoute" label="期望路由" width="150" />
            <el-table-column label="期望知识库" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ parseJsonArray(row.expectedKnowledgeBaseIds).join(', ') || '-' }}</template>
            </el-table-column>
            <el-table-column prop="category" label="分类" width="120" />
            <el-table-column prop="difficulty" label="难度" width="100" />
            <el-table-column prop="reviewStatus" label="复核状态" width="130" />
            <el-table-column prop="enabled" label="启用" width="90">
              <template #default="{ row }">
                <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '是' : '否' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="180">
              <template #default="{ row }">
                <el-button link type="primary" @click="openCaseDialog(row)">编辑</el-button>
                <el-button link type="warning" @click="disableCase(row)">禁用</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="pagination-area">
            <el-pagination layout="total, prev, pager, next" :total="caseTotal" :page-size="pageSize"
              :current-page="casePage" @current-change="page => loadCases(page)" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="运行" name="runs">
        <el-table :data="runs" stripe>
          <el-table-column prop="id" label="ID" width="90" />
          <el-table-column prop="name" label="名称" min-width="180" show-overflow-tooltip />
          <el-table-column prop="datasetId" label="数据集" width="100" />
          <el-table-column prop="modelId" label="模型" width="150" />
          <el-table-column prop="status" label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="runStatusType(row.status)">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="aggregateMetrics" label="聚合指标" min-width="260" show-overflow-tooltip />
          <el-table-column prop="createTime" label="创建时间" min-width="180" />
          <el-table-column label="操作" width="140">
            <template #default="{ row }">
              <el-button link type="primary" @click="openResults(row)">结果</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination-area">
          <el-pagination layout="total, prev, pager, next" :total="runTotal" :page-size="pageSize"
            :current-page="runPage" @current-change="page => loadRuns(page)" />
        </div>
      </el-tab-pane>

      <el-tab-pane label="对比" name="compare">
        <div class="compare-bar">
          <el-input-number v-model="baselineRunId" :min="1" placeholder="Baseline" />
          <el-input-number v-model="candidateRunId" :min="1" placeholder="Candidate" />
          <el-button type="primary" :icon="DataAnalysis" @click="compareRuns">对比</el-button>
        </div>
        <el-descriptions v-if="comparison" :column="2" border>
          <el-descriptions-item label="Baseline">{{ comparison.baseline?.name }} #{{ comparison.baseline?.id }}</el-descriptions-item>
          <el-descriptions-item label="Candidate">{{ comparison.candidate?.name }} #{{ comparison.candidate?.id }}</el-descriptions-item>
          <el-descriptions-item label="指标快照" :span="2">{{ comparison.metricDeltas }}</el-descriptions-item>
          <el-descriptions-item label="退化样例">{{ comparison.regressedCaseIds?.join(', ') || '无' }}</el-descriptions-item>
          <el-descriptions-item label="改善样例">{{ comparison.improvedCaseIds?.join(', ') || '无' }}</el-descriptions-item>
          <el-descriptions-item label="路由变化" :span="2">{{ comparison.routeChangedCaseIds?.join(', ') || '无' }}</el-descriptions-item>
        </el-descriptions>
      </el-tab-pane>

      <el-tab-pane label="Trace" name="traces">
        <el-table :data="traces" stripe>
          <el-table-column prop="id" label="ID" width="90" />
          <el-table-column prop="traceType" label="类型" width="110" />
          <el-table-column prop="routeDecision" label="路由" width="130" />
          <el-table-column prop="question" label="问题" min-width="280" show-overflow-tooltip />
          <el-table-column prop="feedback" label="反馈" width="120" />
          <el-table-column prop="latencyMs" label="耗时(ms)" width="110" />
          <el-table-column prop="tokenUsage" label="Token" width="100" />
          <el-table-column prop="createTime" label="时间" min-width="180" />
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <el-button link type="primary" @click="viewTrace(row)">详情</el-button>
              <el-button link type="success" @click="openPromoteDialog(row)">转样例</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="pagination-area">
          <el-pagination layout="total, prev, pager, next" :total="traceTotal" :page-size="pageSize"
            :current-page="tracePage" @current-change="page => loadTraces(page)" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="datasetDialogVisible" title="评估数据集" width="520px">
      <el-form :model="datasetForm" label-width="90px">
        <el-form-item label="名称"><el-input v-model="datasetForm.name" /></el-form-item>
        <el-form-item label="描述"><el-input v-model="datasetForm.description" type="textarea" /></el-form-item>
        <el-form-item label="版本"><el-input-number v-model="datasetForm.version" :min="1" /></el-form-item>
        <el-form-item label="状态">
          <el-select v-model="datasetForm.status">
            <el-option label="ACTIVE" value="ACTIVE" />
            <el-option label="ARCHIVED" value="ARCHIVED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="datasetDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveDataset">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="caseDialogVisible" title="评估样例" width="min(92vw, 760px)">
      <el-form :model="caseForm" label-width="110px">
        <el-form-item label="问题"><el-input v-model="caseForm.question" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="期望答案"><el-input v-model="caseForm.expectedAnswer" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="期望路由">
          <el-select v-model="caseForm.expectedRoute" @change="onExpectedRouteChange">
            <el-option v-for="route in routes" :key="route" :label="route" :value="route" />
          </el-select>
        </el-form-item>
        <el-form-item label="期望知识库">
          <el-select
            v-model="caseKnowledgeBaseIds"
            multiple
            filterable
            :disabled="caseForm.expectedRoute !== 'LOCAL_KB'"
            placeholder="选择路由应命中的知识库"
            style="width: 100%"
          >
            <el-option
              v-for="knowledgeBase in knowledgeBases"
              :key="knowledgeBase.id"
              :label="`#${knowledgeBase.id} ${knowledgeBase.name}`"
              :value="knowledgeBase.id"
              :disabled="knowledgeBase.status !== 1"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="期望文档">
          <el-select
            v-model="caseDocIds"
            multiple
            filterable
            placeholder="选择知识库文档"
            style="width: 100%"
            @change="onCaseDocsChange"
          >
            <el-option
              v-for="doc in evalDocuments"
              :key="doc.id"
              :label="`[${doc.knowledgeBaseName || '未知知识库'}] #${doc.id} ${doc.title}`"
              :value="String(doc.id)"
              :disabled="!doc.ready"
            >
              <span>[{{ doc.knowledgeBaseName || '未知知识库' }}] #{{ doc.id }} {{ doc.title }}</span>
              <el-tag v-if="!doc.ready" size="small" type="info" style="margin-left: 8px">未入库</el-tag>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="期望Chunk">
          <el-select
            v-model="caseChunkIds"
            multiple
            filterable
            :loading="chunkLoading"
            :placeholder="caseDocIds.length ? '选择期望命中的Chunk' : '请先选择期望文档'"
            :disabled="!caseDocIds.length"
            style="width: 100%"
          >
            <el-option-group v-for="group in chunkOptionGroups" :key="group.docId" :label="group.label">
              <el-option
                v-for="chunk in group.chunks"
                :key="chunk.chunkId"
                :label="chunk.chunkId"
                :value="chunk.chunkId"
              >
                <span class="chunk-option">{{ chunk.chunkId }}｜{{ chunk.textPreview }}</span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="分类"><el-input v-model="caseForm.category" /></el-form-item>
        <el-form-item label="难度"><el-input v-model="caseForm.difficulty" /></el-form-item>
        <el-form-item label="标签"><el-input v-model="caseForm.tags" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="caseForm.enabled" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="caseDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveCase">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="runDialogVisible" title="创建评估运行" width="560px">
      <el-form :model="runForm" label-width="120px">
        <el-form-item label="运行名称"><el-input v-model="runForm.name" /></el-form-item>
        <el-form-item label="模型ID"><el-input v-model="runForm.modelId" placeholder="default" /></el-form-item>
        <el-form-item label="检索配置"><el-input v-model="runForm.retrievalConfigSnapshot" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="评估器配置"><el-input v-model="runForm.evaluatorConfigSnapshot" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="Baseline"><el-input-number v-model="runForm.baselineRunId" :min="1" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="runDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="createRun">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="resultsVisible" title="评估结果" width="min(96vw, 1180px)">
      <el-table :data="results" stripe>
        <el-table-column type="expand">
          <template #default="{ row }">
            <el-descriptions :column="1" border class="result-detail">
              <el-descriptions-item label="问题">{{ row.evalCase?.question || '-' }}</el-descriptions-item>
              <el-descriptions-item label="期望答案">{{ row.evalCase?.expectedAnswer || '-' }}</el-descriptions-item>
              <el-descriptions-item label="期望知识库">{{ row.evalCase?.expectedKnowledgeBaseIds || '[]' }}</el-descriptions-item>
              <el-descriptions-item label="实际知识库">{{ row.selectedKnowledgeBaseIds || '[]' }}</el-descriptions-item>
              <el-descriptions-item label="基准缺失">{{ groundTruthMissing(row) || '-' }}</el-descriptions-item>
              <el-descriptions-item label="Judge错误">{{ ragasError(row) || '-' }}</el-descriptions-item>
              <el-descriptions-item label="原始指标">{{ row.metrics }}</el-descriptions-item>
            </el-descriptions>
          </template>
        </el-table-column>
        <el-table-column prop="caseId" label="样例" width="90" />
        <el-table-column prop="passFlag" label="通过" width="90">
          <template #default="{ row }">
            <el-tag :type="row.passFlag ? 'success' : 'danger'">{{ row.passFlag ? '是' : '否' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="routeDecision" label="路由" width="130" />
        <el-table-column prop="answer" label="实际答案" min-width="260" show-overflow-tooltip />
        <el-table-column label="Faithfulness" width="120">
          <template #default="{ row }">{{ formatMetric(row, 'faithfulness') }}</template>
        </el-table-column>
        <el-table-column label="正确性" width="110">
          <template #default="{ row }">{{ formatMetric(row, 'answer_correctness') }}</template>
        </el-table-column>
        <el-table-column label="RAGAS召回" width="120">
          <template #default="{ row }">{{ formatMetric(row, 'ragas_context_recall') }}</template>
        </el-table-column>
        <el-table-column label="Judge" width="100">
          <template #default="{ row }">
            <el-tag :type="judgeStatus(row).type">
              {{ judgeStatus(row).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="metrics" label="指标JSON" min-width="220" show-overflow-tooltip />
        <el-table-column prop="traceId" label="Trace" width="100" />
      </el-table>
    </el-dialog>

    <el-dialog v-model="traceDialogVisible" title="Trace详情" width="min(92vw, 900px)">
      <el-descriptions v-if="currentTrace" :column="1" border>
        <el-descriptions-item label="问题">{{ currentTrace.question }}</el-descriptions-item>
        <el-descriptions-item label="回答预览">{{ currentTrace.answerPreview }}</el-descriptions-item>
        <el-descriptions-item label="路由结果">{{ currentTrace.routeDecision }}</el-descriptions-item>
        <el-descriptions-item label="选中知识库">{{ currentTrace.selectedKnowledgeBaseIds || '[]' }}</el-descriptions-item>
        <el-descriptions-item label="Vector命中">{{ currentTrace.vectorHits }}</el-descriptions-item>
        <el-descriptions-item label="BM25命中">{{ currentTrace.bm25Hits }}</el-descriptions-item>
        <el-descriptions-item label="融合结果">{{ currentTrace.fusedHits }}</el-descriptions-item>
        <el-descriptions-item label="最终Chunk">{{ currentTrace.finalChunkIds }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>

    <el-dialog v-model="promoteDialogVisible" title="Trace转评估样例" width="560px">
      <el-form :model="promoteForm" label-width="110px">
        <el-form-item label="数据集ID"><el-input-number v-model="promoteForm.datasetId" :min="1" /></el-form-item>
        <el-form-item label="期望路由">
          <el-select v-model="promoteForm.expectedRoute">
            <el-option v-for="route in routes" :key="route" :label="route" :value="route" />
          </el-select>
        </el-form-item>
        <el-form-item label="期望答案"><el-input v-model="promoteForm.expectedAnswer" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="分类"><el-input v-model="promoteForm.category" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="promoteDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="promoteTrace">创建草稿</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { DataAnalysis, Plus } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getKnowledgeBases } from '@/apis/knowledgeBase'
import {
  pageEvalDatasetsAPI,
  createEvalDatasetAPI,
  updateEvalDatasetAPI,
  pageEvalCasesAPI,
  saveEvalCaseAPI,
  disableEvalCaseAPI,
  createEvalRunAPI,
  pageEvalRunsAPI,
  pageEvalResultsAPI,
  compareEvalRunsAPI,
  pageRagTracesAPI,
  getRagTraceAPI,
  promoteTraceAPI,
  listEvalDocumentsAPI,
  listEvalDocumentChunksAPI
} from '@/apis/ragEvaluation'

const activeTab = ref('datasets')
const pageSize = 10
const routes = ['LOCAL_KB', 'TICKET_ESCALATION', 'NO_ANSWER']

const datasets = ref([])
const datasetTotal = ref(0)
const datasetPage = ref(1)
const caseTotal = ref(0)
const casePage = ref(1)
const runPage = ref(1)
const tracePage = ref(1)
const selectedDataset = ref(null)
const cases = ref([])
const runs = ref([])
const runTotal = ref(0)
const results = ref([])
const traces = ref([])
const traceTotal = ref(0)
const comparison = ref(null)
const baselineRunId = ref()
const candidateRunId = ref()

const datasetDialogVisible = ref(false)
const caseDialogVisible = ref(false)
const runDialogVisible = ref(false)
const resultsVisible = ref(false)
const traceDialogVisible = ref(false)
const promoteDialogVisible = ref(false)
const currentTrace = ref(null)

const datasetForm = ref({})
const caseForm = ref({})
const runForm = ref({})
const promoteForm = ref({})

const evalDocuments = ref([])
const knowledgeBases = ref([])
const caseKnowledgeBaseIds = ref([])
const caseDocIds = ref([])
const caseChunkIds = ref([])
const chunkOptionGroups = ref([])
const chunkLoading = ref(false)
const chunkCache = new Map()

onMounted(() => {
  loadDatasets()
  loadRuns()
  loadTraces()
})

const loadDatasets = async (page = 1) => {
  datasetPage.value = page
  const res = await pageEvalDatasetsAPI({ pageSize, currentPage: page })
  datasets.value = res.data.results
  datasetTotal.value = res.data.totalCount
}

const loadCases = async (page = 1) => {
  if (!selectedDataset.value) return
  const requestedPage = Math.max(1, page)
  const res = await pageEvalCasesAPI({
    pageSize,
    currentPage: requestedPage,
    datasetId: selectedDataset.value.id
  })
  const total = res.data?.totalCount || 0
  const lastPage = Math.max(1, Math.ceil(total / pageSize))
  if (requestedPage > lastPage) {
    await loadCases(lastPage)
    return
  }
  casePage.value = requestedPage
  caseTotal.value = total
  cases.value = res.data?.results || []
}

const loadRuns = async (page = 1) => {
  runPage.value = page
  const res = await pageEvalRunsAPI({ pageSize, currentPage: page })
  runs.value = res.data.results
  runTotal.value = res.data.totalCount
}

const loadTraces = async (page = 1) => {
  tracePage.value = page
  const res = await pageRagTracesAPI({ pageSize, currentPage: page })
  traces.value = res.data.results
  traceTotal.value = res.data.totalCount
}

const selectDataset = async (row) => {
  selectedDataset.value = row
  await loadCases(1)
}

const openDatasetDialog = (row) => {
  datasetForm.value = row ? { ...row } : { version: 1, status: 'ACTIVE' }
  datasetDialogVisible.value = true
}

const saveDataset = async () => {
  if (datasetForm.value.id) {
    await updateEvalDatasetAPI(datasetForm.value)
  } else {
    await createEvalDatasetAPI(datasetForm.value)
  }
  datasetDialogVisible.value = false
  ElMessage.success('保存成功')
  loadDatasets()
}

const parseJsonArray = (value) => {
  if (Array.isArray(value)) return value.map(String)
  if (!value) return []
  try {
    const parsed = JSON.parse(value)
    return Array.isArray(parsed) ? parsed.map(String) : []
  } catch {
    return []
  }
}

const chunkDocId = (chunkId) => String(chunkId).split(':')[0]

const loadEvalDocuments = async () => {
  if (evalDocuments.value.length) return
  const res = await listEvalDocumentsAPI()
  evalDocuments.value = res.data || []
}

const loadKnowledgeBases = async () => {
  if (knowledgeBases.value.length) return
  const res = await getKnowledgeBases()
  knowledgeBases.value = res.data || []
}

const documentLabel = (docId) => {
  const doc = evalDocuments.value.find((item) => String(item.id) === String(docId))
  return doc ? `[${doc.knowledgeBaseName || '未知知识库'}] #${doc.id} ${doc.title}` : `#${docId}`
}

const loadChunkGroups = async () => {
  chunkLoading.value = true
  try {
    const groups = []
    for (const docId of caseDocIds.value) {
      if (!chunkCache.has(docId)) {
        try {
          const res = await listEvalDocumentChunksAPI(docId)
          chunkCache.set(docId, res.data || [])
        } catch {
          chunkCache.set(docId, [])
        }
      }
      groups.push({ docId, label: documentLabel(docId), chunks: chunkCache.get(docId) })
    }
    chunkOptionGroups.value = groups
  } finally {
    chunkLoading.value = false
  }
}

const onCaseDocsChange = async () => {
  const selectedDocs = new Set(caseDocIds.value.map(String))
  caseChunkIds.value = caseChunkIds.value.filter((chunkId) => selectedDocs.has(chunkDocId(chunkId)))
  const selectedKnowledgeBases = new Set(caseKnowledgeBaseIds.value.map(Number))
  evalDocuments.value
    .filter((doc) => selectedDocs.has(String(doc.id)) && doc.knowledgeBaseId)
    .forEach((doc) => selectedKnowledgeBases.add(Number(doc.knowledgeBaseId)))
  caseKnowledgeBaseIds.value = [...selectedKnowledgeBases]
  await loadChunkGroups()
}

const onExpectedRouteChange = (route) => {
  if (route !== 'LOCAL_KB') {
    caseKnowledgeBaseIds.value = []
    caseDocIds.value = []
    caseChunkIds.value = []
    chunkOptionGroups.value = []
  }
}

const openCaseDialog = async (row) => {
  caseForm.value = row ? { ...row } : {
    datasetId: selectedDataset.value.id,
    expectedRoute: 'LOCAL_KB',
    enabled: true
  }
  caseKnowledgeBaseIds.value = parseJsonArray(caseForm.value.expectedKnowledgeBaseIds).map(Number)
  if (caseForm.value.expectedRoute !== 'LOCAL_KB') {
    caseKnowledgeBaseIds.value = []
  }
  caseChunkIds.value = parseJsonArray(caseForm.value.expectedChunkIds)
  const docIds = new Set(parseJsonArray(caseForm.value.expectedSourceDocIds))
  caseChunkIds.value.forEach((chunkId) => docIds.add(chunkDocId(chunkId)))
  caseDocIds.value = [...docIds]
  caseDialogVisible.value = true
  await loadKnowledgeBases()
  await loadEvalDocuments()
  await loadChunkGroups()
}

const saveCase = async () => {
  caseForm.value.expectedKnowledgeBaseIds = JSON.stringify(caseKnowledgeBaseIds.value.map(Number))
  caseForm.value.expectedSourceDocIds = JSON.stringify(caseDocIds.value)
  caseForm.value.expectedChunkIds = JSON.stringify(caseChunkIds.value)
  await saveEvalCaseAPI(caseForm.value)
  caseDialogVisible.value = false
  ElMessage.success('样例已保存')
  await loadCases(casePage.value)
  loadDatasets()
}

const disableCase = async (row) => {
  await disableEvalCaseAPI(row.id)
  ElMessage.success('样例已禁用')
  await loadCases(casePage.value)
}

const openRunDialog = (dataset) => {
  runForm.value = {
    datasetId: dataset.id,
    name: `${dataset.name} 评测`,
    modelId: 'default',
    retrievalConfigSnapshot: '{}',
    evaluatorConfigSnapshot: '{}'
  }
  runDialogVisible.value = true
}

const createRun = async () => {
  await createEvalRunAPI(runForm.value)
  runDialogVisible.value = false
  ElMessage.success('评估运行已创建，等待Worker领取')
  loadRuns()
}

const openResults = async (run) => {
  const res = await pageEvalResultsAPI({ pageSize: 100, currentPage: 1, runId: run.id })
  results.value = res.data.results
  resultsVisible.value = true
}

const compareRuns = async () => {
  const res = await compareEvalRunsAPI(baselineRunId.value, candidateRunId.value)
  comparison.value = res.data
}

const viewTrace = async (row) => {
  const res = await getRagTraceAPI(row.id)
  currentTrace.value = res.data
  traceDialogVisible.value = true
}

const openPromoteDialog = (row) => {
  promoteForm.value = {
    traceId: row.id,
    datasetId: selectedDataset.value?.id,
    expectedRoute: row.routeDecision || 'LOCAL_KB'
  }
  promoteDialogVisible.value = true
}

const promoteTrace = async () => {
  await promoteTraceAPI(promoteForm.value)
  promoteDialogVisible.value = false
  ElMessage.success('已创建评估样例草稿')
  if (selectedDataset.value) loadCases(casePage.value)
}

const runStatusType = (status) => {
  const map = {
    PENDING: 'info',
    RUNNING: 'warning',
    COMPLETED: 'success',
    FAILED: 'danger'
  }
  return map[status] || 'info'
}

const metricCache = new WeakMap()

const parsedMetrics = (row) => {
  if (!row || !row.metrics) return {}
  if (metricCache.has(row)) return metricCache.get(row)
  try {
    const parsed = typeof row.metrics === 'string' ? JSON.parse(row.metrics) : row.metrics
    metricCache.set(row, parsed || {})
    return parsed || {}
  } catch {
    metricCache.set(row, {})
    return {}
  }
}

const metricValue = (row, key) => parsedMetrics(row)[key]

const formatMetric = (row, key) => {
  const value = metricValue(row, key)
  if (value === undefined || value === null || value === '') return '-'
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric.toFixed(3) : String(value)
}

const RAGAS_ERROR_MARK = 'RAGAS_ERROR: '

const ragasError = (row) => {
  const message = row?.errorMessage || ''
  const index = message.indexOf(RAGAS_ERROR_MARK)
  return index >= 0 ? message.slice(index + RAGAS_ERROR_MARK.length) : ''
}

const groundTruthMissing = (row) => {
  const metrics = parsedMetrics(row)
  const parts = []
  if (metrics.retrieval_ground_truth_missing) parts.push('缺少期望Chunk基准，检索指标未评估')
  if (metrics.route_ground_truth_missing) parts.push('缺少期望路由基准，路由准确率未评估')
  if (metrics.knowledge_base_ground_truth_missing) parts.push('缺少期望知识库基准，知识库路由未评估')
  return parts.join('；')
}

const judgeStatus = (row) => {
  if (ragasError(row)) return { type: 'danger', label: '异常' }
  const metrics = parsedMetrics(row)
  const hasJudge = ['faithfulness', 'answer_correctness', 'ragas_context_recall'].some((key) => key in metrics)
  return hasJudge ? { type: 'success', label: '正常' } : { type: 'info', label: '未启用' }
}
</script>

<style scoped>
.rag-eval-page {
  min-height: 100%;
  background: #fff;
  padding: 18px;
}

.toolbar,
.compare-bar,
.section-title {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.toolbar,
.section-title {
  justify-content: space-between;
}

.section-band {
  border-top: 1px solid #ebeef5;
  margin-top: 24px;
  padding-top: 18px;
}

.section-title {
  font-weight: 600;
}

.pagination-area {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.result-detail {
  padding: 12px 0;
}

.chunk-option {
  display: inline-block;
  max-width: 560px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
</style>
