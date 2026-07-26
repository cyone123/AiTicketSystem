<template>
  <div class="login-page-container">
    <div class="login-card">
      <div class="logo">
        <el-icon :size="48" color="#409EFF"><ElementPlus /></el-icon>
        <h2 class="title">企业智能助手登录</h2>
      </div>
      
      <el-form 
        ref="loginFormRef" 
        :model="loginForm" 
        :rules="loginRules" 
        class="login-form" 
        label-position="top"
        @keyup.enter="handleLogin"
      >
        <el-form-item prop="username">
          <el-input 
            v-model="loginForm.username" 
            placeholder="请输入用户名" 
            :prefix-icon="User" 
            size="large"
            clearable
          ></el-input>
        </el-form-item>
        
        <el-form-item prop="password">
          <el-input 
            v-model="loginForm.password" 
            type="password" 
            placeholder="请输入密码" 
            :prefix-icon="Lock" 
            size="large"
            show-password
          ></el-input>
        </el-form-item>
        
        <el-form-item>
          <el-checkbox v-model="loginForm.rememberMe">记住我</el-checkbox>
        </el-form-item>
        
        <el-form-item>
          <el-button 
            type="primary" 
            :loading="loading" 
            @click="handleLogin" 
            class="login-btn"
            size="large"
          >
            登 录
          </el-button>
        </el-form-item>

        <div class="links">
          <el-link type="primary">忘记密码？</el-link>
          <el-link type="primary">注册新账户</el-link>
        </div>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue';

defineOptions({ name: 'LoginPage' });
import { useRouter, useRoute } from 'vue-router';
import { ElMessage } from 'element-plus';
import { User, Lock, ElementPlus } from '@element-plus/icons-vue'; // 导入图标
import { useUserStore } from '@/stores/userStore';

const router = useRouter();
const route = useRoute();
const userStore = useUserStore()

const loginFormRef = ref(null);
const loginForm = reactive({
  username: '',
  password: '',
  rememberMe: false
});
const loading = ref(false);

// 表单校验规则
const loginRules = reactive({
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
});

// 处理登录逻辑
const handleLogin = () => {
  loginFormRef.value.validate(async (valid) => {
    if (!valid) {
      ElMessage.warning('请填写完整的登录信息！');
      return false;
    }
    loading.value = true;
    try {
      await userStore.getUserInfo({ username: loginForm.username, password: loginForm.password })
      ElMessage.success('登录成功')
      // 守卫跳登录时带了 redirect；非 admin 不回跳后台页，避免被守卫再次弹回
      const redirect = route.query.redirect
      const canRedirect = redirect
        && (userStore.userInfo?.role === 'admin' || !String(redirect).startsWith('/admin'))
      router.push(canRedirect ? String(redirect) : '/')
    } catch (e) {
      // HTTP 层错误已由 axios 拦截器统一提示，这里只提示业务失败（HTTP 200 + code=0）
      if (!e?.isAxiosError) {
        ElMessage.error(e?.message || '登录失败')
      }
    } finally {
      loading.value = false;
    }
  });
};
</script>

<style>
body {
  margin: 0;
  padding: 0;
}

.login-page-container {
  min-height: 100vh;
  display: flex;
  justify-content: center;
  align-items: center;
  background: linear-gradient(135deg, #1f2a40, #0a0e14); /* 深色渐变背景 */
  font-family: 'Inter', sans-serif; /* 现代字体 */
}

.login-card {
  background-color: rgba(30, 42, 60, 0.9); /* 半透明深色卡片背景 */
  border-radius: 12px;
  padding: 40px;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.4); /* 更深的阴影 */
  width: 380px;
  color: #e0e6ed; /* 浅色文字 */
  border: 1px solid rgba(64, 158, 255, 0.2); /* 淡淡的边框 */
}

.logo {
  text-align: center;
  margin-bottom: 30px;
}

.logo .el-icon {
  margin-bottom: 10px;
}

.title {
  color: #e0e6ed;
  font-size: 26px;
  font-weight: 600;
  margin-top: 10px;
}

.login-form {
  margin-top: 30px;
}

/* 覆盖 Element Plus 默认样式，使其适应暗色主题 */
:deep(.el-input__wrapper) {
  background-color: rgba(50, 68, 92, 0.7) !important; /* 输入框背景 */
  box-shadow: none !important;
  border: 1px solid rgba(64, 158, 255, 0.3) !important; /* 输入框边框 */
  border-radius: 8px;
}

:deep(.el-input__inner) {
  color: #e0e6ed !important; /* 输入文字颜色 */
  padding-left: 10px;
}

:deep(.el-input__prefix-inner) {
  color: #909399 !important; /* 图标颜色 */
}

:deep(.el-form-item__label) {
  color: #a7b7c9 !important; /* Label 颜色 */
}

:deep(.el-checkbox__label) {
  color: #e0e6ed !important; /* Checkbox 文字颜色 */
}

.login-btn {
  width: 100%;
  border-radius: 8px;
  height: 45px;
  font-size: 16px;
  background-color: #409EFF; /* Element Plus 主色调 */
  border-color: #409EFF;
}

.login-btn:hover {
  background-color: #66b1ff;
  border-color: #66b1ff;
}

.links {
  margin-top: 20px;
  display: flex;
  justify-content: space-between;
  font-size: 14px;
}

.links .el-link {
  color: #409EFF; /* 链接颜色 */
}

.links .el-link:hover {
  text-decoration: underline;
}
</style>