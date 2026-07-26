<template>
  <el-container class="front-layout">
    <el-header class="header">
      <div class="logo">
        <el-icon :size="28" color="#0E7C72">
          <ElementPlus />
        </el-icon>
        <span class="logo-text">Enterprise Agent</span>
      </div>
      <el-menu mode="horizontal" :ellipsis="false" class="nav-menu" :default-active="route.path">
        <el-menu-item index="/" @click="handleCommand('')">AI 对话助手</el-menu-item>
        <el-menu-item index="/ticket" @click="handleCommand('ticket')">
          <el-icon>
            <Document />
          </el-icon>查询工单
        </el-menu-item>
        <el-sub-menu index="account">
          <template #title>我的账户</template>
          <el-menu-item index="account-login" @click="handleCommand('login')" v-if="!userStore.userInfo?.token">登录</el-menu-item>
          <el-menu-item index="account-logout" @click="logout" v-else>退出登录</el-menu-item>
          <el-menu-item index="account-admin" v-if="userStore.userInfo?.role === 'admin'" @click="handleCommand('admin')">进入后台</el-menu-item>
        </el-sub-menu>
      </el-menu>
    </el-header>
    <RouterView />
  </el-container>
</template>

<script setup>
import { ElementPlus, Document } from '@element-plus/icons-vue';

defineOptions({ name: 'FrontLayout' });
import { useUserStore } from '@/stores/userStore';
import { useRouter, useRoute } from 'vue-router';

const router = useRouter();
const route = useRoute();
const userStore = useUserStore();

const handleCommand = (cmd) => {
  router.push(`/${cmd}`)
};

const logout = () => {
  userStore.clearUserInfo()
  router.push('/login')
}

</script>

<style scoped>
/* --- 全局布局 --- */
/* 高度用一处 100dvh + flex 分配，子页面 flex:1 自适应，不再用 6vh/94vh 拼凑 */
.front-layout {
  height: 100dvh;
}

/* --- 顶部导航 --- */
.header {
  height: 60px;
  flex-shrink: 0;
  background: #fff;
  box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.05);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 40px;
  z-index: 100;
}

.logo {
  display: flex;
  align-items: center;
  /* gap: 10px; */
}

.logo-text {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: var(--ink);
  margin-left: 8px;
}

.nav-menu {
  border-bottom: none;
  width: 400px;
  justify-content: flex-end;
}

</style>
