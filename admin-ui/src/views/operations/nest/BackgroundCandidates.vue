<template>
  <section class="background-page">
    <NestConfigNav :bird-name="birdName" :asset-id="birdAssetId" :subtitle="birdSubtitle"/>
    <el-alert v-if="unpublished" title="资料尚未发布。可在后台准备候选背景，发布资料后开发版才能读取。" type="info" :closable="false"/>
    <header class="page-heading">
      <div>
        <h1>候选背景</h1>
        <p>仅用于开发版小程序按顺序切换试用，不影响正式线上用户。可拖拽卡片或使用前移/后移调整顺序。</p>
      </div>
      <el-button v-if="editable&&ready" type="primary" :loading="saving"
        :disabled="!dirty||busy||conflict" @click="save">保存候选背景</el-button>
    </header>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false">
      <el-button v-if="!ready||conflict" link type="primary" :disabled="loading" @click="reload">读取最新配置</el-button>
    </el-alert>
    <div v-if="loading" class="loading" role="status">正在读取候选背景…</div>
    <template v-else-if="ready">
      <div class="toolbar">
        <div>
          <strong>{{ images.length }} / {{ limit }} 张</strong>
          <span class="state" role="status">{{ uploading ? uploadProgress : dirty ? '有未保存修改' : savedMessage }}</span>
        </div>
        <el-button v-if="uploadable" :loading="uploading" :disabled="locked||images.length>=limit" @click="fileInput.click()">上传图片</el-button>
      </div>
      <p v-if="editable&&!uploadable" class="hint">当前账号可调整已配置图片，上传图片需要素材编辑权限。</p>
      <ul v-if="uploadFailures.length" class="upload-errors" aria-label="上传失败的文件">
        <li v-for="failure in uploadFailures" :key="failure">{{ failure }}</li>
      </ul>
      <el-empty v-if="!images.length" :description="uploadable?'暂无候选背景，可上传 PNG、JPEG 或 WebP 图片':'暂无候选背景'"/>
      <ol v-else class="image-list" aria-label="候选背景顺序">
        <li
          v-for="(image,index) in images"
          :key="image.imageId"
          class="image-card"
          :class="{'is-draggable': editable&&!locked, 'is-dragging': dragIndex===index, 'is-drag-over': dragOverIndex===index&&dragIndex!==index}"
          :draggable="editable&&!locked"
          @dragstart="onDragStart(index, $event)"
          @dragover.prevent="onDragOver(index)"
          @dragleave="onDragLeave(index)"
          @drop.prevent="onDrop(index)"
          @dragend="onDragEnd"
        >
          <button type="button" class="background-image" :aria-label="'预览候选背景 '+(index+1)" @click="preview(image,index)">
            <el-image :src="image.imageUrl" alt="" fit="contain" lazy>
              <template #error><span class="image-placeholder">图片加载失败</span></template>
            </el-image>
          </button>
          <div class="image-caption">
            <span>候选背景 {{ index+1 }}</span>
            <span v-if="editable&&!locked" class="drag-hint" title="可拖拽调整顺序">⋮⋮</span>
          </div>
          <div v-if="editable" class="image-actions">
            <el-button link :disabled="locked||index===0" @click="move(index,-1)">前移</el-button>
            <el-button link :disabled="locked||index===images.length-1" @click="move(index,1)">后移</el-button>
            <el-button link type="danger" :disabled="locked" @click="images.splice(index,1)">移除</el-button>
          </div>
        </li>
      </ol>
    </template>
    <input v-if="uploadable" ref="fileInput" hidden type="file" accept="image/png,image/jpeg,image/webp"
      multiple @change="upload">
    <el-dialog v-model="previewOpen" :title="previewTitle" width="min(720px, 92vw)" append-to-body destroy-on-close>
      <el-image class="preview-image" :src="previewUrl" :alt="previewTitle" fit="contain">
        <template #error><span class="image-placeholder">图片加载失败</span></template>
      </el-image>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import { brandDetail, canBrand } from '@/api/brand-ip'
import useUserStore from '@/store/modules/user'
import NestConfigNav from './NestConfigNav.vue'

const route = useRoute()
const birdId = String(route.params.id)
const path = '/brand-ips/' + encodeURIComponent(birdId) + '/background-candidates'
const limit = 64
const editable = canBrand('edit')
const uploadable = editable && useUserStore().permissions.includes('content:edit')
const unpublished = ref(false)
const birdName = ref('')
const birdAssetId = ref('')
const birdSubtitle = ref('')
const fileInput = ref()
const images = ref([])
const version = ref(0)
const savedIds = ref([])
const ready = ref(false)
const loading = ref(false)
const saving = ref(false)
const uploading = ref(false)
const conflict = ref(false)
const error = ref('')
const uploadFailures = ref([])
const uploadProgress = ref('')
const savedMessage = ref('')
const previewOpen = ref(false)
const previewTitle = ref('')
const previewUrl = ref('')
const dragIndex = ref(-1)
const dragOverIndex = ref(-1)

const imageTypes = ['image/png', 'image/jpeg', 'image/webp']
const uploadErrors = {
  PUBLIC_UPLOAD_FORMAT_UNSUPPORTED: '请选择 PNG、JPEG 或 WebP 图片。',
  PUBLIC_UPLOAD_CORRUPT: '图片无法读取，请检查文件。',
  PUBLIC_UPLOAD_SIZE_INVALID: '单张图片不能超过 50 MiB。',
  PUBLIC_UPLOAD_DIMENSIONS_INVALID: '图片尺寸超过限制。',
  OSS_UPLOAD_NOT_CONFIGURED: '当前环境未配置 OSS 上传。',
  OSS_UPLOAD_FAILED: '图片未能上传到 OSS，请稍后重试。'
}
const imageIds = computed(() => images.value.map(image => image.imageId))
const dirty = computed(() => JSON.stringify(imageIds.value) !== JSON.stringify(savedIds.value))
const busy = computed(() => loading.value || uploading.value || saving.value)
const locked = computed(() => busy.value || conflict.value)

function applyConfiguration(data) {
  images.value = data.images
  version.value = data.version
  savedIds.value = data.images.map(image => image.imageId)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [item, data] = await Promise.all([brandDetail(birdId), api(path)])
    unpublished.value = item.status === 'new'
    birdName.value = item.name
    birdAssetId.value = item.mainAssetId || ''
    birdSubtitle.value = [item.city || '城市待完善', item.code ? 'IP 编码：' + item.code : ''].filter(Boolean).join(' · ')
    applyConfiguration(data)
    conflict.value = false
    uploadFailures.value = []
    savedMessage.value = editable ? '' : '只读'
    ready.value = true
  } catch (e) {
    error.value = '候选背景读取失败。' + e.message
  } finally {
    loading.value = false
  }
}

async function confirmDiscard() {
  try {
    await ElMessageBox.confirm('候选背景有未保存的修改。', '未保存修改', {
      type: 'warning', confirmButtonText: '放弃修改', cancelButtonText: '继续编辑'
    })
    return true
  } catch { return false }
}

async function reload() {
  if (busy.value || (dirty.value && !await confirmDiscard())) return
  await load()
}

function move(index, offset) {
  const [image] = images.value.splice(index, 1)
  images.value.splice(index + offset, 0, image)
}

function onDragStart(index, event) {
  if (!editable || locked.value) return
  dragIndex.value = index
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', String(index))
  }
}

function onDragOver(index) {
  if (dragIndex.value === -1) return
  dragOverIndex.value = index
}

function onDragLeave(index) {
  if (dragOverIndex.value === index) dragOverIndex.value = -1
}

function onDrop(targetIndex) {
  const from = dragIndex.value
  dragIndex.value = -1
  dragOverIndex.value = -1
  if (from === -1 || from === targetIndex || !editable || locked.value) return
  const [moved] = images.value.splice(from, 1)
  images.value.splice(targetIndex, 0, moved)
}

function onDragEnd() {
  dragIndex.value = -1
  dragOverIndex.value = -1
}

function preview(image, index) {
  previewTitle.value = '候选背景 ' + (index + 1)
  previewUrl.value = image.imageUrl
  previewOpen.value = true
}

async function upload(event) {
  const files = Array.from(event.target.files)
  event.target.value = ''
  if (!files.length || locked.value || !ready.value) return
  uploadFailures.value = []
  error.value = ''
  if (images.value.length + files.length > limit) {
    error.value = '最多可配置 64 张背景。请减少本次选择的图片数量。'
    return
  }
  uploading.value = true
  try {
    for (const [index, file] of files.entries()) {
      uploadProgress.value = '正在上传 ' + (index + 1) + ' / ' + files.length + ' 张'
      const body = new FormData()
      body.append('file', file)
      try {
        if (file.type && !imageTypes.includes(file.type)) throw Error(uploadErrors.PUBLIC_UPLOAD_FORMAT_UNSUPPORTED)
        const asset = await api('/oss/uploads', { method: 'POST', body, timeoutMs: 180000 })
        if (!imageTypes.includes(asset.mime)) throw Error(uploadErrors.PUBLIC_UPLOAD_FORMAT_UNSUPPORTED)
        if (!imageIds.value.includes(asset.id)) images.value.push({ imageId: asset.id, imageUrl: asset.url })
      } catch (e) {
        const detail = e.name === 'TimeoutError' ? '上传超时' : uploadErrors[e.code] || e.message
        uploadFailures.value.push(file.name + '：' + detail)
      }
    }
  } finally {
    uploading.value = false
  }
}

async function save() {
  if (!editable || !ready.value || locked.value || !dirty.value) return
  saving.value = true
  error.value = ''
  try {
    if (!imageIds.value.length) {
      try {
        await ElMessageBox.confirm('保存后，这只鸟的候选背景列表将为空。', '清空候选背景', {
          type: 'warning', confirmButtonText: '确认清空', cancelButtonText: '取消'
        })
      } catch { return }
    }
    const data = await api(path, { method: 'PUT', body: { expectedVersion: version.value, imageIds: imageIds.value } })
    applyConfiguration(data)
    savedMessage.value = '候选背景已保存'
    uploadFailures.value = []
  } catch (e) {
    conflict.value = e.code === 'NEST_VERSION_CONFLICT'
    error.value = conflict.value ? '其他人已更新候选背景，请读取最新配置后继续。' : '候选背景未能保存。' + e.message
  } finally {
    saving.value = false
  }
}

function canLeave() {
  return !saving.value && !uploading.value && (!dirty.value || confirmDiscard())
}
function warnBeforeUnload(event) {
  if (dirty.value || saving.value || uploading.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

onMounted(() => {
  window.addEventListener('beforeunload', warnBeforeUnload)
  load()
})
onBeforeRouteLeave(canLeave)
onBeforeRouteUpdate((to, from) => to.params.id === from.params.id || canLeave())
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnBeforeUnload))
</script>

<style scoped>
.background-page{padding:24px;min-height:calc(100vh - 84px);color:var(--el-text-color-primary)}
.page-heading,.toolbar{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:12px}
.page-heading{margin-bottom:20px}
.page-heading h1{margin:0 0 8px;font-size:22px}
.page-heading p,.hint,.loading{color:var(--el-text-color-regular);margin:0;line-height:1.55}
.toolbar{padding:12px 16px;margin-bottom:14px;border:1px solid var(--el-border-color-light);border-radius:8px;background:var(--el-fill-color-light)}
.state{margin-left:12px;color:var(--el-text-color-regular);font-size:13px}
.hint{margin-bottom:12px}
.upload-errors{margin:0 0 14px;color:var(--el-color-danger);overflow-wrap:anywhere}
.el-alert{margin-bottom:14px}
.image-list{margin:0;padding:0;display:grid;grid-template-columns:repeat(auto-fill,minmax(148px,1fr));gap:14px;list-style:none}
.image-card{min-width:0;overflow:hidden;background:var(--el-bg-color);border:1px solid var(--el-border-color-light);border-radius:8px;transition:border-color .15s,opacity .15s,transform .15s}
.image-card.is-draggable{cursor:grab}
.image-card.is-dragging{opacity:.45;cursor:grabbing}
.image-card.is-drag-over{border-color:var(--el-color-primary);box-shadow:0 0 0 2px rgba(64,158,255,.2)}
.background-image{display:block;width:100%;height:200px;border:0;padding:0;background:var(--el-fill-color-light);cursor:zoom-in}
.background-image:focus-visible{outline:2px solid var(--el-color-primary);outline-offset:-2px}
.background-image .el-image{display:block;width:100%;height:100%}
.preview-image{display:block;width:100%;height:min(64vh,600px)}
.image-placeholder{display:grid;place-items:center;height:100%;font-size:13px;color:var(--el-text-color-regular)}
.image-caption,.image-actions{padding:10px 12px}
.image-caption{font-weight:600;display:flex;justify-content:space-between;align-items:center}
.drag-hint{color:#909399;font-size:13px;letter-spacing:-1px}
.image-actions{display:flex;gap:6px;flex-wrap:wrap;padding-top:0}
.image-actions .el-button{margin:0}
@media(max-width:600px){.background-page{padding:14px}.image-list{grid-template-columns:repeat(auto-fill,minmax(128px,1fr))}.background-image{height:150px}}
</style>
