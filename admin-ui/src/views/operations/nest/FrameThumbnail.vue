<template>
  <el-popover
    trigger="hover"
    placement="right"
    :show-after="120"
    :hide-after="80"
    :width="320"
    :disabled="!blobUrl"
  >
    <template #reference>
      <span ref="host" class="thumb" :aria-label="label">
        <img v-if="blobUrl" :src="blobUrl" :alt="label" @error="decodeError">
        <button v-else-if="failed" type="button" :aria-label="'重试读取'+label" @click="load">重试</button>
        <span v-else aria-hidden="true">加载中</span>
      </span>
    </template>
    <div class="frame-hover-preview">
      <img v-if="blobUrl" :src="blobUrl" :alt="label">
    </div>
  </el-popover>
</template>
<script setup>
import {onMounted,onBeforeUnmount,ref} from 'vue'
const props=defineProps({url:String,label:String,queue:Object})
const host=ref(),blobUrl=ref(''),failed=ref(false),life=new AbortController()
let observer,pending=false
function decodeError(){if(blobUrl.value)URL.revokeObjectURL(blobUrl.value);blobUrl.value='';failed.value=true}
async function load(){
  if(pending || life.signal.aborted)return
  observer?.disconnect()
  failed.value=false;pending=true
  try {
    const blob=await props.queue.request(props.url,life.signal)
    if(!life.signal.aborted)blobUrl.value=URL.createObjectURL(blob)
  }catch{if(!life.signal.aborted)failed.value=true}
  finally{pending=false}
}
onMounted(()=>{
  observer=new IntersectionObserver(entries=>{if(entries.some(entry=>entry.isIntersecting))load()},{rootMargin:'80px'})
  observer.observe(host.value)
})
onBeforeUnmount(()=>{life.abort();observer?.disconnect();if(blobUrl.value)URL.revokeObjectURL(blobUrl.value)})
</script>
<style scoped>
.thumb{display:flex;align-items:center;justify-content:center;width:37px;height:52px;flex:none;background:#eef2ee;border-radius:4px;color:#526258;font-size:10px;overflow:hidden;box-sizing:border-box;cursor:zoom-in}
.thumb img{max-width:100%;max-height:100%;width:auto;height:auto;object-fit:contain;object-position:center;display:block}
.thumb button{padding:2px;border:none;color:#28583e;background:none;text-decoration:underline;cursor:pointer}
.frame-hover-preview{width:100%;min-height:160px;max-height:460px;display:flex;align-items:center;justify-content:center;background:repeating-conic-gradient(#eceff3 0% 25%,white 0% 50%) 50%/16px 16px;border-radius:6px;padding:6px;box-sizing:border-box;overflow:hidden}
.frame-hover-preview img{max-width:100%;max-height:448px;width:auto;height:auto;object-fit:contain;object-position:center;display:block;border-radius:4px}
</style>
