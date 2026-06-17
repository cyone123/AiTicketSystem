<template>
  <div class="statistics-dashboard-page">
    <el-row :gutter="20" class="data-cards">
      
      <el-col :span="6">
        <el-card shadow="hover" class="metric-card messages-card">
          <el-icon :size="40" class="icon-chat"><ChatLineRound /></el-icon>
          <div class="content">
            <span class="label">累计会话消息数</span>
            <span class="value">{{ formatNumber(stats.totalMessages) }}</span>
          </div>
        </el-card>
      </el-col>

      <el-col :span="6">
        <el-card shadow="hover" class="metric-card tickets-card">
          <el-icon :size="40" class="icon-ticket"><Tickets /></el-icon>
          <div class="content">
            <span class="label">待处理工单数量</span>
            <span class="value">{{ formatNumber(stats.pendingTickets) }}</span>
          </div>
        </el-card>
      </el-col>

      <el-col :span="6">
        <el-card shadow="hover" class="metric-card tokens-card">
          <el-icon :size="40" class="icon-token"><Coin /></el-icon>
          <div class="content">
            <span class="label">总 Token 消耗量</span>
            <span class="value">{{ formatNumber(stats.totalTokens) }}</span>
          </div>
        </el-card>
      </el-col>
      
       <el-col :span="6">
        <el-card shadow="hover" class="metric-card users-card">
          <el-icon :size="40" class="icon-user"><User /></el-icon>
          <div class="content">
            <span class="label">活跃用户数</span>
            <span class="value">{{ formatNumber(stats.activeUsers) }}</span>
          </div>
        </el-card>
      </el-col>

    </el-row>

    <el-row :gutter="20" class="chart-section">
      
      <el-col :span="16">
        <el-card shadow="always">
          <h3>🚀 Token 消耗趋势 (近 10 天)</h3>
          <div id="token-chart-placeholder" class="chart-placeholder">
            <!-- <p class="chart-hint">Placeholder for Token Consumption Line Chart</p> -->
          </div>
        </el-card>
      </el-col>

      <el-col :span="8">
        <el-card shadow="always">
          <h3>👍 用户反馈评价</h3>
          <div class="feedback-display">
            <div class="feedback-item">
              <span class="feedback-label helpful">有用评价 ({{ stats.feedback.helpful }})</span>
              <el-progress 
                :percentage="stats.feedback.helpful" 
                :show-text="false"
                :stroke-width="14"
                status="success"
              />
            </div>
            <div class="feedback-item">
              <span class="feedback-label not-helpful">无用评价 ({{ stats.feedback.notHelpful }})</span>
              <el-progress 
                :percentage="stats.feedback.notHelpful" 
                :show-text="false"
                :stroke-width="14"
                status="exception"
              />
            </div>
             <div class="feedback-summary">
                <el-tag type="success" size="large">满意度：{{ stats.feedback.helpful/(stats.feedback.notHelpful+stats.feedback.helpful)*100.00 }}%</el-tag>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

  </div>
</template>

<script setup>
import { onMounted, onUnmounted, ref } from 'vue';
import { 
  Coin, 
  ChatLineRound, 
  Tickets, 
  User, 
  StarFilled 
} from '@element-plus/icons-vue';
import { getStatisticsAPI } from '@/apis/messageFeedback';
import * as echarts from 'echarts';

/* onMounted(() => connectWebsocket())
onUnmounted(() => disconnectWebsocket()) 

 let ws = null
const connectWebsocket = () => {
  ws = new WebSocket('ws://localhost:8080/ws')
  ws.onopen = () => {
    console.log('成功连接到websocket服务器')
  }
  ws.onmessage = (event) => {
    const data = JSON.parse(event.data)
    handleWebSocketMessage(data)
  } 
}

const handleWebSocketMessage = (data) => {
  stats.value = data
}

const disconnectWebsocket = () => {
  if (ws){
    ws.close()
  }
} */

let timer = null
async function poll(){
  try {
    await getStatistics()
    initTokenChart()
  } catch (error) {
    
  } finally {
    timer = setTimeout(poll, 10000)
  }
}

const getStatistics = async () => {
  const res = await getStatisticsAPI()
  stats.value = res.data
}

onMounted(() => {
  poll()

})
onUnmounted(() => clearTimeout(timer))

// ----------------------------------------------------
// 模拟统计数据 (需要对接后端 API 实时获取)
// ----------------------------------------------------
const stats = ref({
  totalMessages: 0,
  pendingTickets: 0,
  totalTokens: 0,
  activeUsers: 0,
  feedback: {
    helpful: 0, // 满意度 85%
    notHelpful: 0
  },
  // 模拟图表数据点
  tokenChartData: {dateList: [], usageList: []}
});

// ----------------------------------------------------
// 格式化数字，增加千位分隔符
// ----------------------------------------------------
const formatNumber = (num) => {
  if (!num) return 0;
  return num.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',');
};

// ----------------------------------------------------
// ⚠️ 实际项目中，在这里调用后端 API 获取数据，并在 mounted 或 onMounted 中初始化图表
// ----------------------------------------------------

const initTokenChart = () => {
  const chartDom = document.getElementById('token-chart-placeholder');
  const myChart = echarts.init(chartDom);
  var option = {
    xAxis: {
      type: 'category',
      data: stats.value.tokenChartData.dateList
    },
    yAxis: {
      type: 'value'
    },
    series: [
      {
        data: stats.value.tokenChartData.usageList,
        type: 'line',
        smooth: true
      }
    ]
  };
  myChart.setOption(option);
};

</script>

<style scoped>
.statistics-dashboard-page {
  padding: 20px;
}

/* 顶部数据卡片样式 */
.data-cards {
  margin-bottom: 20px;
}

.metric-card {
  height: 120px;
  display: flex;
  align-items: center;
  padding: 20px;
  border-radius: 8px;
}

.metric-card:hover {
    transform: translateY(-3px);
    box-shadow: 0 4px 10px rgba(0, 0, 0, 0.1);
}

.metric-card .content {
  margin-left: 15px;
  display: flex;
  flex-direction: column;
}

.metric-card .label {
  font-size: 14px;
  color: #606266;
  margin-bottom: 5px;
}

.metric-card .value {
  font-size: 28px;
  font-weight: bold;
}

/* 为不同卡片设置主题色 */
.icon-chat { color: #409EFF; }
.icon-ticket { color: #E6A23C; }
.icon-token { color: #67C23A; }
.icon-user { color: #909399; }

/* 图表区域 */
.chart-section h3 {
    margin-top: 0;
    margin-bottom: 15px;
    font-size: 18px;
    color: #303133;
}

.chart-placeholder {
  height: 300px; /* 预留给 ECharts 的高度 */
  display: flex;
  justify-content: center;
  align-items: center;
  background-color: #f7f9fa;
  border-radius: 4px;
}

.chart-hint {
    color: #909399;
    font-style: italic;
}

/* 反馈评价区域 */
.feedback-display {
    display: flex;
    flex-direction: column;
    justify-content: space-around;
    height: 280px;
    padding: 10px 0;
}
.feedback-item {
    margin-bottom: 15px;
}
.feedback-label {
    display: block;
    margin-bottom: 5px;
    font-size: 14px;
    font-weight: 500;
}
.helpful { color: #67C23A; }
.not-helpful { color: #F56C6C; }

.feedback-summary {
    text-align: center;
    margin-top: 20px;
}
</style>