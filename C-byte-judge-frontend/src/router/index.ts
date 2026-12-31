import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true },
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('@/views/RegisterView.vue'),
      meta: { public: true },
    },
    {
      path: '/',
      component: () => import('@/layouts/MainLayout.vue'),
      children: [
        {
          path: 'contests',
          name: 'contests',
          component: () => import('@/views/ContestsView.vue'),
          meta: { title: '竞赛' },
        },
        {
          path: 'contests/:id',
          name: 'contest-detail',
          component: () => import('@/views/ContestDetailView.vue'),
          meta: { title: '比赛答题' },
        },
        {
          path: 'my-contests',
          name: 'my-contests',
          component: () => import('@/views/MyContestsView.vue'),
          meta: { title: '我的竞赛', requiresAuth: true },
        },
        {
          path: 'problems/:id',
          name: 'problem-detail',
          component: () => import('@/views/ProblemDetailView.vue'),
          meta: { title: '题目详情' },
        },
        {
          path: 'problems',
          name: 'problems',
          component: () => import('@/views/ProblemsView.vue'),
          meta: { title: '题库' },
        },
        {
          path: 'submissions/:id',
          name: 'submission-detail',
          component: () => import('@/views/SubmissionDetailView.vue'),
          meta: { title: '提交详情', requiresAuth: true },
        },
        {
          path: 'submissions/:id/historical',
          name: 'submission-historical',
          component: () => import('@/views/SubmissionHistoricalView.vue'),
          meta: { title: '历史版本题面', requiresAuth: true },
        },
        {
          path: 'submissions',
          name: 'submissions',
          component: () => import('@/views/SubmissionsView.vue'),
          meta: { title: '提交历史', requiresAuth: true },
        },
        {
          path: 'runs/:id',
          name: 'run-detail',
          component: () => import('@/views/RunDetailView.vue'),
          meta: { title: '运行结果' },
        },
        {
          path: 'messages',
          name: 'messages',
          component: () => import('@/views/MessagesView.vue'),
          meta: { title: '我的消息', requiresAuth: true },
        },
        {
          path: 'statistics',
          name: 'statistics',
          component: () => import('@/views/StatisticsView.vue'),
          meta: { title: '学习统计', requiresAuth: true },
        },
        {
          path: 'profile',
          name: 'profile',
          component: () => import('@/views/ProfileView.vue'),
          meta: { title: '个人资料', requiresAuth: true },
        },
        { path: '', redirect: 'problems' },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (!auth.ready) await auth.restore()
  if ((to.name === 'login' || to.name === 'register') && auth.identity && !to.query.relogin)
    return { name: 'problems' }
  if (to.meta.public) return true
  if (to.meta.requiresAuth && !auth.identity) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
