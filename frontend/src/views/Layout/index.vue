<template>
  <el-container>
    <el-header class="header">
      <div class="logo">
        <el-icon :size="28" color="#409EFF">
          <ElementPlus />
        </el-icon>
        <span class="logo-text">Enterprise Agent</span>
      </div>
      <el-menu mode="horizontal" :ellipsis="false" class="nav-menu" default-active="1">
        <el-menu-item index="1" @click="handleCommand('')">AI 对话助手</el-menu-item>
        <el-menu-item index="2" @click="handleCommand('ticket')">
          <el-icon>
            <Document />
          </el-icon>查询工单
        </el-menu-item>
        <el-sub-menu index="3">
          <template #title>我的账户</template>
          <el-menu-item index="3-1" @click="handleCommand('login')" v-if="!userStore.userInfo?.token">登录</el-menu-item>
          <el-menu-item index="3-1" @click="logout" v-else>退出登录</el-menu-item>
          <el-menu-item index="3-2" @click="handleCommand('admin')">进入后台</el-menu-item>
        </el-sub-menu>
      </el-menu>
    </el-header>
    <RouterView />
  </el-container>
</template>

<script setup>
import { ElementPlus, Document } from '@element-plus/icons-vue';
import { useUserStore } from '@/stores/userStore';
import { useRouter } from 'vue-router';

const router = useRouter();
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
body {
  margin: 0;
  padding: 0;
}

/* --- 顶部导航 --- */
.header {
  height: 6vh;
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
  font-weight: 600;
  color: #303133;
}

.nav-menu {
  border-bottom: none;
  width: 400px;
  justify-content: flex-end;
}

</style>
