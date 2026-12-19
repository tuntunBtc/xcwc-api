<template>
  <div class="app-container adoption-users-page">
    <el-card shadow="never" class="search-card">
      <template #header>
        <div class="card-head">
          <div>
            <div class="title">用户管理</div>
            <div class="sub">按小程序主体与运行版本区分用户列表，可查看当前领养与历史记录（不含完整 OpenID、手机号及私人日记）。</div>
          </div>
        </div>
      </template>
      <div class="status-tabs">
        <el-radio-group v-model="query.hasBird" @change="search">
          <el-radio-button value="">全部用户</el-radio-button>
          <el-radio-button value="true">当前有鸟</el-radio-button>
          <el-radio-button value="false">当前无鸟</el-radio-button>
        </el-radio-group>
      </div>
      <el-form :inline="true" :model="query" class="filters-form" @submit.prevent="search">
        <el-form-item label="用户编号">
          <el-input v-model="query.userId" placeholder="输入完整用户编号精确查询" clearable style="width: 260px" @clear="search" @keyup.enter="search" />
        </el-form-item>
        <el-form-item label="小程序主体">
          <el-select v-model="query.source" placeholder="全部主体" clearable style="width: 145px" @change="search">
            <el-option label="主体小程序" value="OFFICIAL" />
            <el-option label="独立测试号" value="TEST" />
            <el-option label="账号密码" value="PASSWORD" />
          </el-select>
        </el-form-item>
        <el-form-item label="小程序版本">
          <el-select v-model="query.envVersion" placeholder="全部版本" clearable style="width: 135px" @change="search">
            <el-option label="开发版" value="develop" />
            <el-option label="体验版" value="trial" />
            <el-option label="正式版" value="release" />
            <el-option label="未记录" value="unknown" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" style="margin-top: 16px">
      <el-table v-loading="loading" :data="items" border stripe>
        <el-table-column prop="userId" label="用户编号" min-width="280">
          <template #default="{ row }">
            <div class="uid-cell">
              <el-button type="primary" link class="mono" @click="openDetail(row.userId)">{{ row.userId }}</el-button>
              <el-button link size="small" @click="copyId(row.userId)">复制</el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="小程序主体" width="125">
          <template #default="{ row }">
            <el-tag :type="row.wechatSource === 'OFFICIAL' ? 'success' : row.wechatSource === 'TEST' ? 'warning' : 'info'" size="small" effect="plain">
              {{ row.wechatSourceLabel }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="小程序版本" width="115">
          <template #default="{ row }">
            <el-tag :type="envTagType(row.envVersion)" size="small">
              {{ row.envVersionLabel || '未记录' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="activeBirdCount" label="当前领养" width="95" align="center" />
        <el-table-column prop="historyCount" label="历史总次数" width="105" align="center" />
        <el-table-column label="注册时间" width="175">
          <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="最近一次领养" width="175">
          <template #default="{ row }">{{ fmt(row.lastAdoptedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="openDetail(row.userId)">查看详情</el-button>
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

    <el-drawer v-model="drawerVisible" title="用户领养详情" size="680px" destroy-on-close>
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="用户编号" :span="2">
              <div class="uid-cell">
                <span class="mono">{{ detail.user.userId }}</span>
                <el-button link type="primary" size="small" @click="copyId(detail.user.userId)">复制</el-button>
              </div>
            </el-descriptions-item>
            <el-descriptions-item label="小程序主体">{{ detail.user.wechatSourceLabel }}</el-descriptions-item>
            <el-descriptions-item label="小程序版本">
              <el-tag :type="envTagType(detail.user.envVersion)" size="small">
                {{ detail.user.envVersionLabel || '未记录' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="注册时间">{{ fmt(detail.user.createdAt) }}</el-descriptions-item>
            <el-descriptions-item label="当前领养">{{ detail.user.activeBirdCount }} 只</el-descriptions-item>
            <el-descriptions-item label="历史总次数">{{ detail.user.historyCount }} 次</el-descriptions-item>
          </el-descriptions>

          <h4 class="section-title">当前领养的小鸟（{{ detail.currentBirds.length }}）</h4>
          <el-table :data="detail.currentBirds" border size="small" empty-text="当前未领养小鸟">
            <el-table-column prop="nickname" label="小鸟昵称" width="110" />
            <el-table-column prop="brandName" label="品牌 IP" width="110" />
            <el-table-column prop="cityName" label="城市" width="80" />
            <el-table-column prop="birdCode" label="领养码" min-width="170">
              <template #default="{ row }">
                <el-button type="primary" link class="mono" @click="goBird(row.birdCode || row.birdId)">
                  {{ row.birdCode || row.birdId }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="领养时间" width="165">
              <template #default="{ row }">{{ fmt(row.adoptedAt) }}</template>
            </el-table-column>
          </el-table>

          <h4 class="section-title">领养历史（{{ detail.history.length }}）</h4>
          <el-table :data="detail.history" border size="small" empty-text="暂无领养历史">
            <el-table-column prop="birdCode" label="领养码" min-width="160">
              <template #default="{ row }">
                <el-button type="primary" link class="mono" @click="goBird(row.birdCode || row.birdId)">
                  {{ row.birdCode || row.birdId }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column prop="nickname" label="当时昵称" width="100" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
                  {{ row.status === 'ACTIVE' ? '当前领养' : '已放弃' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="领养时间" width="165">
              <template #default="{ row }">{{ fmt(row.adoptedAt) }}</template>
            </el-table-column>
            <el-table-column label="结束时间" width="165">
              <template #default="{ row }">{{ fmt(row.releasedAt) }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="AdoptionUsers">
import { ref, reactive, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listAdoptionUsers, getAdoptionUserDetail } from '@/api/adoptions'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const items = ref([])
const total = ref(0)
const query = reactive({ userId: '', source: '', envVersion: '', hasBird: '', page: 1, size: 20 })

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)

function envTagType(env) {
  if (env === 'release') return 'success'
  if (env === 'trial') return 'primary'
  if (env === 'develop') return 'warning'
  return 'info'
}

function pad(n) {
  return String(n).padStart(2, '0')
}

function fmt(val) {
  if (!val) return '-'
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return String(val)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

async function copyId(val) {
  try {
    await navigator.clipboard.writeText(val)
    ElMessage.success('已复制用户编号')
  } catch {
    ElMessage.warning('复制失败，请手动复制')
  }
}

async function load() {
  loading.value = true
  try {
    const res = await listAdoptionUsers({ ...query, userId: (query.userId || '').trim() })
    items.value = res.items || []
    total.value = res.total || 0
  } catch (e) {
    ElMessage.error(e.message || '加载用户列表失败')
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  query.userId = ''
  query.source = ''
  query.envVersion = ''
  query.hasBird = ''
  query.page = 1
  load()
}

async function openDetail(userId) {
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getAdoptionUserDetail(userId)
  } catch (e) {
    ElMessage.error(e.message || '加载用户详情失败')
  } finally {
    detailLoading.value = false
  }
}

function goBird(code) {
  drawerVisible.value = false
  router.push({ path: '/adoptions/birds', query: { birdCode: code } })
}

function syncRoute() {
  const uid = typeof route.query.userId === 'string' ? route.query.userId.trim() : ''
  if (uid) {
    query.userId = uid
    load()
    openDetail(uid)
  } else {
    load()
  }
}

onMounted(syncRoute)
watch(() => route.query.userId, (val) => {
  if (val) syncRoute()
})
</script>

<style scoped>
.title { font-size: 16px; font-weight: 600; }
.sub { font-size: 12px; color: #666; margin-top: 4px; }
.status-tabs { margin-bottom: 12px; }
.filters-form :deep(.el-form-item) { margin-bottom: 8px; }
.uid-cell { display: inline-flex; align-items: center; gap: 6px; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.pager { margin-top: 16px; display: flex; justify-content: flex-end; }
.section-title { margin: 18px 0 10px; font-size: 14px; font-weight: 600; }
</style>
