<template>
  <header class="nest-config-nav">
    <RouterLink class="back-link" :to="{path:'/brand-ips/list',query:route.query}">‹ 返回品牌 IP 列表</RouterLink>
    <p>{{ birdName || '小鸟 IP' }} · 小窝配置</p>
    <nav aria-label="小窝配置分类">
      <RouterLink :to="destination('NestInteractions')">互动动作</RouterLink>
      <RouterLink :to="destination('NestBackgrounds')">候选背景</RouterLink>
    </nav>
  </header>
</template>

<script setup>
import { RouterLink, useRoute } from 'vue-router'

defineProps({birdName:String})
const route=useRoute()
const destination=name=>({name,params:{id:route.params.id},query:route.query})
</script>

<style scoped>
.nest-config-nav{margin-bottom:24px}
.back-link{color:var(--el-color-primary);font-size:14px}
p{font-size:18px;font-weight:600;margin:14px 0;color:var(--el-text-color-primary)}
nav{display:flex;gap:20px;border-bottom:1px solid var(--el-border-color)}
nav a{padding:10px 2px;color:var(--el-text-color-regular);border-bottom:2px solid transparent}
nav a[aria-current="page"]{color:var(--el-color-primary);border-color:var(--el-color-primary);font-weight:600}
a:focus-visible{outline:2px solid var(--el-color-primary);outline-offset:3px}
</style>
