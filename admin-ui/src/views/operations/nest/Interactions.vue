<template>
<section class="nest-admin">
  <NestConfigNav :bird-name="bird?.name" :asset-id="bird?.mainAssetId" :subtitle="birdSubtitle"/>
  <el-alert v-if="bird?.status==='new'" type="warning" :closable="false" title="资料尚未发布。发布互动后，小程序仍需等资料发布才能读取。">
    <RouterLink :to="{name:'BrandOverview',params:route.params,query:route.query}">去核对资料</RouterLink>
  </el-alert>
  <header class="section-head">
    <div>
      <h2>互动动作</h2>
      <p>草稿 {{ version }} 版 · 已发布 {{ published || '无' }} · 已启用 {{ enabledCount }} 个，已配齐 {{ completeCount }} / {{ visibleActions.length }} 个</p>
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
      <el-button @click="openHistory">互动历史</el-button>
      <el-button v-if="canBrand('publish')" type="primary" :disabled="busy || dirty || conflict || !!recovery || !version || version===published || publishBlockers.length>0" @click="publish">发布互动</el-button>
    </div>

    <el-alert v-if="publishBlockers.length" type="warning" show-icon :closable="false" class="blocker-alert" title="发布前请先处理以下项目：">
      <ul class="blocker-list">
        <li v-for="msg in publishBlockers" :key="msg">{{ msg }}</li>
      </ul>
    </el-alert>

    <el-alert
      v-if="sleepBaseChanged"
      type="warning"
      show-icon
      closable
      class="blocker-alert"
      title="睡眠基准图 B 已发生变化，请重新检查「睡眠待机」和「触摸唤醒」的首尾帧衔接（原有动作已保留，不会自动覆盖）。"
      @close="sleepBaseChanged=false"
    />

    <section class="ref-assets" aria-label="视频制作基准图">
      <div class="ref-assets-head">
        <h3>视频制作基准图</h3>
        <small>制作新视频或换装时，直接下载以下三张基准图保持外观与机位一致。</small>
      </div>
      <div class="ref-grid">
        <div class="ref-card">
          <div class="ref-thumb">
            <BrandImage v-if="bird?.turnaroundAssetId" :asset-id="bird.turnaroundAssetId"/>
            <span v-else class="ref-empty">未配置</span>
          </div>
          <div class="ref-info">
            <strong>角色三视图</strong>
            <small>来源：角色资料</small>
            <el-button v-if="bird?.turnaroundAssetId" link type="primary" size="small" @click="downloadTurnaround">下载原图</el-button>
            <RouterLink v-else class="ref-link" :to="{name:'BrandOverview',params:route.params,query:route.query}">去资料页上传</RouterLink>
          </div>
        </div>

        <div class="ref-card">
          <div class="ref-thumb">
            <FrameThumbnail v-if="baseFrameA?.firstFrameUrl" :key="baseFrameA.firstFrameUrl" :url="mediaPath(baseFrameA.firstFrameUrl)" label="图 A 站立基准" :queue="frameQueue"/>
            <span v-else class="ref-empty">待生成</span>
          </div>
          <div class="ref-info">
            <strong>图 A · 站立基准</strong>
            <small>来源：清醒待机首帧</small>
            <el-button v-if="baseFrameA?.firstFrameUrl" link type="primary" size="small" @click="download(baseFrameA, edges[0])">下载图 A</el-button>
            <small v-else class="ref-hint">上传「清醒待机」后自动生成</small>
          </div>
        </div>

        <div class="ref-card">
          <div class="ref-thumb">
            <FrameThumbnail v-if="baseFrameB?.lastFrameUrl" :key="baseFrameB.lastFrameUrl" :url="mediaPath(baseFrameB.lastFrameUrl)" label="图 B 睡眠基准" :queue="frameQueue"/>
            <span v-else class="ref-empty">待生成</span>
          </div>
          <div class="ref-info">
            <strong>图 B · 睡眠基准</strong>
            <small>来源：趴下入睡尾帧</small>
            <el-button v-if="baseFrameB?.lastFrameUrl" link type="primary" size="small" @click="download(baseFrameB, edges[1])">下载图 B</el-button>
            <small v-else class="ref-hint">上传「趴下入睡」后自动生成</small>
          </div>
        </div>
      </div>
    </section>

    <section class="trigger-box" aria-label="触发场景绑定">
      <div class="ref-assets-head">
        <h3>触发场景绑定</h3>
        <small>明确指定喂食、喂水、点击脚部、领养成功时播放的视频动作（支持多场景复用同一条视频，未配置领养动画时默认播放桂花鸟领养动画）。</small>
      </div>
      <div class="trigger-grid">
        <div v-for="t in triggerDefs" :key="t.key" class="trigger-item">
          <label>{{ t.label }}</label>
          <el-select
            :model-value="triggerTarget(t.key)"
            size="small"
            clearable
            :disabled="!editable || busy || !!recovery || conflict"
            :placeholder="'默认（' + t.defaultLabel + '）'"
            @change="val => setTrigger(t.key, val)"
          >
            <el-option
              v-for="opt in triggerActionOptions"
              :key="opt.actionCode"
              :label="opt.name + (opt.enabled ? '' : '（未启用）')"
              :value="opt.actionCode"
            />
          </el-select>
        </div>
      </div>
    </section>

    <div class="editor">
      <fieldset class="editing-fields" :disabled="!!recovery || conflict || !loaded">
        <section v-for="g in visibleGroups" :key="g.id" class="group">
          <div class="group-title">
            <h3>{{ g.name }}</h3>
            <el-button v-if="g.id!=='daily' && editable" size="small" :disabled="busy" @click="newAction(g.id)">新增{{ g.short }}动作</el-button>
          </div>
          <p v-if="!filteredGroupActions(g.id).length" class="group-empty">
            {{ onlyIncomplete ? '本分组全部动作已配齐素材' : '暂无动作' }}
          </p>
          <article
            v-for="a in filteredGroupActions(g.id)"
            :key="a.actionCode"
            class="action-card"
            :class="{'is-primary-action': a.actionCode==='awake_idle', 'is-expanded': isExpanded(a.actionCode)}"
          >
            <div class="row compact-row" @click="toggleExpand(a.actionCode)">
              <div class="compact-thumb" @click.stop="a.videoUrl ? watchClip(a) : toggleExpand(a.actionCode)">
                <FrameThumbnail v-if="a.firstFrameUrl" :key="a.firstFrameUrl" :url="mediaPath(a.firstFrameUrl)" :label="a.name" :queue="frameQueue"/>
                <span v-else class="empty">+</span>
              </div>
              <div class="compact-main">
                <div class="action-title-line">
                  <strong>{{ a.name }}</strong>
                  <span v-if="a.actionCode==='awake_idle'" class="awake-badge">小窝默认画面</span>
                  <span v-else-if="sleepCodes.includes(a.actionCode)" class="sleep-badge">睡眠联动</span>
                  <span v-else-if="a.actionCode==='emotion_adopt_celebrate' && !a.videoId" class="default-fallback-badge">默认沿用桂花鸟</span>
                  <span v-if="videoSpecs[a.actionCode]" class="spec-pill" :class="videoSpecs[a.actionCode].warnings.length ? 'is-warn' : 'is-ok'">
                    {{ videoSpecs[a.actionCode].summary }}
                  </span>
                </div>
                <div class="readiness-line">
                  <span class="ready-pill" :class="a.videoId?'is-ok':'is-miss'">视频{{ a.videoId?' ✓':' ✗' }}</span>
                  <span class="ready-pill" :class="a.firstFrameId?'is-ok':'is-miss'">首帧{{ a.firstFrameId?' ✓':' ✗' }}</span>
                  <span class="ready-pill" :class="a.lastFrameId?'is-ok':'is-miss'">尾帧{{ a.lastFrameId?' ✓':' ✗' }}</span>
                  <small class="code-inline"><code>{{ a.actionCode }}</code></small>
                </div>
              </div>
              <div class="compact-right" @click.stop>
                <el-switch v-model="a.enabled" active-text="启用" :disabled="!editable || busy" @change="val=>onToggleEnabled(a,val)"/>
                <el-button
                  v-if="editable && !a.videoId && !isExpanded(a.actionCode)"
                  size="small"
                  type="primary"
                  plain
                  :disabled="busy || !uploadable"
                  @click="pick(a,'video')"
                >上传视频</el-button>
                <el-button
                  v-if="a.videoUrl"
                  size="small"
                  link
                  type="primary"
                  :loading="downloadingVideoCode === a.actionCode"
                  @click="downloadVideo(a)"
                >下载视频</el-button>
                <el-button size="small" link type="primary" @click="toggleExpand(a.actionCode)">
                  {{ isExpanded(a.actionCode) ? '收起' : '编辑' }}
                </el-button>
              </div>
            </div>

            <div v-if="isExpanded(a.actionCode)" class="action-detail">
              <div class="toolbar">
                <el-button v-if="editable" size="small" :type="a.videoId?'default':'primary'" :plain="!a.videoId" :disabled="busy || !uploadable" @click="pick(a,'video')">{{ a.videoId?'更换视频':'上传视频（自动提取首尾帧）' }}</el-button>
                <el-button v-if="editable" size="small" :disabled="busy || !library.length" @click="openLibrary(a)">从已用素材选择</el-button>
                <el-button size="small" :disabled="!a.videoUrl" @click="watchClip(a)">单条试看</el-button>
                <el-button size="small" :disabled="!a.videoUrl" :loading="downloadingVideoCode === a.actionCode" @click="downloadVideo(a)">下载视频</el-button>
                <el-checkbox v-model="a.sound" :disabled="!editable || busy" @change="changed">原声</el-checkbox>
              </div>
              <div v-if="videoSpecs[a.actionCode]?.warnings?.length" class="spec-warning-bar">
                规格提醒：{{ videoSpecs[a.actionCode].warnings.join('；') }}
              </div>
              <div class="frames">
                <div v-for="e in edges" :key="e.key">
                  <FrameThumbnail v-if="a[e.key+'Url']" :key="a[e.key+'Url']" :url="mediaPath(a[e.key+'Url'])" :label="a.name+e.name" :queue="frameQueue"/>
                  <span v-else class="empty">待配置</span>
                  <div>
                    <b>{{ e.name }}</b>
                    <div class="frame-links">
                      <button v-if="a[e.key+'Url']" type="button" @click="download(a,e)">下载</button>
                      <span v-else class="frame-empty-hint">上传视频自动提取</span>
                    </div>
                  </div>
                </div>
              </div>
              <details class="advanced-ops">
                <summary>高级操作（首尾帧替换/重提、素材详情{{ editable ? '、移除视频' : '' }}）</summary>
                <div class="advanced-body">
                  <div v-if="editable" class="advanced-actions">
                    <el-button size="small" :disabled="busy || !uploadable" @click="pick(a,'firstFrame')">{{ a.firstFrameId?'替换首帧':'上传首帧' }}</el-button>
                    <el-button size="small" :disabled="busy || !uploadable" @click="pick(a,'lastFrame')">{{ a.lastFrameId?'替换尾帧':'上传尾帧' }}</el-button>
                    <el-button v-if="a.videoUrl" size="small" :disabled="busy || !uploadable" @click="extract(a,edges[0])">重提首帧</el-button>
                    <el-button v-if="a.videoUrl" size="small" :disabled="busy || !uploadable" @click="extract(a,edges[1])">重提尾帧</el-button>
                    <template v-if="!builtinCodes.includes(a.actionCode)">
                      <el-button size="small" :disabled="busy" @click="rename(a)">改名</el-button>
                      <el-button size="small" :disabled="busy" @click="openRecodeDialog(a)">更换编码</el-button>
                      <el-button size="small" type="danger" plain :disabled="busy" @click="remove(a)">删除动作</el-button>
                    </template>
                    <el-button v-if="a.videoId" size="small" type="danger" plain :disabled="busy" @click="clearVideo(a)">移除视频</el-button>
                  </div>
                  <div class="advanced-meta">
                    <small>{{ a.videoId ? '视频素材 ID：' + a.videoId : '视频待配置' }}</small>
                    <small v-if="a.videoCode">内容编码：{{ a.videoCode }}</small>
                  </div>
                </div>
              </details>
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
  <el-dialog v-model="actionDictDialogOpen" :title="recodeTarget ? '更换动作编码' : '新增' + (actionDictGroup === 'food' ? '饮食' : '情绪') + '动作'" width="min(480px, 94vw)" destroy-on-close>
    <p class="compare-tip">
      从「字典管理 → 小窝互动动作（<code>nest_action_code</code>）」选择标准动作编码（KEY）。
      <router-link v-if="user.permissions.includes('system:dict:list')" to="/system/dict" class="dict-manage-link">去字典管理维护</router-link>
    </p>
    <el-form label-position="top">
      <el-form-item label="选择互动动作（名称 · 编码）" required>
        <el-select v-model="selectedDictCode" filterable placeholder="请选择动作" style="width:100%" @change="onDictActionSelect">
          <el-option
            v-for="opt in selectableActionDicts"
            :key="opt.dictValue"
            :value="opt.dictValue"
            :label="opt.dictLabel + ' · ' + opt.dictValue"
            :disabled="isActionCodeUsed(opt.dictValue)"
          >
            <div class="dict-opt-row">
              <span>{{ opt.dictLabel }}</span>
              <span class="dict-opt-right">
                <code>{{ opt.dictValue }}</code>
                <el-tag v-if="dictGroupOf(opt) === 'food'" size="small" type="success" effect="plain">饮食</el-tag>
                <el-tag v-else-if="dictGroupOf(opt) === 'emotion'" size="small" type="info" effect="plain">情绪</el-tag>
                <el-tag v-if="isActionCodeUsed(opt.dictValue)" size="small" type="warning" effect="plain">已添加</el-tag>
              </span>
            </div>
          </el-option>
        </el-select>
      </el-form-item>
      <el-form-item v-if="!recodeTarget" label="动作显示名称（默认使用字典名称，可按需微调）" required>
        <el-input v-model="customActionName" maxlength="20" show-word-limit placeholder="例如：吃饱喝足" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="actionDictDialogOpen = false">取消</el-button>
      <el-button type="primary" :disabled="!selectedDictCode || (!recodeTarget && !customActionName.trim())" @click="confirmActionDictDialog">
        {{ recodeTarget ? '确认更换' : '确认新增' }}
      </el-button>
    </template>
  </el-dialog>
  <el-dialog v-model="libraryOpen" title="选用已有视频素材" width="min(760px, 95vw)" destroy-on-close>
    <p class="compare-tip">从当前 IP 已上传的互动视频中直接复用（含首尾帧），无需重复上传。</p>
    <div class="video-lib-grid">
      <article v-for="item in library" :key="item.videoId" class="video-lib-card">
        <div class="video-lib-thumb" @click="watchClip(item)">
          <FrameThumbnail v-if="item.firstFrameUrl" :key="item.firstFrameUrl" :url="mediaPath(item.firstFrameUrl)" :label="item.name" :queue="frameQueue"/>
          <span v-else class="empty">无帧</span>
        </div>
        <div class="video-lib-info">
          <strong>{{ item.name }}</strong>
          <small>{{ videoUsageCount(item.videoId) }} 处动作使用</small>
          <div class="video-lib-actions">
            <el-button size="small" type="primary" :disabled="busy" @click="useExisting(item)">选用</el-button>
            <el-button size="small" link @click="watchClip(item)">试看</el-button>
            <el-button size="small" link type="primary" :loading="downloadingVideoCode === item.actionCode" @click="downloadVideo(item)">下载</el-button>
          </div>
        </div>
      </article>
    </div>
  </el-dialog>
  <el-drawer v-model="historyOpen" title="小窝互动历史版本" size="min(680px, 95vw)" destroy-on-close>
    <p class="compare-tip">每次发布互动都会自动保存完整快照。点击「恢复为新草稿」仅写入草稿供试玩核对，不会直接影响线上用户。</p>
    <el-empty v-if="!historyLoading && !historyRows.length" description="暂无互动发布记录（新发布的版本将自动记录在此）"/>
    <div v-else v-loading="historyLoading" class="history-list">
      <article v-for="row in historyRows" :key="row.id" class="history-card">
        <div class="history-head">
          <div>
            <strong>第 {{ row.version }} 版</strong>
            <el-tag v-if="row.version === published" size="small" type="success" style="margin-left:8px">当前线上</el-tag>
          </div>
          <small>{{ formatHistoryTime(row.created_at) }} · {{ row.nick_name || '管理员' }}</small>
        </div>
        <div class="history-actions-summary">
          <span v-for="act in (row.actions || [])" :key="act.actionCode" class="ready-pill is-ok">{{ act.name }}</span>
          <span v-if="!row.actions?.length" class="ready-pill is-miss">清空互动</span>
        </div>
        <div v-if="editable" class="history-foot">
          <el-button size="small" type="primary" plain :disabled="busy || dirty || conflict || !!recovery" @click="restoreHistory(row)">恢复为新草稿</el-button>
        </div>
      </article>
    </div>
  </el-drawer>
  <el-dialog v-model="previewOpen" :title="previewTitle" destroy-on-close @closed="closeClip">
    <video v-if="previewOpen" :src="previewUrl" :muted="previewMuted" controls autoplay playsinline class="single" @canplay="frameQueue.resume()" @error="frameQueue.resume()"/>
    <template #footer>
      <el-button v-if="previewAction" type="primary" :loading="downloadingVideoCode === previewAction.actionCode" @click="downloadVideo(previewAction)">下载视频</el-button>
    </template>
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
import { api, downloadAsset } from '@/api/operations'
import { getDicts } from '@/api/system/dict/data'
import { canBrand, brandDetail } from '@/api/brand-ip'
import useUserStore from '@/store/modules/user'
import { createNestPlayer } from './player'
import { resolvePreviewTriggerSlots } from './triggerSlots'
import { frames } from './frames'
import FrameThumbnail from './FrameThumbnail.vue'
import BrandImage from '../components/BrandImage.vue'
import NestConfigNav from './NestConfigNav.vue'
import { createFrameQueue } from './frameQueue'
import './player.css'

const route = useRoute()
const user = useUserStore()
const birdId = String(route.params.id)
const endpoint = '/brand-ips/' + encodeURIComponent(birdId) + '/nest-interactions'
const builtinCodes = ['awake_idle', 'fall_asleep', 'sleep_idle', 'wake_up', 'eat', 'drink', 'angry', 'food_fed_happy', 'emotion_adopt_celebrate']
const sleepCodes = ['fall_asleep', 'sleep_idle', 'wake_up']
const names = ['清醒待机', '趴下入睡', '睡眠待机', '触摸唤醒', '吃饭', '喝水', '生气', '吃饱喝足', '领养庆祝']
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
  NEST_TRIGGER_INVALID: '触发场景绑定配置不合法或重复，请检查后重试。',
  NEST_HISTORY_NOT_FOUND: '未找到对应的互动历史版本。',
  OSS_UPLOAD_NOT_CONFIGURED: 'OSS 上传服务尚未配置。'
}
const triggerDefs = [
  { key: 'feed', label: '喂食成功播放', defaultCode: 'food_fed_happy', defaultLabel: '吃饱喝足' },
  { key: 'water', label: '喂水成功播放', defaultCode: 'food_fed_happy', defaultLabel: '吃饱喝足' },
  { key: 'foot_tap', label: '点击小鸟脚部', defaultCode: 'angry', defaultLabel: '生气' },
  { key: 'adopt_success', label: '领养成功播放', defaultCode: 'emotion_adopt_celebrate', defaultLabel: '桂花鸟默认领养动画' }
]
const reason = e => nestErrors[e.code] || e.message + (e.code ? '（' + e.code + '）' : '')
const blank = (actionCode, name, group) => ({ actionCode, name, group, enabled: false, sound: true, videoId: null, firstFrameId: null, lastFrameId: null, triggers: [] })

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
const expandedCodes = ref(new Set())
const sleepBaseChanged = ref(false)
const videoSpecs = ref({})

function isExpanded(code) { return expandedCodes.value.has(code) }
function toggleExpand(code) {
  const next = new Set(expandedCodes.value)
  if (next.has(code)) next.delete(code)
  else next.add(code)
  expandedCodes.value = next
}
function ensureExpanded(code) {
  if (!expandedCodes.value.has(code)) {
    const next = new Set(expandedCodes.value)
    next.add(code)
    expandedCodes.value = next
  }
}

const baseFrameA = computed(() => actions.value.find(a => a.actionCode === 'awake_idle'))
const baseFrameB = computed(() => actions.value.find(a => a.actionCode === 'fall_asleep'))
const triggerActionOptions = computed(() => actions.value.filter(a => a.videoId && !['awake_idle', 'fall_asleep', 'sleep_idle', 'wake_up'].includes(a.actionCode)))

function triggerTarget(key) {
  const bound = actions.value.find(a => Array.isArray(a.triggers) && a.triggers.includes(key))
  return bound ? bound.actionCode : ''
}

function setTrigger(key, actionCode) {
  for (const a of actions.value) {
    if (Array.isArray(a.triggers) && a.triggers.includes(key)) {
      a.triggers = a.triggers.filter(t => t !== key)
    }
  }
  if (actionCode) {
    const target = actions.value.find(a => a.actionCode === actionCode)
    if (target) {
      target.triggers = Array.isArray(target.triggers) ? [...target.triggers, key] : [key]
    }
  }
  changed()
}

function videoUsageCount(videoId) {
  return actions.value.filter(a => a.videoId === videoId).length
}

function formatHistoryTime(value) {
  if (!value) return '—'
  if (/Z$|[+-]\d\d:\d\d$/.test(value)) {
    return new Date(value).toLocaleString('sv-SE', { timeZone: 'Asia/Shanghai' }).slice(0, 16)
  }
  return String(value).replace('T', ' ').slice(0, 16)
}

async function openHistory() {
  historyOpen.value = true
  historyLoading.value = true
  try {
    historyRows.value = await api(endpoint + '/history')
  } catch (e) {
    ElMessage.error('读取互动历史失败：' + reason(e))
  } finally {
    historyLoading.value = false
  }
}

async function restoreHistory(row) {
  if (!await confirm(`确定将第 ${row.version} 版互动配置恢复为新草稿？当前线上版本不受影响，恢复后可先试玩再决定是否发布。`)) return
  processing.value = true
  error.value = ''
  try {
    const res = await api(endpoint + '/restore', {
      method: 'POST',
      body: { expectedVersion: version.value, historyId: row.id }
    })
    actions.value = arrange(res.actions)
    version.value = res.version
    published.value = res.publishedVersion
    dirty.value = false
    historyOpen.value = false
    status.value = `已从第 ${row.version} 版恢复为草稿第 ${res.version} 版`
    ElMessage.success('已恢复为新草稿，请试玩确认后再发布')
    await nextTick()
    refreshPlayer()
  } catch (e) {
    if (e.code === 'NEST_VERSION_CONFLICT') conflict.value = true
    error.value = '恢复草稿失败。' + reason(e)
  } finally {
    processing.value = false
  }
}

async function downloadTurnaround() {
  if (!bird.value?.turnaroundAssetId) return
  try {
    await downloadAsset(bird.value.turnaroundAssetId, (bird.value.name || '小鸟IP') + '-三视图')
  } catch (e) {
    ElMessage.error(e.message || '下载三视图失败')
  }
}

function checkVideoSpec(size, duration, fileSizeBytes) {
  const w = size?.width || 0
  const h = size?.height || 0
  const sec = Number(duration) || 0
  const mb = (fileSizeBytes / (1024 * 1024)).toFixed(1)
  const warnings = []
  if (w !== 720 || h !== 1280) {
    warnings.push(`当前分辨率 ${w}×${h}，SOP 标准为 720×1280`)
  }
  if (w > 0 && h > 0 && Math.abs(w / h - 9 / 16) > 0.025) {
    warnings.push('画面比例非 9:16 竖屏')
  }
  if (sec < 4.5 || sec > 5.6) {
    warnings.push(`当前时长 ${sec.toFixed(1)} 秒，SOP 标准为 5 秒`)
  }
  return {
    width: w,
    height: h,
    duration: sec,
    mb,
    summary: `${w}×${h} · ${sec.toFixed(1)}s · ${mb}MB`,
    warnings
  }
}

const busy = computed(() => processing.value || publishing.value || saving.value)
const fileInput = ref()
const monitor = ref()
const previewOpen = ref(false)
const previewUrl = ref('')
const previewTitle = ref('')
const previewMuted = ref(false)
const previewAction = ref(null)
const downloadingVideoCode = ref('')
const actionDictItems = ref([])
const actionDictDialogOpen = ref(false)
const actionDictGroup = ref('emotion')
const recodeTarget = ref(null)
const selectedDictCode = ref('')
const customActionName = ref('')
const FALLBACK_ACTION_DICTS = [
  { dictLabel: '吃饱喝足', dictValue: 'food_fed_happy', cssClass: 'food', isDefault: 'N' },
  { dictLabel: '吃零食', dictValue: 'food_eat_snack', cssClass: 'food', isDefault: 'N' },
  { dictLabel: '饿肚子', dictValue: 'food_hungry', cssClass: 'food', isDefault: 'N' },
  { dictLabel: '口渴', dictValue: 'food_thirsty', cssClass: 'food', isDefault: 'N' },
  { dictLabel: '开心雀跃', dictValue: 'emotion_happy_jump', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '害羞撒娇', dictValue: 'emotion_shy_cute', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '委屈大哭', dictValue: 'emotion_cry_sad', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '好奇歪头', dictValue: 'emotion_curious_tilt', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '欢迎回家', dictValue: 'emotion_welcome_home', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '领养庆祝', dictValue: 'emotion_adopt_celebrate', cssClass: 'emotion', isDefault: 'N' },
  { dictLabel: '告别出行', dictValue: 'emotion_travel_bye', cssClass: 'emotion', isDefault: 'N' }
]
function dictGroupOf(opt) {
  if (opt?.cssClass === 'food' || opt?.cssClass === 'emotion' || opt?.cssClass === 'daily') return opt.cssClass
  const v = String(opt?.dictValue || '')
  if (v.startsWith('food_') || v.startsWith('food-')) return 'food'
  if (v.startsWith('emotion_') || v.startsWith('emotion-')) return 'emotion'
  return ''
}
const selectableActionDicts = computed(() => {
  const source = actionDictItems.value.length ? actionDictItems.value : FALLBACK_ACTION_DICTS
  const list = source.filter(item => item && item.dictValue && !builtinCodes.includes(item.dictValue) && item.isDefault !== 'Y')
  const grp = recodeTarget.value ? recodeTarget.value.group : actionDictGroup.value
  return [...list].sort((a, b) => {
    const aMatch = dictGroupOf(a) === grp ? 0 : 1
    const bMatch = dictGroupOf(b) === grp ? 0 : 1
    return aMatch - bMatch
  })
})
function isActionCodeUsed(code) {
  return actions.value.some(a => a.actionCode === code && a !== recodeTarget.value)
}
async function loadActionDict() {
  try {
    const res = await getDicts('nest_action_code')
    const rows = Array.isArray(res?.data) ? res.data : (Array.isArray(res) ? res : [])
    if (rows.length) actionDictItems.value = rows
  } catch {}
}
const libraryOpen = ref(false)
const compareOpen = ref(false)
const historyOpen = ref(false)
const historyLoading = ref(false)
const historyRows = ref([])
const frameQueue = createFrameQueue()
let player, timer, inFlight, mediaTarget, revision = 0, gone = false
const backupKey = 'nest-server-draft-v1:' + import.meta.env.VITE_APP_BASE_API + ':' + user.id + ':' + birdId

const birdSubtitle = computed(() => {
  if (!bird.value) return ''
  const parts = [bird.value.city || '城市待完善']
  if (bird.value.code) parts.push('IP 编码：' + bird.value.code)
  return parts.join(' · ')
})
const visibleGroups = computed(() => groups.filter(g => g.id !== 'food' || actions.value.some(a => a.group === 'food' && (a.videoId || a.enabled))))
const visibleActions = computed(() => {
  const ids = new Set(visibleGroups.value.map(g => g.id))
  return actions.value.filter(a => ids.has(a.group))
})
const library = computed(() => Array.from(new Map(actions.value.filter(a => a.videoId).map(a => [a.videoId, a])).values()))
const comparableActions = computed(() => actions.value.filter(a => a.firstFrameUrl || a.lastFrameUrl))
const isComplete = a => !!(a.videoId && a.firstFrameId && a.lastFrameId)
const enabledCount = computed(() => visibleActions.value.filter(a => a.enabled).length)
const completeCount = computed(() => visibleActions.value.filter(isComplete).length)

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

const persisted = () => actions.value.map(({ actionCode, name, group, enabled, sound, videoId, firstFrameId, lastFrameId, triggers }) => ({
  actionCode, name, group, enabled, sound, videoId, firstFrameId, lastFrameId,
  ...(Array.isArray(triggers) && triggers.length ? { triggers } : {})
}))

function backup() {
  try { sessionStorage.setItem(backupKey, JSON.stringify({ version: version.value, actions: actions.value })) }
  catch { status.value = '浏览器暂时无法备份未同步的修改' }
}

function refreshPlayer() {
  player?.destroy()
  if (!monitor.value || gone) return
  const rows = actions.value
  const triggerSlots = resolvePreviewTriggerSlots(rows)
  player = createNestPlayer(monitor.value, {
    birdId,
    title: bird.value.name,
    actionCodes: rows.map(a => a.actionCode),
    resolveClip: (id, code) => id === birdId && mediaPath(rows.find(a => a.actionCode === code && a.enabled)?.videoUrl) || null,
    resolvePoster: (id, code) => id === birdId && mediaPath(rows.find(a => a.actionCode === code && a.enabled)?.firstFrameUrl) || null,
    soundEnabled: rows.map(a => a.sound),
    extraActions: rows.slice(7).map((a, i) => ({ slot: i + 7, label: a.name, group: a.group })),
    triggerSlots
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
    const oldTrig = [...(old.triggers || [])].sort().join(',')
    const nextTrig = [...(next.triggers || [])].sort().join(',')
    if (oldTrig !== nextTrig) edits.push('调整触发绑定')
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
  if (!actionDictItems.value.length) await loadActionDict()
  recodeTarget.value = null
  actionDictGroup.value = group
  selectedDictCode.value = ''
  customActionName.value = ''
  actionDictDialogOpen.value = true
}

async function openRecodeDialog(a) {
  if (!actionDictItems.value.length) await loadActionDict()
  recodeTarget.value = a
  actionDictGroup.value = a.group
  selectedDictCode.value = selectableActionDicts.value.some(i => i.dictValue === a.actionCode) ? a.actionCode : ''
  customActionName.value = a.name
  actionDictDialogOpen.value = true
}

function onDictActionSelect(code) {
  const hit = selectableActionDicts.value.find(i => i.dictValue === code)
  if (hit && !recodeTarget.value) {
    customActionName.value = hit.dictLabel
  }
}

function confirmActionDictDialog() {
  const code = String(selectedDictCode.value || '').trim()
  if (!code || isActionCodeUsed(code)) return
  if (recodeTarget.value) {
    const prevCode = recodeTarget.value.actionCode
    recodeTarget.value.actionCode = code
    if (expandedCodes.value.has(prevCode)) {
      const next = new Set(expandedCodes.value)
      next.delete(prevCode)
      next.add(code)
      expandedCodes.value = next
    }
    actionDictDialogOpen.value = false
    changed()
    ElMessage.success('已更新动作编码为 ' + code)
    return
  }
  const name = customActionName.value.normalize('NFKC').trim()
  if (!name || [...name].length > 20 || actions.value.some(a => a.name === name)) {
    ElMessage.warning('请输入 1 至 20 字且未重复的动作名称')
    return
  }
  actions.value.push(blank(code, name, actionDictGroup.value))
  ensureExpanded(code)
  actionDictDialogOpen.value = false
  changed()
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
  const prevLastId = a.lastFrameId
  for (const k of ['videoId', 'videoUrl', 'videoCode', 'firstFrameId', 'firstFrameUrl', 'lastFrameId', 'lastFrameUrl']) a[k] = selected[k]
  libraryOpen.value = false
  if (a.actionCode === 'fall_asleep' && prevLastId && prevLastId !== a.lastFrameId) {
    sleepBaseChanged.value = true
  }
  ensureExpanded(a.actionCode)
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
      status.value = '正在校验视频规格并提取首尾帧…'
      const pair = await frames.extractPair(url)
      const spec = checkVideoSpec(pair.size, pair.duration, file.size)
      if (spec.warnings.length) {
        try {
          await ElMessageBox.confirm(
            `检测到该视频与 SOP 标准（720×1280、9:16、5 秒）存在差异：\n• ${spec.warnings.join('\n• ')}\n\n是否仍继续上传绑定？`,
            '视频规格提醒',
            { type: 'warning', confirmButtonText: '仍继续上传', cancelButtonText: '取消并重新导出', customClass: 'nest-review' }
          )
        } catch {
          status.value = '已取消上传'
          return
        }
      }
      status.value = '正在上传视频与首尾帧…'
      const prevLastId = a.lastFrameId
      const video = await upload(file, file.name)
      const first = await upload(pair.first, 'first.png')
      const last = await upload(pair.last, 'last.png')
      Object.assign(a, { videoId: video.id, videoUrl: video.url, videoCode: 'vid_' + video.sha256, firstFrameId: first.id, firstFrameUrl: first.url, lastFrameId: last.id, lastFrameUrl: last.url })
      videoSpecs.value = { ...videoSpecs.value, [a.actionCode]: spec }
      if (a.actionCode === 'fall_asleep' && prevLastId && prevLastId !== last.id) {
        sleepBaseChanged.value = true
      }
      ensureExpanded(a.actionCode)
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

function closeClip() { previewAction.value = null; frameQueue.resume(); player?.resume() }
function watchClip(a) { frameQueue.pause(); player?.suspend(); previewAction.value = a; previewUrl.value = mediaPath(a.videoUrl); previewTitle.value = a.name; previewMuted.value = !a.sound; previewOpen.value = true }
function saveLink(url, name) { const a = document.createElement('a'); a.href = url; a.download = name; a.click() }
async function downloadVideo(a) {
  const path = mediaPath(a?.videoUrl)
  if (!path || downloadingVideoCode.value) return
  downloadingVideoCode.value = a.actionCode
  try {
    const r = await fetch(path)
    if (!r.ok) throw Error('HTTP ' + r.status)
    const b = await r.blob()
    const url = URL.createObjectURL(b)
    const prefix = bird.value?.name || '小鸟IP'
    saveLink(url, `${prefix}-${a.name}.mp4`)
    setTimeout(() => URL.revokeObjectURL(url), 3000)
  } catch {
    ElMessage.error('视频下载失败，请稍后重试')
  } finally {
    downloadingVideoCode.value = ''
  }
}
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

async function canLeave() {
  if (processing.value || publishing.value) return false
  clearTimeout(timer)
  try { await save() } catch {}
  return !dirty.value || confirm('草稿尚未同步，保留本机备份并离开？')
}

function warn(e) { if (dirty.value || busy.value) { e.preventDefault(); e.returnValue = '' } }
onMounted(() => { window.addEventListener('beforeunload', warn); load() })
onBeforeRouteUpdate((to, from) => to.params.id === from.params.id || canLeave())
onBeforeRouteLeave(canLeave)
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
.ref-assets{background:#fff;border:1px solid #dce3df;border-radius:12px;padding:14px 16px;margin-bottom:16px}
.ref-assets-head{display:flex;align-items:baseline;gap:12px;flex-wrap:wrap;margin-bottom:12px}
.ref-assets-head h3{margin:0;font-size:15px;color:#263b30}
.ref-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}
.ref-card{display:flex;align-items:center;gap:12px;padding:10px 12px;border:1px solid #e4ebe7;border-radius:8px;background:#f8faf9}
.ref-thumb{flex:none}
.ref-thumb :deep(img),.ref-thumb :deep(.brand-image),.ref-empty{width:46px;height:62px;object-fit:cover;border-radius:6px}
.ref-empty{display:grid;place-items:center;background:#e5ece8;color:#637269;font-size:11px}
.ref-info{min-width:0;display:flex;flex-direction:column;gap:2px}
.ref-info strong{font-size:13px;color:#263b30}
.ref-info small{font-size:12px;color:#637269}
.ref-info .el-button{align-self:flex-start;padding:0;margin-top:2px}
.ref-link{font-size:12px;color:var(--el-color-primary);text-decoration:none;margin-top:2px}
.ref-link:hover{text-decoration:underline}
.ref-hint{color:#8a978f!important}
.action-card{border-top:1px solid #e3e8e5;padding:12px 0}
.action-card.is-expanded{background:#fbfdfb;margin:0 -15px;padding:14px 15px;border-radius:8px}
.compact-row{cursor:pointer;gap:12px}
.compact-thumb{flex:none;cursor:pointer}
.compact-thumb :deep(img),.compact-thumb .empty{width:38px;height:52px;object-fit:cover;border-radius:5px}
.compact-main{flex:1;min-width:0}
.compact-right{display:flex;align-items:center;gap:10px;flex:none}
.action-detail{margin-top:12px;padding-top:10px;border-top:1px dashed #dce3df}
.spec-pill{font-size:11px;padding:1px 6px;border-radius:4px;font-family:monospace}
.spec-pill.is-ok{background:#edf7f0;color:#1e7e45}
.spec-pill.is-warn{background:#fff4e5;color:#b45309}
.spec-warning-bar{margin:8px 0;padding:8px 10px;background:#fff7e6;border:1px solid #ffd591;border-radius:6px;font-size:12px;color:#874d00}
.frame-empty-hint{font-size:11px;color:#8a978f}
.advanced-ops{margin-top:10px;padding:8px 10px;background:#f7f9f8;border:1px solid #e5ebe8;border-radius:6px}
.advanced-body{margin-top:8px;display:flex;flex-direction:column;gap:8px}
.advanced-actions{display:flex;flex-wrap:wrap;gap:6px}
.advanced-actions .el-button{margin-left:0}
.advanced-meta{display:flex;flex-direction:column;gap:2px}
.trigger-box{background:#fff;border:1px solid #dce3df;border-radius:12px;padding:14px 16px;margin-bottom:16px}
.trigger-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}
.trigger-item{display:flex;flex-direction:column;gap:6px}
.trigger-item label{font-size:12px;font-weight:600;color:#263b30}
.video-lib-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));gap:12px;max-height:58vh;overflow:auto}
.video-lib-card{display:flex;gap:10px;padding:10px;border:1px solid #dce3df;border-radius:8px;background:#fafbfa;align-items:center}
.video-lib-thumb{flex:none;cursor:pointer}
.video-lib-thumb :deep(img),.video-lib-thumb .empty{width:46px;height:64px;object-fit:cover;border-radius:5px}
.video-lib-info{min-width:0;display:flex;flex-direction:column;gap:4px}
.video-lib-info strong{font-size:13px;color:#263b30;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.video-lib-actions{display:flex;align-items:center;gap:8px}
.history-list{display:flex;flex-direction:column;gap:12px}
.history-card{border:1px solid #dce3df;border-radius:10px;padding:12px 14px;background:#fafbfa;display:flex;flex-direction:column;gap:8px}
.history-head{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}
.history-actions-summary{display:flex;flex-wrap:wrap;gap:6px}
.history-foot{display:flex;justify-content:flex-end}
.action-title-line{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.awake-badge{font-size:11px;padding:2px 8px;border-radius:999px;background:#e6f4ea;color:#1e6f43;font-weight:500}
.sleep-badge{font-size:11px;padding:2px 8px;border-radius:999px;background:#eef6ff;color:#2f6fd6;font-weight:500}
.default-fallback-badge{font-size:11px;padding:2px 8px;border-radius:999px;background:#fff7e6;color:#b45309;font-weight:500}
.readiness-line{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-top:6px}
.ready-pill{font-size:11px;padding:1px 6px;border-radius:4px;line-height:1.5}
.ready-pill.is-ok{background:#edf7f0;color:#1e7e45}
.ready-pill.is-miss{background:#fff4e5;color:#b45309}
.code-inline{margin-left:4px;display:inline!important}
.group-empty{font-size:13px;color:#7b8492;margin:8px 0 2px}
.library-list{display:flex;flex-wrap:wrap;gap:8px}
.compare-tip{margin:0 0 12px;color:#52645a;font-size:13px}
.dict-manage-link{color:#409eff;text-decoration:none;margin-left:6px}
.dict-manage-link:hover{text-decoration:underline}
.dict-opt-row{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%}
.dict-opt-right{display:flex;align-items:center;gap:6px}
.dict-opt-right code{font-size:12px;color:#64748b;background:#f1f5f9;padding:0 5px;border-radius:4px}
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
