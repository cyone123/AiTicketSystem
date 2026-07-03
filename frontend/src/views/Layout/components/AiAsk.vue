<template>
  <el-container class="app-container">
    <el-aside width="260px" class="chat-sidebar-wrapper">
      <ChatSidebar :conversationList="historySessions" :activeSessionId="currentSessionId" @new-chat="startNewSession"
        @select-session="loadSession" @delete-session="deleteSession" />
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
              <div class="bubble">
                <p v-html="formatMessage(msg.content)"></p>
                <span v-if="msg.loading" class="cursor-blink">|</span>
                <span v-if="!msg.loading && msg.role === 'assistant' " class="feedback-button">
                  <el-button size="small" @click="hanldeFeedback('HELPFUL', msg.aiMessageIndex)" circle
                    :color="getFeedbackButtonColor(index, 'HELPFUL')"><el-icon>
                      <Check />
                    </el-icon></el-button>
                </span>
                <span v-if="!msg.loading && msg.role === 'assistant' " class="feedback-button">
                  <el-button size="small" @click="hanldeFeedback('NOT_HELPFUL', msg.aiMessageIndex)" circle
                    :color="getFeedbackButtonColor(index, 'NOT_HELPFUL')"><el-icon>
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
        <el-dialog v-model="ticketDialogVisible" title="创建工单" width="50vh">
          <el-form v-model="ticketForm">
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

        <el-select v-model="currentModelId" placeholder="Select" style="width: 240px">
          <template v-for="item in modelList" :key="item.modelName">
            <el-option :label="item.modelName" :value="item.modelId" v-if="item.status === 1"/>
          </template>
        </el-select>
        

        <el-button class="createTicketButton" type="primary" @click="ticketDialogVisible = true">创建工单</el-button>

        <div class="input-wrapper">
          <div class="input-toolbar">
            <el-tooltip content="开启后将搜索互联网实时信息" placement="top">
              <div class="search-switch">
                <el-switch v-model="isWebSearch" inline-prompt active-text="联网搜索" inactive-text="本地知识库"
                  style="--el-switch-on-color: #13ce66" />
              </div>
            </el-tooltip>
          </div>

          <el-input v-model="inputMessage" type="textarea" :autosize="{ minRows: 2, maxRows: 6 }"
            placeholder="请输入您的问题，例如：帮我查一下最近的订单..." @keydown.enter.prevent="sendMessage" resize="none"
            class="custom-textarea" />

          <el-button type="primary" class="send-btn" :disabled="!inputMessage.trim() || isGenerating"
            @click="sendMessage">
            <el-icon>
              <Position />
            </el-icon> 发送
          </el-button>
        </div>
      </el-footer>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref, nextTick, onMounted, reactive, computed } from 'vue';
import { UserFilled, Check, Close, Service, Position } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';
import ChatSidebar from '@/views/Layout/components/ChatSidebar.vue'
import { useUserStore } from '@/stores/userStore';
import { useModelStore } from '@/stores/modelStore'
import { startNewSessionAPI } from '@/apis/session';
import { getHistorySessionsAPI, getSessionMessagesAPI, deleteSessionAPI, updateSessionTimeAPI } from '@/apis/session';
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

const historySessions = ref([
    { id: 1, title: '帮我查一下最近的订单', updateTime: '2025-11-29 10:30' },
    { id: 2, title: '如何提交 IT 故障工单', updateTime: '2025-11-28 15:45' },
    // ... 更多历史记录
]);
const currentSessionId = ref('0');

// --- 侧边栏事件处理 ---
const getHistorySessions = async () => {
  uesrId.value = userStore.userInfo?.userId
  const res = await getHistorySessionsAPI(uesrId.value)
  historySessions.value = res.data
}

const startNewSession = async () => {
    // 1. 调用后端 API 创建新会话
    // 2. 成功后，更新 currentSessionId 和 historySessions
    messages.value = []
    sessionId.value = Date.now().toString();
    console.log("开始新的对话");
    currentSessionId.value = sessionId.value; 
    let res = await startNewSessionAPI({id: sessionId.value, userId: uesrId.value})
    res = await getHistorySessions()
    //新建后激活会话
};

const loadSession = async (id) => {
    // 1. 调用后端 API 加载该会话的历史消息
    // 2. 更新主界面的 messages 列表
    currentSessionId.value = id;
    console.log(`加载会话 ID: ${id}`);
    const res = await getSessionMessagesAPI(uesrId.value, id)
    messages.value = res.data
    scrollToBottom()
};

const deleteSession = async (id) => {
  // 1. 调用后端 API 删除该会话
  // 2. 成功后，从 historySessions 列表中移除
  ElMessageBox.confirm(
    '确认删除会话吗',
    '警告',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'primary',
    }
  ).then(async () => {
    console.log(`删除会话 ID: ${id}，并刷新列表`);
    await deleteSessionAPI(uesrId.value, id)
    getHistorySessions()
    if (id === currentSessionId.value){
      messages.value = []
    }
    ElMessage({
      type: 'success',
      message: '删除成功',
    })
  })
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

// 1. 发送消息
const sendMessage = async () => {
  let firstFlag = false;
  if (currentSessionId.value === '0') {
    await startNewSession()
    firstFlag = true
  }else {
    console.log('发送更新会话时间请求..')
    await updateSessionTimeAPI(uesrId.value, currentSessionId.value)
  }
  const text = inputMessage.value.trim();
  if (!text || isGenerating.value) return;

  // 添加用户消息
  messages.value.push({
    role: 'user',
    content: text,
    time: getCurrentTime()
  });

  inputMessage.value = '';
  scrollToBottom();

  // 模拟 AI 思考并开始流式输出
  isGenerating.value = true;

  // 添加一个空的 AI 消息占位
  const aiMsgIndex = messages.value.length;
  messages.value.push({
    role: 'assistant',
    content: '',
    feedback: '',
    loading: true,
    time: getCurrentTime()
  });

  memoryId.value = uesrId.value + ':' + currentSessionId.value
  let response;
  if (isWebSearch.value) {
    response = await fetch(`/api/chat/webSearch?memoryId=${memoryId.value}&userMessage=${text}&modelId=${currentModelId.value}`, {
      method: 'GET',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': userStore.userInfo?.token
      }
    });
  } else {
    response = await fetch(`/api/chat?memoryId=${memoryId.value}&userMessage=${text}&modelId=${currentModelId.value}`, {
      method: 'GET',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': userStore.userInfo?.token
      }
    });
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    const chunk = decoder.decode(value);
    // 将 chunk 追加到当前消息中
    messages.value[aiMsgIndex].content += chunk;
    scrollToBottom();
  }
  isGenerating.value = false;
  messages.value[aiMsgIndex].loading = false;

  //如果是新会话第一次消息，需要更新会话title
  if (firstFlag) {
    
  }
};

// 3. 辅助功能
const scrollToBottom = async () => {
  await nextTick();
  if (chatContainerRef.value) {
    chatContainerRef.value.scrollTop = chatContainerRef.value.scrollHeight;
  }
};

const getCurrentTime = () => {
  const now = new Date();
  return `${now.getHours().toString().padStart(2, '0')}:${now.getMinutes().toString().padStart(2, '0')}`;
};

const fillInput = (text) => {
  inputMessage.value = text;
};

const formatMessage = (content) => {
  // 简单的换行处理，实际建议使用 markdown-it
  return content.replace(/\n/g, '<br/>');
};

const hanldeFeedback = async (type, aiMessageindex) => {
  const messageIndex = aiMessageindex*2 + 1;
  if (messages.value[messageIndex]?.feedback === type){
    type = 'NONE'
  }
  messages.value[messageIndex].feedback = type
  const res = await sendFeedbackAPI(uesrId.value, currentSessionId.value, aiMessageindex, type)
  ElMessage.success('反馈成功')
}

function getFeedbackButtonColor(i, type){
  if (type === 'HELPFUL') {
    return messages.value[i].feedback === 'HELPFUL' ? 'green' : ''
  } else {
    return messages.value[i].feedback === 'NOT_HELPFUL' ? 'red' : ''
  }
}

const handleCreateTicket = async () => {
  const res =  await createNewTicketAPI({title: ticketForm.title, content: ticketForm.content, userId: uesrId.value})
  ticketDialogVisible.value = false
  ElMessage.success('工单创建成功！')
}

</script>

<style>
/* --- 全局布局 --- */
/* 
.main-content-wrapper {
    
} */

.chat-sidebar-wrapper {
  padding: 0 !important;
  /* 确保 el-aside 没有默认 padding */
  width: 293px;
}

.app-container {
  height: 94vh;
  background-color: #f4f6f8;
  /* 现代感的浅灰背景 */
  display: flex;
  flex-direction: row;
}


.logo {
  display: flex;
  align-items: center;
  gap: 10px;
}

.nav-menu {
  border-bottom: none;
  width: 400px;
  justify-content: flex-end;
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
  background-color: #ecf5ff;
  color: #409eff;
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
  background-color: #409EFF;
}

.avatar-ai {
  background-color: #00bfa5;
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
  background-color: #409EFF;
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

/* --- 底部输入栏 --- */
.createTicketButton {
  position: relative;
  top: 60px;
}

.footer-input {
  background: #fff;
  border-top: 1px solid #e4e7ed;
  padding: 20px;
  height: 200px;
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
  position: relative;
}

.input-wrapper:focus-within {
  border-color: #409EFF;
  background: #fff;
  box-shadow: 0 0 10px rgba(64, 158, 255, 0.1);
}

.input-toolbar {
  margin-bottom: 5px;
  display: flex;
  align-items: center;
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

.send-btn {
  position: absolute;
  bottom: 67px;
  right: 28px;
  border-radius: 8px;
}
</style>
