<template>
  <el-dialog :model-value="true" :title="role.name+' · 候选背景'" :before-close="close">
    <p>保存后，在开发版小窝选择这只鸟，点右侧「背景」轮流查看。</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false"/>
    <div class="candidates">
      <div v-for="(image,i) in images" :key="image.imageId">
        <img :src="image.imageUrl" :alt="'背景 '+(i+1)">
        <el-button link :disabled="busy" @click="images.splice(i,1)">移除背景 {{i+1}}</el-button>
      </div>
    </div>
    <input type="file" accept="image/png,image/jpeg,image/webp" multiple :disabled="busy||!ready" @change="upload">
    <template #footer><el-button :disabled="busy" @click="close">取消</el-button><el-button type="primary" :disabled="busy||!ready" @click="save">保存候选背景</el-button></template>
  </el-dialog>
</template>
<script setup>
import {api} from '@/api/operations'
const props=defineProps({role:Object}), emit=defineEmits(['close'])
const images=ref([]),version=ref(0),busy=ref(false),ready=ref(false),error=ref('')
const path='/brand-ips/'+props.role.id+'/background-candidates'
function close(){if(!busy.value)emit('close')}
onMounted(async()=>{try{const data=await api(path);images.value=data.images;version.value=data.version;ready.value=true}catch(e){error.value=e.message}})
async function upload(event){
  const files=Array.from(event.target.files);event.target.value='';busy.value=true;error.value=''
  try{
    if(images.value.length+files.length>64)throw Error('最多可配置 64 张背景')
    for(const file of files){
      const form=new FormData();form.append('file',file)
      const asset=await api('/oss/uploads',{method:'POST',body:form,timeoutMs:180000})
      if(!images.value.some(i=>i.imageId===asset.id))images.value.push({imageId:asset.id,imageUrl:asset.url})
    }
  }catch(e){error.value=e.message}finally{busy.value=false}
}
async function save(){
  busy.value=true;error.value=''
  try{await api(path,{method:'PUT',body:{expectedVersion:version.value,imageIds:images.value.map(i=>i.imageId)}});emit('close')}
  catch(e){error.value=e.code==='NEST_VERSION_CONFLICT'?'其他人已更新背景，请重新打开后编辑。':e.message}
  finally{busy.value=false}
}
</script>
<style scoped>
.candidates{display:flex;flex-wrap:wrap;gap:12px;margin:12px 0}.candidates img{display:block;width:90px;height:150px;object-fit:cover}
</style>
