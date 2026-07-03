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
    userInfo.value = res.data || {}
  }

  const clearUserInfo = () => {
    userInfo.value = {}
  }

  return { userInfo, getUserInfo, clearUserInfo }
},
{
  persist: true
})
