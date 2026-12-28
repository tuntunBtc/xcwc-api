<template>
  <div class="app-container">
    <div class="page-head">
      <div>
        <h2>旅行特产管理</h2>
        <p class="sub">维护小鸟旅行带回的各地正经特产（达 7000 步或寄爱心罐头）与穷游小物件（树叶子、空瓶子等）。</p>
      </div>
      <div class="head-actions">
        <el-radio-group v-model="tierFilter" size="default" style="margin-right: 12px">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="specialty">正经特产</el-radio-button>
          <el-radio-button value="poor">穷游小物件</el-radio-button>
        </el-radio-group>
        <el-button type="primary" @click="openCreate">新增特产</el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" style="margin-bottom: 16px" />

    <el-table v-loading="loading" :data="filteredItems" border>
      <el-table-column label="图片" width="84" align="center">
        <template #default="{ row }">
          <el-popover v-if="previewImageUrl(row.imageUrl)" trigger="hover" placement="right" :show-after="120" :hide-after="80" :width="340">
            <template #reference>
              <el-image
                class="souvenir-thumb"
                :src="previewImageUrl(row.imageUrl)"
                :preview-src-list="[previewImageUrl(row.imageUrl)]"
                preview-teleported
                fit="contain"
              />
            </template>
            <el-image :src="previewImageUrl(row.imageUrl)" fit="contain" style="width:100%;max-height:380px;display:block" />
          </el-popover>
          <span v-else class="muted">未配置</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="名称" min-width="150" />
      <el-table-column prop="code" label="编码" width="170" />
      <el-table-column label="档位" width="120" align="center">
        <template #default="{ row }">
          <el-tag :type="row.tier === 'specialty' ? 'warning' : 'info'">
            {{ row.tier === 'specialty' ? '正经特产' : '穷游小物件' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="cityName" label="来源地" width="110" />
      <el-table-column prop="description" label="故事描述" min-width="240" show-overflow-tooltip />
      <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="removeRow(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑特产' : '新增特产'" width="600px" :close-on-click-modal="false" destroy-on-close>
      <el-form :model="form" label-width="96px">
        <el-form-item label="特产名称" required>
          <el-input v-model="form.name" maxlength="80" placeholder="例如：杭州东坡肉 / 路边小树叶" />
        </el-form-item>
        <el-form-item label="特产编码">
          <el-input v-model="form.code" :disabled="!!editingId" maxlength="64" placeholder="留空自动生成（如 ZJ_HZ_DONGPOROU）" />
        </el-form-item>
        <el-form-item label="所属档位" required>
          <el-radio-group v-model="form.tier">
            <el-radio value="specialty">正经特产（≥7000步 / 寄爱心罐头）</el-radio>
            <el-radio value="poor">穷游小物件（&lt;7000步）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="来源城市">
          <el-input v-model="form.cityName" maxlength="60" placeholder="例如：杭州 / 路边" />
        </el-form-item>
        <el-form-item label="故事描述">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="300" placeholder="用户点击特产图鉴时展示的趣味故事" />
        </el-form-item>
        <el-form-item label="特产图片">
          <ProductImageField
            v-model="form.imageUrl"
            label="特产图片"
            save-tip="已上传至 OSS，请点击保存生效。"
            :preview-url="previewImageUrl(form.imageUrl)"
            :disabled="saving"
            @uploading="uploadingImage = $event"
          />
          <div class="upload-tip">推荐尺寸：512 × 512 px（1:1 正方形），支持 PNG / JPEG / WebP，建议 ≤ 200 KB；上传后自动保存至阿里云 OSS。</div>
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving || uploadingImage" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="uploadingImage" @click="saveForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import ProductImageField from './components/ProductImageField.vue'

const items = ref([])
const tierFilter = ref('all')
const loading = ref(false)
const saving = ref(false)
const uploadingImage = ref(false)
const error = ref('')
const dialogVisible = ref(false)
const editingId = ref('')
const form = ref({
  code: '',
  name: '',
  tier: 'specialty',
  cityName: '',
  description: '',
  imageUrl: '',
  enabled: true,
  sortOrder: 100,
})

const filteredItems = computed(() => {
  if (tierFilter.value === 'all') return items.value
  return items.value.filter(i => i.tier === tierFilter.value)
})

function previewImageUrl(raw) {
  const val = typeof raw === 'string' ? raw.trim() : ''
  if (!val) return ''
  if (/^https?:\/\//i.test(val) || val.startsWith('/')) return val
  return ''
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api('/souvenirs')
    items.value = Array.isArray(res?.items) ? res.items : []
  } catch (e) {
    error.value = e.message || '读取特产失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = ''
  uploadingImage.value = false
  form.value = { code: '', name: '', tier: 'specialty', cityName: '', description: '', imageUrl: '', enabled: true, sortOrder: 100 }
  dialogVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  uploadingImage.value = false
  form.value = {
    code: row.code || '',
    name: row.name || '',
    tier: row.tier || 'specialty',
    cityName: row.cityName || '',
    description: row.description || '',
    imageUrl: row.imageUrl || '',
    enabled: !!row.enabled,
    sortOrder: row.sortOrder ?? 100,
  }
  dialogVisible.value = true
}

async function saveForm() {
  if (uploadingImage.value) return
  saving.value = true
  try {
    if (editingId.value) {
      await api('/souvenirs/' + encodeURIComponent(editingId.value), { method: 'PUT', body: form.value })
      ElMessage.success('特产已更新')
    } else {
      await api('/souvenirs', { method: 'POST', body: form.value })
      ElMessage.success('特产已创建')
    }
    dialogVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function removeRow(row) {
  try {
    await ElMessageBox.confirm(`确认删除/停用特产「${row.name}」吗？（已被用户领取的特产将自动转为停用）`, '删除确认', { type: 'warning' })
    await api('/souvenirs/' + encodeURIComponent(row.id), { method: 'DELETE' })
    ElMessage.success('操作成功')
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.message || '删除失败')
  }
}

onMounted(load)
</script>

<style scoped>
.page-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; gap: 12px; flex-wrap: wrap; }
.page-head h2 { margin: 0 0 4px; font-size: 20px; }
.sub { margin: 0; color: #666; font-size: 13px; }
.head-actions { display: flex; align-items: center; }
.souvenir-thumb { width: 48px; height: 48px; border-radius: 6px; display: block; margin: 0 auto; border: 1px solid #ebeef5; }
.muted { color: #909399; font-size: 12px; }
.upload-tip { font-size: 12px; color: #909399; margin-top: 4px; line-height: 1.4; }
</style>
