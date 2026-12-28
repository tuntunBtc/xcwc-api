<template>
  <div class="app-container">
    <div class="page-head">
      <div>
        <h2>小鸟活动管理</h2>
        <p class="sub">维护小鸟活动公告（折扣、寻羽记等），支持封面上传至 OSS、富文本内容页、活动时间窗与上下架控制。</p>
      </div>
      <el-button type="primary" @click="openCreate">新建活动</el-button>
    </div>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" style="margin-bottom: 16px" />

    <el-table v-loading="loading" :data="items" border>
      <el-table-column label="封面" width="132" align="center">
        <template #default="{ row }">
          <el-popover v-if="previewImageUrl(row.coverUrl)" trigger="hover" placement="right" :show-after="120" :hide-after="80" :width="340">
            <template #reference>
              <el-image
                class="activity-thumb"
                :src="previewImageUrl(row.coverUrl)"
                :preview-src-list="[previewImageUrl(row.coverUrl)]"
                preview-teleported
                fit="contain"
              />
            </template>
            <el-image :src="previewImageUrl(row.coverUrl)" fit="contain" style="width:100%;max-height:380px;display:block" />
          </el-popover>
          <span v-else class="muted">未配置</span>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="活动标题" min-width="200" />
      <el-table-column prop="summary" label="摘要" min-width="220" show-overflow-tooltip />
      <el-table-column label="活动时间" min-width="240">
        <template #default="{ row }">
          <span>{{ formatTime(row.startAt) }} ~ {{ formatTime(row.endAt) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.published ? 'success' : 'info'">{{ row.published ? '已上架' : '已下架' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.published ? 'warning' : 'success'" @click="toggleRow(row)">
            {{ row.published ? '下架' : '上架' }}
          </el-button>
          <el-button link type="danger" @click="removeRow(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑活动' : '新建活动'" width="760px" :close-on-click-modal="false" destroy-on-close>
      <el-form :model="form" label-width="100px">
        <el-form-item label="活动标题" required>
          <el-input v-model="form.title" maxlength="120" show-word-limit placeholder="例如：寻羽记 · 圣诞节专场" />
        </el-form-item>
        <el-form-item label="活动摘要">
          <el-input v-model="form.summary" maxlength="300" placeholder="列表页展示的一句话简介" />
        </el-form-item>
        <el-form-item label="活动封面图">
          <ProductImageField
            v-model="form.coverUrl"
            label="活动封面"
            save-tip="已上传至 OSS，请点击保存生效。"
            :preview-url="previewImageUrl(form.coverUrl)"
            :disabled="saving"
            @uploading="uploadingCover = $event"
          />
          <div class="upload-tip">
            推荐尺寸：<b>1200 × 500 px</b>（宽横幅，比例约 12:5，适配小程序列表 678×280 rpx 展示；视觉主体尽量居中防裁切），支持 PNG / JPEG / WebP，建议单图 ≤ 500 KB，上传后自动保存至阿里云 OSS。
          </div>
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker v-model="form.startAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss.000Z" placeholder="留空表示立即开始" style="width: 100%" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker v-model="form.endAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss.000Z" placeholder="留空表示长期有效" style="width: 100%" />
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="上架状态">
          <el-switch v-model="form.published" active-text="已上架" inactive-text="草稿/下架" />
        </el-form-item>
        <el-form-item label="富文本内容" required>
          <div style="width: 100%">
            <el-tabs v-model="editorTab">
              <el-tab-pane label="编辑 HTML" name="edit">
                <el-input
                  v-model="form.contentHtml"
                  type="textarea"
                  :rows="10"
                  placeholder="支持标准 HTML（如 <h3>标题</h3><p>活动说明</p><img src='...' />）"
                />
              </el-tab-pane>
              <el-tab-pane label="效果预览" name="preview">
                <div class="rich-preview" v-html="form.contentHtml || '<p style=color:#999>暂无内容</p>'" />
              </el-tab-pane>
            </el-tabs>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving || uploadingCover" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="uploadingCover" @click="saveForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import ProductImageField from './components/ProductImageField.vue'

const items = ref([])
const loading = ref(false)
const saving = ref(false)
const uploadingCover = ref(false)
const error = ref('')
const dialogVisible = ref(false)
const editingId = ref('')
const editorTab = ref('edit')
const form = ref({
  title: '',
  summary: '',
  coverUrl: '',
  contentHtml: '',
  startAt: '',
  endAt: '',
  published: false,
  sortOrder: 0,
})

function previewImageUrl(raw) {
  const val = typeof raw === 'string' ? raw.trim() : ''
  if (!val) return ''
  if (/^https?:\/\//i.test(val) || val.startsWith('/')) return val
  return ''
}

function formatTime(val) {
  if (!val) return '不限'
  return String(val).replace('T', ' ').slice(0, 16)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api('/activities')
    items.value = Array.isArray(res?.items) ? res.items : []
  } catch (e) {
    error.value = e.message || '读取活动失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = ''
  uploadingCover.value = false
  editorTab.value = 'edit'
  form.value = { title: '', summary: '', coverUrl: '', contentHtml: '<p>在这里编写活动详情...</p>', startAt: '', endAt: '', published: false, sortOrder: 0 }
  dialogVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  uploadingCover.value = false
  editorTab.value = 'edit'
  form.value = {
    title: row.title || '',
    summary: row.summary || '',
    coverUrl: row.coverUrl || '',
    contentHtml: row.contentHtml || '',
    startAt: row.startAt || '',
    endAt: row.endAt || '',
    published: !!row.published,
    sortOrder: row.sortOrder || 0,
  }
  dialogVisible.value = true
}

async function saveForm() {
  if (uploadingCover.value) return
  saving.value = true
  try {
    const payload = { ...form.value, startAt: form.value.startAt || null, endAt: form.value.endAt || null }
    if (editingId.value) {
      await api('/activities/' + encodeURIComponent(editingId.value), { method: 'PUT', body: payload })
      ElMessage.success('活动已更新')
    } else {
      await api('/activities', { method: 'POST', body: payload })
      ElMessage.success('活动已创建')
    }
    dialogVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function toggleRow(row) {
  try {
    await api('/activities/' + encodeURIComponent(row.id) + '/toggle', { method: 'POST', body: { published: !row.published } })
    ElMessage.success(row.published ? '已下架' : '已上架')
    await load()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function removeRow(row) {
  try {
    await ElMessageBox.confirm(`确认删除活动「${row.title}」吗？`, '删除确认', { type: 'warning' })
    await api('/activities/' + encodeURIComponent(row.id), { method: 'DELETE' })
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.message || '删除失败')
  }
}

onMounted(load)
</script>

<style scoped>
.page-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; }
.page-head h2 { margin: 0 0 4px; font-size: 20px; }
.sub { margin: 0; color: #666; font-size: 13px; }
.activity-thumb { width: 108px; height: 45px; border-radius: 6px; display: block; margin: 0 auto; border: 1px solid #ebeef5; }
.muted { color: #909399; font-size: 12px; }
.upload-tip { font-size: 12px; color: #909399; margin-top: 4px; line-height: 1.5; }
.rich-preview { min-height: 200px; padding: 12px 16px; border: 1px solid #dcdfe6; border-radius: 6px; background: #fffdf8; line-height: 1.7; }
</style>
