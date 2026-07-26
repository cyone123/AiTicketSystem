<template>
  <div class="SessionManagement-base-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>会话列表</span>
        </div>
      </template>
      <el-table :data="sessionList" v-loading="listLoading" stripe style="width: 100%">
        <el-table-column prop="id" label="会话ID" width="200" />
        <el-table-column prop="userId" label="用户ID" width="200" />
        <el-table-column prop="title" label="会话标题" width="250"></el-table-column>        
        <el-table-column prop="userFeedback" label="用户反馈" width="200"></el-table-column>        
        <el-table-column prop="updateTime" label="最近对话时间" width="" />
        <el-table-column prop="createTime" label="会话创建时间" width=""></el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="scope">
            <el-button size="small" link type="primary" @click="handleViewDetail(scope.row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <SessionDetailDialog
        :visible="dialogVisible"
        :loading="dialogLoading"
        :sessionTitle="currentSessionTitle"
        :messages="dialogMessages"
        @update:visible="dialogVisible = $event"
        @force-delete="handleForceDelete"
      />

      <div class="pagination-area">
        <el-pagination layout="total, prev, pager, next" :total="totalSessions" :page-size="pageSize"
          :current-page="currentPage" @current-change="handlePageChange" />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted, defineAsyncComponent } from 'vue';
import { getSessionsAPI, getSessionMessagesAPI, deleteSessionAPI } from '@/apis/session';
import { ElMessage, ElMessageBox } from 'element-plus';

// 异步加载对话框组件（推荐，按需加载）
const SessionDetailDialog = defineAsyncComponent(() => 
    import('@/views/Dashboard/components/SessionDetailDialog.vue')
);

// --- 对话框状态 ---
const dialogVisible = ref(false);
const currentSessionTitle = ref('');
const dialogMessages = ref([]);
const dialogLoading = ref(false);
// --- 会话表格 ---
const sessionList = ref([]);
const totalSessions = ref(0);
const pageSize = ref(10);
const currentPage = ref(1);
const listLoading = ref(false);

onMounted(() => {
  fetchSessionList();
});

const fetchSessionList = async () => {
  listLoading.value = true
  try {
    const res = await getSessionsAPI({ pageSize: pageSize.value, currentPage: currentPage.value})
    totalSessions.value = res.data.totalCount
    sessionList.value = res.data.results
  } finally {
    listLoading.value = false
  }
};

const handlePageChange = (page) => {
  currentPage.value = page;
  fetchSessionList();
};

const currentRow = ref(null);

const handleViewDetail = async (row) => {
    const sessionId = row.id
    const userId = row.userId
    const title = row.title

    currentRow.value = row;
    dialogVisible.value = true;
    dialogLoading.value = true;
    currentSessionTitle.value = `会话详情: ${title}`;
    dialogMessages.value = [];

    try {
        const res = await getSessionMessagesAPI(userId, sessionId);

        dialogMessages.value = res.data;
    } catch (error) {
        ElMessage.error('加载会话详情失败!');
        console.error('API Error:', error);
    } finally {
        dialogLoading.value = false;
    }
};

const handleForceDelete = async () => {
    if (!currentRow.value) return;
    try {
        await ElMessageBox.confirm(
            '确认强制删除该会话及其全部消息吗？此操作不可恢复。',
            '警告',
            { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' }
        );
    } catch {
        return;
    }
    await deleteSessionAPI(currentRow.value.userId, currentRow.value.id);
    ElMessage.success('会话已删除');
    dialogVisible.value = false;
    fetchSessionList();
};

</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: bold;
}

.pagination-area {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}
</style>