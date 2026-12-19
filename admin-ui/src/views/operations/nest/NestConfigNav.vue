<template>
  <header class="nest-config-nav">
    <div class="nav-top">
      <RouterLink class="back-link" :to="backTo">‹ 返回品牌 IP 列表</RouterLink>
    </div>
    <div class="nav-title">
      <BrandImage v-if="assetId" :asset-id="assetId"/>
      <div>
        <p class="bird-name">{{ birdName || '小鸟 IP' }} · 配置</p>
        <small v-if="subtitle" class="bird-sub">{{ subtitle }}</small>
      </div>
    </div>
    <nav aria-label="IP 配置分类">
      <RouterLink :to="destination('NestInteractions')">互动动作</RouterLink>
      <RouterLink :to="destination('NestBackgrounds')">候选背景<span class="nav-badge">开发版</span></RouterLink>
      <RouterLink :to="destination('BrandExpressions')">表情管理<span class="nav-badge is-muted">暂未接入</span></RouterLink>
    </nav>
  </header>
</template>

<script setup>
import { computed } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import BrandImage from '../components/BrandImage.vue'

defineProps({
  birdName: String,
  assetId: String,
  subtitle: String
})
const route = useRoute()
const router = useRouter()
const backTo = computed(() => (
  router.hasRoute('BrandIps')
    ? { name: 'BrandIps', query: route.query }
    : { path: '/brand-ips/list', query: route.query }
))
const destination = name => ({ name, params: { id: route.params.id }, query: route.query })
</script>

<style scoped>
.nest-config-nav{margin-bottom:20px}
.nav-top{margin-bottom:10px}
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
