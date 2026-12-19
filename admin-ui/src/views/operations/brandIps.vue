<template>
<div class="brand-page">
  <div class="page-heading">
    <div>
      <h2>品牌 IP 管理</h2>
      <p>维护 IP 基本资料、头像、三视图和小窝互动配置，管理上下架与发布状态。</p>
    </div>
    <el-button v-if="canBrand('edit')" type="primary" @click="edit()">新增 IP</el-button>
  </div>

  <el-alert v-if="pending" :title="pendingTitle" type="warning" show-icon :closable="false">
    <el-button size="small" @click="retry" :loading="busy">重试原操作</el-button>
  </el-alert>

  <div class="filters-box">
    <div class="status-tabs">
      <el-radio-group v-model="filters.status" :disabled="viewingDeleted" @change="search">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="listed">已上架</el-radio-button>
        <el-radio-button value="new">未上架</el-radio-button>
        <el-radio-button value="delisted">已下架</el-radio-button>
      </el-radio-group>
      <el-checkbox v-if="!viewingDeleted" v-model="onlyDirty" border size="small">
        仅看待发布<span v-if="dirtyCount" class="dirty-count">（{{ dirtyCount }}）</span>
      </el-checkbox>
      <el-button
        size="small"
        :type="viewingDeleted?'warning':'default'"
        :plain="!viewingDeleted"
        @click="toggleDeletedView"
      >
        {{ viewingDeleted ? '返回正常列表' : '查看已删除' + (deletedCount ? `（${deletedCount}）` : '') }}
      </el-button>
    </div>
    <el-form inline class="filters-form" @submit.prevent="search">
      <el-form-item label="关键词">
        <el-input v-model="filters.query" placeholder="输入 IP 名称或编码" clearable style="width:220px" @input="debouncedSearch" @clear="search" @keyup.enter="search"/>
      </el-form-item>
      <el-form-item label="城市">
        <el-select v-model="filters.city" clearable filterable placeholder="全部城市" style="width:150px" @change="search">
          <el-option v-for="city in cities" :key="city" :label="city" :value="city"/>
        </el-select>
      </el-form-item>
      <el-form-item v-if="filters.brandIpId" label="关联定位">
        <el-tag closable @close="clearBrandFilter">已定位品牌 IP</el-tag>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">搜索</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
  </div>

  <el-alert v-if="viewingDeleted" type="info" show-icon :closable="false" title="当前展示已软删除的 IP，历史发布与审计记录已完整保留；可随时点击「恢复」回到正常列表（恢复后为已下架状态）。"/>

  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false">
    <el-button link @click="load">重新加载</el-button>
  </el-alert>

  <el-table v-loading="loading" :data="displayedItems" row-key="id" border stripe :empty-text="viewingDeleted?'暂无已删除的 IP':onlyDirty?'当前页没有待发布的 IP':'暂无符合条件的 IP，请调整筛选或新增 IP'">
    <el-table-column label="IP 头像" width="84" align="center">
      <template #default="{row}">
        <BrandImage v-if="row.mainAssetId" :asset-id="row.mainAssetId"/>
        <el-button v-else-if="canBrand('edit')" link type="primary" size="small" @click="edit(row)">+ 上传</el-button>
        <span v-else class="muted-text">待上传</span>
      </template>
    </el-table-column>

    <el-table-column label="三视图" width="84" align="center">
      <template #default="{row}">
        <BrandImage v-if="row.turnaroundAssetId" :asset-id="row.turnaroundAssetId"/>
        <el-button v-else-if="canBrand('edit')" link type="primary" size="small" @click="edit(row)">+ 上传</el-button>
        <span v-else class="muted-text">未配置</span>
      </template>
    </el-table-column>

    <el-table-column label="IP 名称" min-width="125" show-overflow-tooltip>
      <template #default="{row}">
        <el-button link type="primary" class="name-link" @click="openIpPage(row,'NestInteractions')">{{ row.name }}</el-button>
      </template>
    </el-table-column>

    <el-table-column label="IP 编码" min-width="150">
      <template #default="{row}">
        <el-tag v-if="row.code" size="small" effect="plain">{{ row.code }}</el-tag>
        <span v-else class="muted-text">未配置编码</span>
      </template>
    </el-table-column>

    <el-table-column label="所属城市" width="84">
      <template #default="{row}">
        <span :class="{'muted-text': !row.city}">{{ row.city || '待完善' }}</span>
      </template>
    </el-table-column>

    <el-table-column label="状态" width="114">
      <template #default="{row}">
        <div class="status-cell">
          <el-tag v-if="row.deleted" size="small" type="danger" effect="plain">已删除</el-tag>
          <template v-else>
            <el-tag size="small" :type="row.status==='listed'?'success':'info'">{{ statusLabel[row.status] }}</el-tag>
            <el-tag size="small" :type="row.dirty?'warning':'success'" effect="plain">
              {{ row.status==='new'?'未发布':row.dirty?'有未发布修改':'已同步' }}
            </el-tag>
          </template>
        </div>
      </template>
    </el-table-column>

    <el-table-column label="资料完整度" width="132">
      <template #default="{row}">
        <div class="readiness-tags">
          <span class="ready-pill" :class="row.mainAssetId?'is-ok':'is-miss'">头像{{ row.mainAssetId?' ✓':' ✗' }}</span>
          <span class="ready-pill" :class="row.turnaroundAssetId?'is-ok':'is-miss'">三视图{{ row.turnaroundAssetId?' ✓':' ✗' }}</span>
          <span class="ready-pill" :class="row.city?'is-ok':'is-miss'">城市{{ row.city?' ✓':' ✗' }}</span>
        </div>
      </template>
    </el-table-column>

    <el-table-column label="更新时间" width="142">
      <template #default="{row}">{{ formatTime(row.updatedAt) }}</template>
    </el-table-column>

    <el-table-column label="操作" fixed="right" width="276">
      <template #default="{row}">
        <div v-if="row.deleted" class="action-cell">
          <el-button v-if="canBrand('edit')" link type="primary" :disabled="busy||!!pending" @click="restoreIp(row)">恢复</el-button>
          <el-button v-if="canBrand('audit')" link @click="more(row,'history')">版本记录</el-button>
        </div>
        <div v-else class="action-cell">
          <el-button link type="primary" @click="openIpPage(row,'NestInteractions')">小窝配置</el-button>
          <el-button v-if="canBrand('edit')" link type="primary" @click="edit(row)">编辑资料</el-button>
          <el-button v-if="canBrand('status')" link :type="row.status==='listed'?'danger':'primary'" :disabled="busy||!!pending" @click="toggleStatus(row)">
            {{ row.status==='listed'?'下架':'上架' }}
          </el-button>
          <el-button v-if="canBrand('edit')&&row.status!=='listed'" link type="danger" :disabled="busy||!!pending" @click="removeIp(row)">删除</el-button>
          <el-dropdown @command="cmd=>more(row,cmd)">
            <el-button link>更多 ▾</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="canBrand('publish')" command="publish" :disabled="!row.dirty||busy">发布更新</el-dropdown-item>
                <el-dropdown-item v-if="row.code&&canReadShop" command="products">查看关联商品</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('audit')" command="history">版本记录</el-dropdown-item>
                <el-dropdown-item command="copyId">复制 IP ID</el-dropdown-item>
                <el-dropdown-item command="expressions" divided>表情管理（暂未接入）</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('preview')" command="preview">表情预览</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </template>
    </el-table-column>
  </el-table>

  <div class="pagination">
    <span>共 {{ total }} 个 IP<template v-if="onlyDirty">（当前页待发布 {{ displayedItems.length }} 个）</template></span>
    <el-pagination v-model:current-page="filters.page" :page-size="20" :total="total" layout="prev,pager,next" @current-change="searchPage"/>
  </div>

  <el-dialog v-model="editOpen" :title="form.id?'编辑 IP 资料':'新增 IP'" width="min(660px,95vw)" :close-on-click-modal="false" :before-close="closeEdit" destroy-on-close>
    <el-form label-position="top" @submit.prevent="save(false)">
      <el-form-item v-if="form.id" label="IP ID">
        <div class="readonly-id-row">
          <el-input :model-value="form.id" readonly/>
          <el-button @click="copy(form.id)">复制</el-button>
        </div>
      </el-form-item>

      <div class="form-grid">
        <el-form-item label="IP 名称" required>
          <el-input v-model="form.name" maxlength="60" show-word-limit placeholder="例如：桂花鸟"/>
        </el-form-item>
        <el-form-item label="所属城市" required>
          <el-select v-model="form.city" filterable allow-create default-first-option clearable placeholder="选择归属城市" style="width:100%">
            <el-option v-for="city in cities" :key="city" :label="city" :value="city"/>
          </el-select>
          <small>优先选择已有城市，避免重名；发布与上架前必填。</small>
        </el-form-item>
      </div>

      <el-form-item :label="form.id&&form.status!=='new'?'IP 编码（已发布锁定）':'IP 编码（以商品管理为准，可下拉选择或手填）'">
        <el-input v-if="form.id&&form.status!=='new'" :model-value="form.code" readonly/>
        <el-select
          v-else
          v-model="form.code"
          filterable
          allow-create
          default-first-option
          clearable
          placeholder="选择商品管理中的 IP 编码，或直接输入新编码"
          style="width:100%"
          @change="onSelectIpCode"
        >
          <el-option
            v-for="opt in ipCodeOptions"
            :key="opt.value"
            :label="opt.name ? opt.value + ' · ' + opt.name : opt.value"
            :value="opt.value"
            :disabled="opt.used"
          >
            <div class="code-option">
              <span class="code-option-value">{{ opt.value }}</span>
              <span class="code-option-name">{{ opt.name }}</span>
              <el-tag v-if="opt.city" size="small" effect="plain">{{ opt.city }}</el-tag>
              <el-tag v-if="opt.used" size="small" type="info">已使用</el-tag>
            </div>
          </el-option>
        </el-select>
        <small>
          <template v-if="form.id&&form.status!=='new'">已发布 IP 的编码不可修改。</template>
          <template v-else-if="cityCodePrefix">已同步「商品管理」中的 IP 编码，同城市（{{ form.city }} · <code>{{ cityCodePrefix }}</code>）优先排前；也可手填新编码，发布后锁定。</template>
          <template v-else>已同步「商品管理」中的 IP 编码，选中后可自动带出名称与城市；留空则自动生成，发布后锁定。</template>
        </small>
      </el-form-item>

      <el-form-item label="IP 头像（小程序封面 / 默认图）">
        <BrandAssetPicker v-model="form.avatarAssetId" avatar :disabled="saving"/>
        <small>同步写入「正常」表情位，用作小程序选鸟列表头像；首次发布前必须配置。</small>
      </el-form-item>

      <el-form-item label="角色三视图（AI 涂鸦合照参考图）">
        <BrandAssetPicker v-model="form.turnaroundAssetId" turnaround :disabled="saving"/>
        <small>发布更新后，小程序「AI 涂鸦合照」将优先使用此三视图作为角色参考图。</small>
      </el-form-item>

      <el-form-item label="小窝背景图（小鸟外出空窝背景）">
        <BrandAssetPicker v-model="form.backgroundAssetId" background :disabled="saving"/>
        <small>发布更新后，小程序小鸟外出旅行或寄来礼物时将展示此空窝卧室背景图。</small>
      </el-form-item>

      <el-form-item label="简介（选填）">
        <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="简短介绍该 IP 的角色故事或特点"/>
      </el-form-item>
    </el-form>

    <el-alert v-if="formError" :title="formError" type="error" show-icon :closable="false"/>

    <template #footer>
      <div class="dialog-footer">
        <el-button @click="closeEdit(()=>editOpen=false)" :disabled="saving">取消</el-button>
        <el-button :loading="saving&&saveMode==='draft'" :disabled="saving" @click="save(false)">保存草稿</el-button>
        <el-button v-if="canBrand('publish')" type="primary" :loading="saving&&saveMode==='publish'" :disabled="saving||!!pending" @click="save(true)">保存并发布</el-button>
      </div>
    </template>
  </el-dialog>

  <BrandPreview v-model="previewOpen" :item="previewItem"/>

  <el-drawer v-model="historyOpen" title="版本记录" size="min(820px,95vw)">
    <p>{{ historyItem?.name }} · 回滚只恢复内容，不改变当前上下架状态。</p>
    <el-table :data="history" row-key="release_id">
      <el-table-column label="时间" min-width="180">
        <template #default="{row}">{{ formatTime(row.created_at) }}</template>
      </el-table-column>
      <el-table-column label="动作" width="100">
        <template #default="{row}">{{ actionLabel[row.action]||row.action }}</template>
      </el-table-column>
      <el-table-column label="版本 ID" min-width="155">
        <template #default="{row}">
          <el-tooltip :content="row.release_id">
            <el-button link :aria-label="'复制版本 ID '+row.release_id" @click="copy(row.release_id,'版本 ID')">
              {{ row.release_id.slice(0,12) }}… 复制
            </el-button>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column prop="nick_name" label="操作者" min-width="100"/>
      <el-table-column label="操作" min-width="100">
        <template #default="{row}">
          <el-button v-if="canBrand('rollback')" link type="primary" :disabled="busy" @click="rollback(row)">回滚内容</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-drawer>
</div>
</template>

<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import { brandDetail, brandPayload, brandAction, canBrand, pendingBrandAction, retryBrandAction } from '@/api/brand-ip'
import { buildIpCodeOptions, fetchShopIpCodeDict, getCityCodePrefix } from '@/constants/ipCodeDict'
import useUserStore from '@/store/modules/user'
import BrandImage from './components/BrandImage.vue'
import BrandPreview from './components/BrandPreview.vue'
import BrandAssetPicker from './components/BrandAssetPicker.vue'

const route = useRoute()
const router = useRouter()
const items = ref([])
const cities = ref([])
const total = ref(0)
const deletedCount = ref(0)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const pending = ref(pendingBrandAction())
const onlyDirty = ref(false)
const user = useUserStore()
const canReadShop = computed(() => user.permissions.includes('content:read'))

const initialFilters = query => ({
  query: String(query.query || ''),
  city: String(query.city || ''),
  status: String(query.status || ''),
  deleted: query.deleted === 'only' ? 'only' : '',
  brandIpId: typeof query.brandIpId === 'string' ? query.brandIpId : '',
  page: Math.max(1, Number(query.page) || 1)
})
const filters = reactive(initialFilters(route.query))
const viewingDeleted = computed(() => filters.deleted === 'only')
const listQuery = () => ({
  query: filters.query || '',
  city: filters.city || '',
  status: viewingDeleted.value ? '' : (filters.status || ''),
  ...(viewingDeleted.value ? { deleted: 'only' } : {}),
  ...(filters.brandIpId ? { brandIpId: filters.brandIpId } : {}),
  page: String(filters.page)
})

const statusLabel = { new: '未上架', listed: '已上架', delisted: '已下架' }
const actionLabel = { list: '上架', delist: '下架', publish: '发布更新', rollback: '回滚', restore: '恢复' }

const dirtyCount = computed(() => items.value.filter(i => i.dirty).length)
const displayedItems = computed(() => onlyDirty.value ? items.value.filter(i => i.dirty) : items.value)
const pendingTitle = computed(() => {
  if (!pending.value) return ''
  const targetName = pending.value.name || items.value.find(i => i.id === pending.value.id)?.name || pending.value.id
  const act = actionLabel[pending.value.body?.action] || pending.value.body?.action || '操作'
  return `「${targetName} · ${act}」结果尚未确认，请重试原操作。`
})

const editOpen = ref(false)
const saving = ref(false)
const saveMode = ref('draft')
const form = ref({})
const formError = ref('')
const advancedOpen = ref([])
let formOriginal = ''

const shopIpCodeDict = ref([])
const cityCodePrefix = computed(() => getCityCodePrefix(form.value.city))
const usedIpCodes = computed(() => new Set(
  items.value
    .filter(item => item.id !== form.value.id && item.code)
    .map(item => item.code)
))
const ipCodeOptions = computed(() => buildIpCodeOptions(shopIpCodeDict.value, form.value.city, usedIpCodes.value))

function onSelectIpCode(value) {
  if (!value) return
  const normalized = String(value).trim().toUpperCase()
  if (normalized !== value) form.value.code = normalized
  const matched = ipCodeOptions.value.find(opt => opt.value === normalized)
  if (matched) {
    if (!form.value.name?.trim() && matched.name) form.value.name = matched.name
    if (!form.value.city?.trim() && matched.city) form.value.city = matched.city
  }
}

const previewOpen = ref(false)
const previewItem = ref(null)
const historyOpen = ref(false)
const history = ref([])
const historyItem = ref(null)

let listRequest = 0
let searchTimer = null

function formatTime(value) {
  if (!value) return '历史资料'
  return String(value).replace(/\.0+$/, '')
}

async function load() {
  const request = ++listRequest
  loading.value = true
  error.value = ''
  try {
    const result = await api('/brand-ips?' + new URLSearchParams({ ...listQuery(), size: 20 }))
    if (request !== listRequest) return
    items.value = result.items
    total.value = result.total
    cities.value = result.cities
    deletedCount.value = Number(result.deletedCount || 0)
  } catch (e) {
    if (request === listRequest) error.value = e.message
  } finally {
    if (request === listRequest) loading.value = false
  }
}

async function searchPage() {
  await router.replace({ query: listQuery() })
  await load()
}

function search() {
  clearTimeout(searchTimer)
  filters.page = 1
  searchPage()
}

function debouncedSearch() {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    filters.page = 1
    searchPage()
  }, 350)
}

function toggleDeletedView() {
  onlyDirty.value = false
  filters.deleted = viewingDeleted.value ? '' : 'only'
  filters.status = ''
  search()
}

function reset() {
  clearTimeout(searchTimer)
  onlyDirty.value = false
  Object.assign(filters, initialFilters({}))
  searchPage()
}

function clearBrandFilter() {
  filters.brandIpId = ''
  search()
}

async function copy(value, label = 'IP ID') {
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制完整 ' + label)
  } catch {
    ElMessage.warning('复制失败，请从提示中选择完整 ID')
  }
}

function resolveNormalAvatar(detail) {
  const normal = detail?.expressions?.find(e => e.type === 'normal')
  return normal?.assetId || detail?.coverAssetId || detail?.mainAssetId || ''
}

function withNormalAvatar(detail, avatarAssetId) {
  const nextAvatar = avatarAssetId || ''
  const payload = brandPayload({ ...detail, coverAssetId: nextAvatar })
  if (Array.isArray(detail.expressions) && detail.expressions.length === 10) {
    payload.expressions = detail.expressions.map(entry => (
      entry.type === 'normal'
        ? { ...entry, assetId: nextAvatar, listed: !!nextAvatar }
        : entry
    ))
  }
  return payload
}

async function edit(row) {
  formError.value = ''
  advancedOpen.value = []
  try {
    if (canReadShop.value && !shopIpCodeDict.value.length) {
      fetchShopIpCodeDict().then(list => { shopIpCodeDict.value = list })
    }
    if (row) {
      const detail = await brandDetail(row.id)
      form.value = { ...detail, avatarAssetId: resolveNormalAvatar(detail) }
    } else {
      form.value = {
        name: '',
        description: '',
        city: '',
        code: '',
        coverAssetId: '',
        avatarAssetId: '',
        turnaroundAssetId: '',
        backgroundAssetId: ''
      }
    }
    formOriginal = JSON.stringify(form.value)
    editOpen.value = true
  } catch (e) {
    error.value = e.message
  }
}

async function closeEdit(done) {
  if (saving.value) return
  if (JSON.stringify(form.value) !== formOriginal) {
    try {
      await ElMessageBox.confirm('修改尚未保存，确定关闭？', '未保存修改', {
        type: 'warning',
        confirmButtonText: '放弃修改',
        cancelButtonText: '继续编辑'
      })
    } catch {
      return
    }
  }
  done()
}

async function save(andPublish = false) {
  if (!form.value.name?.trim()) {
    formError.value = '请填写 IP 名称。'
    return
  }
  if (andPublish && !form.value.city?.trim()) {
    formError.value = '发布更新前请先选择所属城市。'
    return
  }
  if (andPublish && !form.value.avatarAssetId) {
    formError.value = '发布更新前请先上传或选择 IP 头像。'
    return
  }
  saving.value = true
  saveMode.value = andPublish ? 'publish' : 'draft'
  formError.value = ''
  try {
    const item = form.value
    let saved
    if (item.id) {
      const payload = withNormalAvatar(item, item.avatarAssetId)
      saved = await api('/brand-ips/' + encodeURIComponent(item.id), {
        method: 'PUT',
        body: { expectedVersion: item.draftVersion, content: payload }
      })
    } else {
      const created = await api('/brand-ips', {
        method: 'POST',
        body: brandPayload(item)
      })
      if (item.avatarAssetId) {
        const avatarPayload = withNormalAvatar(created, item.avatarAssetId)
        saved = await api('/brand-ips/' + encodeURIComponent(created.id), {
          method: 'PUT',
          body: { expectedVersion: created.draftVersion, content: avatarPayload }
        })
      } else {
        saved = created
      }
    }
    if (andPublish) {
      try {
        await brandAction(saved, 'publish')
        editOpen.value = false
        ElMessage.success('已保存并发布更新')
      } catch (publishErr) {
        form.value = { ...saved, avatarAssetId: resolveNormalAvatar(saved) }
        formOriginal = JSON.stringify(form.value)
        formError.value = '草稿已保存，但发布失败：' + publishErr.message
      } finally {
        pending.value = pendingBrandAction()
      }
    } else {
      editOpen.value = false
      ElMessage.success('草稿已保存，正式内容尚未改变')
    }
    await load()
  } catch (e) {
    formError.value = e.message
  } finally {
    saving.value = false
  }
}

function openIpPage(row, name) {
  sessionStorage.setItem('brand-ip-list-scroll', String(window.scrollY))
  router.push({ name, params: { id: row.id }, query: listQuery() })
}

function goToShopProducts(brandIpId) {
  router.push({ path: '/shop/products', query: { brandIpId } })
}

async function toggleStatus(row) {
  if (row.status === 'listed') {
    try {
      await ElMessageBox.confirm(
        `确定下架「${row.name}」？下架后小程序将不再开放该 IP 的新领养（已领养用户不受影响）。`,
        '确认下架 IP',
        { type: 'warning', confirmButtonText: '确认下架', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
    await operate(row, 'delist')
  } else {
    await operate(row, 'list')
  }
}

async function removeIp(row) {
  const isDraft = row.status === 'new'
  const entityNote = row.mappedEntities > 0
    ? `该 IP 关联了 ${row.mappedEntities} 个历史实体，软删除仅从列表隐藏，不影响已领养用户正常使用，`
    : '删除后将从列表隐藏，历史记录保留，'
  const message = isDraft
    ? `确定删除未发布草稿「${row.name}」？素材原文件仍保留在素材库中。`
    : `确定软删除「${row.name}」？${entityNote}可随时在「查看已删除」中恢复。`
  try {
    await ElMessageBox.confirm(message, isDraft ? '删除草稿' : '软删除 IP', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  busy.value = true
  error.value = ''
  try {
    await api('/brand-ips/' + encodeURIComponent(row.id) + '?expectedVersion=' + encodeURIComponent(row.draftVersion), { method: 'DELETE' })
    ElMessage.success(isDraft ? '未发布草稿已删除' : '已软删除，可在「查看已删除」中恢复')
    await load()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function restoreIp(row) {
  try {
    await ElMessageBox.confirm(`确定恢复「${row.name}」？恢复后将回到列表（保持已下架状态）。`, '恢复 IP', {
      type: 'info',
      confirmButtonText: '确认恢复',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await operate(row, 'restore')
}

async function operate(row, action, releaseId) {
  busy.value = true
  error.value = ''
  try {
    await brandAction(row, action, releaseId)
    ElMessage.success(
      action === 'list' && row.status !== 'new' && row.dirty
        ? '已上架，仍使用最近正式版本，草稿未发布'
        : actionLabel[action] + '成功'
    )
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
    ElMessage.success('已确认操作成功')
    await load()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
    pending.value = pendingBrandAction()
  }
}

async function more(row, command) {
  try {
    if (command === 'publish') {
      await operate(row, 'publish')
      return
    }
    if (command === 'products') {
      goToShopProducts(row.id)
      return
    }
    if (command === 'copyId') {
      await copy(row.id)
      return
    }
    if (command === 'expressions') {
      openIpPage(row, 'BrandExpressions')
      return
    }
    if (command === 'preview') {
      await api('/brand-ips/' + row.id + '/preview', { method: 'POST' })
      previewItem.value = await brandDetail(row.id)
      previewOpen.value = true
    } else if (command === 'history') {
      historyItem.value = row
      history.value = await api('/brand-ips/' + row.id + '/history')
      historyOpen.value = true
    } else if (command === 'delete') {
      await ElMessageBox.confirm('仅删除未发布草稿，不删除素材原文件。确定删除？', '删除草稿', { type: 'warning' })
      await api('/brand-ips/' + row.id + '?expectedVersion=' + encodeURIComponent(row.draftVersion), { method: 'DELETE' })
      ElMessage.success('未发布草稿已删除')
      await load()
    }
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') error.value = e.message
  }
}

async function rollback(release) {
  try {
    await ElMessageBox.confirm('恢复版本 ' + release.release_id + ' 的内容。当前上下架状态与草稿会保留，确定继续？', '回滚内容', { type: 'warning' })
    const row = await brandDetail(historyItem.value.id)
    await operate(row, 'rollback', release.release_id)
    history.value = await api('/brand-ips/' + row.id + '/history')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') error.value = e.message
  }
}

watch(() => route.query.brandIpId, () => {
  if (route.name !== 'BrandIps') return
  const next = initialFilters(route.query)
  if (next.brandIpId === filters.brandIpId) return
  Object.assign(filters, next)
  load()
})

onMounted(async () => {
  await load()
  await nextTick()
  window.scrollTo(0, Number(sessionStorage.getItem('brand-ip-list-scroll') || 0))
})

onBeforeUnmount(() => {
  clearTimeout(searchTimer)
})
</script>

<style scoped>
.brand-page{padding:24px;min-height:calc(100vh - 84px);background:#fff}
.page-heading{display:flex;justify-content:space-between;align-items:center;margin-bottom:20px;gap:12px}
.page-heading h2{font-size:22px;margin:0 0 6px}
.page-heading p{margin:0;color:#7b8492;font-size:14px}
.filters-box{padding:14px 18px 4px;background:#f7f9fc;border:1px solid #edf0f5;border-radius:8px;margin-bottom:18px}
.status-tabs{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}
.dirty-count{color:#d97706;font-weight:600}
.filters-form :deep(.el-form-item){margin-bottom:10px}
.muted-text{color:#909399;font-size:12px}
.name-link{font-weight:600;font-size:14px;padding:0}
.status-cell{display:flex;flex-direction:column;align-items:flex-start;gap:4px}
.readiness-tags{display:flex;flex-wrap:wrap;gap:4px}
.ready-pill{font-size:11px;padding:2px 6px;border-radius:4px;line-height:1.4}
.ready-pill.is-ok{background:#edf7f0;color:#1e7e45}
.ready-pill.is-miss{background:#fff4e5;color:#b45309}
.danger-item{color:var(--el-color-danger)}
.action-cell{display:flex;align-items:center;gap:10px;white-space:nowrap}
.action-cell :deep(.el-button+.el-button){margin-left:0}
.action-cell :deep(.el-dropdown){margin-left:0}
.pagination{display:flex;justify-content:space-between;align-items:center;margin-top:20px;color:#7b8492;font-size:14px}
.el-alert{margin-bottom:16px}
.el-dropdown{margin-left:8px}
.readonly-id-row{display:flex;gap:8px;width:100%}
.code-option{display:flex;align-items:center;gap:8px;width:100%}
.code-option-value{font-family:monospace;font-weight:600;color:#1f2937}
.code-option-name{color:#606266;margin-right:auto}
.form-grid{display:grid;grid-template-columns:1fr 1fr;gap:14px}
.advanced-collapse{margin-top:8px;border-radius:6px}
.advanced-collapse :deep(.el-collapse-item__header){font-size:13px;color:#7b8492}
.dialog-footer{display:flex;justify-content:flex-end;gap:8px}
small{display:block;color:#909399;line-height:1.7}
.el-form-item :deep(.picker){width:100%}
@media(max-width:700px){
  .brand-page{padding:14px}
  .page-heading p{max-width:220px}
  .filters-box{padding:10px}
  .form-grid{grid-template-columns:1fr}
  .pagination{gap:10px;flex-wrap:wrap}
}
</style>
