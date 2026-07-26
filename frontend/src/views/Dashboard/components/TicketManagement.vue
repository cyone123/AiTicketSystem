<template>
  <div class="ticket-management-page">
    <el-card shadow="never">
      <template #header>
        <span>工单管理</span>
      </template>

      <div class="filter-area">
        <el-input v-model="searchQuery" placeholder="搜索工单标题/内容" clearable style="width: 300px; margin-right: 15px;"
          @keyup.enter="handleSearch" />
        <el-select v-model="filterStatus" placeholder="筛选状态" clearable style="width: 140px; margin-right: 15px;">
          <el-option label="待受理" :value="1" />
          <el-option label="已分派" :value="2" />
          <el-option label="处理中" :value="3" />
          <el-option label="已关闭" :value="4" />
          <el-option label="已取消" :value="5" />
        </el-select>
        <el-checkbox v-model="onlyMine" style="margin-right: 15px;">我处理的</el-checkbox>
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
      </div>

      <el-table :data="ticketList" v-loading="loading" stripe style="width: 100%; margin-top: 20px;">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="title" label="工单标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="scope">
            <el-tag :type="getStatusTagType(scope.row.status)" size="small" effect="dark">
              {{ formatStatus(scope.row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="userId" label="提交人ID" width="100" />
        <el-table-column prop="assigneeId" label="处理人ID" width="110">
          <template #default="scope">{{ scope.row.assigneeId || '-' }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="提交时间" width="180" />
        <el-table-column prop="updateTime" label="更新时间" width="180" />
        <el-table-column label="操作" fixed="right" width="280">
          <template #default="scope">
            <el-button size="small" type="primary" link @click="handleDetail(scope.row.id)">详情</el-button>
            <el-button v-if="scope.row.status === 1" size="small" type="success" link @click="handleClaim(scope.row.id)">领取</el-button>
            <el-button v-if="scope.row.status === 1" size="small" type="primary" link @click="handleAssign(scope.row.id)">分派</el-button>
            <el-button v-if="[2, 3].includes(scope.row.status)" size="small" type="primary" link @click="handleReassign(scope.row.id)">转派</el-button>
            <el-button v-if="canReply(scope.row)" size="small" type="warning" link @click="handleProcess(scope.row)">回复</el-button>
            <el-button v-if="[2, 3].includes(scope.row.status)" size="small" type="success" link @click="handleResolve(scope.row.id)">关闭</el-button>
            <el-button v-if="[1, 2, 3].includes(scope.row.status)" size="small" type="danger" link @click="handleCancel(scope.row.id)">取消</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog v-model="ticketDialogVisible" title="工单详情" width="min(92vw, 720px)">
        <div class="ticket-detail-container">
          <el-descriptions :column="2" border style="margin-bottom: 14px;">
            <el-descriptions-item label="工单编号">{{ ticketDetail.id }}</el-descriptions-item>
            <el-descriptions-item label="工单标题">{{ ticketDetail.title }}</el-descriptions-item>
            <el-descriptions-item label="提交人">{{ ticketDetail.userId }}</el-descriptions-item>
            <el-descriptions-item label="处理人">{{ ticketDetail.assigneeId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="提交时间">{{ ticketDetail.createTime }}</el-descriptions-item>
            <el-descriptions-item label="更新时间">{{ ticketDetail.updateTime || '-' }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="getStatusTagType(ticketDetail.status)">
                {{ formatStatus(ticketDetail.status) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="关闭时间">{{ ticketDetail.closedAt || '-' }}</el-descriptions-item>
            <el-descriptions-item label="问题描述" :span="2">
              {{ ticketDetail.content }}
            </el-descriptions-item>
          </el-descriptions>

          <el-input
            v-if="replyMode"
            v-model="ticketReplycontent"
            type="textarea"
            :autosize="{ minRows: 4, maxRows: 8 }"
            placeholder="请输入回复内容..."
          />

          <div class="timeline-section">
            <h3>回复记录</h3>
            <el-timeline v-if="ticketDetail.replies?.length">
              <el-timeline-item v-for="reply in ticketDetail.replies" :key="reply.id" :timestamp="reply.createTime">
                <strong>用户 {{ reply.userId }}</strong>
                <div>{{ reply.replyContent }}</div>
              </el-timeline-item>
            </el-timeline>
            <el-empty v-else description="暂无回复" :image-size="60" />
          </div>

          <div class="timeline-section">
            <h3>流转历史</h3>
            <el-timeline v-if="ticketDetail.statusHistories?.length">
              <el-timeline-item v-for="history in ticketDetail.statusHistories" :key="history.id" :timestamp="history.createTime">
                <strong>{{ formatAction(history.action) }}</strong>
                <span> {{ formatStatus(history.fromStatus) }} → {{ formatStatus(history.toStatus) }}</span>
                <div>操作人 {{ history.operatorId }}；处理人 {{ history.assigneeId || '-' }}；{{ history.reason }}</div>
              </el-timeline-item>
            </el-timeline>
            <el-empty v-else description="暂无历史" :image-size="60" />
          </div>
        </div>

        <template #footer>
          <div class="dialog-footer">
            <el-button @click="closeDialog">关闭</el-button>
            <el-button v-if="replyMode" type="primary" @click="handleReplyTicket">提交回复</el-button>
          </div>
        </template>
      </el-dialog>

      <div class="pagination-area">
        <el-pagination layout="total, prev, pager, next, sizes" :total="totalTickets" :page-size="pageSize"
          :current-page="currentPage" @current-change="handlePageChange" @size-change="handleSizeChange" />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue';
import { Search } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  assignTicketAPI,
  cancelTicketAPI,
  getAllTicketsAPI,
  getTicketDetailAPI,
  reassignTicketAPI,
  replyTicketAPI,
  resolveTicketAPI
} from '@/apis/ticket';
import { useUserStore } from '@/stores/userStore';

const ticketList = ref([]);
const ticketDetail = ref({});
const ticketDialogVisible = ref(false);
const replyMode = ref(false);
const ticketReplycontent = ref('');
const totalTickets = ref(0);
const pageSize = ref(10);
const searchQuery = ref(null);
const filterStatus = ref(null);
const onlyMine = ref(false);
const currentPage = ref(1);
const loading = ref(false);
const userStore = useUserStore();

onMounted(() => {
  fetchTickets();
});

const currentUserId = () => userStore.userInfo?.userId || userStore.userInfo?.id;

const fetchTickets = async () => {
  loading.value = true;
  try {
    const pageSizeDTO = {
      pageSize: pageSize.value,
      currentPage: currentPage.value,
      status: filterStatus.value,
      searchQuery: searchQuery.value === '' ? null : searchQuery.value,
      assigneeId: onlyMine.value ? currentUserId() : null,
    };
    const res = await getAllTicketsAPI(pageSizeDTO);
    ticketList.value = res.data.results;
    totalTickets.value = res.data.totalCount;
  } finally {
    loading.value = false;
  }
};

// 查询条件变化后从第 1 页开始
const handleSearch = () => {
  currentPage.value = 1;
  fetchTickets();
};

const handleDetail = async (id) => {
  const res = await getTicketDetailAPI(id);
  ticketDetail.value = res.data;
  ticketDialogVisible.value = true;
  replyMode.value = false;
};

const handleProcess = async (row) => {
  await handleDetail(row.id);
  replyMode.value = true;
  ticketReplycontent.value = '';
};

const handleClaim = async (id) => {
  await assignTicketAPI(id, currentUserId(), '领取工单');
  ElMessage.success('领取成功');
  fetchTickets();
};

const handleAssign = async (id) => {
  const assigneeId = await promptAssignee('请输入处理人ID');
  await assignTicketAPI(id, assigneeId, '分派工单');
  ElMessage.success('分派成功');
  fetchTickets();
};

const handleReassign = async (id) => {
  const assigneeId = await promptAssignee('请输入新的处理人ID');
  await reassignTicketAPI(id, assigneeId, '转派工单');
  ElMessage.success('转派成功');
  fetchTickets();
};

const handleReplyTicket = async () => {
  if (ticketReplycontent.value.trim() === '') {
    ElMessage.error('请填写回复内容');
    return;
  }
  await replyTicketAPI(ticketDetail.value.id, ticketReplycontent.value, currentUserId());
  ticketReplycontent.value = '';
  replyMode.value = false;
  ElMessage.success('回复成功');
  await handleDetail(ticketDetail.value.id);
  await fetchTickets();
};

const handleResolve = async (id) => {
  // 关闭是终态流转，必须二次确认
  try {
    await ElMessageBox.confirm('确认关闭该工单吗？关闭后不可再回复。', '提示', {
      confirmButtonText: '确认关闭',
      cancelButtonText: '再想想',
      type: 'warning'
    });
  } catch {
    return;
  }
  await resolveTicketAPI(id, '关闭工单');
  ElMessage.success('工单已关闭');
  fetchTickets();
};

const handleCancel = async (id) => {
  // 取消是不可逆的状态流转，必须二次确认
  try {
    await ElMessageBox.confirm('确认取消该工单吗？取消后无法恢复。', '提示', {
      confirmButtonText: '确认取消',
      cancelButtonText: '再想想',
      type: 'warning'
    });
  } catch {
    return;
  }
  await cancelTicketAPI(id, '取消工单');
  ElMessage.success('取消成功');
  fetchTickets();
};

const promptAssignee = async (message) => {
  const { value } = await ElMessageBox.prompt(message, '处理人', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    inputPattern: /^[1-9]\d*$/,
    inputErrorMessage: '请输入有效的用户ID'
  });
  return Number(value);
};

const closeDialog = () => {
  ticketDialogVisible.value = false;
  replyMode.value = false;
  ticketReplycontent.value = '';
};

const canReply = (row) => [2, 3].includes(row.status) && row.assigneeId === currentUserId();

const handlePageChange = (page) => {
  currentPage.value = page;
  fetchTickets();
};

const handleSizeChange = (size) => {
  pageSize.value = size;
  fetchTickets();
};

const formatStatus = (status) => {
  const map = { 1: '待受理', 2: '已分派', 3: '处理中', 4: '已关闭', 5: '已取消' };
  return status ? map[status] || '未知' : '-';
};

const getStatusTagType = (status) => {
  const map = { 1: 'warning', 2: 'primary', 3: 'warning', 4: 'success', 5: 'info' };
  return map[status] || 'info';
};

const formatAction = (action) => {
  const map = {
    CREATE: '创建',
    ASSIGN: '分派',
    REASSIGN: '转派',
    REPLY: '回复',
    RESOLVE: '关闭',
    CANCEL: '取消'
  };
  return map[action] || action;
};
</script>

<style scoped>
.filter-area {
  margin-bottom: 15px;
  display: flex;
  align-items: center;
}

.pagination-area {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

.timeline-section {
  margin-top: 18px;
}

.timeline-section h3 {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 600;
}
</style>
