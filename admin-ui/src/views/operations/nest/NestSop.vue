<template>
  <el-result v-if="!canBrand('read')" title="需要品牌 IP 查看权限" icon="warning" />
  <section v-else class="sop" :class="{ embedded }">
    <header v-if="!embedded">
      <RouterLink :to="{ name: 'BrandIps' }">‹ 返回品牌 IP 列表</RouterLink>
      <a :href="url" download="小窝互动视频SOP.html">下载离线 HTML</a>
    </header>
    <iframe :src="url" title="小窝互动视频 SOP" allow="clipboard-write" />
  </section>
</template>

<script setup>
import { onUnmounted } from 'vue'
import { canBrand } from '@/api/brand-ip'
import guide from './nest-sop.html?raw'

defineProps({ embedded: Boolean })
// 独立文档保留手册内部的锚点跳转，不改变后台路由或草稿状态。
const url = URL.createObjectURL(new Blob([guide], { type: 'text/html;charset=utf-8' }))
onUnmounted(() => URL.revokeObjectURL(url))
</script>

<style scoped>
.sop header { display:flex; justify-content:space-between; gap:8px; padding:16px 20px; font-size:14px; color:var(--el-color-primary) }
.sop a:hover { text-decoration:underline }
.sop iframe { display:block; width:100%; height:calc(100dvh - 136px); border:0 }
.embedded iframe { height:calc(92dvh - 86px); border-radius:8px }
</style>
