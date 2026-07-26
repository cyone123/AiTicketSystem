import { ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { login } from '@/apis/login'

export const useUserStore = defineStore('user', () => {
  const userInfo = ref({})

  watch(userInfo, (value) => {
    if (value == null) {
      userInfo.value = {}
    }
  }, { immediate: true })

  const getUserInfo = async ({ username, password }) => {
    const res = await login({ username, password })
    // 后端登录失败时返回 HTTP 200 + code=0，axios 不会 reject，这里必须显式抛错
    if (res.code !== 1 || !res.data?.token) {
      throw new Error(res.message || '用户名或密码错误')
    }
    userInfo.value = res.data
  }

  const clearUserInfo = () => {
    userInfo.value = {}
  }

  return { userInfo, getUserInfo, clearUserInfo }
},
{
  persist: true
})
