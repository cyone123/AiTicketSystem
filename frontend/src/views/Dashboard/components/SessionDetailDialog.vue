<template>
  <el-dialog
    :model-value="visible"
    :title="sessionTitle"
    width="min(92vw, 800px)"
    destroy-on-close
    @update:model-value="$emit('update:visible', $event)"
    class="conversation-detail-dialog"
  >
    <el-scrollbar max-height="60vh" class="dialog-message-list">
      <div v-if="loading" class="loading-area">
        <el-icon :size="30" class="is-loading"><Loading /></el-icon>
        <p>正在加载历史记录...</p>
      </div>

      <div v-else>
        <div 
          v-for="(msg, index) in messages" 
          :key="index" 
          class="message-row"
          :class="{ 'message-user': msg.role === 'user', 'message-ai': msg.role === 'assistant' }"
        >
          <el-avatar 
            :icon="msg.role === 'user' ? User : Service" 
            :size="30"
            :class="msg.role === 'user' ? 'avatar-user' : 'avatar-ai'"
            shape="square"
          />
          
          <div class="message-content-wrapper">
            <div class="bubble">
              <div class="md-content" v-html="formatMessage(msg.content)"></div>
              
              <div v-if="msg.role === 'assistant'" class="feedback-status">
                <el-tag :type="getFeedbackTagType(msg.feedback)" size="small">
                  <el-icon style="margin-right: 4px;"><Check v-if="msg.feedback === 'HELPFUL'" /></el-icon>
                  {{ formatFeedback(msg.feedback) }}
                </el-tag>
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-scrollbar>

    <template #footer>
      <span class="dialog-footer">
        <el-button @click="$emit('update:visible', false)">关闭</el-button>
        <el-button type="danger" @click="$emit('force-delete')">强制删除会话</el-button>
      </span>
    </template>
  </el-dialog>
</template>

<script setup>
import {
  User,
  Service,
  Loading,
  Check
} from '@element-plus/icons-vue';
import MarkdownIt from 'markdown-it';
import DOMPurify from 'dompurify';

// ---------------- Props ----------------
defineProps({
  visible: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  sessionTitle: { type: String, default: '会话详情' },
  // 消息列表，结构与前端 ChatMessageDto 相似
  messages: {
    type: Array,
    default: () => []
  }
});

// ---------------- Emits ----------------
defineEmits(['update:visible', 'force-delete']);

// ---------------- 辅助方法 ----------------
// markdown 渲染 + DOMPurify 净化，消除 v-html 的 XSS 面
const md = new MarkdownIt({ breaks: true, linkify: true });
const formatMessage = (content) => DOMPurify.sanitize(md.render(content || ''));

const formatFeedback = (status) => {
  switch (status) {
    case 'HELPFUL':
      return '用户：有用';
    case 'NOT_HELPFUL':
      return '用户：无用';
    case 'NONE':
      return '暂无反馈';
    default:
      return '未知状态';
  }
};

const getFeedbackTagType = (status) => {
  switch (status) {
    case 'HELPFUL':
      return 'success';
    case 'NOT_HELPFUL':
      return 'danger';
    case 'NONE':
      return 'info';
    default:
      return 'info';
  }
};
</script>

<style scoped>
/* 消息列表容器 */
.dialog-message-list {
  padding: 0 10px;
}

/* 通用消息行 */
.message-row {
  display: flex;
  margin-bottom: 20px;
  align-items: flex-start;
}

/* 用户消息 */
.message-user {
  flex-direction: row-reverse; /* 右侧对齐 */
}

/* AI 消息 */
.message-ai {
  flex-direction: row; /* 左侧对齐 */
}

.avatar-user { background-color: #409EFF; }
.avatar-ai { background-color: #f56c6c; /* 管理员界面用不同的颜色区分 AI */ }

.message-content-wrapper {
  max-width: 85%;
  display: flex;
  flex-direction: column;
}

/* 用户消息内容居右 */
.message-user .message-content-wrapper {
  align-items: flex-end;
}

/* markdown 渲染内容（v-html 生成，需 :deep 穿透 scoped） */
.md-content :deep(p) {
  margin: 0 0 8px;
}

.md-content :deep(p:last-child) {
  margin-bottom: 0;
}

.md-content :deep(pre) {
  background: #f6f8fa;
  padding: 10px 12px;
  border-radius: 6px;
  overflow-x: auto;
  margin: 8px 0;
}

.md-content :deep(code) {
  font-family: Consolas, Monaco, 'Courier New', monospace;
  font-size: 13px;
}

/* 消息气泡 */
.bubble {
  padding: 12px 16px;
  border-radius: 10px;
  line-height: 1.6;
  font-size: 14px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08);
}

/* 用户气泡样式 */
.message-user .bubble {
  background-color: #d9ecff; /* 浅蓝色 */
  color: #303133;
  border-top-right-radius: 4px;
  margin-right: 10px;
}

/* AI 气泡样式 */
.message-ai .bubble {
  background-color: #fff;
  color: #303133;
  border-top-left-radius: 4px;
  margin-left: 10px;
}

/* 反馈状态 */
.feedback-status {
    margin-top: 8px;
    border-top: 1px dashed #e4e7ed;
    padding-top: 5px;
    font-size: 12px;
    display: flex;
    justify-content: flex-end; /* 靠右侧显示 */
}

/* 加载动画 */
.loading-area {
    text-align: center;
    padding: 50px 0;
    color: #909399;
}
.is-loading {
    animation: rotate 2s linear infinite;
}
@keyframes rotate {
    0% { transform: rotate(0deg); }
    100% { transform: rotate(360deg); }
}
</style>