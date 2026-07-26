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
                :percentage="feedbackPercent('helpful')"
                :show-text="false"
                :stroke-width="14"
                status="success"
              />
            </div>
            <div class="feedback-item">
              <span class="feedback-label not-helpful">无用评价 ({{ stats.feedback.notHelpful }})</span>
              <el-progress
                :percentage="feedbackPercent('notHelpful')"
                :show-text="false"
                :stroke-width="14"
                status="exception"
              />
            </div>
             <div class="feedback-summary">
                <el-tag :type="satisfaction === null ? 'info' : 'success'" size="large">
                  {{ satisfaction === null ? '暂无反馈数据' : `满意度：${satisfaction}%` }}
                </el-tag>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="20" class="chart-section">
      <el-col :span="24">
        <el-card shadow="always">
          <h3>⏱️ 主对话响应延迟趋势 (近 10 天，单位 ms)</h3>
          <div id="latency-chart-placeholder" class="chart-placeholder"></div>
        </el-card>
      </el-col>
    </el-row>

  </div>
</template>

<script setup>
import { onMounted, onUnmounted, ref, computed } from 'vue';
import {
  Coin,
  ChatLineRound,
  Tickets,
  User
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
    initLatencyChart()
  } catch {
    // 单次轮询失败不打断轮询循环，错误提示已由 axios 拦截器弹出
  } finally {
    timer = setTimeout(poll, 10000)
  }
}

const getStatistics = async () => {
  const res = await getStatisticsAPI()
  stats.value = res.data
}

// 窗口缩放时同步图表尺寸
const handleResize = () => {
  tokenChart?.resize()
  latencyChart?.resize()
}

// 标签页隐藏时暂停轮询，可见时立即恢复，避免后台空转
const handleVisibilityChange = () => {
  clearTimeout(timer)
  if (!document.hidden) {
    poll()
  }
}

onMounted(() => {
  poll()
  window.addEventListener('resize', handleResize)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})
onUnmounted(() => {
  clearTimeout(timer)
  window.removeEventListener('resize', handleResize)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  tokenChart?.dispose()
  latencyChart?.dispose()
  tokenChart = null
  latencyChart = null
})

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
  tokenChartData: {dateList: [], usageList: []},
  latencyChartData: {
    dateList: [],
    avgTtftMsList: [],
    p95TtftMsList: [],
    avgTotalMsList: [],
    p95TotalMsList: [],
    sampleCountList: []
  }
});

// 满意度：无反馈时返回 null（显示"暂无"而不是 NaN%），有反馈时保留一位小数
const satisfaction = computed(() => {
  const { helpful, notHelpful } = stats.value.feedback
  const total = helpful + notHelpful
  return total ? (helpful / total * 100).toFixed(1) : null
})

// el-progress 需要的是百分比占比，不是原始计数
const feedbackPercent = (key) => {
  const { helpful, notHelpful } = stats.value.feedback
  const total = helpful + notHelpful
  if (!total) return 0
  return Math.round((key === 'helpful' ? helpful : notHelpful) / total * 100)
}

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

// 轮询每 10s 重绘一次，实例必须复用，否则每次 init 都会在同一个 DOM 上叠一个新实例
let tokenChart = null;
let latencyChart = null;

const initTokenChart = () => {
  const chartDom = document.getElementById('token-chart-placeholder');
  if (!chartDom) return;
  if (!tokenChart || tokenChart.isDisposed()) {
    tokenChart = echarts.init(chartDom);
  }
  const myChart = tokenChart;
  var option = {
    color: ['#0E7C72'],
    tooltip: { trigger: 'axis' },
    grid: { left: 60, right: 30, top: 30, bottom: 40 },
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
        smooth: true,
        areaStyle: { opacity: 0.08 }
      }
    ]
  };
  myChart.setOption(option);
};

const initLatencyChart = () => {
  const chartDom = document.getElementById('latency-chart-placeholder');
  if (!chartDom) return;
  if (!latencyChart || latencyChart.isDisposed()) {
    latencyChart = echarts.init(chartDom);
  }
  const latency = stats.value.latencyChartData || {};
  const series = [
    { name: '首token延迟 均值', data: latency.avgTtftMsList },
    { name: '首token延迟 P95', data: latency.p95TtftMsList },
    { name: '总耗时 均值', data: latency.avgTotalMsList },
    { name: '总耗时 P95', data: latency.p95TotalMsList }
  ].map(item => ({
    name: item.name,
    // 后端对无样本的日期返回 null，connectNulls 保持折线连续
    data: item.data || [],
    type: 'line',
    smooth: true,
    connectNulls: true
  }));

  latencyChart.setOption({
    // TTFT 一对青瓷色，总耗时一对琥珀色，均值深/P95 浅
    color: ['#0E7C72', '#66B8B0', '#D97706', '#E8B064'],
    tooltip: { trigger: 'axis', valueFormatter: value => (value == null ? '无样本' : `${value} ms`) },
    legend: { data: series.map(item => item.name) },
    grid: { left: 60, right: 30, top: 50, bottom: 40 },
    xAxis: { type: 'category', data: latency.dateList || [] },
    yAxis: { type: 'value', axisLabel: { formatter: '{value} ms' } },
    series
  });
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

/* 为不同卡片设置主题色（与全站青瓷主色同族的分类色板） */
.icon-chat { color: #0E7C72; }
.icon-ticket { color: #D97706; }
.icon-token { color: #5B7DB1; }
.icon-user { color: #9D5B8B; }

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