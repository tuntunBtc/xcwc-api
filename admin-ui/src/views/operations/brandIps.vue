<template>
<div class="brand-page">
  <div v-if="!detailId" class="page-heading">
    <div>
      <h2>品牌 IP 管理</h2>
      <p>点击名称查看 IP 概览。资料和小窝互动分别发布，新领养可独立开关。</p>
    </div>
    <div class="brand-tools">
      <RouterLink v-if="canBrand('read')" :to="{ name: 'NestSop' }">小窝互动视频 SOP</RouterLink>
      <el-button v-if="canBrand('edit')" type="primary" :disabled="!!unfinished||saving" @click="edit()">新增 IP</el-button>
    </div>
  </div>

  <el-alert v-if="unfinished && !detailId" type="warning" show-icon :closable="false" :title="'「'+unfinished.name+'」建档结果未确认，请重试原请求，避免重复建档。'">
    <el-button size="small" :loading="saving" @click="recoverCreate">确认建档结果</el-button>
  </el-alert>
  <el-alert v-if="pending" :title="pendingTitle" type="warning" show-icon :closable="false">
    <el-button size="small" @click="retry" :loading="busy">重试原操作</el-button>
  </el-alert>

  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false">
    <el-button link @click="load">重新加载</el-button>
  </el-alert>
  <div v-if="detailId" v-loading="loading" class="workspace">
    <NestConfigNav :bird-name="selected?.name" :asset-id="selected && avatar(selected)" :subtitle="[selected?.city,selected?.code].filter(Boolean).join(' · ')"/>
    <template v-if="selected && !selected.deleted">
      <BrandOverview v-if="!room" :row="selected" :locked="busy||!!pending||loading"
        @edit="edit(selected)" @go="openIpPage(selected,$event)" @more="more(selected,$event)" @toggle="toggleStatus(selected)" @updated="load"/>
      <section v-else class="bg-scenes">
        <h2>背景管理（按使用场景区分）</h2>
        <p>小鸟在不同状态使用不同背景来源。请根据目标场景选择对应入口，避免改错位置。</p>
        <div class="scene-grid">
          <article class="scene-card">
            <div class="scene-head">
              <h3>小鸟在家（默认小窝）</h3>
              <el-tag size="small" type="success">来自互动视频</el-tag>
            </div>
            <p class="scene-desc">房间背景已包含在互动视频画面中（默认静帧取自「清醒待机」首帧）。仅修改空窝背景<strong>不会</strong>改变小鸟在家的房间画面。</p>
            <el-button type="primary" plain @click="openIpPage(selected,'NestInteractions')">前往小窝互动配置</el-button>
          </article>

          <article class="scene-card is-highlight">
            <div class="scene-head">
              <h3>小鸟外出（正式空窝背景）</h3>
              <el-tag size="small" :type="selected.dirty?'warning':'info'">{{ selected.dirty?'资料待发布':'已同步' }}</el-tag>
            </div>
            <p class="scene-desc">小鸟外出旅行或寄来礼物时展示。未指定时使用公共默认背景。保存写入资料草稿，发布资料后对正式线上用户生效。</p>
            <div class="room-images">
              <div>
                <h4>正式版</h4>
                <BrandImage v-if="selected.official?.backgroundAssetId" :asset-id="selected.official.backgroundAssetId"/>
                <span v-else class="room-empty">{{selected.status==='new'?'尚未发布':'公共背景'}}</span>
              </div>
              <div>
                <h4>资料草稿</h4>
                <BrandImage v-if="selected.backgroundAssetId" :asset-id="selected.backgroundAssetId"/>
                <span v-else class="room-empty">公共背景</span>
              </div>
            </div>
            <div class="scene-actions">
              <el-button v-if="canBrand('edit')" @click="edit(selected)">更换空窝背景</el-button>
              <el-button v-if="selected.backgroundAssetId" link type="primary" @click="downloadBg(selected)">下载草稿原图</el-button>
              <el-button v-if="canBrand('publish') && selected.dirty" type="primary" :disabled="busy||!!pending" @click="more(selected,'publish')">发布资料</el-button>
            </div>
          </article>

          <article class="scene-card">
            <div class="scene-head">
              <h3>开发版试用（候选背景）</h3>
              <el-tag size="small" type="info">仅开发版生效</el-tag>
            </div>
            <p class="scene-desc">用于在开发版小程序内按顺序切换试用多套候选背景，不影响正式线上用户，也不改变正式空窝背景。</p>
            <el-button plain @click="openIpPage(selected,'NestBackgrounds')">管理候选背景</el-button>
          </article>
        </div>
      </section>
    </template>
    <el-alert v-else-if="selected" title="该 IP 已移入已删除列表。请先恢复。" type="warning" :closable="false"/>
  </div>
  <template v-else>
  <div class="filters-box">
    <div class="status-tabs">
      <el-radio-group v-model="filters.status" :disabled="viewingDeleted" @change="search">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="listed">已开放新领养</el-radio-button>
        <el-radio-button value="new">未发布资料</el-radio-button>
        <el-radio-button value="delisted">已关闭新领养</el-radio-button>
      </el-radio-group>
      <el-checkbox v-if="!viewingDeleted" v-model="filters.dirtyOnly" @change="search">资料待发布</el-checkbox>
      <el-checkbox v-if="!viewingDeleted" v-model="filters.nestPending" @change="search">互动待发布</el-checkbox>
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

  <el-alert v-if="viewingDeleted" type="info" show-icon :closable="false" title="当前展示已软删除的 IP，历史发布与审计记录已完整保留；可随时点击「恢复」回到正常列表（恢复后新领养仍关闭）。"/>

  <el-table v-loading="loading" :data="items" row-key="id" border :empty-text="viewingDeleted?'暂无已删除的 IP':'暂无符合条件的 IP，请调整筛选或新增 IP'">
    <el-table-column label="品牌 IP / 城市 / 编码" min-width="222">
      <template #default="{row}">
        <div class="identity">
          <BrandImage v-if="avatar(row)" :asset-id="avatar(row)"/>
          <span v-else class="placeholder">无头像</span>
          <div>
            <span v-if="row.deleted">{{ row.name }}</span>
            <el-button v-else link type="primary" class="name-link" @click="openIpPage(row,'BrandOverview')">{{ row.name }}</el-button>
            <small class="code-line">
              <span>{{ row.city || '待填城市' }} · {{ row.code }}</span>
              <button v-if="row.code" type="button" class="copy-code-btn" @click.stop="copy(row.code,'IP 编码')">复制</button>
            </small>
            <small v-if="row.official && row.official.name!==row.name">正式名称 · {{ row.official.name }}</small>
          </div>
        </div>
      </template>
    </el-table-column>
    <el-table-column label="资料发布" min-width="128">
      <template #default="{row}">
        <el-tag :type="row.dirty?'warning':'success'">{{ profileLabel(row) }}</el-tag>
        <small v-if="missing(row).length" class="warn">待补齐或启用{{ missing(row).join('、') }}</small>
        <small v-if="row.unmappedEntities" class="warn">{{row.unmappedEntities}} 个同编码实体未关联</small>
      </template>
    </el-table-column>
    <el-table-column label="小窝互动" min-width="135">
      <template #default="{row}">
        <span :class="{warn:nestDirty(row)}">{{ nestLabel(row) }}</span>
        <small v-if="row.nest?.version">草稿 {{row.nest.version}} · 已发布 {{row.nest.publishedVersion || '无'}}</small>
      </template>
    </el-table-column>
    <el-table-column label="新领养" width="92">
      <template #default="{row}">
        <el-tag :type="row.status==='listed'?'success':'info'" effect="plain">{{row.deleted?'已删除':adoptionLabel[row.status]}}</el-tag>
      </template>
    </el-table-column>
    <el-table-column label="更新时间" width="126">
      <template #default="{row}">{{ formatTime(row.updatedAt) }}</template>
    </el-table-column>
    <el-table-column label="操作" fixed="right" width="222">
      <template #default="{row}">
        <div v-if="row.deleted" class="action-cell">
          <el-button v-if="canBrand('edit')" link type="primary" :disabled="busy||!!pending" @click="restoreIp(row)">恢复</el-button>
          <el-button v-if="canBrand('audit')" link @click="more(row,'history')">版本记录</el-button>
        </div>
        <div v-else class="action-cell">
          <el-button v-if="missing(row).length && canBrand('edit')" link type="primary" @click="edit(row)">完善资料</el-button>
          <el-button v-else-if="row.dirty && canBrand('publish') && !missing(row).length" link type="primary" :disabled="busy||!!pending" @click="more(row,'publish')">核对资料</el-button>
          <el-button v-else link type="primary" @click="openIpPage(row,'BrandOverview')">查看详情</el-button>
          <el-button link type="primary" @click="openIpPage(row,'NestInteractions')">{{ nestDirty(row)?'核对互动':'互动' }}</el-button>
          <el-dropdown @command="cmd=>more(row,cmd)">
            <el-button link>更多 ▾</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="canBrand('edit')" command="edit">编辑资料</el-dropdown-item>
                <el-dropdown-item command="background">正式空窝背景</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('status')" command="toggle" :disabled="busy||!!pending||(row.status==='new'&&!!missing(row).length)">
                  {{ row.status==='new'?'发布资料并开放新领养':row.status==='listed'?'关闭新领养':'开放新领养' }}
                </el-dropdown-item>
                <el-dropdown-item v-if="row.code&&canReadShop" command="products">查看关联商品</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('audit')" command="history">版本记录</el-dropdown-item>
                <el-dropdown-item command="copyId">复制 IP ID</el-dropdown-item>
                <el-dropdown-item command="expressions" divided>表情与动画</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('preview')" command="preview">表情预览</el-dropdown-item>
                <el-dropdown-item v-if="canBrand('edit')&&row.status!=='listed'" divided command="delete" :disabled="busy||!!pending">
                  <span class="danger-item">{{row.status==='new'?'删除未发布草稿':'移入已删除'}}</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </template>
    </el-table-column>
  </el-table>

  <div class="pagination">
    <span>共 {{ total }} 个 IP</span>
    <el-pagination v-model:current-page="filters.page" :page-size="20" :total="total" layout="prev,pager,next" @current-change="searchPage"/>
  </div>

  </template>
  <el-dialog v-model="editOpen" append-to-body :title="room?'更换空窝背景':form.id?'编辑 IP 资料':'新增 IP'" width="min(660px,95vw)" :close-on-click-modal="false" :before-close="closeEdit" destroy-on-close>
    <el-form label-position="top" @submit.prevent="save(false)">
      <template v-if="!room">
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
        <el-form-item label="所属城市（发布前必填）">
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
        <BrandAssetPicker v-model="form.avatarAssetId" :ip-name="form.name" :ip-asset-ids="formAssetIds" @update:model-value="form.avatarEnabled=!!$event" avatar :disabled="saving"/>
        <el-checkbox v-if="form.avatarAssetId && form.id" v-model="form.avatarEnabled">启用为正常头像</el-checkbox>
        <small>小程序选鸟列表使用这张图。发布前须上传并启用。</small>
      </el-form-item>

      <el-form-item label="角色三视图（AI 涂鸦合照参考图）">
        <BrandAssetPicker v-model="form.turnaroundAssetId" :ip-name="form.name" :ip-asset-ids="formAssetIds" turnaround :disabled="saving"/>
        <small>发布更新后，小程序「AI 涂鸦合照」将优先使用此三视图作为角色参考图。</small>
      </el-form-item>

      </template>
      <el-form-item label="正式空窝背景（选填）">
        <BrandAssetPicker v-model="form.backgroundAssetId" :ip-name="form.name" :ip-asset-ids="formAssetIds" background :disabled="saving"/>
        <small>发布更新后，小程序小鸟外出旅行或寄来礼物时将展示此空窝卧室背景图。</small>
      </el-form-item>

      <el-form-item v-if="!room" label="简介（选填）">
        <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="简短介绍该 IP 的角色故事或特点"/>
      </el-form-item>
    </el-form>

    <el-alert v-if="formError" :title="formError" type="error" show-icon :closable="false"/>

    <template #footer>
      <div class="dialog-footer">
        <el-button @click="closeEdit(()=>editOpen=false)" :disabled="saving">取消</el-button>
        <el-button :loading="saving&&saveMode==='draft'" :disabled="saving" @click="save(false)">保存草稿</el-button>
        <el-button v-if="canBrand('publish')" type="primary" :loading="saving&&saveMode==='publish'" :disabled="saving||!!pending" @click="save(true)">保存并核对发布</el-button>
      </div>
    </template>
  </el-dialog>

  <BrandPreview v-model="previewOpen" :item="previewItem"/>

  <el-drawer v-model="historyOpen" title="版本记录" size="min(820px,95vw)">
    <p>{{ historyItem?.name }} · 回滚只恢复资料，不改变新领养状态和小窝互动。</p>
    <el-table :data="history">
      <el-table-column label="时间" min-width="180">
        <template #default="{row}">{{ formatTime(row.created_at) }}</template>
      </el-table-column>
      <el-table-column label="动作" width="100">
        <template #default="{row}">{{ actionLabel[row.action]||row.action }}</template>
      </el-table-column>
      <el-table-column label="版本 ID" min-width="155">
        <template #default="{row}">
          <el-tooltip v-if="row.release_id" :content="row.release_id">
            <el-button link :aria-label="'复制版本 ID '+row.release_id" @click="copy(row.release_id,'版本 ID')">
              {{ row.release_id.slice(0,12) }}… 复制
            </el-button>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column prop="nick_name" label="操作者" min-width="100"/>
      <el-table-column label="操作" min-width="100">
        <template #default="{row}">
          <el-button v-if="row.release_id && canBrand('rollback')" link type="primary" :disabled="busy" @click="rollback(row)">回滚内容</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-drawer>
</div>
</template>

<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, id, downloadAsset } from '@/api/operations'
import NestConfigNav from './nest/NestConfigNav.vue'
import BrandOverview from './components/BrandOverview.vue'
import { avatar, missing, adoptionLabel, profileLabel, nestDirty, nestLabel, confirmProfile } from './brandWorkflow'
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
const detailId = String(route.params.id || '')
const room = route.name === 'BrandBackground'
const selected = ref(null)
let createRequest = ''
const user = useUserStore()
const createKey = 'brand-create-pending-' + user.id
const unfinished = ref(null)
try { unfinished.value=JSON.parse(sessionStorage.getItem(createKey)) } catch {}
const codesById = ref({})
const canReadShop = computed(() => user.permissions.includes('content:read'))

const initialFilters = query => ({
  dirtyOnly: query.dirtyOnly==='true',
  nestPending: query.nestPending==='true',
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
  ...(filters.dirtyOnly ? {dirtyOnly:'true'} : {}),
  ...(filters.nestPending ? {nestPending:'true'} : {}),
  query: filters.query || '',
  city: filters.city || '',
  status: viewingDeleted.value ? '' : (filters.status || ''),
  ...(viewingDeleted.value ? { deleted: 'only' } : {}),
  ...(filters.brandIpId ? { brandIpId: filters.brandIpId } : {}),
  page: String(filters.page)
})

const actionLabel = { list:'开放新领养',delist:'关闭新领养',publish:'发布资料',nest_publish:'发布互动',rollback:'资料回滚',restore:'恢复' }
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
let formOriginal = ''
const formAssetIds = computed(() => [
  form.value.avatarAssetId,
  form.value.turnaroundAssetId,
  form.value.backgroundAssetId,
  ...(Array.isArray(form.value.expressions) ? form.value.expressions.map(e => e.assetId) : [])
].filter(Boolean))

const shopIpCodeDict = ref([])
const cityCodePrefix = computed(() => getCityCodePrefix(form.value.city))
const usedIpCodes = computed(() => new Set(Object.entries(codesById.value)
  .filter(([key,code])=>key!==form.value.id && code)
  .map(([,code])=>code.toUpperCase())))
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
  if (/Z$|[+-]\d\d:\d\d$/.test(value)) {
    return new Date(value).toLocaleString('sv-SE',{timeZone:'Asia/Shanghai'}).slice(0,16)
  }
  return String(value).replace('T',' ').slice(0,16)
}

async function load() {
  const request = ++listRequest
  loading.value = true
  error.value = ''
  try {
    if (detailId) {
      const detail = await brandDetail(detailId)
      if (request === listRequest) selected.value = detail
      return
    }
    const result = await api('/brand-ips?' + new URLSearchParams({ ...listQuery(), size: 20 }))
    if (request !== listRequest) return
    const lastPage = Math.max(1,Math.ceil(result.total / 20))
    if (filters.page > lastPage) {
      filters.page = lastPage
      return await searchPage()
    }
    codesById.value = result.codesById || {}
    items.value = result.items
    total.value = result.total
    cities.value = result.cities
    deletedCount.value = Number(result.deletedCount || 0)
  } catch (e) {
    if (request === listRequest) {
      error.value = e.message
      items.value = []
      selected.value = null
    }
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
  filters.dirtyOnly = filters.nestPending = false
  filters.deleted = viewingDeleted.value ? '' : 'only'
  filters.status = ''
  search()
}

function reset() {
  clearTimeout(searchTimer)
  filters.dirtyOnly = filters.nestPending = false
  Object.assign(filters, initialFilters({}))
  searchPage()
}

function clearBrandFilter() {
  filters.brandIpId = ''
  search()
}

async function downloadBg(row) {
  try {
    await downloadAsset(row.backgroundAssetId, (row.name || '小鸟IP') + '-空窝背景')
  } catch (e) {
    ElMessage.error(e.message || '原图下载失败')
  }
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
  return normal?.assetId || ''
}

function withNormalAvatar(detail, avatarAssetId) {
  const nextAvatar = avatarAssetId || ''
  const payload = brandPayload({ ...detail, coverAssetId: nextAvatar })
  if (Array.isArray(detail.expressions) && detail.expressions.length === 10) {
    payload.expressions = detail.expressions.map(entry => (
      entry.type === 'normal'
        ? { ...entry, assetId: nextAvatar, listed: !!nextAvatar && detail.avatarEnabled }
        : entry
    ))
  }
  return payload
}

async function edit(row) {
  formError.value = ''
  try {
    if (canReadShop.value && !shopIpCodeDict.value.length) {
      fetchShopIpCodeDict().then(list => { shopIpCodeDict.value = list })
    }
    if (row) {
      const detail = await brandDetail(row.id)
      if (detail.deleted) throw Error('该 IP 已删除，请先恢复。')
      if (detailId && !room) {
        const choices = await api('/brand-ips?size=1')
        cities.value = choices.cities
        codesById.value = choices.codesById || {}
      }
      form.value = { ...detail, avatarAssetId:resolveNormalAvatar(detail),avatarEnabled:!!avatar(detail) }
    } else {
      createRequest = id()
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

async function createOnce(body) {
  sessionStorage.setItem(createKey,JSON.stringify(body))
  unfinished.value=body
  try {
    const item = await api('/brand-ips',{method:'POST',body})
    sessionStorage.removeItem(createKey)
    unfinished.value=null
    return item
  } catch(e) {
    if (e.status >= 400 && e.status < 500 && e.status!==408) {
      sessionStorage.removeItem(createKey)
      unfinished.value=null
    }
    throw e
  }
}

async function recoverCreate() {
  if (saving.value || !unfinished.value) return
  saving.value=true
  try {
    const saved=await createOnce(unfinished.value)
    openIpPage(saved,'BrandOverview')
  } catch(e) {
    error.value=e.message
  } finally { saving.value=false }
}

async function save(andPublish = false) {
  if (saving.value) return
  if (!form.value.name?.trim()) {
    formError.value = '请填写 IP 名称。'
    return
  }
  if (andPublish && !form.value.city?.trim()) {
    formError.value = '发布更新前请先选择所属城市。'
    return
  }
  if (andPublish && (!form.value.avatarAssetId || (form.value.id && !form.value.avatarEnabled))) {
    formError.value = '发布前请先上传并启用正常头像。'
    return
  }
  saving.value = true
  saveMode.value = andPublish ? 'publish' : 'draft'
  formError.value = ''
  try {
    const item = form.value
    let saved
    if (item.id) {
      const payload = room ? { ...brandPayload(item), backgroundAssetId:item.backgroundAssetId || null }
        : withNormalAvatar(item, item.avatarAssetId)
      saved = await api('/brand-ips/' + encodeURIComponent(item.id), {
        method: 'PUT',
        body: { expectedVersion: item.draftVersion, content: payload }
      })
    } else {
      saved = await createOnce({ ...brandPayload(item), avatarAssetId:item.avatarAssetId || '', requestId:createRequest })
    }
    form.value = { ...saved, avatarAssetId:resolveNormalAvatar(saved) }
    formOriginal = JSON.stringify(form.value)
    editOpen.value = false
    if (detailId) selected.value = saved
    if (andPublish) await operate(saved,'publish')
    else ElMessage.success('草稿已保存，正式内容尚未改变')
    if (!item.id) openIpPage(saved,'BrandOverview')
    else if (!andPublish || error.value==='') await load()
  } catch (e) {
    if (!form.value.id && unfinished.value) {
      editOpen.value=false
      error.value='建档结果未确认，请用「确认建档结果」重试。'
    } else formError.value=e.message
  } finally {
    saving.value = false
  }
}

function openIpPage(row, name) {
  if (!detailId) sessionStorage.setItem('brand-ip-list-scroll', String(window.scrollY))
  router.push({ name, params: { id: row.id }, query: listQuery() })
}

function goToShopProducts(brandIpId) {
  router.push({ path: '/shop/products', query: { brandIpId } })
}

async function toggleStatus(row) {
  if (row.status === 'listed') {
    try {
      await ElMessageBox.confirm(
        `确定关闭「${row.official?.name || row.name}」的新领养？已领养用户和商品陈列不受影响。${row.unmappedEntities ? row.unmappedEntities+" 个同编码实体未关联，不受开关控制。" : ""}`,
        '关闭新领养',
        { type: 'warning', confirmButtonText: '确认关闭', cancelButtonText: '取消' }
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
    ? `此操作无法恢复。确定删除未发布草稿「${row.name}」？素材原文件仍保留在素材库中。`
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
    await ElMessageBox.confirm(`确定恢复「${row.name}」？恢复后将回到列表（新领养保持关闭）。`, '恢复 IP', {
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
    if (['publish','list'].includes(action) && !await confirmProfile(row,action==='list')) {
      ElMessage.info('未执行发布或开放操作，草稿已保留')
      return
    }
    await brandAction(row, action, releaseId)
    ElMessage.success(
      action === 'list' && row.status !== 'new' && row.dirty
        ? '已使用正式版开放新领养，草稿未发布'
        : action==='publish' && row.status==='new' ? '资料已发布，新领养仍关闭，可去发码'
        : actionLabel[action] + '成功'
    )
    await load()
  } catch (e) {
    error.value = e.message
    ElMessage.error(e.message)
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
    if (command === 'edit') return edit(row)
    if (command === 'toggle') return toggleStatus(row)
    if (command === 'delete') return removeIp(row)
    if (command === 'background') return openIpPage(row,'BrandBackground')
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
      history.value = await api('/brand-ips/' + row.id + '/history?includeNest=true')
      historyOpen.value = true
    }
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') error.value = e.message
  }
}

async function rollback(release) {
  try {
    await ElMessageBox.confirm('恢复版本 ' + release.release_id + ' 的内容。当前上下架状态与草稿会保留，确定继续？', '回滚内容', { type: 'warning' })
    const row = historyItem.value
    await operate(row, 'rollback', release.release_id)
    historyItem.value = await brandDetail(row.id)
    history.value = await api('/brand-ips/' + row.id + '/history?includeNest=true')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') error.value = e.message
  }
}

watch(() => route.query, () => {
  if (route.name !== 'BrandIps') return
  const next = initialFilters(route.query)
  if (JSON.stringify(next) === JSON.stringify(filters)) return
  Object.assign(filters, next)
  load()
})

onMounted(async () => {
  await load()
  await nextTick()
  if (!detailId) window.scrollTo(0, Number(sessionStorage.getItem('brand-ip-list-scroll') || 0))
})

onBeforeUnmount(() => {
  clearTimeout(searchTimer)
})
</script>

<style scoped>
.brand-page{padding:24px;min-height:calc(100vh - 84px);background:#fff}
.brand-tools{display:flex;align-items:center;justify-content:flex-end;gap:16px;flex-wrap:wrap}
.brand-tools a{color:var(--el-color-primary);font-size:14px;white-space:nowrap}
.brand-tools a:hover{text-decoration:underline}
.page-heading{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;margin-bottom:20px;gap:12px}
.page-heading h2{font-size:22px;margin:0 0 6px}
.page-heading p{margin:0;color:#7b8492;font-size:14px}
.filters-box{padding:14px 18px 4px;background:#f7f9fc;border:1px solid #edf0f5;border-radius:8px;margin-bottom:18px}
.status-tabs{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}
.filters-form :deep(.el-form-item){margin-bottom:10px}
.muted-text{color:#909399;font-size:12px}
.name-link{font-weight:600;font-size:14px;padding:0}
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
.dialog-footer{display:flex;justify-content:flex-end;gap:8px}
small{display:block;color:#909399;line-height:1.7}
.el-form-item :deep(.picker){width:100%}
 .identity,.room-images{display:flex;align-items:center;gap:12px}
.identity>div{min-width:0;overflow-wrap:anywhere}
.identity small{color:#697788}
.name-link{white-space:normal;text-align:left;height:auto;overflow-wrap:anywhere}
.placeholder{background:#f1f5f9;border-radius:6px;min-width:60px;text-align:center;font-size:12px;color:#6c7a89;line-height:58px}
.warn{color:#a45306}
.workspace{min-height:270px}
.workspace p{color:#5c6d81;line-height:1.7}
.code-line{display:flex;align-items:center;gap:6px;flex-wrap:wrap}
.copy-code-btn{border:0;background:none;color:var(--el-color-primary);cursor:pointer;padding:0;font-size:12px}
.copy-code-btn:hover{text-decoration:underline}
.bg-scenes h2{font-size:20px;color:#253650;margin:0 0 6px}
.scene-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(300px,100%),1fr));gap:16px;margin-top:16px}
.scene-card{border:1px solid #dee6ef;border-radius:10px;padding:18px;background:#fafcff;display:flex;flex-direction:column;gap:12px}
.scene-card.is-highlight{background:#fff;border-color:#bfd6f6}
.scene-head{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}
.scene-head h3{margin:0;font-size:16px;color:#253650}
.scene-desc{margin:0;font-size:13px;color:#5c6d81;line-height:1.6}
.scene-actions{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-top:auto}
.room-images{gap:24px;align-items:flex-start;margin:4px 0}
.room-images h4{margin:0 0 6px;font-size:13px;color:#5c6d81}
.room-empty{display:grid;place-items:center;width:110px;height:150px;background:#f4f6f9;border-radius:6px;font-size:12px;color:#7b8492}
.room-images :deep(.brand-image){width:110px;height:150px}
.room-images :deep(.brand-image img){max-height:142px}
@media(max-width:700px){
  .brand-page{padding:14px}
  .status-tabs :deep(.el-radio-group){display:grid;grid-template-columns:1fr 1fr;width:100%;gap:4px}
  .status-tabs :deep(.el-radio-button__inner){width:100%;border:1px solid #dcdfe6;border-radius:4px}
  .brand-page :deep(.el-table-fixed-column--right){position:static}
  .brand-page :deep(.el-table-fixed-column--right:before){display:none}
  .workspace .room-images{gap:16px;flex-wrap:wrap}
  .filters-form :deep(.el-input){max-width:100%}
  .page-heading p{max-width:220px}
  .filters-box{padding:10px}
  .form-grid{grid-template-columns:1fr}
  .pagination{gap:10px;flex-wrap:wrap}
}
</style>
