<template>
  <div class="app-container adoption-birds-page">
    <el-card shadow="never">
      <template #header>
        <div class="title">领养码管理（实体小鸟）</div>
        <div class="sub">支持输入完整领养码或直接粘贴 NFC / 小程序领养链接精确查询当前归属与全部领养历史（包含已停用实体）。</div>
      </template>

      <el-form :inline="true" :model="query" @submit.prevent="search">
        <el-form-item label="领养码 / 链接">
          <el-input
            v-model="query.query"
            placeholder="输入完整领养码或粘贴完整领取链接"
            clearable
            style="width: 360px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="用户编号">
          <el-input
            v-model="query.userId"
            placeholder="输入完整用户编号"
            clearable
            style="width: 260px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 150px">
            <el-option label="全部状态" value="" />
            <el-option label="已有主人" value="ADOPTED" />
            <el-option label="当前可领养" value="AVAILABLE" />
            <el-option label="实体已停用" value="INACTIVE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div v-if="extractedCode && extractedCode !== query.query.trim()" class="extract-tip">
        已从链接提取编码：<span class="mono">{{ extractedCode }}</span>
      </div>
    </el-card>

    <el-card shadow="never" style="margin-top: 16px">
      <el-table v-loading="loading" :data="items" border stripe empty-text="未找到匹配的编码">
        <el-table-column label="领养码" min-width="190">
          <template #default="{ row }">
            <span class="mono">{{ row.entity.birdCode || row.entity.birdId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="品牌 IP / 款式" min-width="140">
          <template #default="{ row }">{{ row.entity.brandName }}（{{ row.entity.cityName }}）</template>
        </el-table-column>
        <el-table-column label="实体状态" width="95">
          <template #default="{ row }">
            <el-tag :type="row.entity.active ? 'success' : 'danger'" size="small">
              {{ row.entity.active ? '已启用' : '已停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归属与领养状态" min-width="200">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.ownership.status)" size="small" style="margin-right: 6px">
              {{ statusText(row.ownership) }}
            </el-tag>
            <span class="reason-text">{{ row.ownership.reason }}</span>
          </template>
        </el-table-column>
        <el-table-column label="当前主人" min-width="210">
          <template #default="{ row }">
            <template v-if="row.ownership.currentOwner">
              <el-button type="primary" link class="mono" @click="goUser(row.ownership.currentOwner.userId)">
                {{ row.ownership.currentOwner.userId }}
              </el-button>
              <div class="sub-line">{{ row.ownership.currentOwner.nickname }} · {{ row.ownership.currentOwner.wechatSourceLabel }}</div>
            </template>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="历史次数" width="90" align="center">
          <template #default="{ row }">{{ row.ownership.historyCount }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="openDetail(row.entity.birdCode || row.entity.birdId)">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </el-card>

    <el-drawer v-model="drawerVisible" title="实体小鸟详情与领养历史" size="680px" destroy-on-close>
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border size="small" title="实体资料">
            <el-descriptions-item label="领养码" :span="2">
              <span class="mono">{{ detail.entity.birdCode || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="实体编号" :span="2">
              <span class="mono">{{ detail.entity.birdId }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="品牌 IP">{{ detail.entity.brandName }}</el-descriptions-item>
            <el-descriptions-item label="城市">{{ detail.entity.cityName }}</el-descriptions-item>
            <el-descriptions-item label="款式">{{ detail.entity.skinName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="批次">{{ detail.entity.batchNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="实体启用状态">
              <el-tag :type="detail.entity.active ? 'success' : 'danger'" size="small">
                {{ detail.entity.active ? '已启用' : '已停用' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="历史是否领养过">
              {{ detail.ownership.everAdopted ? `曾领养过（共 ${detail.ownership.historyCount} 段）` : '从未领养过' }}
            </el-descriptions-item>
            <el-descriptions-item label="当前可领养判定" :span="2">
              <el-tag :type="statusTag(detail.ownership.status)" size="small" style="margin-right: 8px">
                {{ statusText(detail.ownership) }}
              </el-tag>
              <span>{{ detail.ownership.reason }}</span>
            </el-descriptions-item>
          </el-descriptions>

          <h4 class="section-title">当前归属</h4>
          <el-descriptions v-if="detail.ownership.currentOwner" :column="2" border size="small">
            <el-descriptions-item label="当前主人编号" :span="2">
              <el-button type="primary" link class="mono" @click="goUser(detail.ownership.currentOwner.userId)">
                {{ detail.ownership.currentOwner.userId }}
              </el-button>
            </el-descriptions-item>
            <el-descriptions-item label="微信来源">{{ detail.ownership.currentOwner.wechatSourceLabel }}</el-descriptions-item>
            <el-descriptions-item label="小鸟昵称">{{ detail.ownership.currentOwner.nickname }}</el-descriptions-item>
            <el-descriptions-item label="本次领养时间" :span="2">{{ fmt(detail.ownership.currentOwner.adoptedAt) }}</el-descriptions-item>
          </el-descriptions>
          <el-alert v-else :title="detail.ownership.reason" type="info" :closable="false" show-icon />

          <h4 class="section-title">领养历史（{{ detail.history.length }}）</h4>
          <el-table :data="detail.history" border size="small" empty-text="首次出厂，暂无领养记录">
            <el-table-column label="主人编号" min-width="200">
              <template #default="{ row }">
                <el-button type="primary" link class="mono" @click="goUser(row.userId)">{{ row.userId }}</el-button>
                <div class="sub-line">{{ row.wechatSourceLabel }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="nickname" label="当时昵称" width="100" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
                  {{ row.status === 'ACTIVE' ? '当前主人' : '已放弃' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="领养时间" width="150">
              <template #default="{ row }">{{ fmt(row.adoptedAt) }}</template>
            </el-table-column>
            <el-table-column label="放弃时间" width="150">
              <template #default="{ row }">{{ fmt(row.releasedAt) }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="AdoptionBirds">
import { ref, reactive, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listAdoptionBirds, getAdoptionBirdDetail } from '@/api/adoptions'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const items = ref([])
const total = ref(0)
const extractedCode = ref('')
const query = reactive({ query: '', userId: '', status: '', page: 1, size: 20 })

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)

function fmt(val) {
  if (!val) return '-'
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return String(val)
  return d.toLocaleString('zh-CN', { hour12: false })
}

function statusTag(status) {
  if (status === 'ADOPTED') return 'warning'
  if (status === 'AVAILABLE') return 'success'
  return 'danger'
}

function statusText(ownership) {
  if (ownership.status === 'ADOPTED') return '已有主人'
  if (ownership.status === 'AVAILABLE') return ownership.everAdopted ? '可重新领养' : '可领养'
  return '不可新领养'
}

async function load() {
  loading.value = true
  try {
    const res = await listAdoptionBirds(query)
    items.value = res.items || []
    total.value = res.total || 0
    extractedCode.value = res.extractedCode || ''
  } catch (e) {
    ElMessage.error(e.message || '查询领养码列表失败')
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  query.query = ''
  query.userId = ''
  query.status = ''
  query.page = 1
  extractedCode.value = ''
  load()
}

async function openDetail(codeOrId) {
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getAdoptionBirdDetail(codeOrId)
  } catch (e) {
    ElMessage.error(e.message || '未找到该编码对应的小鸟')
  } finally {
    detailLoading.value = false
  }
}

function goUser(userId) {
  drawerVisible.value = false
  router.push({ path: '/adoptions/users', query: { userId } })
}

function syncRoute() {
  const code = typeof route.query.birdCode === 'string' ? route.query.birdCode.trim() : ''
  if (code) {
    query.query = code
    load()
    openDetail(code)
  } else {
    load()
  }
}

onMounted(syncRoute)
watch(() => route.query.birdCode, (val) => {
  if (val) syncRoute()
})
</script>

<style scoped>
.title { font-size: 16px; font-weight: 600; }
.sub { font-size: 12px; color: #666; margin-top: 4px; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.extract-tip { margin-top: 8px; font-size: 12px; color: #409eff; }
.reason-text { font-size: 12px; color: #666; }
.sub-line { font-size: 12px; color: #888; }
.muted { color: #bbb; }
.pager { margin-top: 16px; display: flex; justify-content: flex-end; }
.section-title { margin: 18px 0 10px; font-size: 14px; font-weight: 600; }
</style>
