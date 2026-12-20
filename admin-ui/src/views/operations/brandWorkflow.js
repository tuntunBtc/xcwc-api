import { h } from 'vue'
import { ElMessageBox } from 'element-plus'
import BrandImage from './components/BrandImage.vue'

export function avatar(row) {
  const normal = row.expressions?.find(item => item.type === 'normal')
  return normal?.listed ? normal.assetId : ''
}

export function missing(row) {
  const result = []
  if (!row.name?.trim()) result.push('名称')
  if (!row.city?.trim()) result.push('城市')
  if (!avatar(row)) result.push('正常头像')
  return result
}

export const adoptionLabel = { new: '未开放', listed: '已开放', delisted: '已关闭' }
export function profileLabel(row) {
  return row.status === 'new' ? '未发布' : row.dirty ? '有修改待发布' : '已同步'
}
export function nestLabel(row) {
  if (!row.nest) return '未能读取'
  const { version, publishedVersion } = row.nest
  if (!version) return '未配置'
  if (version !== publishedVersion) return '互动待发布'
  return row.status === 'new' ? '等待资料发布' : '已同步'
}
export const nestDirty = row => row.nest?.version > row.nest?.publishedVersion

export function differences(row) {
  const old = row.official || {}
  const fields = [
    ['名称',old.name,row.name], ['城市',old.city,row.city],
    ['简介',old.description,row.description], ['头像',old.avatarAssetId,avatar(row),true],
    ['三视图',old.turnaroundAssetId,row.turnaroundAssetId,true],
    ['空窝背景',old.backgroundAssetId,row.backgroundAssetId,true]
  ]
  return fields.filter(([,a,b]) => (a || '') !== (b || ''))
}

function value(text, image) {
  return image && text ? h(BrandImage,{assetId:text}) : h('span',text || '—')
}
export async function confirmProfile(row, opening = false) {
  const first = row.status === 'new'
  if (!first && !row.official) throw Error('无法核对正式版，请刷新后重试。')
  const reopen = opening && !first
  const issues = missing(row)
  if (!reopen && issues.length) throw Error('请先补齐或启用' + issues.join('、'))
  const label = reopen ? '用正式版开放新领养' : opening ? '发布资料并开放新领养' : '发布资料'
  const copy = reopen ? '将使用当前正式版「' + row.official.name + '」，不会发布草稿。'
    : opening ? '首次发布并开放新领养。请先核对实体关联和领养码启用情况。'
      : '发布整份资料，新领养' + (row.status === 'listed' ? '保持开放。' : '仍然关闭，可先准备发码。')
  const note = []
  if (first) note.push('首次发布后编码锁定。')
  if (row.official?.expressionsChanged) note.push('表情配置有变化。')
  if (row.official?.animationChanged) note.push('待机动画有变化。')
  if (row.unmappedEntities) note.push(row.unmappedEntities + ' 个同编码实体未关联，请核对。')
  if (first && row.nest?.publishedVersion) note.push('已发布的互动将可读取。')
  const changes = differences(row)
  const grid = {display:'grid',gridTemplateColumns:'70px minmax(0,1fr) minmax(0,1fr)',gap:'10px',alignItems:'center',margin:'10px 0',overflowWrap:'anywhere'}
  const body = h('div',{style:{maxHeight:'60vh',overflow:'auto',overflowWrap:'anywhere'}},[
    h('strong',row.name + ' · ' + row.code),h('p',copy),
    ...(changes.length ? [h('div',{style:grid},['字段','正式版','草稿'].map(t=>h('b',t)))] : []),
    ...changes.map(([name,a,b,image])=>h('div',{style:grid},[h('span',name),value(a,image),value(b,image)])),
    ...note.map(t=>h('p',{style:{color:'#96500b'}},t)),
    h('p','本次不发布互动草稿，也不改变商品陈列。')
  ])
  return ElMessageBox.confirm(body, label, {
    confirmButtonText:label,cancelButtonText:'返回核对',closeOnClickModal:false,
    customStyle:{width:'min(540px,94vw)',maxWidth:'94vw'}
  }).then(()=>true,()=>false)
}
