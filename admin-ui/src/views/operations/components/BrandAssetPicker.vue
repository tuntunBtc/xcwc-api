<template>
  <div class="picker">
    <BrandImage v-if="!isAudio" :asset-id="modelValue"/>
    <div class="picker-controls">
      <el-select :model-value="modelValue||undefined" filterable clearable :placeholder="placeholder" :disabled="disabled"
        @update:model-value="value=>emit('update:modelValue',value||'')">
        <el-option v-for="asset in assets" :key="asset.id" :value="asset.id" :label="assetLabel(asset)"/>
      </el-select>
      <el-button v-if="!isAudio" :disabled="disabled" @click="openLibrary">素材库</el-button>
      <el-button :disabled="disabled" @click="openUpload">{{isAudio?'上传原声':'上传图片'}}</el-button>
    </div>
  </div>
  <el-dialog v-model="libraryOpen" title="可视化素材库" width="min(860px,95vw)" modal-class="asset-lib-overlay" append-to-body destroy-on-close>
    <div class="lib-bar">
      <el-input v-model="libQuery" clearable placeholder="搜索文件名或尺寸（如 550）" style="width:240px"/>
      <el-radio-group v-if="ipName || ipAssetIds.length" v-model="libScope" size="small">
        <el-radio-button value="ip">当前 IP{{ ipName ? ' · ' + ipName : '' }}</el-radio-button>
        <el-radio-button value="all">全部素材</el-radio-button>
      </el-radio-group>
      <el-button type="primary" plain size="small" :disabled="disabled" @click="libraryOpen=false;openUpload()">+ 上传新图片</el-button>
    </div>
    <el-empty v-if="!filteredAssets.length && !loading" :description="libScope==='ip'?'未找到当前 IP 相关素材，可切换到「全部素材」或直接上传':'暂无符合条件的素材'"/>
    <div v-else class="lib-grid">
      <article v-for="asset in filteredAssets" :key="asset.id" class="lib-card" :class="{'is-selected': asset.id===modelValue}">
        <div class="lib-thumb">
          <BrandImage :asset-id="asset.id"/>
          <span v-if="asset.id===modelValue" class="lib-tag is-current">当前选用</span>
          <span v-else-if="ipAssetIds.includes(asset.id)" class="lib-tag is-used">本 IP 在用</span>
        </div>
        <div class="lib-name" :title="asset.original_name">{{ asset.original_name }}</div>
        <small class="lib-dim">{{ asset.width }} × {{ asset.height }}</small>
        <div class="lib-actions">
          <el-button type="primary" link size="small" @click="chooseFromLibrary(asset)">选用</el-button>
          <el-button link size="small" @click="downloadOne(asset)">下载</el-button>
          <el-button link size="small" @click="inspectRefs(asset)">引用</el-button>
          <el-button link type="danger" size="small" :disabled="asset.id===modelValue || ipAssetIds.includes(asset.id)" @click="deleteOne(asset)">删除</el-button>
        </div>
      </article>
    </div>
    <div v-if="more" class="lib-more">
      <el-button :loading="loading" @click="loadMore">加载更多素材</el-button>
    </div>
  </el-dialog>
  <el-dialog v-model="uploadOpen" :title="isAudio?'上传动画原声':'上传图片'" width="min(520px,94vw)" modal-class="asset-upload-overlay"
    append-to-body :close-on-click-modal="false" :close-on-press-escape="!uploading" :show-close="!uploading" destroy-on-close>
    <el-alert :title="uploadHint" type="info" :closable="false"/>
    <el-form label-position="top">
      <el-form-item :label="isAudio?'音频文件':'图片文件'">
        <input type="file" :accept="accept" :aria-label="isAudio?'音频文件':'图片文件'" @change="selectFile"/>
      </el-form-item>
      <el-form-item v-if="isAudio" label="素材来源与授权说明">
        <el-input v-model="license" maxlength="500" placeholder="例如：自有原创素材，已获得使用授权"/>
      </el-form-item>
    </el-form>
    <el-alert v-if="error" :title="error" type="error" :closable="false"/>
    <template #footer>
      <el-button :disabled="uploading" @click="uploadOpen=false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="upload">上传并选用</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, downloadAsset } from '@/api/operations'
import BrandImage from './BrandImage.vue'

const props=defineProps({
  modelValue:String,
  disabled:Boolean,
  kind:{type:String,default:'image'},
  sprite:Boolean,
  background:Boolean,
  turnaround:Boolean,
  avatar:Boolean,
  ipName:{type:String,default:''},
  ipAssetIds:{type:Array,default:()=>[]}
})
const emit=defineEmits(['update:modelValue'])
const assets=ref([]), more=ref(true), loading=ref(false)
const libraryOpen=ref(false), libQuery=ref(''), libScope=ref('all')
const uploadOpen=ref(false), uploading=ref(false), license=ref(''), error=ref('')
const isAudio=computed(()=>props.kind==='audio')
const placeholder=computed(()=>isAudio.value?'不使用原声':props.avatar?'请选择或上传 IP 头像（用作小程序封面）':props.background?'使用公共默认背景':props.turnaround?'未配置三视图（AI 合照将回退默认角色图）':props.sprite?'从素材库选择图集':'从素材库选择')
const accept=computed(()=>isAudio.value?'.m4a,audio/mp4':'image/png,image/jpeg,image/webp')
const uploadHint=computed(()=>{
  if(isAudio.value)return '支持单音轨 AAC/M4A，最大 25 MB。原声时长需与动画时长匹配。'
  if(props.avatar)return '支持 PNG、JPEG 和 WebP，最大 25 MB。建议使用透明底或居中构图，用作小程序选鸟列表头像与默认图。'
  if(props.sprite)return '支持 PNG、JPEG 和 WebP，最大 25 MB。图集按横向从左到右逐行读取。'
  if(props.background)return '支持 PNG、JPEG 和 WebP，最大 25 MB。建议使用竖版空窝图，发布资料后用于小鸟外出场景。'
  if(props.turnaround)return '支持 PNG、JPEG 和 WebP，最大 25 MB。建议上传包含正/侧/背视角的角色三视图，供 AI 涂鸦合照参考。'
  return '支持 PNG、JPEG 和 WebP，最大 25 MB。表情可使用透明 WebP 或 PNG，并保持同一画布比例和脚底位置。'
})
const filteredAssets=computed(()=>{
  const q=libQuery.value.trim().toLowerCase()
  const nameKey=props.ipName.trim().toLowerCase()
  return assets.value.filter(asset=>{
    if(libScope.value==='ip'){
      const inIds=props.ipAssetIds.includes(asset.id)||asset.id===props.modelValue
      const inName=nameKey && String(asset.original_name||'').toLowerCase().includes(nameKey)
      if(!inIds && !inName) return false
    }
    if(!q) return true
    return String(asset.original_name||'').toLowerCase().includes(q)
      || `${asset.width}x${asset.height}`.includes(q)
      || `${asset.width}×${asset.height}`.includes(q)
  })
})
let file=null
function assetLabel(asset){
  return isAudio.value?asset.original_name:asset.original_name+' · '+asset.width+'×'+asset.height
}
function openLibrary(){
  libQuery.value=''
  libScope.value=(props.ipAssetIds.length || props.ipName) ? 'ip' : 'all'
  libraryOpen.value=true
  if(!assets.value.length) loadMore()
}
function chooseFromLibrary(asset){
  emit('update:modelValue',asset.id)
  libraryOpen.value=false
}
async function downloadOne(asset){
  try{
    const base=String(asset.original_name||'asset').replace(/\.[^.]+$/,'')
    await downloadAsset(asset.id,base)
  }catch(e){ElMessage.error(e.message||'下载失败')}
}
async function inspectRefs(asset){
  try{
    const refs=await api('/assets/'+encodeURIComponent(asset.id)+'/references')
    const count=Array.isArray(refs)?refs.length:(refs?.references?.length ?? refs?.count ?? 0)
    const detail=Array.isArray(refs)&&refs.length
      ? refs.map(r=>typeof r==='string'?r:(r.label||r.name||r.type||JSON.stringify(r))).slice(0,8).join('、')
      : (count ? `共 ${count} 处引用` : '当前未被任何草稿或历史版本引用')
    ElMessageBox.alert(detail,'素材引用情况 · '+asset.original_name,{confirmButtonText:'知道了'})
  }catch(e){ElMessage.error(e.message||'读取引用失败')}
}
async function deleteOne(asset){
  try{
    await ElMessageBox.confirm(`确定删除未使用的素材「${asset.original_name}」？若仍被草稿或历史版本引用，系统将自动拦截。`,'删除素材',{type:'warning',confirmButtonText:'确认删除',cancelButtonText:'取消'})
  }catch{return}
  try{
    await api('/assets/'+encodeURIComponent(asset.id),{method:'DELETE'})
    assets.value=assets.value.filter(item=>item.id!==asset.id)
    ElMessage.success('素材已删除')
  }catch(e){ElMessage.error(e.message)}
}
async function loadMore(){
  loading.value=true
  try{
    const next=await api('/assets?offset='+assets.value.length+'&kind='+encodeURIComponent(props.kind))
    assets.value.push(...next)
    more.value=next.length===100
  }catch(e){ElMessage.error(e.message)}finally{loading.value=false}
}
function openUpload(){
  file=null
  license.value=''
  error.value=''
  uploadOpen.value=true
}
function selectFile(event){
  file=event.target.files?.[0]||null
  error.value=''
}
async function upload(){
  if(!file){error.value='请选择要上传的文件。';return}
  if(isAudio.value&&!license.value.trim()){error.value='请填写原声来源与授权说明。';return}
  if(file.size>25*1024*1024){error.value='文件不能超过 25 MB。';return}
  uploading.value=true
  error.value=''
  try{
    const body=new FormData()
    body.append('file',file)
    if(isAudio.value)body.append('license',license.value)
    const result=await api('/assets',{method:'POST',body,timeoutMs:props.sprite?120000:20000})
    if(isAudio.value?!result.mime?.startsWith('audio/'):!result.mime?.startsWith('image/')){
      throw new Error(isAudio.value?'请选择 M4A 原声文件。':'请选择支持的图片文件。')
    }
    assets.value.unshift({id:result.assetId,original_name:file.name,width:result.width,height:result.height})
    emit('update:modelValue',result.assetId)
    uploadOpen.value=false
  }catch(e){error.value=e.name==='TimeoutError'?'上传结果暂未确认，请先在素材库检查文件是否已上传。':e.message}finally{uploading.value=false}
}
onMounted(loadMore)
</script>

<style scoped>
.picker{display:flex;gap:14px;align-items:center}
.picker-controls{display:flex;gap:8px;flex-wrap:wrap;flex:1}
.picker-controls .el-select{min-width:180px;flex:1}
.el-alert{margin-bottom:16px}
.lib-bar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}
.lib-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(168px,1fr));gap:12px;max-height:56vh;overflow:auto;padding:2px}
.lib-card{border:1px solid #e2e8f0;border-radius:8px;padding:10px;background:#fafcff;display:flex;flex-direction:column;gap:6px}
.lib-card.is-selected{border-color:var(--el-color-primary);background:#f0f7ff}
.lib-thumb{position:relative;display:flex;justify-content:center;padding:4px 0}
.lib-thumb :deep(.brand-image){width:100%;height:108px}
.lib-thumb :deep(.brand-image img){max-height:100px}
.lib-tag{position:absolute;top:6px;right:6px;font-size:11px;padding:1px 6px;border-radius:999px;font-weight:500}
.lib-tag.is-current{background:#409eff;color:#fff}
.lib-tag.is-used{background:#e6f4ea;color:#1e6f43}
.lib-name{font-size:12px;font-weight:600;color:#253650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.lib-dim{font-size:11px;color:#7b8492}
.lib-actions{display:flex;align-items:center;justify-content:space-between;gap:4px;margin-top:auto}
.lib-actions .el-button{margin:0;padding:0}
.lib-more{text-align:center;margin-top:14px}
</style>
<style>
.asset-lib-overlay{z-index:3200 !important}
.asset-upload-overlay{z-index:3300 !important}
</style>
