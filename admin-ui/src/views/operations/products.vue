<template>
  <section class="product-page">
    <header class="page-heading">
      <h1>商品管理</h1>
      <el-button v-if="editable" type="primary" @click="openEditor()">新增商品</el-button>
    </header>

    <el-card v-if="appCfgSupported" shadow="never" style="margin-bottom: 16px;">
      <div style="display:flex;flex-wrap:wrap;align-items:center;gap:16px;justify-content:space-between;">
        <div style="display:flex;align-items:center;gap:12px;">
          <span style="font-weight:600;">小程序商城入口开关：</span>
          <el-switch v-model="appCfg.shopEnabled" :disabled="!editable || appCfgSaving"
            active-text="显示商城" inactive-text="隐藏商城" @change="saveAppCfg"/>
        </div>
        <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">
          <el-input v-model="appCfg.weidianAppId" :disabled="!editable || appCfgSaving" size="small"
            placeholder="微店小程序 AppID（留空则复制淘宝链接）" style="width:260px" maxlength="32"/>
          <el-input v-model="appCfg.weidianPath" :disabled="!editable || appCfgSaving" size="small"
            placeholder="微店默认页面路径（选填）" style="width:200px" maxlength="256"/>
          <el-button v-if="editable" size="small" type="primary" :loading="appCfgSaving" @click="saveAppCfg">保存配置</el-button>
        </div>
      </div>
    </el-card>

    <div class="filters-box">
      <div class="status-tabs">
        <el-radio-group v-model="filters.status" @change="search">
          <el-radio-button value="">全部</el-radio-button>
          <el-radio-button value="enabled">已上架</el-radio-button>
          <el-radio-button value="disabled">已下架</el-radio-button>
        </el-radio-group>
        <el-checkbox v-model="onlyMissingWeidian" border size="small">
          仅看未配微店 Path<span v-if="missingWeidianCount" class="missing-count">（{{ missingWeidianCount }}）</span>
        </el-checkbox>
      </div>
      <el-form inline class="filters-form" @submit.prevent="search">
        <el-form-item label="商品名称 / ID / IP 编码">
          <el-input v-model="filters.q" clearable placeholder="输入名称、ID 或 IP 编码" maxlength="80" @input="debouncedSearch" @clear="search"/>
        </el-form-item>
        <el-form-item label="城市">
          <el-select v-model="filters.city" clearable placeholder="全部城市" class="filter-select" @change="search">
            <el-option v-for="city in cities" :key="city.code" :label="city.name" :value="city.code"/>
          </el-select>
        </el-form-item>
        <el-form-item label="品牌 IP">
          <el-select v-model="filters.brandIpId" clearable filterable placeholder="全部品牌 IP" class="brand-filter" @change="search">
            <el-option v-for="brand in brands" :key="brand.brandIpId" :label="brandLabel(brand)" :value="brand.brandIpId"/>
          </el-select>
        </el-form-item>
        <el-form-item v-if="filters.ipCode" label="精确 IP 编码">
          <el-input v-model="filters.ipCode" clearable maxlength="64" @clear="search"/>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit">搜索</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <el-alert v-if="listError" :title="listError" type="error" show-icon :closable="false">
      <el-button link type="primary" @click="loadList">重新加载</el-button>
    </el-alert>
    <el-table v-loading="loading" :data="displayedItems" row-key="id" border stripe
      :empty-text="listError?'商品列表暂不可用':onlyMissingWeidian?'当前页商品均已配置微店 Path':'暂无符合条件的商品'">
      <el-table-column label="封面" width="76" align="center">
        <template #default="{row}">
          <el-popover trigger="hover" placement="right" :show-after="120" :hide-after="80" :width="340" :disabled="!imageSrc(row.coverImageUrl)">
            <template #reference>
              <el-image class="product-cover" :src="imageSrc(row.coverImageUrl)" :alt="row.title+'封面'" lazy fit="contain">
                <template #error><span class="image-missing">图不可用</span></template>
              </el-image>
            </template>
            <el-image :src="imageSrc(row.coverImageUrl)" fit="contain" style="width:100%;max-height:380px;display:block" />
          </el-popover>
        </template>
      </el-table-column>
      <el-table-column label="商品名称 / ID" min-width="180">
        <template #default="{row}">
          <div class="title-line">
            <el-button link type="primary" class="title-link" @click="openDetails(row.id)">{{ row.title }}</el-button>
            <el-tag v-if="row.badge" size="small" type="warning" effect="plain" class="badge-tag">{{ row.badge }}</el-tag>
          </div>
          <div class="legacy-code">ID {{ row.id }}</div>
        </template>
      </el-table-column>
      <el-table-column label="IP 编码" min-width="155">
        <template #default="{row}">
          <template v-if="linkedBrand(row)">
            <el-button v-if="canReadBrand" link type="primary" @click="goToBrandIp(row.resolvedBrandIpId)">
              {{ brandCode(row) }}
            </el-button>
            <span v-else>{{ brandCode(row) }}</span>
            <div v-if="!row.brandIpId" class="legacy-code">编码匹配 · 未绑定</div>
            <div v-if="row.ipCode&&row.ipCode!==brandCode(row)" class="legacy-code">IP 编码 {{ row.ipCode }}</div>
          </template>
          <template v-else-if="row.ipCode">
            <span>{{ row.ipCode }}</span>
            <div class="legacy-code">未关联品牌 IP</div>
          </template>
          <span v-else class="muted">未关联品牌 IP</span>
        </template>
      </el-table-column>
      <el-table-column label="微信小店 / 微店" min-width="170">
        <template #default="{row}">
          <template v-if="row.wxStoreProductId">
            <el-tooltip :content="'微信小店商品 ID：' + row.wxStoreProductId" placement="top">
              <div class="weidian-cell">
                <el-tag size="small" type="success" effect="plain">微信小店 ✓</el-tag>
                <span class="weidian-path-preview">{{ row.wxStoreProductId }}</span>
              </div>
            </el-tooltip>
          </template>
          <template v-else-if="row.weidianPath">
            <el-tooltip :content="row.weidianPath" placement="top">
              <div class="weidian-cell">
                <el-tag size="small" type="success" effect="plain">微店 ✓</el-tag>
                <span class="weidian-path-preview">{{ row.weidianPath }}</span>
              </div>
            </el-tooltip>
          </template>
          <div v-else class="weidian-empty">
            <el-button v-if="editable" link type="primary" size="small" @click="openEditor(row.id)">+ 配置小店 ID</el-button>
            <span v-else class="muted">未配置</span>
            <div v-if="row.purchaseUrl" class="legacy-code">兜底：淘宝</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="cityName" label="城市" width="76"/>
      <el-table-column label="金额" width="112" align="right">
        <template #default="{row}">
          <div>{{ money(row.price) }}</div>
          <div v-if="row.originalPrice!=null" class="original-price">{{ money(row.originalPrice) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="销量" width="85" align="right">
        <template #default="{row}">{{ count(row.sales) }}</template>
      </el-table-column>
      <el-table-column label="库存" width="85" align="right">
        <template #default="{row}">{{ count(row.stock) }}</template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="68" align="right"/>
      <el-table-column label="状态" :width="editable?130:94">
        <template #default="{row}">
          <el-tag :type="row.enabled?'success':'info'">{{ statusText(row) }}</el-tag>
          <el-button v-if="editable" link :type="row.enabled?'danger':'primary'" class="status-action"
            :loading="changingStatus===row.id" :disabled="deleting||!!changingStatus"
            @click="changeStatus(row)">{{ row.enabled?'下架':'上架' }}</el-button>
        </template>
      </el-table-column>
      <el-table-column label="操作" :width="editable?175:100" fixed="right">
        <template #default="{row}">
          <el-button link type="primary" @click="openDetails(row.id)">详情</el-button>
          <template v-if="editable">
            <el-button link type="primary" @click="openEditor(row.id)">编辑</el-button>
            <el-button link type="danger" :disabled="deleting||!!changingStatus" @click="remove(row)">删除</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <footer class="pagination">
      <span>共 {{ total }} 件商品</span>
      <el-pagination v-model:current-page="page" :page-size="pageSize" :total="total"
        layout="prev,pager,next" @current-change="loadList"/>
    </footer>

    <el-drawer v-model="detailOpen" title="商品详情" size="min(640px,96vw)" destroy-on-close>
      <el-skeleton v-if="detailLoading" :rows="6" animated/>
      <el-alert v-else-if="detailError" :title="detailError" type="error" show-icon :closable="false">
        <el-button link type="primary" @click="loadDetail">重新加载</el-button>
      </el-alert>
      <template v-else-if="detail">
        <div class="detail-heading">
          <h2>{{ detail.title }}</h2><el-tag :type="detail.enabled?'success':'info'">{{ statusText(detail) }}</el-tag>
        </div>
        <el-descriptions :column="2" border class="detail-data">
          <el-descriptions-item label="品牌 IP">
            <template v-if="linkedBrand(detail)">
              <el-button v-if="canReadBrand" link type="primary" @click="goToBrandIp(detail.resolvedBrandIpId)">{{ linkedBrand(detail).name }} · {{ brandCode(detail) }}</el-button>
              <span v-else>{{ linkedBrand(detail).name }} · {{ brandCode(detail) }}</span>
              <div v-if="!detail.brandIpId" class="legacy-code">编码匹配 · 未绑定</div>
            </template>
            <span v-else>未关联品牌 IP</span>
          </el-descriptions-item>
          <el-descriptions-item label="IP 编码">{{ detail.ipCode||'未配置' }}</el-descriptions-item>
          <el-descriptions-item label="商品 ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="城市">{{ detail.cityName }} · {{ detail.cityCode }}</el-descriptions-item>
          <el-descriptions-item label="金额">{{ money(detail.price) }}</el-descriptions-item>
          <el-descriptions-item label="划线原价">{{ detail.originalPrice!=null?money(detail.originalPrice):'未配置' }}</el-descriptions-item>
          <el-descriptions-item label="卖点角标">{{ detail.badge||'未配置' }}</el-descriptions-item>
          <el-descriptions-item label="销量">{{ count(detail.sales) }}</el-descriptions-item>
          <el-descriptions-item label="库存">{{ count(detail.stock) }}</el-descriptions-item>
          <el-descriptions-item label="排序">{{ detail.sortOrder }}</el-descriptions-item>
          <el-descriptions-item label="规格尺寸">{{ detail.spec||'未配置' }}</el-descriptions-item>
          <el-descriptions-item label="商品描述" :span="2"><span class="description">{{ detail.description||'未配置' }}</span></el-descriptions-item>
          <el-descriptions-item label="微信小店商品 ID" :span="2">
            <div v-if="detail.wxStoreProductId" class="copy-path-row">
              <code>{{ detail.wxStoreProductId }}</code>
              <el-button link type="primary" size="small" @click="copyText(detail.wxStoreProductId,'微信小店商品 ID')">复制</el-button>
            </div>
            <span v-else class="muted">未配置</span>
          </el-descriptions-item>
          <el-descriptions-item label="微信微店商品 Path" :span="2">
            <div v-if="detail.weidianPath" class="copy-path-row">
              <code>{{ detail.weidianPath }}</code>
              <el-button link type="primary" size="small" @click="copyText(detail.weidianPath,'微店商品 Path')">复制</el-button>
            </div>
            <span v-else class="muted">未配置（跳转微店默认页或回退淘宝链接）</span>
          </el-descriptions-item>
          <el-descriptions-item label="淘宝跳转链接" :span="2">
            <a v-if="httpsLink(detail.purchaseUrl)" :href="detail.purchaseUrl" target="_blank" rel="noopener noreferrer">{{ detail.purchaseUrl }}</a>
            <span v-else>未配置</span>
          </el-descriptions-item>
        </el-descriptions>
        <div class="detail-images">
          <figure>
            <figcaption>封面图</figcaption>
            <el-image :src="imageSrc(detail.coverImageUrl)" :alt="detail.title+'封面图'" fit="contain">
              <template #error><span class="image-missing">封面图不可用</span></template>
            </el-image>
            <a v-if="imageSrc(detail.coverImageUrl)" class="image-url" :href="imageSrc(detail.coverImageUrl)"
              target="_blank" rel="noopener noreferrer">{{ detail.coverImageUrl }}</a>
          </figure>
          <figure>
            <figcaption>详情图</figcaption>
            <el-image :src="imageSrc(detail.detailImageUrl)" :alt="detail.title+'详情图'" fit="contain">
              <template #error><span class="image-missing">详情图不可用</span></template>
            </el-image>
            <a v-if="imageSrc(detail.detailImageUrl)" class="image-url" :href="imageSrc(detail.detailImageUrl)"
              target="_blank" rel="noopener noreferrer">{{ detail.detailImageUrl }}</a>
          </figure>
        </div>
        <div v-if="detail.galleryImages&&detail.galleryImages.length" class="detail-gallery">
          <h3>轮播图（{{ detail.galleryImages.length }} 张）</h3>
          <div class="detail-images">
            <figure v-for="(url,idx) in detail.galleryImages" :key="idx">
              <figcaption>轮播图 {{ idx+1 }}</figcaption>
              <el-image :src="imageSrc(url)" :alt="detail.title+'轮播图'+(idx+1)" fit="contain">
                <template #error><span class="image-missing">轮播图不可用</span></template>
              </el-image>
              <a v-if="imageSrc(url)" class="image-url" :href="imageSrc(url)" target="_blank" rel="noopener noreferrer">{{ url }}</a>
            </figure>
          </div>
        </div>
      </template>
      <template #footer>
        <el-button @click="detailOpen=false">关闭</el-button>
        <el-button v-if="editable&&detail" type="primary" @click="editFromDetail">编辑商品</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="editorOpen" :title="editingId?'编辑商品':'新增商品'" width="min(720px,96vw)"
      :before-close="closeEditor" :close-on-click-modal="false" destroy-on-close>
      <el-skeleton v-if="editorLoading" :rows="6" animated/>
      <el-form v-else-if="editorReady" label-position="top" @submit.prevent="saveProduct">
        <div class="form-section-title">1. 基础信息</div>
        <div class="form-grid">
          <el-form-item label="商品名称" required>
            <el-input v-model="form.title" maxlength="80"/>
          </el-form-item>
          <el-form-item label="关联品牌 IP">
            <el-select v-model="form.brandIpId" clearable filterable
              placeholder="选择已有品牌 IP" class="field" @change="onBrandIpChange">
              <el-option v-if="form.brandIpId&&!brandById.has(form.brandIpId)" label="原关联品牌 IP 不可用"
                :value="form.brandIpId" disabled/>
              <el-option v-for="brand in brands" :key="brand.brandIpId" :label="brandLabel(brand)" :value="brand.brandIpId"/>
            </el-select>
          </el-form-item>
          <el-form-item label="IP 编码（字典管理）">
            <el-select v-model="form.ipCodeDictId" clearable filterable placeholder="从字典管理选择 IP 编码（未配置可留空）" class="field" @change="onIpCodeDictChange">
              <el-option v-for="opt in ipCodeDictOptions" :key="opt.dictCode" :label="opt.name ? opt.value + ' · ' + opt.name : opt.value" :value="opt.dictCode"/>
            </el-select>
          </el-form-item>
          <el-form-item label="城市" required>
            <el-select v-model="form.cityCode" placeholder="选择所属城市" class="field">
              <el-option v-for="city in cities" :key="city.code" :label="city.name+' · '+city.code" :value="city.code"/>
            </el-select>
          </el-form-item>
        </div>

        <div class="form-section-title">2. 购买跳转（微信小店）</div>
        <el-form-item label="微信小店商品 ID">
          <el-input v-model="form.wxStoreProductId" clearable maxlength="64" placeholder="如：10001780481827"/>
          <small class="field-hint">填写微信小店商品列表中的纯数字商品 ID 后，小程序点击购买将直接拉起微信小店该商品详情页。</small>
        </el-form-item>

        <div class="form-section-title">3. 价格与展示</div>
        <div class="form-grid">
          <el-form-item label="金额（元）" required>
            <el-input-number v-model="form.price" :min="0.01" :max="999999.99" :precision="2" :step="1" controls-position="right" class="field"/>
          </el-form-item>
          <el-form-item label="划线原价（元）">
            <el-input-number v-model="form.originalPrice" :min="0.01" :max="999999.99" :precision="2" :step="1" controls-position="right"
              placeholder="未配置" class="field"/>
          </el-form-item>
          <el-form-item label="卖点角标 / 标签">
            <el-input v-model="form.badge" clearable maxlength="20" placeholder="如：新品、限量、热卖"/>
          </el-form-item>
          <el-form-item label="规格尺寸">
            <el-input v-model="form.spec" clearable maxlength="120" placeholder="如：高约 15cm · 亲肤短毛绒"/>
          </el-form-item>
          <el-form-item label="销量">
            <el-input-number v-model="form.sales" :min="0" :max="countLimit" :precision="0" controls-position="right"
              placeholder="未配置" class="field"/>
          </el-form-item>
          <el-form-item label="库存">
            <el-input-number v-model="form.stock" :min="0" :max="countLimit" :precision="0" controls-position="right"
              placeholder="未配置" class="field"/>
          </el-form-item>
          <el-form-item label="排序" required>
            <el-input-number v-model="form.sortOrder" :min="0" :max="countLimit" :precision="0" controls-position="right" class="field"/>
          </el-form-item>
        </div>
        <p v-if="!editingId" class="field-note">新增商品默认为下架，可在列表上架。</p>
        <p class="field-note">销量和库存由运营手工维护，留空则显示「未配置」。</p>

        <div class="form-section-title">4. 图文素材</div>
        <el-form-item label="商品描述">
          <el-input v-model="form.description" type="textarea" :rows="3" :maxlength="descriptionLimit" show-word-limit/>
        </el-form-item>
        <el-form-item label="封面图" required>
          <ProductImageField v-model="form.coverImageUrl" label="封面图" :preview-url="imageSrc(form.coverImageUrl.trim())" :disabled="saving"
            @uploading="uploading.cover=$event"/>
        </el-form-item>
        <el-form-item label="详情图" required>
          <ProductImageField v-model="form.detailImageUrl" label="详情图" :preview-url="imageSrc(form.detailImageUrl.trim())" :disabled="saving"
            @uploading="uploading.detail=$event"/>
        </el-form-item>
        <el-form-item label="多张轮播图（选填，最多 10 张）">
          <div class="gallery-editor">
            <div v-for="(_,idx) in form.galleryImages" :key="idx" class="gallery-row">
              <ProductImageField v-model="form.galleryImages[idx]" :label="'轮播图'+(idx+1)"
                :preview-url="imageSrc((form.galleryImages[idx]||'').trim())" :disabled="saving"
                @uploading="setGalleryUploading(idx,$event)"/>
              <el-button :disabled="editorBusy||idx===0" @click="moveGallery(idx,-1)">上移</el-button>
              <el-button :disabled="editorBusy||idx===form.galleryImages.length-1" @click="moveGallery(idx,1)">下移</el-button>
              <el-button type="danger" plain :disabled="editorBusy" @click="removeGallery(idx)">移除</el-button>
            </div>
            <el-button v-if="form.galleryImages.length<galleryLimit" plain :disabled="saving" @click="addGallery">+ 添加轮播图</el-button>
          </div>
        </el-form-item>
      </el-form>
      <el-alert v-if="editorError" :title="editorError" type="error" show-icon :closable="false">
        <el-button v-if="editingId&&(!editorReady||stale)" link type="primary" @click="reloadEditor">读取最新商品</el-button>
      </el-alert>
      <template #footer>
        <el-button :disabled="editorBusy" @click="closeEditor(()=>editorOpen=false)">取消</el-button>
        <el-button type="primary" :disabled="!editorReady||editorBusy||stale||(!!editingId&&!dirty)" :loading="saving" @click="saveProduct">
          保存商品
        </el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import { buildIpCodeOptions, fetchShopIpCodeDict } from '@/constants/ipCodeDict'
import useUserStore from '@/store/modules/user'
import ProductImageField from './components/ProductImageField.vue'

const route = useRoute(), router = useRouter()
function goToBrandIp(id){
  router.push({ path: '/brand-ips/list', query: { brandIpId: id } })
}

const endpoint = '/shop/products'
const pageSize = 20
const countLimit = 2147483647
const descriptionLimit = 500
const galleryLimit = 10
const imageHosts = new Set(['assets.xinchengip.com','bird.xinchengip.com','api.xinchengip.com'])
const staticImage = /^\/assets\/[A-Za-z0-9][A-Za-z0-9_./-]*\.(png|jpe?g|webp|avif)$/
const uploadedImage = /^\/(?:test\/)?bird\/v1\/oss\/uploads\/[a-f0-9]{32}\.(png|jpe?g|webp|avif)$/
const editable = computed(() => useUserStore().permissions.includes('content:edit'))
const canReadBrand = computed(() => useUserStore().permissions.includes('brand:read'))
const itemPath = id => endpoint+'/'+encodeURIComponent(id)
const money = price => '¥'+Number(price).toFixed(2)
const count = number => number ?? '未配置'
const statusText = product => product.enabled ? '已上架' : '已下架'
const brandLabel = brand => brand.code ? brand.name+' · '+brand.code : brand.name
function httpsLink(value){
  if(typeof value!=='string'||!/^https:\/\/[^\s]+$/i.test(value)) return false
  try{
    const url = new URL(value)
    return url.protocol==='https:'&&!url.username&&!url.password
  }catch{return false}
}
function imageSrc(value){
  if(typeof value!=='string'||value.length>1024||value.includes('..')) return ''
  if(staticImage.test(value)&&!value.includes('//')) return value
  if(!httpsLink(value)) return ''
  const url = new URL(value)
  const path = url.pathname
  return imageHosts.has(url.hostname)&&!url.port&&!url.search&&!url.hash&&!path.includes('//')&&
    (staticImage.test(path)||uploadedImage.test(path)) ? value : ''
}

const emptyFilters = () => ({q:'',city:'',status:'',brandIpId:'',ipCode:''})
const filters = reactive(emptyFilters())
const appCfg = reactive({ shopEnabled: false, weidianAppId: '', weidianPath: '' })
const appCfgSupported = ref(false)
const appCfgSaving = ref(false)
async function loadAppCfg(){
  try{
    const res = await api('/app-config')
    if(res){
      appCfgSupported.value = true
      appCfg.shopEnabled = !!res.shopEnabled
      appCfg.weidianAppId = res.weidianAppId || ''
      appCfg.weidianPath = res.weidianPath || ''
    }
  }catch(_){
    appCfgSupported.value = false
  }
}
async function saveAppCfg(){
  if(!editable.value || appCfgSaving.value) return
  appCfgSaving.value = true
  try{
    const res = await api('/app-config',{method:'PUT',body:{
      shopEnabled: appCfg.shopEnabled,
      weidianAppId: appCfg.weidianAppId.trim(),
      weidianPath: appCfg.weidianPath.trim()
    }})
    appCfg.shopEnabled = !!res.shopEnabled
    appCfg.weidianAppId = res.weidianAppId || ''
    appCfg.weidianPath = res.weidianPath || ''
    ElMessage.success('小程序商城配置已更新（约 30 秒内生效）')
  }catch(e){
    ElMessage.error(e.message || '保存配置失败')
    await loadAppCfg()
  }finally{
    appCfgSaving.value = false
  }
}
loadAppCfg()
let applied = emptyFilters()
const page = ref(1), total = ref(0), items = ref([]), cities = ref([]), ipCodes = ref([])
const onlyMissingWeidian = ref(false)
const missingWeidianCount = computed(() => items.value.filter(item => !item.weidianPath).length)
const displayedItems = computed(() => onlyMissingWeidian.value ? items.value.filter(item => !item.weidianPath) : items.value)
const brands = computed(() => ipCodes.value.filter(option => option.brandIpId))
const brandById = computed(() => new Map(brands.value.map(brand => [brand.brandIpId,brand])))
const linkedBrand = product => brandById.value.get(product.resolvedBrandIpId)
const brandCode = product => product.brandIpCode || linkedBrand(product)?.code
const loading = ref(false), listError = ref(''), deleting = ref(false), changingStatus = ref('')
let listRequest = 0

async function loadList(){
  const request = ++listRequest
  loading.value = true
  listError.value = ''
  try{
    const params = new URLSearchParams({page:String(page.value),pageSize:String(pageSize)})
    for(const [key,value] of Object.entries(applied)) if(value) params.set(key,value)
    const result = await api(endpoint+'?'+params)
    if(request!==listRequest) return
    total.value = result.total
    cities.value = result.cities
    if(Array.isArray(result.ipCodes)) ipCodes.value = result.ipCodes
    const lastPage = Math.max(1,Math.ceil(total.value/pageSize))
    if(page.value>lastPage){
      page.value = lastPage
      return loadList()
    }
    items.value = result.items
  }catch(error){
    if(request===listRequest){
      listError.value = error.message
      items.value = []
      total.value = 0
    }
  }finally{
    if(request===listRequest) loading.value = false
  }
}

let searchTimer = null
function search(){
  clearTimeout(searchTimer)
  applied = {...filters,q:filters.q.trim()}
  page.value = 1
  loadList()
}
function debouncedSearch(){
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => search(), 350)
}
function reset(){
  clearTimeout(searchTimer)
  onlyMissingWeidian.value = false
  const {q,ipCode,brandIpId,...others} = route.query
  if(q||ipCode||brandIpId){
    router.replace({path:route.path,query:others})
    return
  }
  Object.assign(filters,emptyFilters())
  search()
}
async function copyText(value, label = '内容'){
  try{
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制' + label)
  }catch{
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

const detailOpen = ref(false), detailLoading = ref(false), detailError = ref(''), detail = ref(null), detailId = ref('')
let detailRequest = 0
function openDetails(id){
  detailId.value = id
  detailOpen.value = true
  loadDetail()
}
async function loadDetail(){
  const request = ++detailRequest
  detail.value = null
  detailError.value = ''
  detailLoading.value = true
  try{
    const result = await api(itemPath(detailId.value))
    if(request===detailRequest) detail.value = result
  }catch(error){
    if(request===detailRequest) detailError.value = error.message
  }finally{
    if(request===detailRequest) detailLoading.value = false
  }
}
function editFromDetail(){
  detailOpen.value = false
  openEditor(detailId.value)
}

const blank = () => ({
  id:'',title:'',cityCode:'',description:'',price:null,originalPrice:null,badge:'',spec:'',
  galleryImages:[],ipCode:'',ipCodeDictId:null,brandIpId:'',sales:null,stock:null,
  coverImageUrl:'',detailImageUrl:'',purchaseUrl:'',weidianPath:'',wxStoreProductId:'',sortOrder:0
})
const ipCodeDictList = ref([])
const ipCodeDictOptions = computed(() => buildIpCodeOptions(ipCodeDictList.value, cities.value.find(c => c.code === form.value.cityCode)?.name || ''))
function onIpCodeDictChange(dictCode){
  if(!dictCode){ form.value.ipCodeDictId = null; form.value.ipCode = ''; return }
  const hit = ipCodeDictList.value.find(item => item.dictCode === dictCode)
  if(hit) form.value.ipCode = hit.code
}
const form = ref(blank()), editingId = ref(''), original = ref(''), editingVersion = ref(null)
const originalBrandIpId = ref('')
const editorOpen = ref(false), editorLoading = ref(false), editorReady = ref(false), editorError = ref('')
const saving = ref(false), stale = ref(false), uploading = reactive({cover:false,detail:false,gallery:{}})
const editorBusy = computed(() => saving.value||uploading.cover||uploading.detail||Object.values(uploading.gallery).some(Boolean))
const dirty = computed(() => editorReady.value&&JSON.stringify(form.value)!==original.value)
let editorRequest = 0

function setGalleryUploading(index,state){ uploading.gallery[index] = state }
function addGallery(){ if(form.value.galleryImages.length<galleryLimit) form.value.galleryImages.push('') }
function removeGallery(index){
  if(editorBusy.value) return
  form.value.galleryImages.splice(index,1)
}
function moveGallery(index,delta){
  const next = index + delta
  if(editorBusy.value||next<0||next>=form.value.galleryImages.length) return
  const list = form.value.galleryImages
  const [image] = list.splice(index,1)
  list.splice(next,0,image)
}

function applyForm(product = blank()){
  const values = blank()
  for(const key of Object.keys(values)) values[key] = product[key] ?? values[key]
  values.cityCode = values.cityCode.toUpperCase()
  values.ipCode = (values.ipCode || '').trim()
  values.ipCodeDictId = product.ipCodeDictId || null
  values.galleryImages = Array.isArray(product.galleryImages) ? [...product.galleryImages] : []
  form.value = values
  editingVersion.value = product.version
  originalBrandIpId.value = values.brandIpId
  original.value = JSON.stringify(values)
  uploading.gallery = {}
  editorReady.value = true
}
function openEditor(id = ''){
  editingId.value = id
  editorError.value = ''
  stale.value = false
  editorOpen.value = true
  fetchShopIpCodeDict().then(list => { ipCodeDictList.value = list })
  if(id) return loadEditor()
  ++editorRequest
  editorLoading.value = false
  applyForm()
}
async function loadEditor(){
  const request = ++editorRequest
  editorReady.value = false
  editorLoading.value = true
  editorError.value = ''
  try{
    const product = await api(itemPath(editingId.value))
    if(request!==editorRequest) return
    applyForm(product)
    stale.value = false
  }catch(error){
    if(request===editorRequest) editorError.value = error.message
  }finally{
    if(request===editorRequest) editorLoading.value = false
  }
}
async function confirmDiscard(){
  if(!dirty.value) return true
  try{
    await ElMessageBox.confirm('商品修改尚未保存。','未保存修改',{
      type:'warning',confirmButtonText:'放弃修改',cancelButtonText:'继续编辑'
    })
    return true
  }catch{return false}
}
async function closeEditor(done){
  if(editorBusy.value||!await confirmDiscard()) return
  ++editorRequest
  done()
}
async function reloadEditor(){
  if(!editorBusy.value&&await confirmDiscard()) await loadEditor()
}

function onBrandIpChange(id){
  const brand = brandById.value.get(id)
  if(!brand) return
  if(!form.value.ipCodeDictId && brand.ipCodeDictId){
    form.value.ipCodeDictId = brand.ipCodeDictId
    form.value.ipCode = brand.code || ''
  }
  if(!form.value.cityCode && brand.cityCode && cities.value.some(city => city.code===brand.cityCode)){
    form.value.cityCode = brand.cityCode
  }
}

function validate(product){
  if(product.id&&!/^[a-z0-9_-]{1,64}$/.test(product.id)) return '商品 ID 须为 1–64 位小写字母、数字、下划线或横线（新增时可留空自动生成）。'
  if(!product.title) return '请填写商品名称。'
  if(!product.cityCode) return '请选择所属城市。'
  if(!Number.isFinite(product.price)||product.price<=0) return '请填写大于 0 的金额。'
  if(product.originalPrice!=null&&(!Number.isFinite(product.originalPrice)||product.originalPrice<=0)) return '划线原价须大于 0。'
  if(product.ipCode&&!/^[A-Za-z0-9_-]{1,64}$/.test(product.ipCode)) return 'IP 编码须为 1–64 位字母、数字、下划线或横线（如 ZJ-HZ-GUIHUA）。'
  if(!Number.isInteger(product.sortOrder)||product.sortOrder<0) return '排序须为非负整数。'
  if(!imageSrc(product.coverImageUrl)||!imageSrc(product.detailImageUrl)) return '请上传封面图和详情图，或填写项目素材地址。'
  if(product.galleryImages.length>galleryLimit) return '轮播图最多配置 '+galleryLimit+' 张。'
  if(product.galleryImages.some(url=>!imageSrc(url))) return '轮播图请上传图片或填写有效的项目素材地址。'
  if(product.purchaseUrl&&!httpsLink(product.purchaseUrl)) return '淘宝跳转链接须使用 HTTPS。'
  if(product.wxStoreProductId && !/^[A-Za-z0-9_-]{1,64}$/.test(product.wxStoreProductId)) return '微信小店商品 ID 须为 1-64 位数字或字母（如 10001780481827）。'
  if(product.weidianPath){
    if(product.weidianPath.length>256) return '微店商品 Path 不能超过 256 个字符。'
    if(/^https?:\/\//i.test(product.weidianPath)) return '微店商品 Path 须为小程序页面路径（如 pages/item/index?itemId=...），请勿填写网页链接。'
  }
  return ''
}
async function saveProduct(){
  if(!editable.value||!editorReady.value||editorBusy.value||stale.value||(editingId.value&&!dirty.value)) return
  const product = {...form.value,galleryImages:form.value.galleryImages.map(url=>(url||'').trim()).filter(Boolean)}
  for(const key of ['id','title','description','badge','spec','ipCode','coverImageUrl','detailImageUrl','purchaseUrl','weidianPath','wxStoreProductId']) product[key] = (product[key]||'').trim()
  product.ipCodeDictId = product.ipCodeDictId || null
  product.ipCode = product.ipCodeDictId ? (ipCodeDictList.value.find(item => item.dictCode === product.ipCodeDictId)?.code || product.ipCode || null) : null
  editorError.value = validate(product)
  if(editorError.value) return
  saving.value = true
  if(editingId.value){
    product.expectedVersion = editingVersion.value
    if(product.brandIpId===originalBrandIpId.value) delete product.brandIpId
    else product.brandIpId ||= null
  }else{
    if(!product.id) delete product.id
    product.brandIpId ||= null
    product.enabled = false
  }
  product.purchaseUrl ||= null
  product.weidianPath ||= null
  product.wxStoreProductId ||= null
  if(product.originalPrice==='') product.originalPrice = null
  try{
    await api(editingId.value?itemPath(editingId.value):endpoint,{method:editingId.value?'PUT':'POST',body:product})
    editorOpen.value = false
    ElMessage.success(editingId.value?'商品已更新':'商品已新增')
    await loadList()
  }catch(error){
    stale.value = /VERSION_CONFLICT$/.test(error.code||'')
    editorError.value = stale.value?'商品已被其他人修改，请读取最新商品后编辑。':error.message
  }finally{
    saving.value = false
  }
}
async function changeStatus(product){
  if(!editable.value||deleting.value||changingStatus.value) return
  const enabled = !product.enabled
  const action = enabled?'上架':'下架'
  changingStatus.value = product.id
  try{
    await ElMessageBox.confirm('确定'+action+'「'+product.title+'」？',action+'商品',{
      confirmButtonText:action,cancelButtonText:'取消'
    })
    await api(itemPath(product.id)+'/status',{method:'PUT',body:{enabled,expectedVersion:product.version}})
    ElMessage.success('商品已'+action)
    await loadList()
  }catch(error){
    if(error==='cancel'||error==='close') return
    if(error.code==='SHOP_VERSION_CONFLICT'){
      ElMessage.warning('商品已被其他人修改，请核对最新状态后重试。')
      await loadList()
    }else{
      ElMessage.error(error.message)
    }
  }finally{
    changingStatus.value = ''
  }
}
async function remove(product){
  if(!editable.value||deleting.value||changingStatus.value) return
  deleting.value = true
  try{
    await ElMessageBox.confirm('删除「'+product.title+'」后，该商品将从商城和管理列表移除。','删除商品',{
      type:'warning',confirmButtonText:'删除商品',cancelButtonText:'取消'
    })
    await api(itemPath(product.id)+'?'+new URLSearchParams({expectedVersion:String(product.version)}),{method:'DELETE'})
    ElMessage.success('商品已删除')
    await loadList()
  }catch(error){
    if(error==='cancel'||error==='close') return
    ElMessage.error(error.message)
    if(/VERSION_CONFLICT$/.test(error.code||'')) await loadList()
  }finally{
    deleting.value = false
  }
}

const queryText = value => typeof value==='string'?value.trim():''
watch(() => [route.name,route.query.q,route.query.ipCode,route.query.brandIpId],([name,q,ipCode,brandIpId]) => {
  if(name!=='ShopProducts') return
  Object.assign(filters,emptyFilters(),{q:queryText(q),ipCode:queryText(ipCode),brandIpId:queryText(brandIpId)})
  search()
},{immediate:true})
onBeforeRouteLeave(() => !editorOpen.value||(!editorBusy.value&&confirmDiscard()))
</script>

<style scoped>
.product-page{padding:24px;min-height:calc(100vh - 84px);background:var(--el-bg-color);color:var(--el-text-color-primary)}
.page-heading,.pagination,.detail-heading{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}
.page-heading{margin-bottom:20px}
.page-heading h1,.detail-heading h2{margin:0;font-size:22px}
.filters-box{padding:14px 16px 4px;background:var(--el-fill-color-light);border:1px solid var(--el-border-color-light);border-radius:8px;margin-bottom:16px}
.status-tabs{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:12px}
.missing-count{color:#d97706;font-weight:600}
.filters-form :deep(.el-form-item){margin-bottom:10px}
.filter-select{width:136px}
.brand-filter{width:210px}
.title-line{display:flex;align-items:center;gap:6px;flex-wrap:wrap}
.title-link{padding:0;font-weight:600}
.weidian-cell{display:flex;flex-direction:column;align-items:flex-start;gap:4px;max-width:160px}
.weidian-path-preview{font-size:12px;color:var(--el-text-color-secondary);overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:100%;font-family:monospace}
.weidian-empty{display:flex;flex-direction:column;align-items:flex-start;gap:2px}
.copy-path-row{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.form-section-title{font-size:14px;font-weight:600;color:var(--el-text-color-primary);margin:14px 0 10px;padding-bottom:6px;border-bottom:1px solid var(--el-border-color-lighter)}
.form-section-title:first-child{margin-top:0}
.field-hint{display:block;color:var(--el-text-color-secondary);font-size:12px;line-height:1.6;margin-top:4px}
.pagination{margin-top:16px;color:var(--el-text-color-secondary);font-size:14px}
.el-alert{margin-bottom:12px}
.product-cover{width:48px;height:48px;display:block;border-radius:4px;background:var(--el-fill-color-light)}
.image-missing{height:100%;display:grid;place-items:center;color:var(--el-text-color-secondary);font-size:12px}
.detail-heading{margin-bottom:16px}
.detail-data{overflow-wrap:anywhere}
.detail-data a,.image-url{color:var(--el-color-primary)}
.image-url{overflow-wrap:anywhere;font-size:12px}
.description{white-space:pre-wrap}
.detail-images{display:grid;grid-template-columns:1fr 1fr;gap:16px;margin-top:16px}
.detail-images figure{margin:0;min-width:0}
.detail-images figcaption{margin-bottom:8px;font-weight:600}
.detail-images .el-image{width:100%;min-height:110px;padding:6px;background:var(--el-fill-color-light)}
.form-grid{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:0 14px}
.field{width:100%}
.field-note{font-size:13px;line-height:1.5;color:var(--el-text-color-regular)}
.field-note{margin:0 0 16px}
.title-cell{margin-right:6px}
.badge-tag{vertical-align:middle}
.muted{color:var(--el-text-color-secondary);font-size:12px}
.legacy-code{color:var(--el-text-color-secondary);font-size:12px;overflow-wrap:anywhere}
.status-action{margin-left:6px}
.original-price{color:var(--el-text-color-secondary);font-size:12px;text-decoration:line-through}
.detail-gallery{margin-top:18px}
.detail-gallery h3{margin:0 0 10px;font-size:15px}
.gallery-editor{width:100%;display:flex;flex-direction:column;gap:8px}
.gallery-row{display:flex;align-items:center;gap:6px}
.gallery-row .el-button{margin:0}
@media(max-width:620px){.product-page{padding:14px}.form-grid{grid-template-columns:1fr}.detail-images{grid-template-columns:1fr}.gallery-row{flex-wrap:wrap}}
</style>
