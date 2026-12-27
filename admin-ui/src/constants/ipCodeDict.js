import { api } from '@/api/operations'

// 与后端 BrandCityCodes.java 保持一致的城市编码前缀
export const CITY_CODE_MAP = {
  北京: 'BJ',
  上海: 'SH',
  天津: 'TJ',
  重庆: 'CQ',
  杭州: 'ZJ-HZ',
  宁波: 'ZJ-NB',
  温州: 'ZJ-WZ',
  嘉兴: 'ZJ-JX',
  湖州: 'ZJ-HUZ',
  绍兴: 'ZJ-SX',
  金华: 'ZJ-JH',
  衢州: 'ZJ-QZ',
  舟山: 'ZJ-ZS',
  台州: 'ZJ-TZ',
  丽水: 'ZJ-LS',
  南京: 'JS-NJ',
  苏州: 'JS-SZ',
  扬州: 'JS-YZ',
  广州: 'GD-GZ',
  深圳: 'GD-SZ',
  黄山: 'AH-HS',
  成都: 'SC-CD',
  西安: 'SN-XA',
  武汉: 'HB-WH',
  长沙: 'HN-CS',
  洛阳: 'HA-LY'
}

// 基准快照（以商品管理中的 IP 编码为准；有权限时会实时从 /shop/products 拉取并合并）
export const SHOP_IP_CODE_SNAPSHOT = [
  { code: 'ZJ-HZ-GUIHUA', name: '桂花鸟', city: '杭州' },
  { code: 'ZJ-HZ-XIHU', name: '西湖小鸟毛绒', city: '杭州' },
  { code: 'ZJ-HZ-HEHUA', name: '荷花鸟', city: '杭州' },
  { code: 'ZJ-HZ-JIANGNAN-LINGYU', name: '江南灵羽', city: '杭州' },
  { code: 'ZJ-HZ-DINGSHENG-PENGPENG', name: '定胜鹏鹏鸟', city: '杭州' },
  { code: 'ZJ-HZ-TAOHUA', name: '桃花鸟', city: '杭州' },
  { code: 'ZJ-HZ-TAOZHI-CUINIAO', name: '桃枝翠鸟', city: '杭州' },
  { code: 'ZJ-HZ-DONGPO', name: '东坡鸟', city: '杭州' },
  { code: 'ZJ-HZ-LOVE', name: '爱情鸟', city: '杭州' },
  { code: 'ZJ-HZ-BAITOU-GAOJIE', name: '白头高洁', city: '杭州' },
  { code: 'ZJ-TZ-JIANKE', name: '剑客小鸟', city: '台州' },
  { code: 'ZJ-SX-JIAOJI', name: '角鸡', city: '绍兴' },
  { code: 'JS-SZ-FENGYIN', name: '枫音雀', city: '苏州' },
  { code: 'JS-SZ-ZHUFENG', name: '竹风雀', city: '苏州' },
  { code: 'JS-SZ-XIAONIAO', name: '苏州小鸟毛绒', city: '苏州' },
  { code: 'HA-LY-QINGYU', name: '青羽鸾鸟', city: '洛阳' }
]

export function normalizeCityName(cityName) {
  const name = String(cityName || '').trim()
  return name.endsWith('市') ? name.slice(0, -1) : name
}

export function getCityCodePrefix(cityName) {
  return CITY_CODE_MAP[normalizeCityName(cityName)] || ''
}

// 从字典管理（bird_ip_code / bird_city_code）与商品管理接口实时读取并合并，失败时回退基准快照
export async function fetchShopIpCodeDict() {
  const byCode = new Map()
  const upsert = (code, name, city) => {
    const key = String(code || '').trim().toUpperCase()
    if (!key) return
    const prev = byCode.get(key)
    byCode.set(key, {
      code: key,
      name: prev?.name || String(name || '').trim(),
      city: prev?.city || normalizeCityName(city)
    })
  }

  // 优先读取「字典管理」中的 bird_ip_code 与 bird_city_code
  try {
    const [ipRes, cityRes] = await Promise.all([
      api('/system/dict/data/type/bird_ip_code').catch(() => null),
      api('/system/dict/data/type/bird_city_code').catch(() => null)
    ])
    for (const row of cityRes?.data || []) {
      if (row.dictLabel && row.dictValue) {
        CITY_CODE_MAP[normalizeCityName(row.dictLabel)] = String(row.dictValue).trim().toUpperCase()
      }
    }
    for (const row of ipRes?.data || []) {
      if (row.dictValue) upsert(row.dictValue, row.dictLabel || '', row.remark || '')
    }
  } catch {
    // 忽略字典读取失败，继续合并商品管理与基准快照
  }

  try {
    const first = await api('/shop/products?page=1&pageSize=100')
    const processPage = res => {
      for (const item of res?.items || []) {
        if (item.ipCode) upsert(item.ipCode, item.name, item.cityName || item.city)
      }
      for (const opt of res?.ipCodes || []) {
        const c = opt.code || opt.ipCode
        if (c) upsert(c, opt.brandName || opt.name || '', opt.city || '')
      }
    }
    processPage(first)
    const total = Number(first?.total || 0)
    const pages = Math.min(5, Math.ceil(total / 100))
    for (let p = 2; p <= pages; p++) {
      const next = await api(`/shop/products?page=${p}&pageSize=100`)
      processPage(next)
    }
  } catch {
    // 忽略无权限或网络异常，回退基准快照
  }

  for (const item of SHOP_IP_CODE_SNAPSHOT) {
    upsert(item.code, item.name, item.city)
  }

  return Array.from(byCode.values())
}

export function buildIpCodeOptions(dictItems, cityName, usedCodes = new Set()) {
  const targetCity = normalizeCityName(cityName)
  const list = (dictItems && dictItems.length ? dictItems : SHOP_IP_CODE_SNAPSHOT).map(entry => ({
    value: entry.code,
    name: entry.name || '',
    city: normalizeCityName(entry.city),
    used: usedCodes.has(entry.code),
    cityMatch: !!targetCity && normalizeCityName(entry.city) === targetCity
  }))

  // 同城市排最前，未使用的排已使用前面
  return list.sort((a, b) => {
    if (a.cityMatch !== b.cityMatch) return a.cityMatch ? -1 : 1
    if (a.used !== b.used) return a.used ? 1 : -1
    return a.value.localeCompare(b.value)
  })
}
