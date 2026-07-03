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
        meta: { title: '模型管理' }
      },
      {
        path: 'rag-evaluation',
        component: RagEvaluation,
        meta: { title: 'RAG评估' }
      }
    ]
  }
  ],
})



router.beforeEach((to, from) => {
  const userStore = useUserStore()
  if (to.meta.requiresAuth && userStore.userInfo?.role != 'admin') {
    return {
      path: '/login',
      // 保存我们所在的位置，以便以后再来
      query: { redirect: to.fullPath },
    }
  }
})

export default router
