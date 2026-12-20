<template>
<div class="expression-page" v-loading="loading">
  <NestConfigNav :bird-name="item?.name" :asset-id="item?.mainAssetId" :subtitle="subtitle"/>

  <el-alert
    type="info"
    show-icon
    :closable="false"
    title="使用范围说明：当前小程序仅使用「正常」图作为 IP 头像（也可在 IP 列表「编辑资料」中直接修改）；其余 9 个表情及待机动画暂未接入小程序，配置不影响线上。"
  />

  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false">
    <el-button link @click="load">重新加载</el-button>
  </el-alert>

  <el-alert v-if="item?.unmappedEntities" type="warning" show-icon :closable="false" :title="'发现 '+item.unmappedEntities+' 个同编码实体尚未关联此 IP。上下架暂不覆盖这些旧实体，请先核对实体关联。'"/>

  <el-alert v-if="pending" type="warning" show-icon :title="pendingTitle" :closable="false">
    <el-button size="small" @click="retry" :loading="busy">重试原操作</el-button>
  </el-alert>

  <div class="toolbar">
    <div class="toolbar-left">
      <el-input v-model="search" clearable placeholder="搜索状态 / 表情名称 / ID" style="width:220px"/>
      <span class="summary">
        已配置 {{ item?.configured || 0 }} / 10
        <el-tag v-if="item?.dirty" size="small" type="warning">有未发布修改</el-tag>
      </span>
      <span v-if="!normalReady" class="blocker-hint">发布需先上传并启用「正常」图</span>
    </div>
    <div class="toolbar-right">
      <el-button v-if="canBrand('preview')" @click="preview" :disabled="busy">预览表情</el-button>
      <el-button v-if="canBrand('publish')" type="primary" @click="publish" :disabled="busy||!!pending||!item?.dirty||!normalReady">发布资料</el-button>
    </div>
  </div>

  <div class="slot-grid">
    <article
      v-for="row in visibleSlots"
      :key="row.id"
      class="slot-card"
      :class="{'is-normal': row.type==='normal', 'is-empty': !row.assetId}"
    >
      <div class="slot-head">
        <div class="slot-title">
          <strong>{{ stateNames[row.type] }}</strong>
          <el-tag v-if="row.type==='normal'" size="small" type="success">必填 · 头像</el-tag>
          <el-tag v-else size="small" type="info" effect="plain">暂未接入</el-tag>
        </div>
        <el-switch
          v-if="row.assetId && canBrand('edit')"
          :model-value="row.listed"
          size="small"
          active-text="启用"
          :disabled="busy"
          @change="setListed(row)"
        />
        <el-tag v-else-if="row.assetId" size="small" :type="row.listed?'success':'info'">{{ row.listed?'已启用':'已停用' }}</el-tag>
      </div>

      <div class="slot-body">
        <template v-if="row.assetId">
          <BrandImage :asset-id="row.assetId"/>
          <div class="slot-meta">
            <div class="slot-name" :title="row.name">{{ row.name }}</div>
            <el-tooltip :content="'点击复制表情 ID：'+row.id" placement="top">
              <button type="button" class="copy-id" @click="copy(row.id)">ID {{ row.id.slice(0,10) }}… 复制</button>
            </el-tooltip>
          </div>
        </template>
        <div v-else class="slot-placeholder">
          <span>尚未配置图片</span>
          <el-button v-if="canBrand('edit')" size="small" type="primary" plain :disabled="busy" @click="edit(row, true)">+ 上传配置</el-button>
        </div>
      </div>

      <div v-if="row.assetId && canBrand('edit')" class="slot-actions">
        <el-button link type="primary" size="small" :disabled="busy" @click="edit(row, false)">编辑</el-button>
        <el-button link type="danger" size="small" :disabled="busy" @click="remove(row)">清空</el-button>
      </div>
    </article>
  </div>

  <el-collapse v-if="item?.animationEditingEnabled&&(canBrand('edit')||canBrand('preview'))" class="anim-collapse">
    <el-collapse-item name="anim" title="待机精灵动画（小程序暂未接入，点击展开）">
      <BrandAnimationPanel :item="item" :busy="busy||loading" @saved="value=>item=value"/>
    </el-collapse-item>
  </el-collapse>

  <el-dialog v-model="editOpen" :title="creating?'配置表情 · '+(stateNames[form.type]||''):'编辑表情 · '+(stateNames[form.type]||'')" width="min(640px,95vw)" :before-close="closeEdit" :close-on-click-modal="false" destroy-on-close>
    <el-form label-position="top">
      <el-form-item label="状态类型">
        <el-input :model-value="stateNames[form.type]" readonly/>
      </el-form-item>
      <el-form-item label="表情名称" required>
        <el-input v-model="form.name" maxlength="60" show-word-limit/>
      </el-form-item>
      <el-form-item label="表情图片">
        <BrandAssetPicker v-model="form.assetId" :avatar="form.type==='normal'"/>
      </el-form-item>
      <el-form-item label="表情 ID">
        <el-input :model-value="form.id" readonly/>
      </el-form-item>
    </el-form>
    <el-alert v-if="reused" type="warning" :closable="false" title="这张图片已用于本 IP 的其他表情。保存表示明确复用，请确认符合该状态。"/>
    <el-alert v-if="formError" :title="formError" type="error" :closable="false"/>
    <template #footer>
      <el-button @click="closeEdit(()=>editOpen=false)" :disabled="busy">取消</el-button>
      <el-button type="primary" :loading="busy" @click="save">保存表情草稿</el-button>
    </template>
  </el-dialog>

  <BrandPreview v-model="previewOpen" :item="item"/>
</div>
</template>

<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { onBeforeRouteLeave } from 'vue-router'
import { api } from '@/api/operations'
import { confirmProfile } from './brandWorkflow'
import { brandDetail, brandPayload, brandAction, canBrand, pendingBrandAction, retryBrandAction } from '@/api/brand-ip'
import BrandImage from './components/BrandImage.vue'
import BrandAssetPicker from './components/BrandAssetPicker.vue'
import BrandPreview from './components/BrandPreview.vue'
import BrandAnimationPanel from './components/BrandAnimationPanel.vue'
import NestConfigNav from './nest/NestConfigNav.vue'

const route = useRoute()
const item = ref(null)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const pending = ref(pendingBrandAction())
const form = ref({})
const formError = ref('')
const editOpen = ref(false)
const previewOpen = ref(false)

const stateNames = {
  normal: '正常',
  happy: '开心',
  hungry: '饥饿',
  thirsty: '口渴',
  lonely: '需要陪伴',
  shy: '害羞',
  angry: '生气',
  crying: '大哭',
  confused: '疑惑',
  veryHappy: '很开心'
}
const actionLabel = { list: '上架', delist: '下架', publish: '发布更新', rollback: '回滚' }

const search = ref('')
const creating = ref(false)

const subtitle = computed(() => {
  if (!item.value) return ''
  const parts = [item.value.city || '城市待完善']
  if (item.value.code) parts.push('IP 编码：' + item.value.code)
  return parts.join(' · ')
})

const pendingTitle = computed(() => {
  if (!pending.value) return ''
  const name = pending.value.name || item.value?.name || pending.value.id
  const act = actionLabel[pending.value.body?.action] || pending.value.body?.action || '操作'
  return `「${name} · ${act}」结果尚未确认，请重试原操作。`
})

const normalReady = computed(() => {
  const normal = (item.value?.expressions || []).find(e => e.type === 'normal')
  return !!(normal && normal.assetId && normal.listed)
})

const visibleSlots = computed(() => {
  const keyword = search.value.trim().toLowerCase()
  const list = item.value?.expressions || []
  if (!keyword) return list
  return list.filter(e => [e.name, e.id, stateNames[e.type]].some(v => String(v || '').toLowerCase().includes(keyword)))
})

let original = ''
const dirty = computed(() => editOpen.value && JSON.stringify(form.value) !== original)
const reused = computed(() => form.value.assetId && item.value?.expressions.some(e => e.id !== form.value.id && e.assetId === form.value.assetId))

async function load() {
  loading.value = true
  error.value = ''
  try {
    item.value = await brandDetail(String(route.params.id))
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

async function copy(value) {
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制表情 ID')
  } catch {
    ElMessage.warning('复制失败，请选择完整 ID')
  }
}

function edit(row, add = false) {
  creating.value = add
  form.value = add ? { ...row, name: row.name || stateNames[row.type], listed: true } : { ...row }
  original = JSON.stringify(form.value)
  formError.value = ''
  editOpen.value = true
}

async function discard() {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('表情修改尚未保存，确定放弃？', '未保存修改', {
      confirmButtonText: '放弃修改',
      cancelButtonText: '继续编辑',
      type: 'warning'
    })
    return true
  } catch { return false }
}

async function closeEdit(done) {
  if (!busy.value && await discard()) done()
}

onBeforeRouteLeave(async () => !busy.value && await discard())

async function persist(row) {
  const current = item.value
  const payload = brandPayload(current)
  payload.expressions = current.expressions.map(e => e.id === row.id ? row : e)
  item.value = await api('/brand-ips/' + encodeURIComponent(current.id), {
    method: 'PUT',
    body: { expectedVersion: current.draftVersion, content: payload }
  })
}

async function save() {
  if (!form.value.name?.trim()) { formError.value = '请填写表情名称。'; return }
  if (!form.value.assetId) { formError.value = '请上传或选择表情图片。'; return }
  busy.value = true
  formError.value = ''
  try {
    await persist({ ...form.value, name: form.value.name.trim() })
    editOpen.value = false
    ElMessage.success('表情草稿已保存')
  } catch (e) {
    formError.value = e.message
  } finally {
    busy.value = false
  }
}

async function updateRow(row, message) {
  busy.value = true
  error.value = ''
  try {
    await persist(row)
    ElMessage.success(message)
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

function setListed(row) {
  return updateRow({ ...row, listed: !row.listed }, row.listed ? '已停用，发布后生效' : '已启用，发布后生效')
}

async function remove(row) {
  try {
    await ElMessageBox.confirm('清空「' + row.name + '」的配置？素材原文件仍保留在素材库中。', '清空表情', { type: 'warning', confirmButtonText: '确认清空', cancelButtonText: '取消' })
  } catch { return }
  await updateRow({ ...row, assetId: '', listed: false, name: stateNames[row.type] }, '表情已从草稿清空')
}

async function preview() {
  busy.value = true
  try {
    await api('/brand-ips/' + item.value.id + '/preview', { method: 'POST' })
    previewOpen.value = true
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function publish() {
  busy.value = true
  error.value = ''
  try {
    if (!await confirmProfile(item.value)) return
    await brandAction(item.value, 'publish')
    ElMessage.success('整份 IP 资料已发布，新领养状态保持不变')
    await load()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
    pending.value = pendingBrandAction()
  }
}

async function retry() {
  busy.value = true
  try {
    await retryBrandAction()
    await load()
    ElMessage.success('已确认操作成功')
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
    pending.value = pendingBrandAction()
  }
}

onMounted(load)
</script>

<style scoped>
.expression-page{padding:24px;background:#fff;min-height:calc(100vh - 84px)}
.toolbar{display:flex;justify-content:space-between;align-items:center;margin:18px 0;gap:12px;flex-wrap:wrap}
.toolbar-left,.toolbar-right{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.summary{font-size:13px;color:#52645a;display:inline-flex;align-items:center;gap:8px}
.blocker-hint{font-size:12px;color:#b45309;background:#fff4e5;padding:3px 8px;border-radius:4px}
.slot-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:14px}
.slot-card{border:1px solid #e5e7eb;border-radius:10px;padding:14px;background:#fff;display:flex;flex-direction:column;gap:12px}
.slot-card.is-normal{border-color:#86efac;background:#f7fdf9}
.slot-card.is-empty{border-style:dashed;background:#fafafa}
.slot-head{display:flex;justify-content:space-between;align-items:center;gap:8px}
.slot-title{display:flex;align-items:center;gap:6px;flex-wrap:wrap}
.slot-body{display:flex;align-items:center;gap:12px;min-height:68px}
.slot-meta{min-width:0;flex:1;display:flex;flex-direction:column;gap:4px}
.slot-name{font-size:14px;font-weight:500;color:#1f2937;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.copy-id{border:0;background:none;padding:0;color:#7b8492;font-size:12px;cursor:pointer;text-align:left}
.copy-id:hover{color:var(--el-color-primary)}
.slot-placeholder{flex:1;display:flex;align-items:center;justify-content:space-between;gap:8px;color:#909399;font-size:13px}
.slot-actions{display:flex;justify-content:flex-end;gap:10px;border-top:1px solid #f0f2f5;padding-top:8px}
.anim-collapse{margin-top:20px}
.anim-collapse :deep(.el-collapse-item__header){font-size:14px;color:#606266}
.el-alert{margin-bottom:14px}
.el-form-item :deep(.picker){width:100%}
@media(max-width:700px){.expression-page{padding:14px}}
</style>
