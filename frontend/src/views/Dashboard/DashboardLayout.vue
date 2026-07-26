<template>
  <div class="admin-layout-container">
    <el-container class="admin-container">
      
      <el-aside class="sidebar" width="200px">
        <div class="logo-area">
          <el-icon :size="24" color="#fff"><Setting /></el-icon>
          <span class="logo-text">RAG 后台</span>
        </div>
        
        <el-menu
          :default-active="currentRoutePath"
          class="menu-vertical"
          background-color="#122F2B"
          text-color="#AECBC4"
          active-text-color="#5EEAD4"
          router
        >
          <el-menu-item index="/admin/knowledge" >
            <el-icon><Reading /></el-icon>
            <template #title>知识库管理</template>
          </el-menu-item>
          
          <el-menu-item index="/admin/tickets">
            <el-icon><Tickets /></el-icon>
            <template #title>工单管理</template>
          </el-menu-item>
          
          <el-menu-item index="/admin/session">
            <el-icon><ChatDotRound /></el-icon>
            <template #title>会话管理</template>
          </el-menu-item>

          <el-menu-item index="/admin/model">
            <el-icon><Cpu /></el-icon>
            <template #title>模型管理</template>
          </el-menu-item>

          <el-menu-item index="/admin/prompt">
            <el-icon><Management /></el-icon>
            <template #title>提示词管理</template>
          </el-menu-item>

          <el-menu-item index="/admin/rag-evaluation">
            <el-icon><DataAnalysis /></el-icon>
            <template #title>RAG评估</template>
          </el-menu-item>

          <el-menu-item index="/admin/statistics">
            <el-icon><DataLine /></el-icon>
            <template #title>数据统计</template>
          </el-menu-item>
          
          <el-menu-item index="/" class="back-to-front">
            <el-icon><ArrowLeft /></el-icon>
            <template #title>返回 AI 对话</template>
          </el-menu-item>
        </el-menu>
      </el-aside>

      <el-container>
        <el-header class="header">
          <span class="breadcrumb">{{ currentRouteName }}</span>
          <div class="user-info">
            <el-dropdown>
              <span class="el-dropdown-link">
                <el-avatar :size="30" icon="UserFilled" />
                {{ userStore.userInfo?.username }}
                <el-icon class="el-icon--right"><arrow-down /></el-icon>
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item>个人中心</el-dropdown-item>
                  <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </el-header>

        <el-main class="main-content">
          <router-view />
        </el-main>
      </el-container>

    </el-container>
  </div>
</template>

<script setup>
import { computed } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useUserStore } from '@/stores/userStore';
import {
  Setting, Reading, Tickets, Management, ChatDotRound, ArrowDown, ArrowLeft, DataLine, Cpu, DataAnalysis
} from '@element-plus/icons-vue';

const route = useRoute();
const router = useRouter();

// 计算当前路由路径作为菜单的激活项
const currentRoutePath = computed(() => route.path);

// 根据路由元数据获取当前页面的名称（需要在路由配置中设置 meta: { title: '...' }）
const currentRouteName = computed(() => route.meta.title || '控制台');

const userStore = useUserStore()

const logout = () => {
  userStore.clearUserInfo()
  router.push('/login')
}

</script>

<style scoped>
* {
  margin: 0px;
  padding: 0px;
}

.admin-layout-container {
  height: 100vh;
}
.admin-container {
  height: 100%;
}

/* 侧边栏样式 */
.sidebar {
  background-color: var(--surface-dark); /* 全站统一的深松绿 */
  height: 100%;
  display: flex;
  flex-direction: column;
}

.logo-area {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: var(--surface-darker);
  color: #fff;
  font-size: 18px;
  font-weight: 600;
  gap: 8px;
  flex-shrink: 0;
}

.logo-text {
  font-size: 18px;
  font-weight: 600;
  color: #ffffff;
}

.menu-vertical {
  flex-grow: 1;
  border-right: none;
}

.back-to-front {
    margin-top: auto; /* 关键：推到最底部 */
    border-top: 1px solid var(--surface-dark-hover);
}

/* 顶部 Header 样式 */
.header {
  background-color: #fff;
  border-bottom: 1px solid #e6e6e6;
  display: flex;
  justify-content: space-between;
  align-items: center;
  height: 60px;
  padding: 0 20px;
}

.breadcrumb {
    font-size: 18px;
    font-weight: bold;
    color: #303133;
}

.user-info {
  cursor: pointer;
}

.el-dropdown-link {
    display: flex;
    align-items: center;
    gap: 8px;
    color: #606266;
}

/* 主体内容样式 */
.main-content {
  background-color: #f0f2f5; /* 浅灰色背景，提升内容区域的质感 */
  padding: 20px;
  overflow-y: auto;
}
</style>
