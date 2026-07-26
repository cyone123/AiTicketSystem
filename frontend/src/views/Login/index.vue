<template>
  <div class="login-page-container">
    <div class="login-card">
      <div class="logo">
        <el-icon :size="44" color="#0E7C72"><ElementPlus /></el-icon>
        <h2 class="title">企业智能助手</h2>
        <p class="subtitle">知识库问答 · 工单服务</p>
      </div>

      <el-form
        ref="loginFormRef"
        :model="loginForm"
        :rules="rules"
        class="login-form"
        label-position="top"
        @keyup.enter="handleSubmit"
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
            :placeholder="isRegister ? '设置密码（8-10位字母+数字组合）' : '请输入密码'"
            :prefix-icon="Lock"
            size="large"
            show-password
          ></el-input>
        </el-form-item>

        <el-form-item v-if="isRegister" prop="confirmPassword">
          <el-input
            v-model="loginForm.confirmPassword"
            type="password"
            placeholder="请再次输入密码"
            :prefix-icon="Lock"
            size="large"
            show-password
          ></el-input>
        </el-form-item>

        <el-form-item>
          <el-button
            type="primary"
            :loading="loading"
            @click="handleSubmit"
            class="login-btn"
            size="large"
          >
            {{ isRegister ? '注 册' : '登 录' }}
          </el-button>
        </el-form-item>

        <div class="links">
          <span class="switch-hint">{{ isRegister ? '已有账户？' : '还没有账户？' }}</span>
          <el-link type="primary" @click="toggleMode">{{ isRegister ? '去登录' : '注册新账户' }}</el-link>
        </div>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed } from 'vue';
import { useRouter, useRoute } from 'vue-router';
import { ElMessage } from 'element-plus';
import { User, Lock, ElementPlus } from '@element-plus/icons-vue';
import { useUserStore } from '@/stores/userStore';
import { register } from '@/apis/login';

defineOptions({ name: 'LoginPage' });

const router = useRouter();
const route = useRoute();
const userStore = useUserStore()

const loginFormRef = ref(null);
const loginForm = reactive({
  username: '',
  password: '',
  confirmPassword: ''
});
const loading = ref(false);
const isRegister = ref(false);

// 密码规则与后端 RegexUtils.passwordPattern 保持一致：8-10 位字母数字，至少 1 个数字和 1 个小写字母
const PASSWORD_PATTERN = /^(?=.*\d)(?=.*[a-z])[a-zA-Z0-9]{8,10}$/;

const rules = computed(() => ({
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: isRegister.value
    ? [
        { required: true, message: '请输入密码', trigger: 'blur' },
        { pattern: PASSWORD_PATTERN, message: '8-10位字母和数字，需含数字与小写字母', trigger: 'blur' }
      ]
    : [{ required: true, message: '请输入密码', trigger: 'blur' }],
  confirmPassword: isRegister.value
    ? [
        { required: true, message: '请再次输入密码', trigger: 'blur' },
        {
          validator: (rule, value, callback) => {
            value === loginForm.password ? callback() : callback(new Error('两次输入的密码不一致'));
          },
          trigger: 'blur'
        }
      ]
    : []
}));

const toggleMode = () => {
  isRegister.value = !isRegister.value;
  loginForm.confirmPassword = '';
  loginFormRef.value?.clearValidate();
};

const handleSubmit = () => {
  loginFormRef.value.validate(async (valid) => {
    if (!valid) return false;
    loading.value = true;
    try {
      if (isRegister.value) {
        const res = await register({ username: loginForm.username, password: loginForm.password });
        if (res.code !== 1) {
          // 后端业务失败返回 HTTP 200 + code=0，axios 不会 reject
          throw new Error(res.message || '注册失败');
        }
        ElMessage.success('注册成功，请登录');
        isRegister.value = false;
        loginForm.password = '';
        loginForm.confirmPassword = '';
      } else {
        await userStore.getUserInfo({ username: loginForm.username, password: loginForm.password })
        ElMessage.success('登录成功')
        // 守卫跳登录时带了 redirect；非 admin 不回跳后台页，避免被守卫再次弹回
        const redirect = route.query.redirect
        const canRedirect = redirect
          && (userStore.userInfo?.role === 'admin' || !String(redirect).startsWith('/admin'))
        router.push(canRedirect ? String(redirect) : '/')
      }
    } catch (e) {
      // HTTP 层错误已由 axios 拦截器统一提示，这里只提示业务失败（HTTP 200 + code=0）
      if (!e?.isAxiosError) {
        ElMessage.error(e?.message || (isRegister.value ? '注册失败' : '登录失败'))
      }
    } finally {
      loading.value = false;
    }
  });
};
</script>

<style scoped>
.login-page-container {
  min-height: 100dvh;
  display: flex;
  justify-content: center;
  align-items: center;
  padding: 20px;
  box-sizing: border-box;
  /* 深松绿场景，与全站深色面同一家族 */
  background:
    radial-gradient(1200px 600px at 85% -10%, rgba(94, 234, 212, 0.12), transparent 60%),
    linear-gradient(160deg, #0d2320 0%, #143d36 55%, #0e5b53 130%);
}

.login-card {
  position: relative;
  overflow: hidden;
  background-color: #fff;
  border-radius: 14px;
  padding: 40px 36px 32px;
  box-shadow: 0 18px 48px rgba(6, 26, 23, 0.45);
  width: 380px;
  max-width: 100%;
  box-sizing: border-box;
}

/* 签名元素：卡片顶部一条青瓷渐变 */
.login-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 4px;
  background: linear-gradient(90deg, #0e7c72, #5eead4);
}

.logo {
  text-align: center;
  margin-bottom: 24px;
}

.title {
  color: var(--ink, #1f2937);
  font-size: 24px;
  font-weight: 700;
  letter-spacing: 2px;
  margin: 10px 0 4px;
}

.subtitle {
  color: #8ca39e;
  font-size: 13px;
  letter-spacing: 4px;
  margin: 0;
}

.login-form {
  margin-top: 24px;
}

.login-btn {
  width: 100%;
  border-radius: 8px;
  height: 44px;
  font-size: 16px;
  letter-spacing: 6px;
}

.links {
  margin-top: 4px;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 6px;
  font-size: 14px;
}

.switch-hint {
  color: #8ca39e;
}
</style>
