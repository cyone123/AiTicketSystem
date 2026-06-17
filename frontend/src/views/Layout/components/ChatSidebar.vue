<template>
  <div class="chat-sidebar-container">
    
    <div class="new-chat-area">
      <el-button 
        type="primary" 
        :icon="Plus" 
        class="new-chat-btn"
        @click="$emit('new-chat')"
        plain
      >
        新建对话
      </el-button>
    </div>

    <el-scrollbar class="session-list-wrapper">
      <div 
        v-for="session in conversationList" 
        :key="session.id" 
        class="session-item"
        :class="{ 'session-active': session.id === activeSessionId }"
        @click="$emit('select-session', session.id)"
      >
        <div class="session-info">
          <el-icon class="icon-chat"><ChatDotSquare /></el-icon> 
          
          <span class="session-title" :title="session.title">{{ session.title }}</span>
        </div>
        
        <div class="session-actions">
            <span class="session-time">{{ formatTime(session.updateTime) }}</span>
            <el-icon class="icon-delete" @click.stop="handleDelete(session.id)"><Delete /></el-icon>
        </div>
      </div>

      <div v-if="conversationList.length === 0" class="empty-list">
        <el-icon :size="24"><ChatLineSquare /></el-icon>
        <p>暂无历史会话</p>
      </div>

    </el-scrollbar>

    <div class="sidebar-footer">
        <el-icon :size="16"><Setting /></el-icon>
        <span>Agent设置</span>
    </div>

  </div>
</template>

<script setup>
import { 
  Plus, 
  ChatDotSquare, 
  Delete, 
  Setting,
  ChatLineSquare
} from '@element-plus/icons-vue';
import { ElMessageBox } from 'element-plus';
import { ElMessage } from 'element-plus';

// ----------------------------------------------------
// Props 和 Emits 定义
// ----------------------------------------------------
const props = defineProps({
  // 历史对话列表数据
  conversationList: {
    type: Array,
    default: () => [
      // 模拟数据结构，对接后端 ai_session 表
      { id: 1, title: '帮我查一下最近的订单', updateTime: '2025-11-29 10:30' },
      { id: 2, title: '如何提交 IT 故障工单', updateTime: '2025-11-28 15:45' },
      { id: 3, title: '关于报销流程的咨询', updateTime: '2025-11-27 11:00' },
    ]
  },
  // 当前激活的会话ID
  activeSessionId: {
    type: [Number, String],
    default: 1
  }
});

const emit = defineEmits(['new-chat', 'select-session', 'delete-session']);

// ----------------------------------------------------
// 方法
// ----------------------------------------------------

const formatTime = (timeStr) => {
    // 简化时间格式，实际中应使用 dayjs/moment 等库
    const date = new Date(timeStr);
    return `${date.getMonth() + 1}-${date.getDate()}`;
}

const handleDelete = (id) => {
  // 阻止事件冒泡，防止点击删除时触发 select-session
  emit('delete-session', id);
}

</script>

<style scoped>
.chat-sidebar-container {
  /* 确保侧边栏占满左侧全高 */
  height: 91vh; 
  width: 256px; /* 固定宽度，例如 260px */
  background-color: #2f3e4e; /* 深色背景，与主界面的浅色背景形成对比 */
  color: #e0e6ed;
  display: flex;
  flex-direction: column;
  box-shadow: 2px 0 6px rgba(0, 0, 0, 0.1);
  padding: 15px 10px;
}

/* 1. 新建对话按钮 */
.new-chat-area {
  padding: 0 10px 15px 10px;
  flex-shrink: 0; /* 不被压缩 */
}

.new-chat-btn {
  width: 100%;
  border-radius: 8px;
  background-color: #3b4c5e;
  border-color: #4c5d73;
  color: #fff;
  transition: all 0.2s;
}

.new-chat-btn:hover {
    background-color: #4c5d73;
    border-color: #6a7b8f;
}


/* 2. 会话列表 */
.session-list-wrapper {
  flex-grow: 1; /* 占据剩余空间 */
  overflow-x: hidden;
  padding: 0 5px;
}

.session-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 10px;
  margin-bottom: 5px;
  border-radius: 8px;
  cursor: pointer;
  background-color: transparent;
  transition: background-color 0.2s;
}

.session-item:hover {
  background-color: #3b4c5e;
}

.session-active {
  background-color: #409EFF !important; /* 激活项使用主色调 */
  color: #fff;
  font-weight: 600;
}

.session-active .icon-chat,
.session-active .session-time {
    color: #fff !important;
}


.session-info {
  display: flex;
  align-items: center;
  min-width: 0; /* 允许子元素被省略 */
  flex-grow: 1;
}

.icon-chat {
  margin-right: 10px;
  color: #909399; /* 默认图标颜色 */
}

.session-title {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 14px;
}

.session-actions {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-left: 10px;
    flex-shrink: 0;
}

.session-time {
    font-size: 12px;
    color: #909399;
}

.icon-delete {
    color: #f56c6c;
    opacity: 0; /* 默认隐藏 */
    transition: opacity 0.2s;
}

.session-item:hover .icon-delete {
    opacity: 1; /* 悬停时显示 */
}

.empty-list {
    text-align: center;
    margin-top: 50px;
    color: #909399;
    font-size: 14px;
}

/* 3. 底部 Footer */
.sidebar-footer {
    border-top: 1px solid #3b4c5e;
    padding-top: 10px;
    margin-top: 10px;
    text-align: center;
    color: #909399;
    font-size: 13px;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 8px;
}

</style>