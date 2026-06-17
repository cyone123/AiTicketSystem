<template>
  <div class="prompt-management-page">
    <h2>📝 提示词模板管理</h2>

    <div class="header-actions">
      <el-button type="primary" :icon="Plus" @click="openEditDialog(null)">
        新增提示词模板
      </el-button>
    </div>

    <el-row :gutter="20" class="prompt-list">
      <el-col 
        v-for="prompt in promptList" 
        :key="prompt.id" 
        :xs="24" :sm="12" :md="8" :lg="6" 
        class="prompt-col"
      >
        <el-card shadow="hover" class="prompt-card">
          
          <div class="card-header">
            <el-icon :size="20" class="prompt-icon"><Document /></el-icon>
            <span class="prompt-title">{{ prompt.title }}</span>
            <el-switch 
              v-if="prompt.status != null"
              v-model="prompt.status" 
              :active-value="1"
              :inactive-value="0"
              @change="handleToggle(prompt)"
            />
          </div>

          <div class="card-body">
            <p class="prompt-snippet" @click="handleView(prompt)">
              {{ getSnippet(prompt.content) }}
            </p>
            <div class="prompt-tags">
                <el-tag 
                    v-for="tag in prompt.tags" 
                    :key="tag" 
                    size="small" 
                    type="info"
                    style="margin-right: 5px;"
                >
                    {{ tag }}
                </el-tag>
            </div>
          </div>

          <div class="card-footer">
            <el-button 
              link 
              type="primary" 
              :icon="Edit" 
              @click.stop="openEditDialog(prompt)"
            >
              编辑
            </el-button>
            <el-button 
              link 
              type="danger" 
              :icon="Delete" 
              @click.stop="handleDelete(prompt)"
            >
              删除
            </el-button>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <PromptEditDialog
      :visible="dialogVisible"
      :prompt-data="currentPrompt"
      @update:visible="dialogVisible = $event"
      @save-prompt="handleSavePrompt"
    />
  </div>
</template>

<script setup>
import { ref, defineAsyncComponent, onMounted } from 'vue';
import { 
  Plus, 
  Edit, 
  Delete, 
  Document 
} from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { getPromptListAPI, addOrUpdatePromptAPI, deletePromptAPI, enableOrNotPromtAPI } from '@/apis/prompt';

// ----------------------------------------------------
// 异步加载详情对话框组件
// ----------------------------------------------------
const PromptEditDialog = defineAsyncComponent(() => 
  import('./PromptEditDialog.vue')
);

// ----------------------------------------------------
// 状态管理 (应从后端 API 获取和更新)
// ----------------------------------------------------
const dialogVisible = ref(false);
const currentPrompt = ref(null);

const promptList = ref([
  { id: 1, title: 'JSON数据提取器', tags: ['数据处理', '结构化'], content: '你是一位专业的数据分析师。请从提供的文本中提取以下字段，并严格以 JSON 格式输出结果：{name: "", age: 0, location: ""}', },
  { id: 2, title: '角色扮演：客服', tags: ['客服', '对话'], content: '从现在开始，你将扮演一位具有高情商的公司客服代表，你的回复应该友好、简洁且专业。始终遵循公司的退换货政策。', },
  { id: 3, title: '代码审查助手', tags: ['代码', '开发'], content: '请对以下 Go 语言代码进行安全性、性能和可读性审查，并提出改进建议。', },
]);

// ----------------------------------------------------
// 方法
// ----------------------------------------------------

onMounted(() => getPromptList())

const getPromptList = async () => {
  const res = await getPromptListAPI()
  promptList.value = res.data
}

const handleToggle = async (prompt) => {
  const action = prompt.status === 1 ? '启用' : '禁用'
  try {
    await enableOrNotPromtAPI(prompt.id, prompt.status)
    if (prompt.status === 1) promptList.value.forEach(item => { if (item.id != prompt.id) item.status = 0})  
    ElMessage.success(`${action}成功`)
  } catch (error) {
    prompt.status = prompt.status === 1 ? 0 : 1
    ElMessage.error(`${action}失败`)
  }
}

/**
 * 获取提示词内容片段
 */
const getSnippet = (content) => {
    // 截取前 80 个字符作为卡片预览
    if (!content) return '';
    return content.length > 80 ? content.substring(0, 80) + '...' : content;
};

/**
 * 1. 处理点击卡片或查看详情事件
 */
const handleView = (prompt) => {
    // ⚠️ 可以在这里使用 ElMessageBox.alert 展示不可编辑的完整内容
    // 或者直接调用 openEditDialog(prompt) 开启可编辑模式。
    
    // 这里选择直接跳转到编辑模式
    openEditDialog(prompt);
};

/**
 * 2. 打开编辑对话框
 */
const openEditDialog = (prompt) => {
    if (prompt) {
        // 编辑：深拷贝现有数据
        currentPrompt.value = JSON.parse(JSON.stringify(prompt));
    } else {
        // 新增：提供默认结构
        currentPrompt.value = {
            id: null, // 新增时 ID 为空
            title: '新建提示词', 
            tags: [], 
            content: '请输入你的完整提示词内容...', 
        };
    }
    dialogVisible.value = true;
};

/**
 * 3. 处理删除按钮
 */
const handleDelete = (prompt) => {
  ElMessageBox.confirm(
    `确定要删除提示词模板 "${prompt.title}" 吗？`,
    '警告',
    {
      confirmButtonText: '确定删除',
      cancelButtonText: '取消',
      type: 'warning',
    }
  ).then(async () => {
    // ⚠️ 调用后端 API: DELETE /api/prompts/{id}
    await deletePromptAPI(prompt.id)
    promptList.value = promptList.value.filter(p => p.id !== prompt.id);
    ElMessage.success('提示词删除成功！');
  }).catch(() => {
    ElMessage.info('已取消操作。');
  });
};

/**
 * 4. 处理对话框保存配置（来自 PromptEditDialog 组件的触发）
 */
const handleSavePrompt = async (config) => {
  // ⚠️ 调用后端 API: POST /api/prompts/save
  await addOrUpdatePromptAPI(config.id, config.title, config.content)
  // 模拟更新 promptList
  if (config.id) {
    // 更新现有
    const index = promptList.value.findIndex(p => p.id === config.id);
    if (index !== -1) {
        promptList.value[index] = config;
    }
    ElMessage.success(`提示词 [${config.title}] 更新成功！`);
  } else {
    await getPromptList()
    ElMessage.success(`提示词 [${config.title}] 新增成功！`);
  }
  
  dialogVisible.value = false;
};

</script>

<style scoped>
.prompt-management-page {
  padding: 20px;
}

h2 {
    margin-bottom: 20px;
}

.header-actions {
    margin-bottom: 20px;
    text-align: right;
}

.prompt-col {
  margin-bottom: 20px;
}

.prompt-card {
    height: 100%;
    cursor: pointer;
    transition: all 0.2s;
}

.prompt-card:hover {
    box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
    transform: translateY(-2px);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.prompt-icon {
    color: #409EFF; /* Element Plus Primary Color */
    margin-right: 8px;
    flex-shrink: 0;
}

.prompt-title {
    font-size: 16px;
    font-weight: bold;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
}

.prompt-snippet {
    font-size: 14px;
    color: #606266;
    line-height: 1.5;
    height: 4.5em; /* 限制三行高度 */
    overflow: hidden;
    text-overflow: ellipsis;
    display: -webkit-box;
    -webkit-line-clamp: 3; /* 限制行数 */
    -webkit-box-orient: vertical;
    margin-bottom: 10px;
}

.card-footer {
    border-top: 1px solid #ebeef5;
    padding-top: 15px;
    margin-top: 5px;
    display: flex;
    justify-content: flex-end;
}
</style>