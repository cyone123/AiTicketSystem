<template>
  <el-container class="app-container">
    <el-aside width="260px" class="chat-sidebar-wrapper">
      <ChatSidebar :conversationList="historySessions" :activeSessionId="currentSessionId" @new-chat="startNewSession"
        @select-session="loadSession" @delete-session="deleteSession" @rename-session="renameSession" />
    </el-aside>

    <el-container class="main-content-wrapper">
      <el-main class="chat-main">
        <div class="chat-container" ref="chatContainerRef">
          <div v-if="messages.length === 0" class="welcome-box">
            <h2>👋 您好，我是您的企业智能助手</h2>
            <p>我可以帮您处理业务、查询订单或提交工单。</p>
            <div class="suggestion-chips">
              <el-tag v-for="item in suggestions" :key="item" class="chip" effect="plain" round
                @click="fillInput(item)">
                {{ item }}
              </el-tag>
            </div>
          </div>

          <div v-for="(msg, index) in messages" :key="index" class="message-row"
            :class="{ 'message-user': msg.role === 'user', 'message-ai': msg.role === 'assistant' }">
            <el-avatar :icon="msg.role === 'user' ? UserFilled : Service"
              :class="msg.role === 'user' ? 'avatar-user' : 'avatar-ai'" shape="square" />

            <div class="message-content">
              <div class="bubble" :class="{ 'bubble-error': msg.error }">
                <div class="md-content" v-html="formatMessage(msg.content)"></div>
                <span v-if="msg.loading" class="cursor-blink">|</span>
                <span v-if="!msg.loading && msg.role === 'assistant'" class="feedback-button">
                  <el-button size="small" circle title="有帮助" @click="handleFeedback('HELPFUL', msg)"
                    :color="getFeedbackButtonColor(msg, 'HELPFUL')"><el-icon>
                      <Check />
                    </el-icon></el-button>
                </span>
                <span v-if="!msg.loading && msg.role === 'assistant'" class="feedback-button">
                  <el-button size="small" circle title="没帮助" @click="handleFeedback('NOT_HELPFUL', msg)"
                    :color="getFeedbackButtonColor(msg, 'NOT_HELPFUL')"><el-icon>
                      <Close />
                    </el-icon></el-button>
                </span>
              </div>
              <span class="time-stamp">{{ msg.time }}</span>
            </div>
          </div>
        </div>
      </el-main>

      <el-footer class="footer-input">
        <el-dialog v-model="ticketDialogVisible" title="创建工单" width="min(92vw, 480px)">
          <el-form :model="ticketForm">
            <el-form-item label="标题" label-position="top">
              <el-input v-model="ticketForm.title"></el-input>
            </el-form-item>
            <el-form-item label="内容" label-position="top">
              <el-input v-model="ticketForm.content" type="textarea" :autosize="{minRows: 5, maxRows: 10}"></el-input>
            </el-form-item>
          </el-form>
          <template #footer>
            <div class="dialog-footer">
              <el-button @click="ticketDialogVisible = false">取消</el-button>
              <el-button type="primary" @click="handleCreateTicket">提交</el-button>
            </div>
          </template>
        </el-dialog>

        <div class="input-wrapper">
          <div class="input-toolbar">
            <el-select v-model="currentModelId" placeholder="选择模型" size="small" style="width: 180px">
              <template v-for="item in modelList" :key="item.modelId">
                <el-option :label="item.modelName" :value="item.modelId" v-if="item.status === 1"/>
              </template>
            </el-select>
            <el-tooltip content="开启后将搜索互联网实时信息" placement="top">
              <div class="search-switch">
                <el-switch v-model="isWebSearch" inline-prompt active-text="联网搜索" inactive-text="本地知识库"
                  style="--el-switch-on-color: #13ce66" />
              </div>
            </el-tooltip>
            <div class="toolbar-spacer"></div>
            <el-button size="small" plain type="primary" @click="ticketDialogVisible = true">创建工单</el-button>
          </div>

          <el-input v-model="inputMessage" type="textarea" :autosize="{ minRows: 2, maxRows: 6 }"
            placeholder="请输入您的问题，例如：帮我查一下最近的订单...（Shift+Enter 换行）" @keydown.enter.exact.prevent="sendMessage" resize="none"
            class="custom-textarea" />

          <div class="input-actions">
            <el-button v-if="isGenerating" type="danger" @click="stopGenerating">
              停止
            </el-button>
            <el-button v-else type="primary" :disabled="!inputMessage.trim()" @click="sendMessage">
              <el-icon>
                <Position />
              </el-icon> 发送
            </el-button>
          </div>
        </div>
      </el-footer>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref, nextTick, onMounted, onUnmounted, reactive } from 'vue';
import { UserFilled, Check, Close, Service, Position } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import MarkdownIt from 'markdown-it';
import DOMPurify from 'dompurify';
import ChatSidebar from '@/views/Layout/components/ChatSidebar.vue'
import { useUserStore } from '@/stores/userStore';
import { useModelStore } from '@/stores/modelStore'
import { startNewSessionAPI } from '@/apis/session';
import { getHistorySessionsAPI, getSessionMessagesAPI, deleteSessionAPI, updateSessionTimeAPI, updateSessionTitleAPI } from '@/apis/session';
import { sendFeedbackAPI } from '@/apis/messageFeedback';
import { createNewTicketAPI } from '@/apis/ticket';

// --- 状态定义 ---
const inputMessage = ref('');
const isWebSearch = ref(false);
const isGenerating = ref(false);
const chatContainerRef = ref(null);
const messages = ref([]);
const sessionId = ref('')
const memoryId = ref('');
const userStore = useUserStore()
const modelStore = useModelStore()
const uesrId = ref(0)
const modelList = ref([])
const currentModelId = ref('default')

const ticketDialogVisible = ref(false)
const ticketForm = reactive({
  title: '',
  content: '',
})

const suggestions = [
  "查一下我最近的订单状态",
  "公司电脑坏了，怎么申请维修？",
  "帮我创建一个采购工单",
  "年假还有多少天？"
];

const historySessions = ref([]);
const currentSessionId = ref('0');

// --- 侧边栏事件处理 ---
const getHistorySessions = async () => {
  uesrId.value = userStore.userInfo?.userId
  const res = await getHistorySessionsAPI(uesrId.value)
  historySessions.value = res.data
}

const startNewSession = async () => {
    // 切走前先中止在途的流式回复
    stopGenerating()
    messages.value = []
    sessionId.value = Date.now().toString();
    currentSessionId.value = sessionId.value;
    try {
      await startNewSessionAPI({id: sessionId.value, userId: uesrId.value})
      await getHistorySessions()
      return true
    } catch {
      // 创建失败则回到"未选中会话"状态，错误提示已由拦截器弹出
      currentSessionId.value = '0'
      return false
    }
};

const loadSession = async (id) => {
    // 切走前先中止在途的流式回复，避免旧流继续占用生成状态
    stopGenerating()
    currentSessionId.value = id;
    const res = await getSessionMessagesAPI(uesrId.value, id)
    messages.value = res.data
    scrollToBottom(true)
};

const renameSession = async (id) => {
  const session = historySessions.value.find(s => String(s.id) === String(id))
  let value
  try {
    ({ value } = await ElMessageBox.prompt('请输入新的会话标题', '重命名会话', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValue: session?.title || '',
      inputValidator: (v) => {
        const title = (v || '').trim()
        if (!title) return '标题不能为空'
        if (title.length > 50) return '标题不能超过 50 个字符'
        return true
      }
    }))
  } catch {
    return // 用户取消
  }
  const title = value.trim()
  await updateSessionTitleAPI(uesrId.value, id, title)
  if (session) session.title = title
  ElMessage.success('标题已更新')
};

const deleteSession = async (id) => {
  ElMessageBox.confirm(
    '确认删除会话吗',
    '警告',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'primary',
    }
  ).then(async () => {
    await deleteSessionAPI(uesrId.value, id)
    getHistorySessions()
    if (id === currentSessionId.value){
      // 删除的是当前会话：中止在途流，并回到"未选中"状态，避免后续消息写进已删除的会话
      stopGenerating()
      messages.value = []
      currentSessionId.value = '0'
    }
    ElMessage({
      type: 'success',
      message: '删除成功',
    })
  }).catch(() => {})
};


// --- 核心逻辑 ---

onMounted(() => {
  setTimeout(async () => {
    getHistorySessions()
    //获取model列表
    await modelStore.getModelList()
    modelList.value = modelStore.modelList
  },200);
})

onUnmounted(() => {
  stopGenerating()
})

// 流式请求的中止控制器；停止按钮 / 切换会话 / 组件卸载时统一走 stopGenerating
let abortController = null

const stopGenerating = () => {
  abortController?.abort()
}

// 1. 发送消息
const sendMessage = async () => {
  // 校验必须在任何副作用（建会话、更新时间）之前
  const text = inputMessage.value.trim();
  if (!text || isGenerating.value) return;

  let firstFlag = false;
  if (currentSessionId.value === '0') {
    const created = await startNewSession()
    if (!created) return
    firstFlag = true
  } else {
    // 更新会话时间失败不应阻塞发送
    updateSessionTimeAPI(uesrId.value, currentSessionId.value).catch(() => {})
  }

  // 添加用户消息
  messages.value.push({
    role: 'user',
    content: text,
    time: getCurrentTime()
  });

  inputMessage.value = '';
  scrollToBottom(true);

  isGenerating.value = true;

  // 添加一个空的 AI 消息占位；aiMessageIndex 与后端一致：会话内 AI 消息的序号（0 起）
  messages.value.push({
    role: 'assistant',
    content: '',
    feedback: 'NONE',
    aiMessageIndex: messages.value.filter(m => m.role === 'assistant').length,
    error: false,
    loading: true,
    time: getCurrentTime()
  });
  // 必须持有数组内的响应式代理来接收流内容；即使 loadSession 整体替换了
  // messages，这个引用也只指向被换下的旧消息对象，不会串写到其他会话
  const liveMsg = messages.value[messages.value.length - 1];

  memoryId.value = uesrId.value + ':' + currentSessionId.value
  abortController = new AbortController()
  try {
    const endpoint = isWebSearch.value ? '/api/chat/webSearch' : '/api/chat';
    const params = new URLSearchParams({
      memoryId: memoryId.value,
      userMessage: text,
      modelId: currentModelId.value
    });
    const response = await fetch(`${endpoint}?${params.toString()}`, {
      method: 'GET',
      headers: { 'Authorization': userStore.userInfo?.token },
      signal: abortController.signal
    });
    if (response.status === 401) throw new Error('登录已过期，请重新登录');
    if (!response.ok || !response.body) throw new Error(`请求失败（HTTP ${response.status}）`);

    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      // 防御性过滤 token 统计哨兵（后端已过滤，这里做双保险）
      const chunk = decoder.decode(value, { stream: true }).replace(/__TOKEN_USAGE__\d*/g, '');
      if (chunk) {
        liveMsg.content += chunk;
        scrollToBottom();
      }
    }
  } catch (e) {
    if (e.name === 'AbortError') {
      liveMsg.content += (liveMsg.content ? '\n' : '') + '（已停止生成）';
    } else {
      liveMsg.error = true;
      if (!liveMsg.content) liveMsg.content = '回复失败：' + (e.message || '请稍后重试');
      ElMessage.error(e.message || 'AI 回复失败，请稍后重试');
    }
  } finally {
    liveMsg.loading = false;
    isGenerating.value = false;
    abortController = null;
  }

  // 新会话首条消息后，用问题内容更新会话标题：先本地即时显示，再持久化到后端
  if (firstFlag) {
    const title = text.length > 20 ? text.slice(0, 20) + '…' : text;
    const session = historySessions.value.find(s => String(s.id) === String(currentSessionId.value));
    if (session) session.title = title;
    updateSessionTitleAPI(uesrId.value, currentSessionId.value, title).catch(() => {});
  }
};

// 3. 辅助功能
// 流式输出时只在用户位于底部附近才自动跟随，避免把正在回看历史的用户拽回底部；
// force 用于发送消息、切换会话等必须回底部的场景
const scrollToBottom = async (force = false) => {
  await nextTick();
  const el = chatContainerRef.value;
  if (!el) return;
  const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
  if (force || nearBottom) {
    el.scrollTop = el.scrollHeight;
  }
};

const getCurrentTime = () => {
  const now = new Date();
  return `${now.getHours().toString().padStart(2, '0')}:${now.getMinutes().toString().padStart(2, '0')}`;
};

const fillInput = (text) => {
  inputMessage.value = text;
};

// markdown 渲染 + DOMPurify 净化：AI 输出的代码块/列表正常展示，
// 同时消除 v-html 的 XSS 面（md 默认 html:false，用户输入的 HTML 会被转义）
const md = new MarkdownIt({ breaks: true, linkify: true });
const formatMessage = (content) => DOMPurify.sanitize(md.render(content || ''));

// 直接操作消息对象本身，不再用「行下标*2+1」推算位置（有系统消息或结构变化时会错位）
const handleFeedback = async (type, msg) => {
  if (msg.aiMessageIndex == null) return
  const newType = msg.feedback === type ? 'NONE' : type
  const prev = msg.feedback
  msg.feedback = newType
  try {
    await sendFeedbackAPI(uesrId.value, currentSessionId.value, msg.aiMessageIndex, newType)
    ElMessage.success(newType === 'NONE' ? '已取消反馈' : '反馈成功')
  } catch {
    // 提交失败回滚本地状态，错误提示已由拦截器弹出
    msg.feedback = prev
  }
}

function getFeedbackButtonColor(msg, type){
  if (msg.feedback !== type) return ''
  return type === 'HELPFUL' ? '#67C23A' : '#F56C6C'
}

const handleCreateTicket = async () => {
  await createNewTicketAPI({title: ticketForm.title, content: ticketForm.content, userId: uesrId.value})
  ticketDialogVisible.value = false
  ElMessage.success('工单创建成功！')
}

</script>

<style scoped>
.chat-sidebar-wrapper {
  padding: 0 !important;
  /* 确保 el-aside 没有默认 padding */
}

.app-container {
  /* 高度由父级 Layout（100dvh flex）分配，不再用 vh 硬拼 */
  flex: 1;
  min-height: 0;
  background-color: var(--canvas);
  display: flex;
  flex-direction: row;
}

/* --- 聊天主体 --- */
.chat-main {
  flex: 1;
  overflow: hidden;
  /* 防止外层滚动 */
  padding: 0;
  display: flex;
  justify-content: center;
}

.chat-container {
  height: 100%;
  width: 100%;
  max-width: 900px;
  /* 限制最大宽度，阅读体验更好 */
  padding: 20px;
  overflow-y: auto;
  scroll-behavior: smooth;
}

/* 欢迎页 */
.welcome-box {
  text-align: center;
  margin-top: 100px;
  color: #606266;
}

.welcome-box h2 {
  color: #303133;
  margin-bottom: 10px;
}

.suggestion-chips {
  margin-top: 30px;
  display: flex;
  justify-content: center;
  gap: 15px;
  flex-wrap: wrap;
}

.chip {
  cursor: pointer;
  padding: 8px 15px;
  height: auto;
  font-size: 14px;
  transition: all 0.3s;
}

.chip:hover {
  background-color: var(--el-color-primary-light-9);
  color: var(--brand-primary);
  transform: translateY(-2px);
}

/* 消息气泡样式 */
.message-row {
  display: flex;
  margin-bottom: 25px;
  align-items: flex-start;
}

.message-user {
  flex-direction: row-reverse;
}

.avatar-user,
.avatar-ai {
  flex-shrink: 0;
  margin: 0 10px;
}

.avatar-user {
  background-color: var(--brand-primary);
}

.avatar-ai {
  background-color: var(--surface-dark);
}

.message-content {
  max-width: 70%;
  display: flex;
  flex-direction: column;
}

.message-user .message-content {
  align-items: flex-end;
}

.bubble {
  padding: 12px 16px;
  border-radius: 12px;
  line-height: 1.6;
  font-size: 15px;
  position: relative;
  word-break: break-word;
}

/* 用户气泡颜色 */
.message-user .bubble {
  background-color: var(--brand-primary);
  color: #fff;
  border-top-right-radius: 2px;
}

/* AI 气泡颜色 */
.message-ai .bubble {
  background-color: #fff;
  color: #303133;
  box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.05);
  border-top-left-radius: 2px;
}

/* 回复失败的气泡 */
.message-ai .bubble-error {
  color: #c45656;
  border: 1px solid #fbc4c4;
  background-color: #fef0f0;
}

.time-stamp {
  font-size: 12px;
  color: #909399;
  margin-top: 5px;
  padding: 0 5px;
}

/* 打字机光标 */
.cursor-blink {
  animation: blink 1s step-end infinite;
  font-weight: bold;
}

@keyframes blink {
  50% {
    opacity: 0;
  }
}

.feedback-button {
  margin-right: 8px;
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

.md-content :deep(ul),
.md-content :deep(ol) {
  padding-left: 20px;
  margin: 8px 0;
}

/* 用户气泡是蓝底白字，代码块底色单独适配 */
.message-user .md-content :deep(pre) {
  background: rgba(255, 255, 255, 0.15);
}

/* --- 底部输入栏 --- */
.footer-input {
  background: #fff;
  border-top: 1px solid #e4e7ed;
  padding: 12px 20px 16px;
  height: auto;
  flex-shrink: 0;
  display: flex;
  justify-content: center;
}

.input-wrapper {
  width: 100%;
  max-width: 900px;
  background: #f4f6f8;
  border-radius: 16px;
  padding: 10px 15px;
  border: 1px solid transparent;
  transition: border 0.3s;
}

.input-wrapper:focus-within {
  border-color: var(--brand-primary);
  background: #fff;
  box-shadow: 0 0 10px rgba(14, 124, 114, 0.12);
}

.input-toolbar {
  margin-bottom: 6px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.toolbar-spacer {
  flex: 1;
}

.input-actions {
  margin-top: 8px;
  display: flex;
  justify-content: flex-end;
}

/* 穿透 Element Plus 的 Input 样式 */
:deep(.custom-textarea .el-textarea__inner) {
  box-shadow: none !important;
  background: transparent !important;
  padding: 5px 0;
  font-size: 16px;
  border: none !important;
  resize: none;

}
</style>
