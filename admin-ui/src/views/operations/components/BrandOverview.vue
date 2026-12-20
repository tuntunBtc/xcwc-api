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
    <section class="details">
      <header>
        <h3>基本资料{{ row.dirty?' · 草稿':'' }}</h3>
        <el-button link @click="emit('more','copyId')">复制 IP ID</el-button>
      </header>
      <p v-if="row.official && row.dirty">当前正式版 · {{ row.official.name }} / {{ row.official.city }}。发布前可核对全部资料变更。</p>
      <p>{{ row.description || '未填写简介' }}</p>
      <div class="assets">
        <div v-for="asset in assets" :key="asset.label">
          <BrandImage v-if="asset.id" :asset-id="asset.id"/>
          <span v-else class="empty">{{ asset.empty }}</span>
          <span>{{ asset.label }}</span>
        </div>
      </div>
      <el-button link type="primary" @click="emit('go','BrandBackground')">管理正式空窝背景</el-button>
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
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import useUserStore from '@/store/modules/user'
import { canBrand } from '@/api/brand-ip'
import BrandImage from './BrandImage.vue'
import { avatar, missing, profileLabel, nestLabel, nestDirty, adoptionLabel } from '../brandWorkflow'
const props=defineProps({ row:{type:Object,required:true},locked:Boolean })
const emit=defineEmits(['edit','more','toggle','go'])
const router=useRouter()
const user=useUserStore()
const canAdopt=computed(()=>user.permissions.includes('adoption:read'))
const gaps=computed(()=>missing(props.row))
const assets=computed(()=>[
  { label:'正常头像',id:avatar(props.row),empty:'待完善' },
  { label:'三视图（选填）',id:props.row.turnaroundAssetId,empty:'未配置' },
  { label:'空窝背景（选填）',id:props.row.backgroundAssetId,empty:'公共图' }
])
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
.assets{gap:32px;margin:18px 0;color:#526279;font-size:14px}
.empty{display:grid;place-items:center;background:#f4f6f9;border-radius:6px;width:64px;height:64px;font-size:12px}
.el-button{margin:4px 10px 4px 0}
</style>
