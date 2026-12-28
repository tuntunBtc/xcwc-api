<template>
  <div class="images-page">
    <div class="page-head">
      <div>
        <h2>图片管理</h2>
        <p>集中管理常用参考图、空窝背景与通用素材；每张图片按编码提供公开只读地址，换图不换编码即可同步更新。</p>
      </div>
      <div class="head-actions">
        <el-button @click="load" :loading="loading">刷新</el-button>
        <el-button v-if="canEdit" type="primary" @click="openCreate">新增图片</el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" class="mb16">
      <el-button link @click="load">重试</el-button>
    </el-alert>

    <div class="filter-bar">
      <el-input
        v-model="filters.query"
        clearable
        placeholder="搜索图片名称、编码或备注"
        style="width: 260px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-select
        v-model="filters.category"
        clearable
        placeholder="全部分类"
        style="width: 170px"
        @change="search"
      >
        <el-option v-for="c in categoryOptions" :key="c" :label="c" :value="c" />
      </el-select>
      <el-button type="primary" plain @click="search">搜索</el-button>
      <el-button @click="resetFilters">重置</el-button>
    </div>

    <el-table v-loading="loading" :data="items" row-key="id" border empty-text="暂无图片，点击右上角「新增图片」上传第一张素材">
      <el-table-column label="预览" width="102" align="center">
        <template #default="{ row }">
          <div class="thumb-wrap" title="点击预览大图" @click="openPreview(row)">
            <BrandImage :asset-id="row.assetId" />
          </div>
        </template>
      </el-table-column>

      <el-table-column label="图片名称 / 备注" min-width="220">
        <template #default="{ row }">
          <div class="name-cell">
            <strong>{{ row.name }}</strong>
            <el-tag v-if="row.category" size="small" effect="plain" class="cat-tag">{{ row.category }}</el-tag>
          </div>
          <p class="remark-text">{{ row.remark || '暂无备注' }}</p>
        </template>
      </el-table-column>

      <el-table-column label="图片编码 / 公开地址" min-width="260">
        <template #default="{ row }">
          <div class="key-line">
            <code class="key-code">{{ row.key }}</code>
            <el-button link type="primary" size="small" @click="copyText(row.key, '图片编码')">复制编码</el-button>
          </div>
          <div class="url-line">
            <span class="url-text" :title="publicUrlOf(row)">{{ publicUrlOf(row) }}</span>
            <el-button link type="primary" size="small" @click="copyText(publicUrlOf(row), '公开链接')">复制链接</el-button>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="规格" width="146">
        <template #default="{ row }">
          <div class="spec-cell">
            <span>{{ row.width && row.height ? `${row.width} × ${row.height}` : '—' }}</span>
            <small>{{ formatSize(row.sizeBytes) }} · {{ formatMime(row.mime) }}</small>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="创建时间" width="156">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="210" fixed="right">
        <template #default="{ row }">
          <div class="ops-cell">
            <el-button link type="primary" @click="openPreview(row)">预览</el-button>
            <el-button link type="primary" :loading="downloadingId === row.id" @click="downloadRow(row)">下载</el-button>
            <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit" link type="danger" @click="removeRow(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager-bar">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="total"
        background
        layout="total, sizes, prev, pager, next, jumper"
        @size-change="onSizeChange"
        @current-change="load"
      />
    </div>

    <el-dialog
      v-model="dialogOpen"
      append-to-body
      :title="editingId ? '编辑图片' : '新增图片'"
      width="min(620px, 95vw)"
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form label-position="top" @submit.prevent="submitForm">
        <el-form-item label="图片名称" required>
          <el-input v-model="form.name" maxlength="100" show-word-limit placeholder="例如：清醒待机首帧 · 站立基准参考图（桂花鸟示例）" />
        </el-form-item>

        <el-form-item label="图片编码（仅限英文、数字和短横线 -）" required>
          <el-input
            v-model="form.key"
            maxlength="64"
            placeholder="例如：awake-idle-first-frame-ref"
            @input="sanitizeKeyInput"
          />
          <small class="field-hint">
            <template v-if="form.key && !keyValid">
              <span class="hint-error">格式不正确：仅允许英文字母、数字和短横线（-），且须以字母或数字开头。</span>
            </template>
            <template v-else-if="form.key">
              公开只读地址：<code>{{ PUBLIC_ORIGIN }}/bird/v1/images/{{ form.key }}</code>（支持 <code>?w=360</code> 缩略图）
            </template>
            <template v-else>
              创建后可通过公开只读地址直接引用；编辑时可只换图片、不改编码。
            </template>
          </small>
        </el-form-item>

        <el-form-item label="用途分类（选填）">
          <el-select
            v-model="form.category"
            filterable
            allow-create
            default-first-option
            clearable
            placeholder="选择或输入分类"
            style="width: 100%"
          >
            <el-option v-for="c in categoryOptions" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>

        <el-form-item label="图片文件（PNG / JPG / WebP 原图，最大 25 MB）" required>
          <BrandAssetPicker v-model="form.assetId" :disabled="saving" />
        </el-form-item>

        <el-form-item label="图片备注（选填）">
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="说明使用场景、尺寸规范或生图垫图注意事项"
          />
        </el-form-item>
      </el-form>

      <el-alert v-if="formError" :title="formError" type="error" show-icon :closable="false" />

      <template #footer>
        <el-button :disabled="saving" @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">{{ editingId ? '保存修改' : '确认新增' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="previewOpen"
      append-to-body
      :title="previewItem ? previewItem.name : '图片预览'"
      width="min(760px, 95vw)"
      destroy-on-close
      @closed="revokePreviewUrl"
    >
      <div v-if="previewItem" class="preview-body">
        <div v-loading="previewLoading" class="preview-stage">
          <img v-if="previewBlobUrl" :src="previewBlobUrl" :alt="previewItem.name" class="preview-img" />
          <span v-else-if="!previewLoading" class="preview-fail">图片加载失败</span>
        </div>
        <div class="preview-meta">
          <div><b>图片编码：</b><code>{{ previewItem.key }}</code></div>
          <div><b>公开地址：</b><code>{{ publicUrlOf(previewItem) }}</code></div>
          <div><b>规格：</b>{{ previewItem.width && previewItem.height ? `${previewItem.width} × ${previewItem.height}` : '—' }} · {{ formatSize(previewItem.sizeBytes) }} · {{ formatMime(previewItem.mime) }}</div>
          <div v-if="previewItem.remark"><b>备注：</b>{{ previewItem.remark }}</div>
        </div>
      </div>
      <template #footer>
        <el-button @click="copyText(publicUrlOf(previewItem), '公开链接')">复制公开链接</el-button>
        <el-button type="primary" :loading="downloadingId === previewItem?.id" @click="downloadRow(previewItem)">下载原图</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, assetUrl, downloadAsset } from '@/api/operations'
import useUserStore from '@/store/modules/user'
import BrandImage from './components/BrandImage.vue'
import BrandAssetPicker from './components/BrandAssetPicker.vue'

const PUBLIC_ORIGIN = 'https://api.xinchengip.com'
const KEY_RE = /^[A-Za-z0-9][A-Za-z0-9-]{0,63}$/
const PRESET_CATEGORIES = ['生图参考模板', '空窝背景', '通用素材', '其他']

const user = useUserStore()
const canEdit = computed(() => user.permissions.includes('content:edit'))

const loading = ref(false)
const error = ref('')
const items = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const serverCategories = ref([])
const filters = reactive({ query: '', category: '' })

const categoryOptions = computed(() => Array.from(new Set([...PRESET_CATEGORIES, ...serverCategories.value])))

const dialogOpen = ref(false)
const editingId = ref('')
const saving = ref(false)
const formError = ref('')
const form = ref({ name: '', key: '', category: '', assetId: '', remark: '' })
const keyValid = computed(() => KEY_RE.test(String(form.value.key || '').trim()))

const downloadingId = ref('')
const previewOpen = ref(false)
const previewItem = ref(null)
const previewBlobUrl = ref('')
const previewLoading = ref(false)

function publicUrlOf(row) {
  return row ? `${PUBLIC_ORIGIN}/bird/v1/images/${row.key}` : ''
}

function formatTime(value) {
  if (!value) return '—'
  if (/Z$|[+-]\d\d:\d\d$/.test(value)) {
    return new Date(value).toLocaleString('sv-SE', { timeZone: 'Asia/Shanghai' }).slice(0, 16)
  }
  return String(value).replace('T', ' ').slice(0, 16)
}

function formatSize(bytes) {
  const n = Number(bytes || 0)
  if (!n) return '—'
  if (n >= 1024 * 1024) return (n / (1024 * 1024)).toFixed(2) + ' MB'
  return Math.max(1, Math.round(n / 1024)) + ' KB'
}

function formatMime(mime) {
  const m = String(mime || '').toLowerCase()
  if (m.includes('png')) return 'PNG'
  if (m.includes('jpeg') || m.includes('jpg')) return 'JPG'
  if (m.includes('webp')) return 'WebP'
  return m || '图片'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const qs = new URLSearchParams({
      page: String(page.value),
      pageSize: String(pageSize.value),
      query: filters.query.trim(),
      category: filters.category || ''
    })
    const res = await api('/images?' + qs.toString())
    items.value = Array.isArray(res.items) ? res.items : []
    total.value = Number(res.total || 0)
    serverCategories.value = Array.isArray(res.categories) ? res.categories : []
  } catch (e) {
    error.value = e.message || '图片列表加载失败'
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function resetFilters() {
  filters.query = ''
  filters.category = ''
  page.value = 1
  load()
}

function onSizeChange() {
  page.value = 1
  load()
}

function sanitizeKeyInput(val) {
  const cleaned = String(val || '').replace(/[^A-Za-z0-9-]/g, '')
  if (cleaned !== val) form.value.key = cleaned
}

function openCreate() {
  editingId.value = ''
  formError.value = ''
  form.value = { name: '', key: '', category: '生图参考模板', assetId: '', remark: '' }
  dialogOpen.value = true
}

function openEdit(row) {
  editingId.value = row.id
  formError.value = ''
  form.value = {
    name: row.name || '',
    key: row.key || '',
    category: row.category || '',
    assetId: row.assetId || '',
    remark: row.remark || ''
  }
  dialogOpen.value = true
}

async function submitForm() {
  if (saving.value) return
  formError.value = ''
  const payload = {
    name: String(form.value.name || '').trim(),
    key: String(form.value.key || '').trim(),
    category: String(form.value.category || '').trim(),
    assetId: String(form.value.assetId || '').trim(),
    remark: String(form.value.remark || '').trim()
  }
  if (!payload.name) { formError.value = '请填写图片名称。'; return }
  if (!KEY_RE.test(payload.key)) { formError.value = '图片编码仅支持英文字母、数字和短横线（-），且须以字母或数字开头。'; return }
  if (!payload.assetId) { formError.value = '请上传或选择一张图片。'; return }

  saving.value = true
  try {
    if (editingId.value) {
      await api('/images/' + encodeURIComponent(editingId.value), { method: 'PUT', body: payload })
      ElMessage.success('图片信息已更新')
    } else {
      await api('/images', { method: 'POST', body: payload })
      ElMessage.success('图片已新增')
    }
    dialogOpen.value = false
    await load()
  } catch (e) {
    formError.value = e.message || '保存失败'
  } finally {
    saving.value = false
  }
}

async function removeRow(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除图片「${row.name}」（编码：${row.key}）？删除后其公开链接将停止访问。`,
      '删除图片',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await api('/images/' + encodeURIComponent(row.id), { method: 'DELETE' })
    ElMessage.success('已删除')
    if (items.value.length === 1 && page.value > 1) page.value -= 1
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

async function downloadRow(row) {
  if (!row?.assetId) return
  downloadingId.value = row.id
  try {
    await downloadAsset(row.assetId, row.name || row.key || 'image')
  } catch (e) {
    ElMessage.error(e.message || '下载原图失败')
  } finally {
    downloadingId.value = ''
  }
}

function revokePreviewUrl() {
  if (previewBlobUrl.value) {
    URL.revokeObjectURL(previewBlobUrl.value)
    previewBlobUrl.value = ''
  }
}

async function openPreview(row) {
  revokePreviewUrl()
  previewItem.value = row
  previewOpen.value = true
  previewLoading.value = true
  try {
    previewBlobUrl.value = await assetUrl(row.assetId)
  } catch (e) {
    ElMessage.error(e.message || '原图加载失败')
  } finally {
    previewLoading.value = false
  }
}

async function copyText(text, label) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制' + label)
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

onMounted(load)
onBeforeUnmount(revokePreviewUrl)
</script>

<style scoped>
.images-page { padding: 24px; max-width: 1420px; margin: 0 auto; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 18px; }
.page-head h2 { margin: 0 0 6px; font-size: 20px; color: #253650; }
.page-head p { margin: 0; font-size: 13px; color: #64748b; }
.head-actions { display: flex; gap: 10px; flex: none; }
.mb16 { margin-bottom: 16px; }
.filter-bar { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 16px; }
.thumb-wrap { width: 64px; height: 64px; margin: 0 auto; border-radius: 6px; overflow: hidden; cursor: zoom-in; border: 1px solid #e6edf5; background: #f8fafc; display: grid; place-items: center; }
.name-cell { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.name-cell strong { color: #1e293b; font-size: 14px; }
.cat-tag { margin: 0; }
.remark-text { margin: 4px 0 0; font-size: 12px; color: #64748b; line-height: 1.5; word-break: break-word; }
.key-line, .url-line { display: flex; align-items: center; gap: 8px; }
.url-line { margin-top: 4px; }
.key-code { background: #f1f5f9; color: #1e293b; padding: 2px 7px; border-radius: 4px; font-size: 12px; }
.url-text { font-size: 12px; color: #64748b; max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.spec-cell { display: flex; flex-direction: column; gap: 3px; font-size: 13px; color: #334155; }
.spec-cell small { font-size: 12px; color: #64748b; }
.ops-cell { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
.pager-bar { display: flex; justify-content: flex-end; margin-top: 18px; }
.field-hint { display: block; margin-top: 4px; font-size: 12px; color: #64748b; line-height: 1.5; }
.hint-error { color: #dc2626; }
.preview-body { display: flex; flex-direction: column; gap: 16px; }
.preview-stage { min-height: 260px; max-height: 62vh; display: grid; place-items: center; background: #f8fafc; border-radius: 10px; border: 1px solid #e2e8f0; padding: 12px; overflow: auto; }
.preview-img { max-width: 100%; max-height: 58vh; object-fit: contain; border-radius: 6px; }
.preview-fail { color: #94a3b8; font-size: 13px; }
.preview-meta { display: flex; flex-direction: column; gap: 6px; font-size: 13px; color: #334155; background: #f8fafc; padding: 12px 14px; border-radius: 8px; }
.preview-meta code { background: #e2e8f0; padding: 1px 6px; border-radius: 4px; font-size: 12px; }
</style>
