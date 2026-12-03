<template>
  <section class="product-page">
    <header class="page-heading">
      <h1>商品管理</h1>
      <el-button v-if="editable" type="primary" @click="openEditor()">新增商品</el-button>
    </header>

    <el-form inline class="filters" @submit.prevent="search">
      <el-form-item label="商品名称 / ID">
        <el-input v-model="filters.q" clearable placeholder="输入商品名称或 ID" maxlength="80"/>
      </el-form-item>
      <el-form-item label="城市">
        <el-select v-model="filters.city" clearable placeholder="全部城市" class="filter-select">
          <el-option v-for="city in cities" :key="city.code" :label="city.name" :value="city.code"/>
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" clearable placeholder="全部状态" class="filter-select">
          <el-option label="已上架" value="enabled"/>
          <el-option label="已下架" value="disabled"/>
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" native-type="submit">搜索</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>

    <el-alert v-if="listError" :title="listError" type="error" show-icon :closable="false">
      <el-button link type="primary" @click="loadList">重新加载</el-button>
    </el-alert>
    <el-table v-loading="loading" :data="items" row-key="id" border stripe
      :empty-text="listError?'商品列表暂不可用':'暂无符合条件的商品'">
      <el-table-column label="封面" width="80">
        <template #default="{row}">
          <el-image class="product-cover" :src="imageSrc(row.coverImageUrl)" :alt="row.title+'封面'" lazy fit="contain">
            <template #error><span class="image-missing">图不可用</span></template>
          </el-image>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="商品名称" min-width="150" show-overflow-tooltip/>
      <el-table-column prop="id" label="商品 ID" min-width="154" show-overflow-tooltip/>
      <el-table-column prop="cityName" label="城市" width="86"/>
      <el-table-column label="金额" width="105" align="right">
        <template #default="{row}">{{ money(row.price) }}</template>
      </el-table-column>
      <el-table-column label="销量" width="85" align="right">
        <template #default="{row}">{{ count(row.sales) }}</template>
      </el-table-column>
      <el-table-column label="库存" width="85" align="right">
        <template #default="{row}">{{ count(row.stock) }}</template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="68" align="right"/>
      <el-table-column label="状态" width="94">
        <template #default="{row}"><el-tag :type="row.enabled?'success':'info'">{{ statusText(row) }}</el-tag></template>
      </el-table-column>
      <el-table-column label="操作" :width="editable?175:100" fixed="right">
        <template #default="{row}">
          <el-button link type="primary" @click="openDetails(row.id)">详情</el-button>
          <template v-if="editable">
            <el-button link type="primary" @click="openEditor(row.id)">编辑</el-button>
            <el-button link type="danger" :disabled="deleting" @click="remove(row)">删除</el-button>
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
          <el-descriptions-item label="商品 ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="城市">{{ detail.cityName }} · {{ detail.cityCode }}</el-descriptions-item>
          <el-descriptions-item label="金额">{{ money(detail.price) }}</el-descriptions-item>
          <el-descriptions-item label="排序">{{ detail.sortOrder }}</el-descriptions-item>
          <el-descriptions-item label="销量">{{ count(detail.sales) }}</el-descriptions-item>
          <el-descriptions-item label="库存">{{ count(detail.stock) }}</el-descriptions-item>
          <el-descriptions-item label="商品描述" :span="2"><span class="description">{{ detail.description||'未配置' }}</span></el-descriptions-item>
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
        <div class="form-grid">
          <el-form-item label="商品 ID" required>
            <el-input v-model="form.id" :readonly="!!editingId" placeholder="小写字母、数字、横线或下划线" maxlength="64"/>
          </el-form-item>
          <el-form-item label="商品名称" required>
            <el-input v-model="form.title" maxlength="80"/>
          </el-form-item>
          <el-form-item label="城市" required>
            <el-select v-model="form.cityCode" placeholder="选择所属城市" class="field">
              <el-option v-for="city in cities" :key="city.code" :label="city.name+' · '+city.code" :value="city.code"/>
            </el-select>
          </el-form-item>
          <el-form-item label="金额（元）" required>
            <el-input-number v-model="form.price" :min="0.01" :max="999999.99" :precision="2" :step="1" controls-position="right" class="field"/>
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
          <el-form-item label="商城状态">
            <el-switch v-model="form.enabled" active-text="上架" inactive-text="下架"/>
            <span class="form-hint">保存后，商城按此状态展示。</span>
          </el-form-item>
        </div>
        <p class="field-note">销量和库存由运营手工维护。淘宝订单和库存不自动同步，留空则显示「未配置」。</p>
        <el-form-item label="商品描述">
          <el-input v-model="form.description" type="textarea" :rows="3" :maxlength="descriptionLimit" show-word-limit/>
        </el-form-item>
        <el-form-item label="淘宝跳转链接">
          <el-input v-model="form.purchaseUrl" type="url" placeholder="https://e.tb.cn/…" maxlength="2048"/>
        </el-form-item>
        <el-form-item label="封面图" required>
          <ProductImageField v-model="form.coverImageUrl" label="封面图" :preview-url="imageSrc(form.coverImageUrl.trim())" :disabled="saving"
            @uploading="uploading.cover=$event"/>
        </el-form-item>
        <el-form-item label="详情图" required>
          <ProductImageField v-model="form.detailImageUrl" label="详情图" :preview-url="imageSrc(form.detailImageUrl.trim())" :disabled="saving"
            @uploading="uploading.detail=$event"/>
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
import { computed, onMounted, reactive, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/operations'
import useUserStore from '@/store/modules/user'
import ProductImageField from './components/ProductImageField.vue'

const endpoint = '/shop/products'
const pageSize = 20
const countLimit = 2147483647
const descriptionLimit = 500
const imageHosts = new Set(['assets.xinchengip.com','bird.xinchengip.com','api.xinchengip.com'])
const staticImage = /^\/assets\/[A-Za-z0-9][A-Za-z0-9_./-]*\.(png|jpe?g|webp|avif)$/
const uploadedImage = /^\/(?:test\/)?bird\/v1\/oss\/uploads\/[a-f0-9]{32}\.(png|jpe?g|webp|avif)$/
const editable = computed(() => useUserStore().permissions.includes('content:edit'))
const itemPath = id => endpoint+'/'+encodeURIComponent(id)
const money = price => '¥'+Number(price).toFixed(2)
const count = number => number ?? '未配置'
const statusText = product => product.enabled ? '已上架' : '已下架'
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

const emptyFilters = () => ({q:'',city:'',status:''})
const filters = reactive(emptyFilters())
let applied = emptyFilters()
const page = ref(1), total = ref(0), items = ref([]), cities = ref([])
const loading = ref(false), listError = ref(''), deleting = ref(false)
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

function search(){
  applied = {...filters,q:filters.q.trim()}
  page.value = 1
  loadList()
}
function reset(){
  Object.assign(filters,emptyFilters())
  search()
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
  id:'',title:'',cityCode:'',description:'',price:null,sales:null,stock:null,
  coverImageUrl:'',detailImageUrl:'',purchaseUrl:'',sortOrder:0,enabled:false
})
const form = ref(blank()), editingId = ref(''), original = ref(''), editingVersion = ref(null)
const editorOpen = ref(false), editorLoading = ref(false), editorReady = ref(false), editorError = ref('')
const saving = ref(false), stale = ref(false), uploading = reactive({cover:false,detail:false})
const editorBusy = computed(() => saving.value||uploading.cover||uploading.detail)
const dirty = computed(() => editorReady.value&&JSON.stringify(form.value)!==original.value)
let editorRequest = 0

function applyForm(product = blank()){
  const values = blank()
  for(const key of Object.keys(values)) values[key] = product[key] ?? values[key]
  values.cityCode = values.cityCode.toUpperCase()
  form.value = values
  editingVersion.value = product.version
  original.value = JSON.stringify(values)
  editorReady.value = true
}
function openEditor(id = ''){
  editingId.value = id
  editorError.value = ''
  stale.value = false
  editorOpen.value = true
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

function validate(product){
  if(!/^[a-z0-9_-]{1,64}$/.test(product.id)) return '请填写有效的商品 ID。'
  if(!product.title) return '请填写商品名称。'
  if(!product.cityCode) return '请选择所属城市。'
  if(!Number.isFinite(product.price)||product.price<=0) return '请填写大于 0 的金额。'
  if(!Number.isInteger(product.sortOrder)||product.sortOrder<0) return '排序须为非负整数。'
  if(!imageSrc(product.coverImageUrl)||!imageSrc(product.detailImageUrl)) return '请上传封面图和详情图，或填写项目素材地址。'
  if(product.purchaseUrl&&!httpsLink(product.purchaseUrl)) return '淘宝跳转链接须使用 HTTPS。'
  return ''
}
async function saveProduct(){
  if(!editable.value||!editorReady.value||editorBusy.value||stale.value||(editingId.value&&!dirty.value)) return
  const product = {...form.value}
  for(const key of ['id','title','description','coverImageUrl','detailImageUrl','purchaseUrl']) product[key] = product[key].trim()
  editorError.value = validate(product)
  if(editorError.value) return
  saving.value = true
  if(editingId.value) product.expectedVersion = editingVersion.value
  product.purchaseUrl ||= null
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
async function remove(product){
  if(!editable.value||deleting.value) return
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

onMounted(loadList)
onBeforeRouteLeave(() => !editorOpen.value||(!editorBusy.value&&confirmDiscard()))
</script>

<style scoped>
.product-page{padding:24px;min-height:calc(100vh - 84px);background:var(--el-bg-color);color:var(--el-text-color-primary)}
.page-heading,.pagination,.detail-heading{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}
.page-heading{margin-bottom:20px}
.page-heading h1,.detail-heading h2{margin:0;font-size:22px}
.filters{padding:16px 16px 0;background:var(--el-fill-color-light);border:1px solid var(--el-border-color-light);border-radius:6px;margin-bottom:16px}
.filter-select{width:136px}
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
.form-hint,.field-note{font-size:13px;line-height:1.5;color:var(--el-text-color-regular)}
.form-hint{width:100%;margin-top:4px}
.field-note{margin:0 0 16px}
@media(max-width:620px){.product-page{padding:14px}.form-grid{grid-template-columns:1fr}.detail-images{grid-template-columns:1fr}}
</style>
