<template>
  <div class="model-management-page">
    <h2>🤖 AI 模型配置管理</h2>
    
    <div class="header-actions">
      <el-button type="primary" :icon="Plus" @click="openDetailDialog(null)">
        新增模型配置
      </el-button>
    </div>

    <el-row :gutter="20" class="model-list" v-if="loading === false">
      <el-col 
        v-for="model in modelList" 
        :key="model.id" 
        :xs="24" :sm="12" :md="8" :lg="6" 
        class="model-col"
      >
        <el-card shadow="hover" class="model-card">
          
          <div class="card-header">
            <el-icon :size="30" class="model-icon" :style="{ color: getIconColor(model.type) }">
              <component :is="getIconComponent(model.type)" />
            </el-icon>
            
            <div class="header-info">
              <span class="model-name">{{ model.modelId }}</span>
              <el-tag size="small">{{ model.type?.toUpperCase() }}</el-tag>
            </div>
            
            <el-switch 
              v-if="model.modelId && model.modelId != 'default'"
              v-model="model.status" 
              :active-value="1"
              :inactive-value="0"
              @change="handleToggle(model)"
            />
          </div>

          <el-divider />

          <div class="card-body">
            <p><strong>ID:</strong> {{ model.id }}</p>
            <p><strong>模型名称:</strong> {{ model.modelName }}</p>
            <p>
              <strong>状态:</strong> 
              <el-tag :type="model.status === 1 ? 'success' : 'info'" size="small">
                {{ model.status === 1 ? '启用中' : '已禁用' }}
              </el-tag>
            </p>
          </div>

          <div class="card-footer" v-if="model.modelId!='default'">
            <el-button 
              link 
              type="primary" 
              :icon="Edit" 
              @click="openDetailDialog(model)"
            >
              查看/编辑
            </el-button>
            <el-button 
              link 
              type="danger" 
              :icon="Delete" 
              @click="handleDelete(model)"
            >
              删除
            </el-button>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <ModelDetailDialog
      :visible="dialogVisible"
      :model-data="currentModelData"
      @update:visible="dialogVisible = $event"
      @save-config="handleSaveConfig"
    />

  </div>
</template>

<script setup>
import { ref, defineAsyncComponent, computed, onMounted, nextTick } from 'vue';
import { 
  Plus, 
  Edit, 
  Delete, 
  Cloudy, 
  Box, 
  Cpu, 
} from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { getModelListAPI, getDefaultModelAPI, addNewModelAPI, updateModelAPI, enableOrNotModelAPI, deleteModelAPI } from '@/apis/model';
import { useModelStore } from '@/stores/modelStore';

// ----------------------------------------------------
// 异步加载详情对话框组件 (假设你将其命名为 ModelDetailDialog.vue)
// ----------------------------------------------------
const ModelDetailDialog = defineAsyncComponent(() => 
  import('./ModelDetailDialog.vue')
);

// ----------------------------------------------------
// 状态管理
// ----------------------------------------------------

// 对话框状态
const dialogVisible = ref(false);
const currentModelData = ref(null); // 当前正在编辑的模型数据

// 模拟模型列表数据 (应从后端 API 获取)
const modelList = ref([
  { id: 'gpt-4-001', modelId: 'OpenAI GPT-4', type: 'openai', baseUrl: 'https://api.openai.com', modelName: 'gpt-4-turbo', apiKey: 'sk-xxxx123', status: 1 },
  { id: 'ollama-002', modelId: '本地 Llama3', type: 'ollama', baseUrl: 'http://localhost:11434', modelName: 'llama3', apiKey: '', status: 0 },
  { id: 'zhipu-003', modelId: '智谱 GLM', type: 'zhipu', baseUrl: 'https://open.bigmodel.cn', modelName: 'glm-4', apiKey: 'sk-xxxx456', status: 1 },
]);

//const defaultModel = ref({id: 'gpt-4-001', modelId: 'OpenAI GPT-4', type: 'openai', baseUrl: 'https://api.openai.com', modelName: 'gpt-4-turbo', apiKey: 'sk-xxxx123', status: 1})

const loading = ref(true);
const modelStore = useModelStore()
// ----------------------------------------------------
// 计算属性和方法
// ----------------------------------------------------

onMounted(() => getModelList())

/**
 * 获取模型信息API
 */
const getModelList = async () => {
  await modelStore.getModelList()
  modelList.value = modelStore.modelList
  loading.value = false;
}



/**
 * 根据模型类型返回对应的 Element Plus 图标组件
 */
const getIconComponent = (type) => {
  switch (type?.toLowerCase()) {
    case 'openai':
      return Cloudy;
    case 'ollama':
      return Box;
    case 'zhipu':
      return Cpu;
    default:
      return Cpu;
  }
};

/**
 * 返回图标颜色
 */
const getIconColor = (type) => {
  switch (type?.toLowerCase()) {
    case 'openai':
      return '#409EFF'; // 蓝色
    case 'ollama':
      return '#67C23A'; // 绿色
    case 'zhipu':
      return '#E6A23C'; // 黄色
    default:
      return '#909399'; // 灰色
  }
};


/**
 * 1. 打开详情/编辑对话框
 */
const openDetailDialog = (model) => {
  if (model) {
    // 编辑现有模型时，深拷贝数据防止修改原列表数据
    currentModelData.value = JSON.parse(JSON.stringify(model));
  } else {
    // 新增模型，提供默认结构
    currentModelData.value = null
  }
  dialogVisible.value = true;
};

/**
 * 2. 处理开关按钮
 */
const handleToggle = async (model) => {
  // ⚠️ 这里调用后端 API: POST /api/models/toggle
  // 如果 API 失败，应该将 model.status 恢复到旧值
  const action = model.status === 1 ? '开启' : '禁用'
  try {
    await enableOrNotModelAPI(model.modelId, model.status)
    ElMessage.success(`${model.modelId} 已成功${action}！`);
  } catch (error) {
    ElMessage.error(`${action}失败`)
    model.status = model.status === 1 ? 0 : 1;
  }
};

/**
 * 3. 处理删除按钮
 */
const handleDelete = (model) => {
  ElMessageBox.confirm(
    `确定要删除模型配置 "${model.modelId}" (ID: ${model.id}) 吗？`,
    '警告',
    {
      confirmButtonText: '确定删除',
      cancelButtonText: '取消',
      type: 'warning',
    }
  ).then(async () => {
    // ⚠️ 调用后端 API: DELETE /api/models/{id}
    await deleteModelAPI(model.modelId);
    modelList.value = modelList.value.filter(m => m.id !== model.id);
    ElMessage.success('删除成功！');
  }).catch(() => {
    ElMessage.info('已取消删除操作。');
  });
};

/**
 * 4. 处理对话框保存配置
 */
const handleSaveConfig = async (config) => {
  
  if (config.id) {
    // 更新
    await updateModelAPI(config);
    getModelList();
    ElMessage.success(`${config.modelId} 配置更新成功！`);
  } else {
    // 新增
    await addNewModelAPI(config);
    getModelList();
    ElMessage.success(`${config.modelId} 配置新增成功！`);
  }
  
  dialogVisible.value = false;
};

</script>

<style scoped>
.model-management-page {
  padding: 20px;
}

h2 {
    margin-bottom: 20px;
}

.header-actions {
    margin-bottom: 20px;
    text-align: right;
}

.model-list {
  /* 确保卡片间距 */
  margin-left: -10px;
  margin-right: -10px;
}

.model-col {
  margin-bottom: 20px;
}

.model-card {
    height: 100%; /* 确保高度一致 */
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.model-icon {
    flex-shrink: 0;
    margin-right: 15px;
}

.header-info {
    flex-grow: 1;
    min-width: 0;
}

.model-name {
    display: block;
    font-size: 16px;
    font-weight: bold;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
}

.el-divider {
    margin: 15px 0;
}

.card-body p {
  line-height: 1.8;
  font-size: 14px;
  color: #606266;
  margin: 0;
}

.card-footer {
    border-top: 1px solid #ebeef5;
    padding-top: 15px;
    margin-top: 15px;
    display: flex;
    justify-content: flex-end;
}
</style>