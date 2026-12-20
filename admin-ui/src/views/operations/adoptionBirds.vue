<template>
  <div class="app-container adoption-birds-page">
    <el-card shadow="never">
      <div class="page-head">
        <div>
          <div class="title">领养码管理（实体小鸟）</div>
          <div class="sub">按发码任务批量生成领养码、一键导出工厂烧录 Excel（含域名 NFC 链接）、按批次或单码控制启用/停用，并查询归属与领养历史。</div>
        </div>
        <div class="head-actions">
          <el-button v-if="canManage" type="primary" @click="openCreateTask">新建发码任务</el-button>
        </div>
      </div>

      <el-tabs v-model="activeTab" class="main-tabs" @tab-change="onTabChange">
        <el-tab-pane label="发码任务" name="tasks">
          <el-form :inline="true" :model="taskQuery" @submit.prevent="searchTasks">
            <el-form-item label="任务 / 批次">
              <el-input
                v-model="taskQuery.query"
                placeholder="搜索任务名称、批次号或品牌 IP"
                clearable
                style="width: 260px"
                @keyup.enter="searchTasks"
              />
            </el-form-item>
            <el-form-item label="品牌 IP">
              <el-select v-model="taskQuery.characterId" placeholder="全部品牌 IP" clearable filterable style="width: 190px">
                <el-option v-for="b in brandOptions" :key="b.characterId" :label="`${b.name}（${b.cityName}）`" :value="b.characterId" />
              </el-select>
            </el-form-item>
            <el-form-item label="任务状态">
              <el-select v-model="taskQuery.status" placeholder="全部状态" clearable style="width: 140px">
                <el-option label="全部状态" value="" />
                <el-option label="全部有效" value="ACTIVE" />
                <el-option label="部分有效" value="PARTIAL" />
                <el-option label="已停用" value="INACTIVE" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="taskLoading" @click="searchTasks">查询</el-button>
              <el-button @click="resetTasks">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="taskLoading" :data="tasks" border stripe empty-text="暂无发码任务，点击右上角「新建发码任务」开始生成">
            <el-table-column label="任务名称 / 批次号" min-width="230">
              <template #default="{ row }">
                <div class="task-name">{{ row.taskName }}</div>
                <div class="sub-line mono">批次：{{ row.batchNo }}</div>
                <div v-if="row.remark" class="sub-line remark-line">{{ row.remark }}</div>
              </template>
            </el-table-column>
            <el-table-column label="品牌 IP / 城市" min-width="150">
              <template #default="{ row }">
                <div>{{ row.brandName }}（{{ row.cityName }}）</div>
                <div class="sub-line mono">{{ row.codeCity }}-{{ row.ipCode }}</div>
              </template>
            </el-table-column>
            <el-table-column label="数量统计" min-width="210">
              <template #default="{ row }">
                <div class="stat-row">
                  <span>总数 <b>{{ row.totalCount }}</b></span>
                  <span class="stat-ok">可领 <b>{{ row.availableCount }}</b></span>
                  <span class="stat-warn">已领 <b>{{ row.adoptedCount }}</b></span>
                  <span class="stat-off">停用 <b>{{ row.inactiveCount }}</b></span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="任务状态" width="110" align="center">
              <template #default="{ row }">
                <el-tag :type="taskStatusTag(row.status)" size="small">{{ taskStatusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="导出记录" width="145">
              <template #default="{ row }">
                <div>已导出 {{ row.exportCount }} 次</div>
                <div class="sub-line">{{ row.lastExportedAt ? fmt(row.lastExportedAt) : '尚未导出' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="创建信息" min-width="155">
              <template #default="{ row }">
                <div>{{ row.createdByName || '-' }}</div>
                <div class="sub-line">{{ fmt(row.createdAt) }}</div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="260" fixed="right">
              <template #default="{ row }">
                <el-dropdown v-if="canManage" trigger="click" @command="scope => exportTask(row, scope)">
                  <el-button type="primary" link :loading="exportingTaskId === row.taskId">导出 Excel ▾</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="ALL">导出本任务全部（{{ row.totalCount }}）</el-dropdown-item>
                      <el-dropdown-item command="AVAILABLE" :disabled="row.availableCount === 0">仅导出有效可领（{{ row.availableCount }}）</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
                <el-button type="primary" link @click="viewTaskBirds(row)">查看明细</el-button>
                <el-button
                  v-if="canManage && row.inactiveCount > 0"
                  type="success"
                  link
                  @click="enableTask(row)"
                >一键启用</el-button>
                <el-button
                  v-if="canManage && row.activeCount > 0"
                  type="danger"
                  link
                  @click="openDisableTask(row)"
                >一键停用</el-button>
                <el-button v-if="canManage" link @click="openEditTask(row)">编辑</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="pager">
            <el-pagination
              v-model:current-page="taskQuery.page"
              v-model:page-size="taskQuery.size"
              :total="taskTotal"
              layout="total, prev, pager, next"
              @current-change="loadTasks"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="领养码明细" name="birds">
          <div v-if="activeTaskFilter" class="task-filter-bar">
            <span>当前仅查看发码任务：<b>{{ activeTaskFilter.taskName }}</b>（批次 <span class="mono">{{ activeTaskFilter.batchNo }}</span>）</span>
            <div class="task-filter-actions">
              <el-button v-if="canManage" type="primary" size="small" :loading="exportingTaskId === activeTaskFilter.taskId" @click="exportTask(activeTaskFilter, 'ALL')">导出本任务 Excel</el-button>
              <el-button size="small" @click="clearTaskFilter">查看全部领养码</el-button>
            </div>
          </div>

          <el-form :inline="true" :model="query" @submit.prevent="search">
            <el-form-item label="领养码 / 链接">
              <el-input
                v-model="query.query"
                placeholder="输入完整领养码或粘贴完整领取链接"
                clearable
                style="width: 300px"
                @keyup.enter="search"
              />
            </el-form-item>
            <el-form-item label="品牌 IP">
              <el-select v-model="query.characterId" placeholder="全部品牌 IP" clearable filterable style="width: 175px">
                <el-option v-for="b in brandOptions" :key="b.characterId" :label="`${b.name}（${b.cityName}）`" :value="b.characterId" />
              </el-select>
            </el-form-item>
            <el-form-item label="批次号">
              <el-input
                v-model="query.batchNo"
                placeholder="输入批次号"
                clearable
                style="width: 165px"
                @keyup.enter="search"
              />
            </el-form-item>
            <el-form-item label="用户编号">
              <el-input
                v-model="query.userId"
                placeholder="输入完整用户编号"
                clearable
                style="width: 210px"
                @keyup.enter="search"
              />
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 140px">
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

          <el-table v-loading="loading" :data="items" border stripe empty-text="未找到匹配的编码" style="margin-top: 8px">
            <el-table-column label="领养码" min-width="205">
              <template #default="{ row }">
                <span class="mono">{{ row.entity.birdCode || row.entity.birdId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="品牌 IP / 款式" min-width="145">
              <template #default="{ row }">{{ row.entity.brandName }}（{{ row.entity.cityName }}）</template>
            </el-table-column>
            <el-table-column label="所属任务 / 批次" min-width="165">
              <template #default="{ row }">
                <div v-if="row.entity.taskName">{{ row.entity.taskName }}</div>
                <div v-if="row.entity.batchNo" class="sub-line mono">{{ row.entity.batchNo }}</div>
                <span v-else class="muted">-</span>
              </template>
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
            <el-table-column label="当前主人" min-width="200">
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
            <el-table-column label="历史次数" width="85" align="center">
              <template #default="{ row }">{{ row.ownership.historyCount }}</template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right">
              <template #default="{ row }">
                <el-button type="primary" link @click="openDetail(row.entity.birdCode || row.entity.birdId)">查看详情</el-button>
                <el-button
                  v-if="canManage"
                  :type="row.entity.active ? 'danger' : 'success'"
                  link
                  @click="toggleSingleBird(row)"
                >{{ row.entity.active ? '停用' : '启用' }}</el-button>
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
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新建发码任务弹窗 -->
    <el-dialog v-model="createDialogVisible" title="新建领养码发码任务" width="580px" :close-on-click-modal="false" destroy-on-close>
      <el-form label-position="top" @submit.prevent="submitCreateTask">
        <el-form-item label="任务名称" required>
          <el-input v-model="createForm.taskName" maxlength="80" show-word-limit placeholder="例如：桂花鸟-杭州A工厂首批3000只 / 桂花鸟内部测试10只" />
        </el-form-item>
        <el-form-item label="选择品牌 IP（仅显示已发布 IP）" required>
          <el-select v-model="createForm.characterId" filterable placeholder="请选择品牌 IP" style="width: 100%" @change="onSelectBrand">
            <el-option
              v-for="b in brandOptions"
              :key="b.characterId"
              :label="`${b.name}（${b.cityName} · ${b.cityCode}）${b.adoptionEnabled ? '' : ' [新领养已关闭]'}`"
              :value="b.characterId"
            />
          </el-select>
          <div v-if="selectedBrand && !selectedBrand.adoptionEnabled" class="warn-hint">
            提示：该 IP 已发布资料但未开放新领养。可先生成和导出领养码，开放新领养后用户才能领养。
          </div>
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="IP 短码（用于编码前缀）" required>
              <el-input v-model="createForm.ipCode" maxlength="8" placeholder="2~8位大写字母/数字，如 GH" @input="createForm.ipCode = createForm.ipCode.toUpperCase()" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="批次号（留空自动生成）">
              <el-input v-model="createForm.batchNo" maxlength="48" placeholder="如 GH-20261217-01" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="生成数量（1 ~ 10000）" required>
          <div class="count-row">
            <el-input-number v-model="createForm.count" :min="1" :max="10000" :step="10" style="width: 180px" />
            <div class="quick-counts">
              <el-button size="small" @click="createForm.count = 10">10</el-button>
              <el-button size="small" @click="createForm.count = 100">100</el-button>
              <el-button size="small" @click="createForm.count = 1000">1000</el-button>
              <el-button size="small" @click="createForm.count = 3000">3000</el-button>
            </div>
          </div>
        </el-form-item>
        <el-form-item label="初始启用状态（工厂出货安全开关）">
          <el-radio-group v-model="createForm.initialActive">
            <el-radio :value="true">立即有效可用（生成后即可扫码领养）</el-radio>
            <el-radio :value="false">先停用（导出给工厂烧录，出货验货后再一键启用）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注（选填）">
          <el-input v-model="createForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="可填写工厂名称、订单号、对接人或用途" />
        </el-form-item>
        <div v-if="previewNfcUrl" class="preview-box">
          <div class="preview-title">领养码与 NFC 链接格式预览</div>
          <div class="mono">{{ previewNfcUrl }}</div>
        </div>
      </el-form>
      <template #footer>
        <el-button :disabled="creating" @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreateTask">确认生成 {{ createForm.count }} 个领养码</el-button>
      </template>
    </el-dialog>

    <!-- 生成成功弹窗 -->
    <el-dialog v-model="createdResultVisible" title="发码任务创建成功" width="500px">
      <template v-if="createdTask">
        <el-result icon="success" :title="`已生成 ${createdTask.totalCount} 个领养码`" :sub-title="`${createdTask.taskName}（批次：${createdTask.batchNo}）`">
          <template #extra>
            <el-button type="primary" :loading="exportingTaskId === createdTask.taskId" @click="exportTask(createdTask, 'ALL')">立即导出本任务 Excel</el-button>
            <el-button @click="createdResultVisible = false; viewTaskBirds(createdTask)">查看本任务明细</el-button>
          </template>
        </el-result>
      </template>
    </el-dialog>

    <!-- 停用任务二次确认弹窗 -->
    <el-dialog v-model="disableDialogVisible" title="停用发码任务" width="500px" destroy-on-close>
      <template v-if="disableTarget">
        <p style="margin: 0 0 12px">
          确定要停用任务 <b>{{ disableTarget.taskName }}</b>（批次 <span class="mono">{{ disableTarget.batchNo }}</span>）下的领养码吗？
        </p>
        <el-alert
          v-if="disableTarget.adoptedCount > 0"
          type="warning"
          :closable="false"
          show-icon
          :title="`该任务下有 ${disableTarget.adoptedCount} 只小鸟已被用户领养，默认仅停用其余尚未领养的码，不影响已购买用户的正常互动。`"
        />
        <el-alert
          v-else
          type="info"
          :closable="false"
          show-icon
          :title="`将停用该任务下当前有效的 ${disableTarget.activeCount} 个领养码，停用后不可扫码领养，随时可再次一键启用。`"
        />
        <div v-if="disableTarget.adoptedCount > 0" style="margin-top: 14px">
          <el-checkbox v-model="disableIncludeAdopted">
            强制连同已领养的 {{ disableTarget.adoptedCount }} 只一并停用（仅用于测试作废或异常召回，停用后已领养用户将无法互动）
          </el-checkbox>
        </div>
      </template>
      <template #footer>
        <el-button :disabled="statusBusy" @click="disableDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="statusBusy" @click="confirmDisableTask">确认停用</el-button>
      </template>
    </el-dialog>

    <!-- 编辑任务名称/备注弹窗 -->
    <el-dialog v-model="editTaskVisible" title="编辑发码任务信息" width="480px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="任务名称" required>
          <el-input v-model="editTaskForm.taskName" maxlength="80" show-word-limit />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editTaskForm.remark" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="editTaskBusy" @click="editTaskVisible = false">取消</el-button>
        <el-button type="primary" :loading="editTaskBusy" @click="submitEditTask">保存</el-button>
      </template>
    </el-dialog>

    <!-- 实体小鸟详情抽屉 -->
    <el-drawer v-model="drawerVisible" title="实体小鸟详情与领养历史" size="680px" destroy-on-close>
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div v-if="canManage" class="detail-ops">
            <el-button
              :type="detail.entity.active ? 'danger' : 'success'"
              size="small"
              :loading="singleBusy"
              @click="toggleSingleBird(detail)"
            >{{ detail.entity.active ? '停用这只领养码' : '重新启用这只领养码' }}</el-button>
            <el-button v-if="detail.entity.nfcUrl" size="small" @click="copyText(detail.entity.nfcUrl, 'NFC 领取链接')">复制 NFC 链接</el-button>
          </div>

          <el-descriptions :column="2" border size="small" title="实体资料">
            <el-descriptions-item label="领养码" :span="2">
              <span class="mono">{{ detail.entity.birdCode || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="NFC 领取链接" :span="2">
              <span class="mono break-all">{{ detail.entity.nfcUrl || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="实体编号" :span="2">
              <span class="mono">{{ detail.entity.birdId }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="品牌 IP">{{ detail.entity.brandName }}</el-descriptions-item>
            <el-descriptions-item label="城市">{{ detail.entity.cityName }}</el-descriptions-item>
            <el-descriptions-item label="所属任务">{{ detail.entity.taskName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="批次">{{ detail.entity.batchNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="款式">{{ detail.entity.skinName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="实体启用状态">
              <el-tag :type="detail.entity.active ? 'success' : 'danger'" size="small">
                {{ detail.entity.active ? '已启用' : '已停用' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="历史是否领养过" :span="2">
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
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import useUserStore from '@/store/modules/user'
import {
  listAdoptionBrandOptions,
  listAdoptionBirds,
  getAdoptionBirdDetail,
  setAdoptionBirdStatus,
  listAdoptionTasks,
  createAdoptionTask,
  updateAdoptionTask,
  setAdoptionTaskStatus,
  downloadAdoptionTaskExcel
} from '@/api/adoptions'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const canManage = computed(() => {
  const perms = userStore.permissions || []
  return perms.includes('*:*:*') || perms.includes('adoption:manage')
})

const activeTab = ref('tasks')
const brandOptions = ref([])
const nfcPublicBaseUrl = ref('https://bird.xinchengip.com')

// Tasks state
const taskLoading = ref(false)
const tasks = ref([])
const taskTotal = ref(0)
const taskQuery = reactive({ query: '', characterId: '', status: '', page: 1, size: 20 })
const exportingTaskId = ref('')
const activeTaskFilter = ref(null)

// Create task state
const createDialogVisible = ref(false)
const creating = ref(false)
const createForm = reactive({
  taskName: '',
  characterId: '',
  ipCode: '',
  batchNo: '',
  count: 10,
  initialActive: true,
  remark: ''
})
const createdResultVisible = ref(false)
const createdTask = ref(null)

// Disable task state
const disableDialogVisible = ref(false)
const disableTarget = ref(null)
const disableIncludeAdopted = ref(false)
const statusBusy = ref(false)

// Edit task state
const editTaskVisible = ref(false)
const editTaskBusy = ref(false)
const editTaskForm = reactive({ taskId: '', taskName: '', remark: '' })

// Birds state
const loading = ref(false)
const items = ref([])
const total = ref(0)
const extractedCode = ref('')
const query = reactive({ query: '', userId: '', status: '', taskId: '', characterId: '', batchNo: '', page: 1, size: 20 })

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)
const singleBusy = ref(false)

const selectedBrand = computed(() => brandOptions.value.find(b => b.characterId === createForm.characterId) || null)
const previewNfcUrl = computed(() => {
  if (!selectedBrand.value || !createForm.ipCode.trim()) return ''
  return `${nfcPublicBaseUrl.value}/register.html?birdCode=${selectedBrand.value.cityCode}-${createForm.ipCode.trim().toUpperCase()}-<雪花序列号>`
})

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

function taskStatusTag(status) {
  if (status === 'ACTIVE') return 'success'
  if (status === 'PARTIAL') return 'warning'
  return 'danger'
}

function taskStatusText(status) {
  if (status === 'ACTIVE') return '全部有效'
  if (status === 'PARTIAL') return '部分有效'
  return '已停用'
}

async function copyText(text, label = '内容') {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`已复制${label}`)
  } catch {
    ElMessage.info(text)
  }
}

async function loadBrandOptions() {
  try {
    const res = await listAdoptionBrandOptions()
    brandOptions.value = res.items || []
    if (res.nfcPublicBaseUrl) nfcPublicBaseUrl.value = res.nfcPublicBaseUrl
  } catch (e) {
    ElMessage.error(e.message || '加载品牌 IP 选项失败')
  }
}

async function loadTasks() {
  taskLoading.value = true
  try {
    const res = await listAdoptionTasks(taskQuery)
    tasks.value = res.items || []
    taskTotal.value = res.total || 0
  } catch (e) {
    ElMessage.error(e.message || '查询发码任务失败')
  } finally {
    taskLoading.value = false
  }
}

function searchTasks() {
  taskQuery.page = 1
  loadTasks()
}

function resetTasks() {
  taskQuery.query = ''
  taskQuery.characterId = ''
  taskQuery.status = ''
  taskQuery.page = 1
  loadTasks()
}

function openCreateTask() {
  createForm.taskName = ''
  createForm.characterId = brandOptions.value.some(b=>b.characterId===taskQuery.characterId) ? taskQuery.characterId : ''
  createForm.ipCode = ''
  createForm.batchNo = ''
  createForm.count = 10
  createForm.initialActive = true
  createForm.remark = ''
  if (createForm.characterId) onSelectBrand(createForm.characterId)
  createDialogVisible.value = true
}

function onSelectBrand(characterId) {
  const b = brandOptions.value.find(x => x.characterId === characterId)
  if (!b) return
  createForm.ipCode = b.suggestedIpCode || ''
  if (!createForm.taskName.trim()) {
    const today = new Date().toISOString().slice(0, 10).replace(/-/g, '')
    createForm.taskName = `${b.name}-${today}`
  }
}

async function submitCreateTask() {
  if (!createForm.taskName.trim()) return ElMessage.warning('请填写任务名称')
  if (!createForm.characterId) return ElMessage.warning('请选择品牌 IP')
  if (!createForm.ipCode.trim()) return ElMessage.warning('请填写 IP 短码（如 GH）')
  creating.value = true
  try {
    const task = await createAdoptionTask({
      taskName: createForm.taskName.trim(),
      characterId: createForm.characterId,
      ipCode: createForm.ipCode.trim().toUpperCase(),
      batchNo: createForm.batchNo.trim(),
      count: Number(createForm.count),
      initialActive: createForm.initialActive,
      remark: createForm.remark.trim()
    })
    createDialogVisible.value = false
    createdTask.value = task
    createdResultVisible.value = true
    activeTab.value = 'tasks'
    await loadTasks()
    await load()
  } catch (e) {
    ElMessage.error(e.message || '创建发码任务失败')
  } finally {
    creating.value = false
  }
}

async function exportTask(task, scope = 'ALL') {
  exportingTaskId.value = task.taskId
  try {
    const filename = await downloadAdoptionTaskExcel(
      task.taskId,
      scope,
      `adoption_codes_${task.batchNo || task.taskId}.xlsx`
    )
    ElMessage.success(`已导出 ${filename}`)
    loadTasks()
  } catch (e) {
    ElMessage.error(e.message || '导出 Excel 失败')
  } finally {
    exportingTaskId.value = ''
  }
}

async function enableTask(task) {
  try {
    await ElMessageBox.confirm(
      `确定一键启用任务「${task.taskName}」下全部已停用的 ${task.inactiveCount} 个领养码吗？启用后即可正常扫码领养。`,
      '启用发码任务',
      { type: 'info', confirmButtonText: '确认启用', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  statusBusy.value = true
  try {
    const res = await setAdoptionTaskStatus(task.taskId, true, false)
    ElMessage.success(`已启用 ${res.affectedCount} 个领养码`)
    await loadTasks()
    if (activeTab.value === 'birds') await load()
  } catch (e) {
    ElMessage.error(e.message || '启用任务失败')
  } finally {
    statusBusy.value = false
  }
}

function openDisableTask(task) {
  disableTarget.value = task
  disableIncludeAdopted.value = false
  disableDialogVisible.value = true
}

async function confirmDisableTask() {
  if (!disableTarget.value) return
  statusBusy.value = true
  try {
    const res = await setAdoptionTaskStatus(disableTarget.value.taskId, false, disableIncludeAdopted.value)
    disableDialogVisible.value = false
    if (res.skippedAdoptedCount > 0 && !disableIncludeAdopted.value) {
      ElMessage.success(`已停用 ${res.affectedCount} 个未领养码，已自动保留 ${res.skippedAdoptedCount} 只已领养小鸟不受影响`)
    } else {
      ElMessage.success(`已停用 ${res.affectedCount} 个领养码`)
    }
    await loadTasks()
    if (activeTab.value === 'birds') await load()
  } catch (e) {
    ElMessage.error(e.message || '停用任务失败')
  } finally {
    statusBusy.value = false
  }
}

function openEditTask(task) {
  editTaskForm.taskId = task.taskId
  editTaskForm.taskName = task.taskName
  editTaskForm.remark = task.remark || ''
  editTaskVisible.value = true
}

async function submitEditTask() {
  if (!editTaskForm.taskName.trim()) return ElMessage.warning('请填写任务名称')
  editTaskBusy.value = true
  try {
    await updateAdoptionTask(editTaskForm.taskId, {
      taskName: editTaskForm.taskName.trim(),
      remark: editTaskForm.remark.trim()
    })
    editTaskVisible.value = false
    ElMessage.success('任务信息已更新')
    loadTasks()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    editTaskBusy.value = false
  }
}

function viewTaskBirds(task) {
  activeTaskFilter.value = task
  query.taskId = task.taskId
  query.query = ''
  query.userId = ''
  query.status = ''
  query.characterId = ''
  query.batchNo = ''
  query.page = 1
  activeTab.value = 'birds'
  load()
}

function clearTaskFilter() {
  activeTaskFilter.value = null
  query.taskId = ''
  query.page = 1
  load()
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
  query.taskId = ''
  query.characterId = ''
  query.batchNo = ''
  query.page = 1
  activeTaskFilter.value = null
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

async function toggleSingleBird(rowOrDetail) {
  const entity = rowOrDetail.entity
  const codeOrId = entity.birdCode || entity.birdId
  const nextActive = !entity.active
  const hasOwner = !!rowOrDetail.ownership?.currentOwner
  const msg = nextActive
    ? `确定重新启用领养码「${codeOrId}」吗？`
    : hasOwner
      ? `注意：领养码「${codeOrId}」当前已有主人，停用后该用户将无法继续互动。确定仍要停用吗？`
      : `确定停用领养码「${codeOrId}」吗？停用后将无法被扫码领养。`
  try {
    await ElMessageBox.confirm(msg, nextActive ? '启用领养码' : '停用领养码', {
      type: nextActive ? 'info' : 'warning',
      confirmButtonText: nextActive ? '确认启用' : '确认停用',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  singleBusy.value = true
  try {
    const updated = await setAdoptionBirdStatus(codeOrId, nextActive)
    if (detail.value && detail.value.entity.birdId === updated.entity.birdId) {
      detail.value = updated
    }
    ElMessage.success(nextActive ? '已启用该领养码' : '已停用该领养码')
    await load()
    await loadTasks()
  } catch (e) {
    ElMessage.error(e.message || '更新状态失败')
  } finally {
    singleBusy.value = false
  }
}

function goUser(userId) {
  drawerVisible.value = false
  router.push({ path: '/adoptions/users', query: { userId } })
}

function onTabChange(tab) {
  if (tab === 'tasks') loadTasks()
  else load()
}

function syncRoute() {
  const role = typeof route.query.characterId === 'string' ? route.query.characterId : ''
  taskQuery.characterId = query.characterId = role
  taskQuery.page = query.page = 1
  query.taskId = query.query = ''
  if (role) {
    activeTab.value = route.query.view === 'birds' ? 'birds' : 'tasks'
    if (route.query.view === 'create' && canManage.value) {
      if (brandOptions.value.some(b=>b.characterId===role)) openCreateTask()
      else ElMessage.warning('无法预选此 IP，请核对资料是否已发布。')
    }
  }
  const code = typeof route.query.birdCode === 'string' ? route.query.birdCode.trim() : ''
  if (code) {
    activeTab.value = 'birds'
    query.query = code
    load()
    openDetail(code)
  } else {
    loadTasks()
    load()
  }
}

onMounted(async () => {
  await loadBrandOptions()
  syncRoute()
})
watch(() => [route.query.birdCode, route.query.characterId, route.query.view], () => {
  if (route.name === 'AdoptionBirds') syncRoute()
})
</script>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 12px; }
.title { font-size: 16px; font-weight: 600; }
.sub { font-size: 12px; color: #666; margin-top: 4px; }
.head-actions { display: flex; gap: 8px; flex-shrink: 0; }
.main-tabs { margin-top: 4px; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.break-all { word-break: break-all; }
.extract-tip { margin-top: 8px; font-size: 12px; color: #409eff; }
.reason-text { font-size: 12px; color: #666; }
.sub-line { font-size: 12px; color: #888; margin-top: 2px; }
.remark-line { color: #666; white-space: pre-wrap; }
.task-name { font-weight: 600; color: #303133; }
.stat-row { display: flex; flex-wrap: wrap; gap: 10px; font-size: 12px; }
.stat-ok b { color: #67c23a; }
.stat-warn b { color: #e6a23c; }
.stat-off b { color: #f56c6c; }
.task-filter-bar { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 10px 14px; margin-bottom: 14px; background: #ecf5ff; border: 1px solid #d9ecff; border-radius: 6px; font-size: 13px; color: #303133; }
.task-filter-actions { display: flex; gap: 8px; flex-shrink: 0; }
.count-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.quick-counts { display: flex; gap: 6px; }
.warn-hint { margin-top: 6px; font-size: 12px; color: #e6a23c; line-height: 1.5; }
.preview-box { padding: 10px 12px; background: #f5f7fa; border-radius: 6px; font-size: 12px; color: #606266; word-break: break-all; }
.preview-title { font-weight: 600; margin-bottom: 4px; color: #303133; }
.detail-ops { display: flex; gap: 8px; margin-bottom: 14px; }
.muted { color: #bbb; }
.pager { margin-top: 16px; display: flex; justify-content: flex-end; }
.section-title { margin: 18px 0 10px; font-size: 14px; font-weight: 600; }
</style>
