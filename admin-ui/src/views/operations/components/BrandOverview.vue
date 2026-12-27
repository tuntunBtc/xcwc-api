<template>
  <div class="overview">
    <header>
      <div>
        <h2>IP 概览</h2>
        <p>资料、互动分别发布。开放新领养前，请核对正式版本和领养码。</p>
      </div>
      <el-button v-if="canBrand('audit')" @click="emit('more','history')">版本记录</el-button>
    </header>
    <div class="summary">
      <section>
        <label>基本资料</label>
        <h3>{{ profileLabel(row) }}</h3>
        <p>{{ gaps.length ? '需补齐或启用' + gaps.join('、') : '名称、城市和正常头像已齐备' }}</p>
        <el-button v-if="canBrand('edit')" plain @click="emit('edit')">{{ gaps.length ? '完善资料' : '编辑资料' }}</el-button>
        <el-button v-if="canBrand('publish') && row.dirty" type="primary" :disabled="locked||!!gaps.length" @click="emit('more','publish')">发布资料</el-button>
      </section>
      <section>
        <label>小窝互动</label>
        <h3>{{ nestLabel(row) }}</h3>
        <p v-if="row.nest && !row.nest.version">可按需配置视频和首尾帧</p>
        <p v-else-if="row.nest">草稿第 {{ row.nest.version }} 版 · {{ row.nest.publishedVersion ? '已发布第 '+row.nest.publishedVersion+' 版' : '尚未发布' }}</p>
        <el-button plain @click="emit('go','NestInteractions')">{{ nestDirty(row) ? '核对互动' : '配置互动' }}</el-button>
      </section>
      <section>
        <label>新领养</label>
        <h3>{{ adoptionLabel[row.status] }}</h3>
        <p>已关联 {{ row.mappedEntities }} 个实体 · 已领养用户不受开关影响</p>
        <el-button v-if="canBrand('status')" plain :type="row.status==='listed'?'danger':'primary'" :disabled="locked || (row.status==='new' && !!gaps.length)" @click="emit('toggle')">
          {{ row.status==='new' ? '发布资料并开放新领养' : row.status==='listed'?'关闭新领养':'开放新领养' }}
        </el-button>
      </section>
    </div>
    <el-alert v-if="row.unmappedEntities" type="warning" :closable="false" :title="row.unmappedEntities+' 个同编码实体尚未关联，领养开关不覆盖这些实体。请在其他内容管理的实体关联中核对。'"/>
    <section v-if="todoItems.length" class="details todo-box">
      <h3>待处理事项（{{ todoItems.length }}）</h3>
      <ul class="todo-list">
        <li v-for="item in todoItems" :key="item.key">
          <span class="todo-dot" :class="item.level"></span>
          <span class="todo-text">{{ item.text }}</span>
          <el-button link type="primary" :disabled="item.disabled" @click="item.action()">{{ item.cta }}</el-button>
        </li>
      </ul>
    </section>
    <section class="details">
      <header>
        <h3>基本资料与核心图片{{ row.dirty?' · 草稿':'' }}</h3>
        <el-button link @click="emit('more','copyId')">复制 IP ID</el-button>
      </header>
      <p v-if="row.official && row.dirty">当前正式版 · {{ row.official.name }} / {{ row.official.city }}。发布前可核对全部资料变更。</p>
      <p>{{ row.description || '未填写简介' }}</p>
      <div class="assets">
        <div v-for="asset in assets" :key="asset.key" class="asset-item">
          <div class="asset-thumb">
            <template v-if="asset.kind==='nest-frame'">
              <FrameThumbnail
                v-if="asset.url"
                :key="asset.url"
                :url="asset.url"
                :label="asset.label"
                :queue="frameQueue"
              />
              <span v-else class="empty">{{ nestLoading ? '读取中' : asset.empty }}</span>
            </template>
            <template v-else>
              <BrandImage v-if="asset.id" :asset-id="asset.id"/>
              <span v-else class="empty">{{ asset.empty }}</span>
            </template>
          </div>
          <div class="asset-meta">
            <strong>{{ asset.label }}</strong>
            <small>{{ asset.usage }}</small>
            <div class="asset-actions">
              <el-button
                v-if="asset.editable"
                link
                type="primary"
                size="small"
                :loading="asset.kind==='nest-frame' ? uploadingFrameA : false"
                :disabled="locked || uploadingFrameA || savingAsset"
                @click="editAsset(asset)"
              >{{ asset.hasImage ? '更换图片' : '上传图片' }}</el-button>
              <el-button
                v-if="asset.hasImage"
                link
                type="primary"
                size="small"
                :loading="downloading===asset.key"
                @click="downloadOriginal(asset)"
              >下载原图</el-button>
              <a
                v-if="asset.templateUrl"
                class="template-link"
                :href="asset.templateUrl"
                :download="asset.templateDownloadName"
              >参考模板</a>
            </div>
          </div>
        </div>
      </div>
      <input
        ref="frameAInput"
        type="file"
        accept="image/png,image/jpeg,image/webp"
        hidden
        @change="onFrameAFile"
      >
      <el-dialog
        v-model="assetDialogOpen"
        append-to-body
        :title="editingAsset ? '编辑 · ' + editingAsset.label : '编辑图片'"
        width="min(560px,95vw)"
        :close-on-click-modal="false"
        destroy-on-close
      >
        <p v-if="editingAsset" class="dialog-hint">{{ editingAsset.hint }}</p>
        <BrandAssetPicker
          v-if="editingAsset"
          v-model="editingAssetId"
          :ip-name="row.name"
          :ip-asset-ids="ipAssetIds"
          :avatar="editingAsset.key==='avatar'"
          :turnaround="editingAsset.key==='turnaround'"
          :background="editingAsset.key==='background'"
          :disabled="savingAsset"
        />
        <template #footer>
          <el-button :disabled="savingAsset" @click="assetDialogOpen=false">取消</el-button>
          <el-button type="primary" :loading="savingAsset" @click="saveQuickAsset">保存草稿</el-button>
        </template>
      </el-dialog>
      <el-button link type="primary" @click="emit('go','BrandBackground')">管理背景（在家/外出/候选）</el-button>
      <el-button link type="primary" @click="emit('go','BrandExpressions')">表情与动画</el-button>
      <el-button v-if="canBrand('preview')" link type="primary" @click="emit('more','preview')">表情预览</el-button>
    </section>
    <section class="details">
      <h3>领养与商品</h3>
      <p>{{ row.status==='new'?'发布资料后可发码。':'发码前请核对数量与启用状态。' }}商品单独管理，同编码不会自动关联。</p>
      <el-button v-if="row.unmappedEntities && user.permissions.includes('content:read')" @click="router.push({path:'/operations/content',query:{tab:'entities'}})">核对未关联实体</el-button>
      <el-button v-if="canAdopt" @click="adoptions('tasks')">发码任务</el-button>
      <el-button v-if="canAdopt" @click="adoptions('birds')">关联实体</el-button>
      <el-button v-if="canAdopt && user.permissions.includes('adoption:manage')" :disabled="row.status==='new'" @click="adoptions('create')">去发码</el-button>
      <el-button v-if="user.permissions.includes('content:read')" @click="emit('more','products')">查看关联商品</el-button>
    </section>
  </div>
</template>
<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import useUserStore from '@/store/modules/user'
import { brandDetail, brandPayload, canBrand } from '@/api/brand-ip'
import { api, downloadAsset } from '@/api/operations'
import BrandImage from './BrandImage.vue'
import BrandAssetPicker from './BrandAssetPicker.vue'
import FrameThumbnail from '../nest/FrameThumbnail.vue'
import { createFrameQueue } from '../nest/frameQueue'
import { frames } from '../nest/frames'
import { avatar, missing, profileLabel, nestLabel, nestDirty, adoptionLabel } from '../brandWorkflow'

const props=defineProps({ row:{type:Object,required:true},locked:Boolean })
const emit=defineEmits(['edit','more','toggle','go','updated'])
const router=useRouter()
const user=useUserStore()
const downloading=ref('')
const frameQueue=createFrameQueue()
const frameAInput=ref()
const nestDraft=ref(null)
const nestLoading=ref(false)
const uploadingFrameA=ref(false)
const assetDialogOpen=ref(false)
const editingAsset=ref(null)
const editingAssetId=ref('')
const savingAsset=ref(false)

const canAdopt=computed(()=>user.permissions.includes('adoption:read'))
const canEditBrand=computed(()=>canBrand('edit'))
const canUploadNest=computed(()=>canBrand('edit') && user.permissions.includes('content:edit'))
const gaps=computed(()=>missing(props.row))

const builtinCodes=['awake_idle','fall_asleep','sleep_idle','wake_up','eat','drink','angry']
const builtinNames=['清醒待机','趴下入睡','睡眠待机','触摸唤醒','吃饭','喝水','生气']
const blankAction=(actionCode,name,group)=>({ actionCode,name,group,enabled:false,sound:true,videoId:null,firstFrameId:null,lastFrameId:null,triggers:[] })
const arrangeActions=rows=>{
  const base=builtinCodes.map((code,i)=>blankAction(code,builtinNames[i],i<4?'daily':i<6?'food':'emotion'))
  return [...base.map(a=>rows.find(r=>r.actionCode===a.actionCode)||a),...rows.filter(a=>!builtinCodes.includes(a.actionCode)&&a.actionCode!=='head_pat')]
}

function mediaPath(url){
  if(!url)return ''
  try{
    const path=new URL(url,location.origin).pathname
    return /^\/(?:test\/)?bird\/v1\/oss\/uploads\/[0-9a-f]{32}\.(?:mp4|png|jpg|jpeg|webp)$/.test(path)?path:''
  }catch{return ''}
}

const awakeIdleAction=computed(()=>{
  const list=Array.isArray(nestDraft.value?.actions)?nestDraft.value.actions:[]
  return list.find(a=>a.actionCode==='awake_idle')||null
})
const frameAUrl=computed(()=>mediaPath(awakeIdleAction.value?.firstFrameUrl||''))

const ipAssetIds=computed(()=>[
  avatar(props.row),
  props.row.turnaroundAssetId,
  props.row.backgroundAssetId,
  ...(Array.isArray(props.row.expressions)?props.row.expressions.map(e=>e.assetId):[])
].filter(Boolean))

const assets=computed(()=>[
  {
    key:'avatar',
    kind:'brand',
    label:'正常头像',
    usage:'选鸟列表与默认封面',
    hint:'上传或从素材库选用后保存资料草稿（自动启用为正常头像），发布资料后对小程序生效。',
    id:avatar(props.row),
    hasImage:!!avatar(props.row),
    editable:canEditBrand.value,
    empty:'待完善',
    fileSuffix:'头像'
  },
  {
    key:'turnaround',
    kind:'brand',
    label:'角色三视图',
    usage:'AI 合照与视频制作基准',
    hint:'建议上传包含正/侧/背视角的角色三视图，保存为资料草稿，发布资料后生效。',
    id:props.row.turnaroundAssetId,
    hasImage:!!props.row.turnaroundAssetId,
    editable:canEditBrand.value,
    empty:'未配置',
    fileSuffix:'三视图'
  },
  {
    key:'background',
    kind:'brand',
    label:'正式空窝背景',
    usage:'小鸟外出时展示',
    hint:'建议使用 9:16 竖版空窝图（JPG/WebP 更省流量），保存为资料草稿，发布资料后生效。',
    id:props.row.backgroundAssetId,
    hasImage:!!props.row.backgroundAssetId,
    editable:canEditBrand.value,
    empty:'公共图',
    fileSuffix:'空窝背景'
  },
  {
    key:'frameA',
    kind:'nest-frame',
    label:'图 A · 站立基准',
    usage:'日常陪伴 · 静止待机首帧',
    url:frameAUrl.value,
    hasImage:!!frameAUrl.value,
    editable:canUploadNest.value,
    empty:'待配置',
    fileSuffix:'图A站立基准',
    templateUrl:'https://api.xinchengip.com/bird/v1/images/awake-idle-first-frame-ref',
    templateDownloadName:'桂花鸟-清醒待机-首帧参考模板.png'
  }
])

async function loadNestDraft(birdId){
  if(!birdId){ nestDraft.value=null; return }
  nestLoading.value=true
  try{
    nestDraft.value=await api('/brand-ips/'+encodeURIComponent(birdId)+'/nest-interactions')
  }catch{
    nestDraft.value=null
  }finally{
    nestLoading.value=false
  }
}

watch(()=>props.row?.id,id=>loadNestDraft(id),{ immediate:true })

const todoItems=computed(()=>{
  const list=[]
  if(gaps.value.length && canBrand('edit')){
    list.push({ key:'gaps',level:'is-warn',text:'基本资料待补齐或启用：'+gaps.value.join('、'),cta:'完善资料',action:()=>emit('edit') })
  }
  if(!props.row.turnaroundAssetId && canBrand('edit')){
    list.push({ key:'turnaround',level:'is-info',text:'尚未上传角色三视图（制作 AI 互动视频和涂鸦合照时建议配置）',cta:'去上传',action:()=>editAsset(assets.value.find(a=>a.key==='turnaround')) })
  }
  if(props.row.dirty && !gaps.value.length && canBrand('publish')){
    list.push({ key:'profile-publish',level:'is-warn',text:'资料草稿有未发布修改，发布后小程序正式版才会同步',cta:'核对发布',disabled:props.locked,action:()=>emit('more','publish') })
  }
  if(props.row.nest && !props.row.nest.version){
    list.push({ key:'nest-empty',level:'is-info',text:'小窝互动尚未配置视频动作',cta:'去配置',action:()=>emit('go','NestInteractions') })
  }else if(nestDirty(props.row)){
    list.push({ key:'nest-dirty',level:'is-warn',text:'小窝互动草稿（第 '+props.row.nest.version+' 版）尚未发布',cta:'去核对发布',action:()=>emit('go','NestInteractions') })
  }
  if(props.row.unmappedEntities && user.permissions.includes('content:read')){
    list.push({ key:'entities',level:'is-warn',text:props.row.unmappedEntities+' 个同编码实体尚未关联此 IP',cta:'去核对',action:()=>router.push({path:'/operations/content',query:{tab:'entities'}}) })
  }
  return list
})

function editAsset(asset){
  if(!asset || !asset.editable)return
  if(asset.kind==='nest-frame'){
    if(frameAInput.value){
      frameAInput.value.value=''
      frameAInput.value.click()
    }
    return
  }
  editingAsset.value=asset
  editingAssetId.value=asset.id||''
  assetDialogOpen.value=true
}

async function saveQuickAsset(){
  if(!editingAsset.value || savingAsset.value)return
  savingAsset.value=true
  try{
    const detail=await brandDetail(props.row.id)
    if(detail.deleted)throw Error('该 IP 已删除，请先恢复。')
    const key=editingAsset.value.key
    const nextId=editingAssetId.value||''
    let payload
    if(key==='avatar'){
      payload=brandPayload({ ...detail, coverAssetId: nextId })
      if(Array.isArray(detail.expressions) && detail.expressions.length===10){
        payload.expressions=detail.expressions.map(entry=>(
          entry.type==='normal' ? { ...entry, assetId: nextId, listed: !!nextId } : entry
        ))
      }
    }else if(key==='turnaround'){
      payload=brandPayload({ ...detail, turnaroundAssetId: nextId || null })
    }else{
      payload=brandPayload({ ...detail, backgroundAssetId: nextId || null })
    }
    await api('/brand-ips/'+encodeURIComponent(detail.id),{
      method:'PUT',
      body:{ expectedVersion: detail.draftVersion, content: payload }
    })
    assetDialogOpen.value=false
    ElMessage.success(editingAsset.value.label+'草稿已保存，发布资料后生效')
    emit('updated')
  }catch(e){
    ElMessage.error(e.message||'保存图片失败')
  }finally{
    savingAsset.value=false
  }
}

async function onFrameAFile(e){
  const file=e.target.files?.[0]
  if(!file || uploadingFrameA.value)return
  uploadingFrameA.value=true
  try{
    if(file.size===0 || file.size>50*1024*1024)throw Error('文件应为 50 MiB 以内的非空图片')
    const endpoint='/brand-ips/'+encodeURIComponent(props.row.id)+'/nest-interactions'
    const draft=await api(endpoint)
    const actions=arrangeActions(Array.isArray(draft.actions)?draft.actions:[])
    const awake=actions.find(a=>a.actionCode==='awake_idle')
    if(awake?.videoUrl){
      const [img,vid]=await Promise.all([frames.imageSize(file),frames.videoSize(mediaPath(awake.videoUrl))])
      if(img.width!==vid.width || img.height!==vid.height){
        throw Error(`首帧图片尺寸（${img.width}×${img.height}）须与当前「清醒待机」视频尺寸（${vid.width}×${vid.height}）一致`)
      }
    }
    const form=new FormData()
    form.append('file',file,file.name)
    const uploaded=await api('/oss/uploads',{ method:'POST', body:form, timeoutMs:180000 })
    awake.firstFrameId=uploaded.id
    awake.firstFrameUrl=uploaded.url
    const snapshot=actions.map(({ actionCode,name,group,enabled,sound,videoId,firstFrameId,lastFrameId,triggers })=>({
      actionCode,name,group,enabled,sound,videoId,firstFrameId,lastFrameId,triggers
    }))
    const saved=await api(endpoint,{
      method:'PUT',
      body:{ expectedVersion: draft.version, actions: snapshot }
    })
    nestDraft.value=saved
    ElMessage.success('图 A · 站立基准（清醒待机首帧）已保存到互动草稿')
    emit('updated')
  }catch(err){
    ElMessage.error(err.message||'上传图 A 失败')
  }finally{
    uploadingFrameA.value=false
  }
}

async function downloadOriginal(asset){
  downloading.value=asset.key
  try{
    if(asset.kind==='nest-frame'){
      const r=await fetch(asset.url)
      if(!r.ok)throw Error('原图下载失败')
      const blob=await r.blob()
      const ext=({'image/webp':'webp','image/jpeg':'jpg','image/png':'png'})[blob.type]||'png'
      const url=URL.createObjectURL(blob)
      const a=document.createElement('a')
      a.href=url
      a.download=(props.row.name||'小鸟IP')+'-'+asset.fileSuffix+'.'+ext
      a.click()
      setTimeout(()=>URL.revokeObjectURL(url),3000)
    }else{
      await downloadAsset(asset.id,(props.row.name||'小鸟IP')+'-'+asset.fileSuffix)
    }
  }catch(e){
    ElMessage.error(e.message||'下载原图失败')
  }finally{
    downloading.value=''
  }
}
function adoptions(view){
  router.push({path:'/adoptions/birds',query:{characterId:props.row.id,view}})
}
</script>
<style scoped>
.overview{max-width:1260px}
header,.assets,.assets>div{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
header{justify-content:space-between}
h2,h3,p{margin:0}
h2,h3{color:#253650}
h2{font-size:20px}
h3{font-size:17px;margin:8px 0}
p,label{font-size:14px;color:#5c6d81;line-height:1.6}
p{margin:6px 0 14px;overflow-wrap:anywhere}
.summary{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(270px,100%),1fr));gap:16px;margin:8px 0 20px}
section{border:1px solid #dee6ef;border-radius:10px;padding:18px}
.summary section{background:#f6f9fd}
.details{margin:16px 0}
.todo-box{background:#fffdf7;border-color:#f0dec0}
.todo-list{list-style:none;margin:8px 0 0;padding:0;display:flex;flex-direction:column;gap:8px}
.todo-list li{display:flex;align-items:center;gap:10px;font-size:14px;color:#334155}
.todo-dot{width:8px;height:8px;border-radius:50%;flex:none}
.todo-dot.is-warn{background:#e6a23c}
.todo-dot.is-info{background:#409eff}
.todo-text{flex:1}
.assets{gap:18px;margin:18px 0;color:#526279;font-size:14px}
.asset-item{padding:12px 14px;border:1px solid #e6edf5;border-radius:8px;background:#fafcff;min-width:240px}
.asset-thumb{width:64px;height:64px;flex:none;display:grid;place-items:center;border-radius:6px;overflow:hidden}
.asset-thumb :deep(.thumb){width:64px;height:64px;border-radius:6px;background:#f4f6f9}
.asset-meta{display:flex;flex-direction:column;gap:2px}
.asset-meta strong{color:#253650;font-size:14px}
.asset-meta small{color:#7b8492;font-size:12px}
.asset-actions{display:flex;align-items:center;gap:10px;margin-top:4px;flex-wrap:wrap}
.asset-actions .el-button{margin:0;padding:0}
.template-link{font-size:12px;color:#64748b;text-decoration:none;line-height:1}
.template-link:hover{color:#409eff;text-decoration:underline}
.dialog-hint{margin:0 0 14px;font-size:13px;color:#5c6d81;line-height:1.5}
.empty{display:grid;place-items:center;background:#f4f6f9;border-radius:6px;width:64px;height:64px;font-size:12px;color:#7b8492}
.el-button{margin:4px 10px 4px 0}
</style>
