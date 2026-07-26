import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/userStore'
import Dashboard from '@/views/Dashboard/DashboardLayout.vue'
import Login from '@/views/Login/index.vue'
import Layout from '@/views/Layout/index.vue'
import AiAsk from '@/views/Layout/components/AiAsk.vue'
import KnowledgeBase from '@/views/Dashboard/components/KnowledgeBase.vue'
import TicketManagement from '@/views/Dashboard/components/TicketManagement.vue'
import Ticket from '@/views/Ticket/index.vue'
import SessionManagement from '@/views/Dashboard/components/SessionManagement.vue'
import StatisticsDashboard from '@/views/Dashboard/components/StatisticsDashboard.vue'
import ModelManagement from '@/views/Dashboard/components/ModelManagement.vue'
import PromptManagement from '@/views/Dashboard/components/PromptManagement.vue'
import RagEvaluation from '@/views/Dashboard/components/RagEvaluation.vue'
import NotFoundPage from '@/views/NotFoundPage.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [{
    path: '/', component: Layout,
    children: [
      {
        path: '', component: AiAsk
      },
      {
        path: 'ticket', component: Ticket
      }
    ]
  },
  {
    path: '/login', component: Login
  },
  {
    path: '/admin', component: Dashboard, meta: { requiresAuth: true },
    children: [ 
      {
        path: '',
        component: KnowledgeBase, 
        meta: { title: '知识库管理' }
      },
      {
        path: 'knowledge',
        component: KnowledgeBase, 
        meta: { title: '知识库管理' }
      },
      {
        path: 'tickets',
        name: 'TicketManagement',
        component: TicketManagement,
        meta: { title: '工单管理' }
      },
      {
        path: 'session',
        component: SessionManagement,
        meta: { title: '会话管理' }
      },
      {
        path: 'statistics',
        component: StatisticsDashboard,
        meta: { title: '数据统计' }
      },
      {
        path: 'model',
        component: ModelManagement,
        meta: { title: '模型管理' }
      },
      {
        path: 'prompt',
        component: PromptManagement,
        meta: { title: '提示词管理' }
      },
      {
        path: 'rag-evaluation',
        component: RagEvaluation,
        meta: { title: 'RAG评估' }
      }
    ]
  },
  {
    // 兜底 404，避免输错地址时白屏
    path: '/:pathMatch(.*)*',
    component: NotFoundPage
  }
  ],
})



router.beforeEach((to) => {
  const userStore = useUserStore()
  const loggedIn = !!userStore.userInfo?.token

  if (to.path === '/login') {
    return true
  }

  // 所有后端接口（除登录/注册）都要求 JWT，未登录一律先去登录页，
  // 避免进入页面后每个请求都弹 401 错误
  if (!loggedIn) {
    return {
      path: '/login',
      // 保存我们所在的位置，以便登录后回跳
      query: { redirect: to.fullPath },
    }
  }

  // 已登录但非管理员访问后台：回首页（再跳登录页没有意义）
  if (to.meta.requiresAuth && userStore.userInfo?.role != 'admin') {
    return { path: '/' }
  }
})

export default router
