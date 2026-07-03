import axios from 'axios'
import { useUserStore } from '@/stores/userStore'
import router from '@/router'
import { ElMessage } from 'element-plus'

let redirectingToLogin = false

const httpInstance = axios.create({
    baseURL: '/api',
    timeout: 50000 
})

httpInstance.interceptors.request.use(config => {
    const userStore = useUserStore()
    const token = userStore.userInfo?.token
    if (token) {
        config.headers.Authorization = token
    }
    return config
}, e => Promise.reject(e))

httpInstance.interceptors.response.use(res => res.data, e => {
    if (e.response === undefined) {
        ElMessage({ type: 'warning', message: '服务器无响应' })
        return Promise.reject(e)
    }
    const userStore = useUserStore()
    const message = e.response.data?.message || '请求失败，请稍后重试'
    ElMessage({ type: 'warning', message })
    if (e.response.status === 401) {
        userStore.clearUserInfo()
        if (!redirectingToLogin && router.currentRoute.value.path !== '/login') {
            redirectingToLogin = true
            router.replace({
                path: '/login',
                query: { redirect: router.currentRoute.value.fullPath }
            }).finally(() => {
                redirectingToLogin = false
            })
        }
    }
    return Promise.reject(e)
})

export default httpInstance
