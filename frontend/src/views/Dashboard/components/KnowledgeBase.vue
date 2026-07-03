<template>
  <div class="knowledge-base-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>RAG 知识库文档列表</span>
          <el-upload
            action="/api/document/upload"
            :on-success="handleUploadSuccess"
            :on-error="handleUploadError"
            :show-file-list="false"
            :headers="{ Authorization: userStore.userInfo?.token }"
            accept=".pdf,.doc,.docx,.txt"
          >
            <el-button type="primary" :icon="Upload">上传新文档</el-button>
          </el-upload>
        </div>
      </template>

      <el-table :data="documentList" stripe style="width: 100%">
        <el-table-column prop="title" label="文档名称" width="350" />
        <el-table-column prop="chunkCount" label="切片数量" width="100" />
        <el-table-column prop="status" label="处理状态" width="200">
          <template #default="scope">
            <el-tag :type="getStatusTagType(scope.row.status)">
              {{ formatStatus(scope.row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="上传时间"/>
        <el-table-column label="操作" width="250">
          <template #default="scope">
            <el-button size="small" type="primary" @click="handleViewDetail(scope.row)">详情</el-button>
            <el-button size="small" type="success" @click="handleIngest(scope.row)">开始索引</el-button>
            <el-popconfirm title="确定删除该文档吗？" @confirm="handleDelete(scope.row)">
              <template #reference>
                <el-button size="small" type="danger">删除</el-button>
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
          @current-change="handlePageChange"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue';
import { Upload } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import { useUserStore } from '@/stores/userStore';
import { getDocuments } from '@/apis/document';
import { ingestDocument } from '@/apis/document';
import { deleteDocument } from '@/apis/document';

// 模拟数据结构，对应数据库的 kb_document 表
const documentList = ref([]);

const totalDocuments = ref(0);
const pageSize = ref(10);
const currentPage = ref(1);
const userStore = useUserStore()

onMounted(() => {
  fetchDocumentList();
});

const fetchDocumentList = async () => {
  // 实际项目中：调用后端 API 获取文档列表，带上分页参数
  const res = await getDocuments({ pageSize: pageSize.value, currentPage: currentPage.value})
  totalDocuments.value = res.data.totalCount
  documentList.value = res.data.results
};

const formatStatus = (status) => {
  const statusMap = {
    0: '待处理',
    1: '解析中',
    2: '索引完成', // 可用
    3: '处理失败',
  };
  return statusMap[status] || '未知';
};

const getStatusTagType = (status) => {
  const typeMap = {
    1: '',        // 解析中（蓝色）
    2: 'success', // 索引完成（绿色）
    3: 'danger',  // 处理失败（红色）
  };
  return typeMap[status] || 'info';
};

const handleUploadSuccess = (response, file) => {
  ElMessage.success(`文件 ${file.name} 上传成功`);

  // 重新加载列表，更新状态
  fetchDocumentList();
};

const handleUploadError = (err) => {
  ElMessage.error(`文件上传失败: ${err.message}`);
};

const handleDelete = (row) => {
  // 实际项目中：调用后端 API 删除文档
  deleteDocument(row.id)
  ElMessage.success('删除成功')
  let p1 = new Promise((resolve,reject) => {
    setTimeout(()=>{
        fetchDocumentList()
    },1000)
    resolve('success')
  })
  
};

const handleIngest = async (row) => {
  row.status = 1
  ElMessage.primary('正在索引中...')
  const res = await ingestDocument(row.id)
  if (res.code === 1){
    ElMessage.success(`文档: ${row.title} 已索引完成`)
    row.status = 2
  }else {
    ElMessage.error(`文档: ${row.title} 索引失败`)
    row.status = 3
  }
}

const handleViewDetail = (row) => {
    ElMessage.info(`查看文档详情: ${row.title}`);
    // 实际项目中：可以弹窗展示文档切片内容，或跳转到详情页
}

const handlePageChange = (page) => {
  currentPage.value = page;
  fetchDocumentList();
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
