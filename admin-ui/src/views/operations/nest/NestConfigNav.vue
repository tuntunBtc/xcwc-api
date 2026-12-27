<template>
  <header class="nest-config-nav">
    <div class="nav-top">
      <RouterLink class="back-link" :to="backTo">‹ 返回品牌 IP 列表</RouterLink>
      <div class="nav-top-actions">
        <el-select
          v-if="ipOptions.length > 1"
          :model-value="currentId"
          size="small"
          filterable
          placeholder="切换 IP"
          class="ip-switcher"
          aria-label="切换品牌 IP"
          @change="switchIp"
        >
          <el-option
            v-for="item in ipOptions"
            :key="item.id"
            :label="item.name + (item.code ? ' · ' + item.code : '')"
            :value="item.id"
          >
            <div class="switcher-option">
              <span>{{ item.name }}</span>
              <small v-if="item.code">{{ item.code }}</small>
            </div>
          </el-option>
        </el-select>
        <el-button v-if="canBrand('read')" type="primary" link @click="guideOpen=true">小窝互动视频 SOP</el-button>
      </div>
    </div>
    <el-dialog v-model="guideOpen" append-to-body destroy-on-close title="小窝互动视频 SOP" width="min(1000px, 96vw)" top="4vh">
      <NestSop embedded/>
    </el-dialog>
    <div class="nav-title">
      <BrandImage v-if="assetId" :asset-id="assetId"/>
      <div>
        <p class="bird-name">{{ birdName || '小鸟 IP' }} · 配置</p>
        <small v-if="subtitle" class="bird-sub">{{ subtitle }}</small>
      </div>
    </div>
    <nav aria-label="IP 配置分类">
      <RouterLink :to="destination('BrandOverview')">IP 概览</RouterLink>
      <RouterLink :to="destination('NestInteractions')">互动动作</RouterLink>
      <RouterLink :to="destination('BrandBackground')">背景管理</RouterLink>
      <RouterLink :to="destination('NestBackgrounds')">候选背景<span class="nav-badge">开发版</span></RouterLink>
      <RouterLink :to="destination('BrandExpressions')">表情与动画<span class="nav-badge is-muted">高级</span></RouterLink>
    </nav>
  </header>
</template>

<script setup>
import { computed, onMounted, ref, defineAsyncComponent } from 'vue'
import { canBrand } from '@/api/brand-ip'
import { api } from '@/api/operations'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import BrandImage from '../components/BrandImage.vue'

defineProps({
  birdName: String,
  assetId: String,
  subtitle: String
})
const NestSop = defineAsyncComponent(() => import('./NestSop.vue'))
const guideOpen = ref(false)
const ipOptions = ref([])
const route = useRoute()
const router = useRouter()
const currentId = computed(() => String(route.params.id || ''))
const backTo = computed(() => (
  router.hasRoute('BrandIps')
    ? { name: 'BrandIps', query: route.query }
    : { path: '/brand-ips/list', query: route.query }
))
const destination = name => ({ name, params: { id: route.params.id }, query: route.query })

function switchIp(nextId) {
  if (!nextId || nextId === currentId.value) return
  router.push({ name: route.name, params: { ...route.params, id: nextId }, query: route.query })
}

onMounted(async () => {
  if (!canBrand('read')) return
  try {
    const res = await api('/brand-ips?size=100')
    ipOptions.value = (res.items || []).filter(item => !item.deleted)
  } catch {
    ipOptions.value = []
  }
})
</script>

<style scoped>
.nest-config-nav{margin-bottom:20px}
.nav-top{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-bottom:10px}
.nav-top-actions{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.ip-switcher{width:230px}
.switcher-option{display:flex;align-items:center;justify-content:space-between;gap:10px}
.switcher-option small{color:var(--el-text-color-secondary);font-family:monospace}
.back-link{color:var(--el-color-primary);font-size:14px;text-decoration:none}
.back-link:hover{text-decoration:underline}
.nav-title{display:flex;align-items:center;gap:12px;margin:8px 0 14px}
.bird-name{font-size:20px;font-weight:600;margin:0;color:var(--el-text-color-primary)}
.bird-sub{display:block;margin-top:4px;font-size:13px;color:var(--el-text-color-secondary)}
nav{display:flex;gap:22px;border-bottom:1px solid var(--el-border-color);flex-wrap:wrap}
nav a{display:inline-flex;align-items:center;gap:6px;padding:10px 2px;color:var(--el-text-color-regular);border-bottom:2px solid transparent;text-decoration:none;font-size:14px}
nav a:hover{color:var(--el-color-primary)}
nav a[aria-current="page"],nav a.router-link-active{color:var(--el-color-primary);border-color:var(--el-color-primary);font-weight:600}
.nav-badge{font-size:11px;padding:1px 6px;border-radius:999px;background:#eef6ff;color:#2f6fd6;font-weight:500}
.nav-badge.is-muted{background:#f2f3f5;color:#7b8492}
a:focus-visible{outline:2px solid var(--el-color-primary);outline-offset:3px}
</style>
