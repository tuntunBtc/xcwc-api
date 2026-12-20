<template>
<section class="nest-admin">
  <NestConfigNav :bird-name="bird?.name" :asset-id="bird?.mainAssetId" :subtitle="birdSubtitle"/>
  <el-alert v-if="bird?.status==='new'" type="warning" :closable="false" title="资料尚未发布。发布互动后，小程序仍需等资料发布才能读取。">
    <RouterLink :to="{name:'BrandOverview',params:route.params,query:route.query}">去核对资料</RouterLink>
  </el-alert>
  <header class="section-head">
    <div>
      <h2>互动动作</h2>
      <p>草稿 {{ version }} 版 · 已发布 {{ published || '无' }} · 已启用 {{ enabledCount }} 个，已配齐 {{ completeCount }} / {{ actions.length }} 个</p>
    </div>
  </header>
  <el-alert v-if="error" :title="error" type="error" show-icon :closable="false"/>
  <div v-if="!loaded"><el-button :loading="loading" @click="load">重新读取</el-button></div>
  <template v-else>
    <div v-if="recovery" class="bar recovery-bar">
      <span>此账号在本浏览器有未同步的修改，请先处理后再编辑：</span>
      <el-button @click="restoreBackup" :disabled="!editable">恢复未同步内容</el-button>
      <el-button type="warning" plain @click="discardBackup">放弃备份</el-button>
    </div>

    <div class="bar">
      <span role="status" class="status-text">{{ status }}</span>
      <el-checkbox v-model="onlyIncomplete" border size="small">仅看未完成</el-checkbox>
      <el-button v-if="dirty && error" :disabled="busy" @click="retrySave">重试保存</el-button>
      <el-button v-if="conflict" :disabled="busy" @click="readLatest">读取最新草稿</el-button>
      <el-button :disabled="!comparableActions.length" @click="compareOpen=true">首尾帧对比</el-button>
      <el-button v-if="canBrand('publish')" type="primary" :disabled="busy || dirty || conflict || !!recovery || !version || version===published || publishBlockers.length>0" @click="publish">发布互动</el-button>
    </div>

    <el-alert v-if="publishBlockers.length" type="warning" show-icon :closable="false" class="blocker-alert" title="发布前请先处理以下项目：">
      <ul class="blocker-list">
        <li v-for="msg in publishBlockers" :key="msg">{{ msg }}</li>
      </ul>
    </el-alert>

    <div class="editor">
      <fieldset class="editing-fields" :disabled="!!recovery || conflict || !loaded">
        <section v-for="g in groups" :key="g.id" class="group">
          <div class="group-title">
            <h3>{{ g.name }}</h3>
            <el-button v-if="g.id!=='daily' && editable" size="small" :disabled="busy" @click="newAction(g.id)">新增{{ g.short }}动作</el-button>
          </div>
          <p v-if="!filteredGroupActions(g.id).length" class="group-empty">
            {{ onlyIncomplete ? '本分组全部动作已配齐素材' : '暂无动作' }}
          </p>
          <article v-for="a in filteredGroupActions(g.id)" :key="a.actionCode" :class="{'is-primary-action': a.actionCode==='awake_idle'}">
            <div class="row">
              <div>
                <div class="action-title-line">
                  <strong>{{ a.name }}</strong>
                  <span v-if="a.actionCode==='awake_idle'" class="awake-badge">小窝默认画面（取此首帧）</span>
                  <span v-else-if="sleepCodes.includes(a.actionCode)" class="sleep-badge">睡眠联动</span>
                </div>
                <div class="readiness-line">
                  <span class="ready-pill" :class="a.videoId?'is-ok':'is-miss'">视频{{ a.videoId?' ✓':' ✗' }}</span>
                  <span class="ready-pill" :class="a.firstFrameId?'is-ok':'is-miss'">首帧{{ a.firstFrameId?' ✓':' ✗' }}</span>
                  <span class="ready-pill" :class="a.lastFrameId?'is-ok':'is-miss'">尾帧{{ a.lastFrameId?' ✓':' ✗' }}</span>
                  <small class="code-inline">编码 <code>{{ a.actionCode }}</code></small>
                </div>
              </div>
              <el-switch v-model="a.enabled" active-text="启用" :disabled="!editable || busy" @change="val=>onToggleEnabled(a,val)"/>
            </div>
            <div class="toolbar">
              <el-button v-if="editable" size="small" :type="a.videoId?'default':'primary'" :plain="!a.videoId" :disabled="busy || !uploadable" @click="pick(a,'video')">{{ a.videoId?'更换视频':'上传视频（自动提取首尾帧）' }}</el-button>
              <el-button v-if="editable" size="small" :disabled="busy || !library.length" @click="openLibrary(a)">从已用素材选择</el-button>
              <el-button size="small" :disabled="!a.videoUrl" @click="watchClip(a)">单条试看</el-button>
              <el-checkbox v-model="a.sound" :disabled="!editable || busy" @change="changed">原声</el-checkbox>
              <template v-if="editable && !builtinCodes.includes(a.actionCode)">
                <el-button link size="small" :disabled="busy" @click="rename(a)">改名</el-button>
                <el-button link size="small" type="danger" :disabled="busy" @click="remove(a)">删除动作</el-button>
              </template>
              <el-button v-if="editable && a.videoId" link size="small" type="danger" :disabled="busy" @click="clearVideo(a)">移除视频</el-button>
            </div>
            <details>
              <summary>素材详情</summary>
              <small>{{ a.videoId ? '视频素材 ID　'+a.videoId : '视频待配置' }}</small>
              <small v-if="a.videoCode">内容编码　{{ a.videoCode }}</small>
            </details>
            <div class="frames">
              <div v-for="e in edges" :key="e.key">
                <FrameThumbnail v-if="a[e.key+'Url']" :key="a[e.key+'Url']" :url="mediaPath(a[e.key+'Url'])" :label="a.name+e.name" :queue="frameQueue"/>
                <span v-else class="empty">待配置</span>
                <div>
                  <b>{{ e.name }}</b>
                  <div class="frame-links">
                    <button v-if="editable" type="button" :disabled="busy || !uploadable" @click="pick(a,e.key)">{{ a[e.key+'Id']?'替换':'上传' }}</button>
                    <button v-if="editable && a.videoUrl" type="button" :disabled="busy || !uploadable" @click="extract(a,e)">重新提取</button>
                    <button v-if="a[e.key+'Url']" type="button" @click="download(a,e)">下载</button>
                  </div>
                </div>
              </div>
            </div>
          </article>
        </section>
      </fieldset>
      <aside>
        <h3>小窝试玩</h3>
        <div ref="monitor"></div>
      </aside>
    </div>
  </template>

  <input ref="fileInput" hidden type="file" @change="fromFile">
  <el-dialog v-model="libraryOpen" title="选用已有素材">
    <div class="library-list">
      <el-button v-for="item in library" :key="item.videoId" :disabled="busy" @click="useExisting(item)">{{ item.name }}</el-button>
    </div>
  </el-dialog>
  <el-dialog v-model="previewOpen" :title="previewTitle" destroy-on-close @closed="closeClip">
    <video v-if="previewOpen" :src="previewUrl" :muted="previewMuted" controls autoplay playsinline class="single" @canplay="frameQueue.resume()" @error="frameQueue.resume()"/>
  </el-dialog>
  <el-dialog v-model="compareOpen" :title="(bird?.name || '当前小鸟') + ' · 全部动作首尾帧一致性对比'" width="90%" class="compare-dialog" destroy-on-close>
    <p class="compare-tip">以「清醒待机」为基准，核对各动作的角色外观、房间背景、景别大小与双脚站位是否一致。</p>
    <div class="compare-grid">
      <div v-for="a in comparableActions" :key="a.actionCode" class="compare-card" :class="{'is-base': a.actionCode==='awake_idle'}">
        <div class="compare-head"><strong>{{ a.name }}</strong><span class="compare-tag" :class="a.enabled ? 'is-on' : 'is-off'">{{ a.actionCode==='awake_idle' ? '基准 · ' : '' }}{{ a.enabled ? '已启用' : '未启用' }}</span></div>
        <small><code>{{ a.actionCode }}</code></small>
        <div class="compare-pair">
          <figure><img v-if="a.firstFrameUrl" :src="mediaPath(a.firstFrameUrl)" :alt="a.name+'首帧'"/><span v-else class="compare-empty">无首帧</span><figcaption>首帧</figcaption></figure>
          <figure><img v-if="a.lastFrameUrl" :src="mediaPath(a.lastFrameUrl)" :alt="a.name+'尾帧'"/><span v-else class="compare-empty">无尾帧</span><figcaption>尾帧</figcaption></figure>
        </div>
      </div>
    </div>
  </el-dialog>
</section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import { canBrand, brandDetail } from '@/api/brand-ip'
import useUserStore from '@/store/modules/user'
import { createNestPlayer } from './player'
import { frames } from './frames'
import FrameThumbnail from './FrameThumbnail.vue'
import NestConfigNav from './NestConfigNav.vue'
import { createFrameQueue } from './frameQueue'
import './player.css'

const route = useRoute()
const user = useUserStore()
const birdId = String(route.params.id)
const endpoint = '/brand-ips/' + encodeURIComponent(birdId) + '/nest-interactions'
const builtinCodes = ['awake_idle', 'fall_asleep', 'sleep_idle', 'wake_up', 'eat', 'drink', 'angry']
const sleepCodes = ['fall_asleep', 'sleep_idle', 'wake_up']
const names = ['清醒待机', '趴下入睡', '睡眠待机', '触摸唤醒', '吃饭', '喝水', '生气']
const groups = [{ id: 'daily', name: '日常陪伴' }, { id: 'food', name: '饮食照料', short: '饮食' }, { id: 'emotion', name: '情绪表达', short: '情绪' }]
const edges = [{ key: 'firstFrame', edge: 'first', name: '首帧' }, { key: 'lastFrame', edge: 'last', name: '尾帧' }]
const editable = canBrand('edit')
const uploadable = editable && user.permissions.includes('content:edit')
const nestErrors = {
  NEST_VERSION_CONFLICT: '其他管理员已修改这份草稿，请核对最新版本。',
  NEST_ACTIVE_MEDIA_INCOMPLETE: '启用中的动作需要视频、首帧和尾帧，请补齐或停用该动作。',
  NEST_AWAKE_IDLE_REQUIRED: '发布动作前必须启用并配置「清醒待机」动作。',
  NEST_SLEEP_COMBO_INCOMPLETE: '睡眠动作（趴下入睡、睡眠待机、触摸唤醒）须同时启用或同时停用。',
  NEST_ASSET_NOT_READY: '选用的素材尚未在素材库就绪，请重新上传。',
  NEST_ASSET_KIND_INVALID: '视频和图片类型不匹配，请核对素材。',
  NEST_FRAME_DIMENSIONS_INVALID: '首尾帧图片尺寸须与该视频一致。',
  NEST_ACTION_NAME_INVALID: '动作名称应唯一，且为 1 至 20 个字。',
  NEST_DRAFT_EMPTY: '请先配置并保存互动草稿。',
  OSS_UPLOAD_NOT_CONFIGURED: 'OSS 上传服务尚未配置。'
}
const reason = e => nestErrors[e.code] || e.message + (e.code ? '（' + e.code + '）' : '')
const blank = (actionCode, name, group) => ({ actionCode, name, group, enabled: false, sound: true, videoId: null, firstFrameId: null, lastFrameId: null })

// Route content-addressed OSS paths through the same-origin proxy / backend to avoid exposing cookies or CORS failures.
function mediaPath(url) {
  if (!url) return ''
  try {
    const path = new URL(url, location.origin).pathname
    return /^\/(?:test\/)?bird\/v1\/oss\/uploads\/[0-9a-f]{32}\.(?:mp4|png|jpg|jpeg|webp)$/.test(path) ? path : ''
  } catch { return '' }
}

const base = () => builtinCodes.map((code, i) => blank(code, names[i], i < 4 ? 'daily' : i < 6 ? 'food' : 'emotion'))
const arrange = rows => [...base().map(a => rows.find(r => r.actionCode === a.actionCode) || a), ...rows.filter(a => !builtinCodes.includes(a.actionCode) && a.actionCode !== 'head_pat')]

const actions = ref([])
const bird = ref()
const version = ref(0)
const published = ref(0)
const loading = ref(false)
const loaded = ref(false)
const status = ref('')
const error = ref('')
const dirty = ref(false)
const saving = ref(false)
const processing = ref(false)
const publishing = ref(false)
const conflict = ref(false)
const recovery = ref(null)
const onlyIncomplete = ref(false)

const busy = computed(() => processing.value || publishing.value || saving.value)
const fileInput = ref()
const monitor = ref()
const previewOpen = ref(false)
const previewUrl = ref('')
const previewTitle = ref('')
const previewMuted = ref(false)
const libraryOpen = ref(false)
const compareOpen = ref(false)
const frameQueue = createFrameQueue()
let player, timer, inFlight, mediaTarget, revision = 0, gone = false
const backupKey = 'nest-server-draft-v1:' + import.meta.env.VITE_APP_BASE_API + ':' + user.id + ':' + birdId

const birdSubtitle = computed(() => {
  if (!bird.value) return ''
  const parts = [bird.value.city || '城市待完善']
  if (bird.value.code) parts.push('IP 编码：' + bird.value.code)
  return parts.join(' · ')
})
const library = computed(() => Array.from(new Map(actions.value.filter(a => a.videoId).map(a => [a.videoId, a])).values()))
const comparableActions = computed(() => actions.value.filter(a => a.firstFrameUrl || a.lastFrameUrl))
const isComplete = a => !!(a.videoId && a.firstFrameId && a.lastFrameId)
const enabledCount = computed(() => actions.value.filter(a => a.enabled).length)
const completeCount = computed(() => actions.value.filter(isComplete).length)

const publishBlockers = computed(() => {
  const issues = []
  const enabled = actions.value.filter(a => a.enabled)
  if (!enabled.length) return issues
  if (!enabled.some(a => a.actionCode === 'awake_idle')) {
    issues.push('必须启用并配置「清醒待机」动作（用作小窝默认画面）。')
  }
  const incomplete = enabled.filter(a => !isComplete(a))
  if (incomplete.length) {
    issues.push('以下已启用动作缺少视频或首尾帧：' + incomplete.map(a => a.name).join('、') + '。')
  }
  const enabledSleep = sleepCodes.filter(c => enabled.some(a => a.actionCode === c))
  if (enabledSleep.length > 0 && enabledSleep.length < sleepCodes.length) {
    const missing = sleepCodes.filter(c => !enabledSleep.includes(c)).map(c => actions.value.find(a => a.actionCode === c)?.name || c)
    issues.push('睡眠三件套须同时启用或停用，当前未启用：' + missing.join('、') + '。')
  }
  return issues
})

function filteredGroupActions(groupId) {
  return actions.value.filter(item => item.group === groupId && (!onlyIncomplete.value || !isComplete(item)))
}

const persisted = () => actions.value.map(({ actionCode, name, group, enabled, sound, videoId, firstFrameId, lastFrameId }) => ({ actionCode, name, group, enabled, sound, videoId, firstFrameId, lastFrameId }))

function backup() {
  try { sessionStorage.setItem(backupKey, JSON.stringify({ version: version.value, actions: actions.value })) }
  catch { status.value = '浏览器暂时无法备份未同步的修改' }
}

function refreshPlayer() {
  player?.destroy()
  if (!monitor.value || gone) return
  const rows = actions.value
  player = createNestPlayer(monitor.value, {
    birdId,
    title: bird.value.name,
    actionCodes: rows.map(a => a.actionCode),
    resolveClip: (id, code) => id === birdId && mediaPath(rows.find(a => a.actionCode === code && a.enabled)?.videoUrl) || null,
    resolvePoster: (id, code) => id === birdId && mediaPath(rows.find(a => a.actionCode === code && a.enabled)?.firstFrameUrl) || null,
    soundEnabled: rows.map(a => a.sound),
    extraActions: rows.slice(7).map((a, i) => ({ slot: i + 7, label: a.name, group: a.group }))
  })
}

async function load() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const [item, draft] = await Promise.all([brandDetail(birdId), api(endpoint)])
    bird.value = item
    actions.value = arrange(draft.actions)
    version.value = draft.version
    published.value = draft.publishedVersion
    loaded.value = true
    dirty.value = false
    conflict.value = false
    const saved = sessionStorage.getItem(backupKey)
    recovery.value = saved ? JSON.parse(saved) : null
    status.value = '已读取服务端草稿'
    await nextTick()
    refreshPlayer()
  } catch (e) {
    error.value = '读取草稿失败。' + e.message
  } finally {
    loading.value = false
  }
}

function onToggleEnabled(action, val) {
  if (sleepCodes.includes(action.actionCode)) {
    const synced = []
    for (const code of sleepCodes) {
      const target = actions.value.find(item => item.actionCode === code)
      if (target && target.enabled !== val) {
        target.enabled = val
        synced.push(target.name)
      }
    }
    if (synced.length) {
      ElMessage.info((val ? '已同步启用' : '已同步停用') + '睡眠三件套（' + synced.join('、') + '）')
    }
  }
  changed()
}

function changed() {
  revision++
  dirty.value = true
  error.value = ''
  status.value = '正在等待自动保存…'
  backup()
  refreshPlayer()
  clearTimeout(timer)
  timer = setTimeout(() => save().catch(() => {}), 450)
}

function save() {
  if (inFlight) return inFlight
  if (!dirty.value || !editable || conflict.value || recovery.value) return Promise.resolve()
  saving.value = true
  inFlight = (async () => {
    while (dirty.value) {
      const at = revision, snapshot = persisted()
      const result = await api(endpoint, { method: 'PUT', body: { expectedVersion: version.value, actions: snapshot } })
      version.value = result.version
      published.value = result.publishedVersion
      if (at === revision) {
        dirty.value = false
        sessionStorage.removeItem(backupKey)
        status.value = '已自动保存服务端草稿'
      } else backup()
    }
  })().catch(e => {
    error.value = '草稿未同步。' + reason(e)
    conflict.value = /CONFLICT|VERSION/i.test(e.code || '')
    backup()
    throw e
  }).finally(() => {
    inFlight = null
    saving.value = false
  })
  return inFlight
}

function retrySave() { error.value = ''; return save().catch(() => {}) }
async function readLatest() { await load() }
function restoreBackup() {
  if (!recovery.value) return
  if (recovery.value.version !== version.value) {
    error.value = '备份与服务器版本不同。请先核对并下载备份，再以服务器最新草稿继续编辑。'
    downloadBackup()
    return
  }
  actions.value = arrange(recovery.value.actions)
  recovery.value = null
  changed()
}
function downloadBackup() {
  const url = URL.createObjectURL(new Blob([JSON.stringify(recovery.value, null, 2)], { type: 'application/json' }))
  saveLink(url, '互动草稿备份.json')
  setTimeout(() => URL.revokeObjectURL(url), 3000)
}
function discardBackup() { sessionStorage.removeItem(backupKey); recovery.value = null; error.value = '' }
async function confirm(text) {
  try { await ElMessageBox.confirm(text, '请确认', { confirmButtonText: '确认', cancelButtonText: '取消' }); return true }
  catch { return false }
}

function changes(previous, draft) {
  const before = new Map(previous.map(a=>[a.actionCode,a]))
  const after = new Map(draft.filter(a=>a.enabled).map(a=>[a.actionCode,a]))
  const lines = []
  for (const [code, old] of before) {
    if (!after.has(code)) lines.push('停用 · ' + old.name)
  }
  for (const [code, next] of after) {
    const old = before.get(code)
    if (!old) { lines.push('新增 · ' + next.name); continue }
    const edits = []
    if (old.name!==next.name) edits.push('原名「'+old.name+'」')
    if (old.sound!==next.sound) edits.push(next.sound?'开启原声':'关闭原声')
    if (old.videoId!==next.videoId) edits.push('更换视频')
    if (old.firstFrameId!==next.firstFrameId) edits.push('更换首帧')
    if (old.lastFrameId!==next.lastFrameId) edits.push('更换尾帧')
    if (edits.length) lines.push(next.name+' · '+edits.join('、'))
  }
  return lines
}

async function publish() {
  if (!canBrand('publish') || busy.value || dirty.value || conflict.value || recovery.value || publishBlockers.value.length) return
  publishing.value = true
  try {
    const [fresh, detail] = await Promise.all([api(endpoint),brandDetail(birdId)])
    if (fresh.version!==version.value || fresh.publishedVersion!==published.value) {
      conflict.value = true
      throw Error('互动版本已变化，请读取最新草稿。')
    }
    if (!Array.isArray(fresh.publishedActions)) throw Error('未能核对已发布的互动，请刷新并重试。')
    const lines = changes(fresh.publishedActions, fresh.actions)
    const clear = !fresh.actions.some(a=>a.enabled)
    const msg = [
      detail.name+' · 即将发布整套互动第 '+fresh.version+' 版',
      ...(clear ? ['将清空线上全部互动并退回静态图！'] : []),
      ...(detail.status==='new' ? ['资料未发布，小程序暂时无法读取。'] : []),
      ...(lines.length ? lines : ['已启用动作没有变化。'])
    ].join('\n')
    await ElMessageBox.confirm(msg,'核对互动变化',{
      type:clear?'warning':'info', confirmButtonText:clear?'确认清空互动':'发布整套互动',
      cancelButtonText:'返回核对',closeOnClickModal:false,customClass:'nest-review'
    })
    if (dirty.value || conflict.value || version.value!==fresh.version || gone) return
    const result = await api(endpoint + '/publish', { method: 'POST', body: { expectedVersion: version.value } })
    error.value = ''
    version.value = result.version
    published.value = result.publishedVersion
    status.value = '小窝互动已发布'
    ElMessage.success(detail.status==='new'?'互动已发布，待资料发布后可读取':'小窝互动已发布')
  } catch (e) {
    if (e==='cancel' || e==='close') return
    if (e.code==='NEST_VERSION_CONFLICT') conflict.value=true
    error.value = '发布失败。' + reason(e)
  } finally {
    publishing.value = false
  }
}

async function clearVideo(a) {
  if (!await confirm(`确定移除「${a.name}」的视频及首尾帧？该动作将同时停用。`)) return
  Object.assign(a, { videoId: null, videoUrl: null, videoCode: null, firstFrameId: null, lastFrameId: null, firstFrameUrl: null, lastFrameUrl: null, enabled: false })
  changed()
}

async function askName(label, initial = '') {
  try {
    const { value } = await ElMessageBox.prompt('请输入动作名称', label, {
      inputValue: initial,
      inputValidator: v => {
        const n = v?.normalize('NFKC').trim()
        return !!n && [...n].length <= 20 && !actions.value.some(a => a.name === n && n !== initial) || '请输入 1 至 20 字且未使用的动作名称'
      }
    })
    return value.normalize('NFKC').trim()
  } catch { return '' }
}

async function newAction(group) {
  const name = await askName('新增动作')
  if (name) {
    actions.value.push(blank(group + '-' + crypto.randomUUID().replaceAll('-', ''), name, group))
    changed()
  }
}

async function rename(a) {
  const name = await askName('修改动作名称', a.name)
  if (name && name !== a.name) { a.name = name; changed() }
}

async function remove(a) {
  if (await confirm('从草稿删除「' + a.name + '」及其素材关联？')) {
    actions.value = actions.value.filter(i => i.actionCode !== a.actionCode)
    changed()
  }
}

function openLibrary(a) { mediaTarget = { a, key: 'video' }; libraryOpen.value = true }
function useExisting(selected) {
  const a = mediaTarget.a
  for (const k of ['videoId', 'videoUrl', 'videoCode', 'firstFrameId', 'firstFrameUrl', 'lastFrameId', 'lastFrameUrl']) a[k] = selected[k]
  libraryOpen.value = false
  changed()
}

function pick(a, key) {
  mediaTarget = { a, key }
  fileInput.value.accept = key === 'video' ? 'video/mp4,.mp4' : 'image/png,image/jpeg,image/webp'
  fileInput.value.value = ''
  fileInput.value.click()
}

async function upload(file, name) {
  if (!uploadable) throw Error('当前账号缺少素材上传权限')
  const form = new FormData()
  form.append('file', file, name)
  return api('/oss/uploads', { method: 'POST', body: form, timeoutMs: 180000 })
}

async function fromFile(e) {
  const file = e.target.files?.[0]
  if (!file || busy.value) return
  const { a, key } = mediaTarget
  processing.value = true
  error.value = ''
  const url = URL.createObjectURL(file)
  try {
    if (file.size === 0 || file.size > 50 * 1024 * 1024) throw Error('文件应为 50 MiB 以内的非空素材')
    if (key === 'video') {
      status.value = '正在提取视频首尾帧并上传素材…'
      const pair = await frames.extractPair(url)
      const video = await upload(file, file.name)
      const first = await upload(pair.first, 'first.png')
      const last = await upload(pair.last, 'last.png')
      Object.assign(a, { videoId: video.id, videoUrl: video.url, videoCode: 'vid_' + video.sha256, firstFrameId: first.id, firstFrameUrl: first.url, lastFrameId: last.id, lastFrameUrl: last.url })
    } else {
      status.value = '正在上传图片…'
      if (a.videoUrl) {
        const [img, vid] = await Promise.all([frames.imageSize(file), frames.videoSize(mediaPath(a.videoUrl))])
        if (img.width !== vid.width || img.height !== vid.height) throw Error('图片尺寸须与当前视频一致')
      }
      const asset = await upload(file, file.name)
      a[key + 'Id'] = asset.id
      a[key + 'Url'] = asset.url
    }
    changed()
  } catch (err) {
    error.value = '素材尚未绑定。' + reason(err)
  } finally {
    processing.value = false
    URL.revokeObjectURL(url)
  }
}

async function extract(a, e) {
  processing.value = true
  error.value = ''
  try {
    const blob = await frames.extract(mediaPath(a.videoUrl), e.edge)
    const item = await upload(blob, e.edge + '.png')
    a[e.key + 'Id'] = item.id
    a[e.key + 'Url'] = item.url
    changed()
  } catch (err) {
    error.value = '提取或上传失败。' + err.message
  } finally {
    processing.value = false
  }
}

function closeClip() { frameQueue.resume(); player?.resume() }
function watchClip(a) { frameQueue.pause(); player?.suspend(); previewUrl.value = mediaPath(a.videoUrl); previewTitle.value = a.name; previewMuted.value = !a.sound; previewOpen.value = true }
function saveLink(url, name) { const a = document.createElement('a'); a.href = url; a.download = name; a.click() }
async function download(a, e) {
  try {
    const r = await fetch(mediaPath(a[e.key + 'Url']))
    if (!r.ok) throw Error()
    const b = await r.blob()
    const url = URL.createObjectURL(b)
    saveLink(url, bird.value.name + '-' + a.name + '-' + e.name + '.' + ({ 'image/webp': 'webp', 'image/jpeg': 'jpg' }[b.type] || 'png'))
    setTimeout(() => URL.revokeObjectURL(url), 3000)
  } catch { error.value = '图片下载失败，请核对当前测试素材地址' }
}

function warn(e) { if (dirty.value || busy.value) { e.preventDefault(); e.returnValue = '' } }
onMounted(() => { window.addEventListener('beforeunload', warn); load() })
onBeforeRouteUpdate((to, from) => to.params.id === from.params.id)
onBeforeRouteLeave(async () => {
  if (processing.value || publishing.value) return false
  clearTimeout(timer)
  try { await save() } catch {}
  return !dirty.value || confirm('草稿尚未同步，保留本机备份并离开？')
})
onBeforeUnmount(() => { frameQueue.destroy(); gone = true; clearTimeout(timer); window.removeEventListener('beforeunload', warn); player?.destroy() })
</script>

<style scoped>
.nest-admin{padding:24px;background:#f4f6f5;color:#263b30;min-height:90vh}
.section-head h2{margin:6px 0 4px}
.nest-admin p,.nest-admin small{color:#637269}
.bar,.group-title,.row,.toolbar,.frame-links{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.bar{margin:14px 0}
.status-text{margin-right:auto;font-size:13px;color:#52645a}
.group-title h3,.row>div{margin-right:auto}
.recovery-bar{background:#fff7e6;border:1px solid #ffd591;border-radius:8px;padding:10px 14px}
.recovery-bar span{margin-right:0;color:#874d00;font-weight:500}
.blocker-alert{margin-bottom:14px}
.blocker-list{margin:4px 0 0;padding-left:18px;font-size:13px;line-height:1.7}
.action-title-line{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.awake-badge{font-size:11px;padding:2px 8px;border-radius:999px;background:#e6f4ea;color:#1e6f43;font-weight:500}
.sleep-badge{font-size:11px;padding:2px 8px;border-radius:999px;background:#eef6ff;color:#2f6fd6;font-weight:500}
.readiness-line{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-top:6px}
.ready-pill{font-size:11px;padding:1px 6px;border-radius:4px;line-height:1.5}
.ready-pill.is-ok{background:#edf7f0;color:#1e7e45}
.ready-pill.is-miss{background:#fff4e5;color:#b45309}
.code-inline{margin-left:4px;display:inline!important}
.group-empty{font-size:13px;color:#7b8492;margin:8px 0 2px}
.library-list{display:flex;flex-wrap:wrap;gap:8px}
.compare-tip{margin:0 0 12px;color:#52645a;font-size:13px}
.compare-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(240px,1fr));gap:14px}
.compare-card{border:1px solid #dce3df;border-radius:10px;padding:10px;background:#fafbfa}
.compare-card.is-base{border-color:#28583e;background:#f3f8f5}
.compare-head{display:flex;align-items:center;justify-content:space-between;gap:8px}
.compare-tag{font-size:11px;padding:2px 6px;border-radius:999px}
.compare-tag.is-on{background:#e6f4ea;color:#1e6f43}
.compare-tag.is-off{background:#eef1ef;color:#637269}
.compare-pair{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-top:8px}
.compare-pair figure{margin:0;text-align:center}
.compare-pair img,.compare-empty{width:100%;aspect-ratio:9/16;object-fit:cover;border-radius:6px;background:#e3e9e5;display:block}
.compare-empty{display:grid;place-items:center;font-size:12px;color:#637269}
.compare-pair figcaption{font-size:12px;color:#52645a;margin-top:4px}
.editor{display:grid;grid-template-columns:minmax(340px,1.5fr) minmax(300px,1fr);gap:16px;align-items:start}
.editing-fields{min-width:0;padding:0;min-inline-size:0;margin:0;border:0}
.group,aside{background:#fff;border:1px solid #dce3df;border-radius:12px;margin-bottom:14px;padding:15px}
.group article{border-top:1px solid #e3e8e5;padding:16px 0}
.group article.is-primary-action{background:#f9fcf9;margin:0 -15px;padding:16px 15px;border-radius:8px}
.row small,details small,.frames b{display:block}
.toolbar{margin:10px 0 8px}
.toolbar .el-button{margin-left:0}
details{font-size:12px;color:#52645a;overflow-wrap:anywhere}
summary{cursor:pointer}
.frames{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;margin-top:10px}
.frames>div{display:flex;align-items:center;gap:6px;background:#f4f6f3;border-radius:6px;padding:6px}
.frames img,.empty{width:37px;height:52px;object-fit:contain}
.empty{background:#e3e9e5;font-size:10px;display:grid;place-items:center}
.frame-links{gap:6px}
.frame-links button{border:0;background:none;text-decoration:underline;color:#28583e;padding:0;cursor:pointer;font-size:12px}
.single{display:block;max-height:60vh;width:100%}
aside{position:sticky;top:12px;max-height:90vh;overflow:auto}
code{overflow-wrap:anywhere}
@media(max-width:800px){.editor{display:flex;flex-direction:column}.editor>*{width:100%}aside{position:static}.nest-admin{padding:10px}}
</style>

<style>
.nest-review .el-message-box__message{white-space:pre-line;max-height:55vh;overflow:auto;line-height:1.8}
</style>
