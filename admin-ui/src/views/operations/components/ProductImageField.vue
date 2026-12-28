<template>
  <div class="image-field">
    <div class="image-controls">
      <el-input v-model="url" :aria-label="label+'地址'" :disabled="disabled||uploading"
        clearable maxlength="1024" placeholder="输入图片地址或上传"/>
      <el-button :disabled="disabled" :loading="uploading" @click="fileInput.click()">上传{{ label }}</el-button>
      <el-popover v-if="previewUrl" trigger="hover" placement="right" :show-after="120" :hide-after="80" width="min(340px,85vw)" :persistent="false">
        <template #reference><el-button :aria-label="'预览'+label">预览</el-button></template>
        <el-image class="upload-preview" :src="previewUrl" :alt="label" fit="contain">
          <template #error>图片不可用，请核对地址。</template>
        </el-image>
      </el-popover>
    </div>
    <input ref="fileInput" hidden type="file" accept="image/png,image/jpeg,image/webp" @change="upload">
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '@/api/operations'

const props = defineProps({
  label:{type:String,required:true},
  previewUrl:String,
  disabled:Boolean,
  saveTip:{type:String,default:'已上传，请保存商品。'}
})
const url = defineModel({type:String,default:''})
const emit = defineEmits(['uploading'])
const fileInput = ref(), uploading = ref(false)
async function upload(event){
  const file = event.target.files?.[0]
  event.target.value = ''
  if(!file||props.disabled||uploading.value) return
  if(!file.size||!(/\.(png|jpe?g|webp)$/i.test(file.name)||/^image\/(png|jpeg|webp)$/.test(file.type))){
    ElMessage.error('请选择非空的 PNG、JPEG 或 WebP 图片。')
    return
  }
  uploading.value = true
  emit('uploading',true)
  try{
    const body = new FormData()
    body.append('file',file)
    const uploaded = await api('/oss/uploads',{method:'POST',body,timeoutMs:180000})
    url.value = uploaded.url
    ElMessage.success(props.label + props.saveTip)
  }catch(error){
    ElMessage.error(error.name==='TimeoutError'?'上传超时，请稍后重试。':error.message)
  }finally{
    uploading.value = false
    emit('uploading',false)
  }
}
</script>

<style scoped>
.image-field{width:100%}
.image-controls{display:flex;align-items:center;gap:8px}
.image-controls .el-input{min-width:0}
.image-controls .el-button{margin:0}
.upload-preview{width:100%;height:220px}
</style>
