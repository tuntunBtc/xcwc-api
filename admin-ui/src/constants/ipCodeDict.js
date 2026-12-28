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
  洛阳: 'HA-LY',
  九江: 'JX-JJ',
  合肥: 'AH-HF'
}

export function normalizeCityName(cityName) {
  const name = String(cityName || '').trim()
  return name.endsWith('市') ? name.slice(0, -1) : name
}

export function getCityCodePrefix(cityName) {
  return CITY_CODE_MAP[normalizeCityName(cityName)] || ''
}

// 统一只从「字典管理」实时读取 bird_ip_code 与 bird_city_code（以 dictCode 为关联 ID，严格保留原始大小写）
export async function fetchShopIpCodeDict() {
  const list = []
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
      const code = String(row.dictValue || '').trim()
      const dictCode = Number(row.dictCode)
      if (!code || !Number.isFinite(dictCode) || dictCode <= 0) continue
      list.push({
        dictCode,
        code,
        name: String(row.dictLabel || '').trim(),
        city: normalizeCityName(row.remark || '')
      })
    }
  } catch {
    // 忽略网络异常，返回空列表由用户重试或前往字典管理维护
  }
  return list
}

export function buildIpCodeOptions(dictItems, cityName, usedCodes = new Set()) {
  const targetCity = normalizeCityName(cityName)
  const usedLower = new Set(Array.from(usedCodes, c => String(c || '').trim().toLowerCase()).filter(Boolean))
  const list = (Array.isArray(dictItems) ? dictItems : []).map(entry => ({
    dictCode: entry.dictCode,
    value: entry.code,
    name: entry.name || '',
    city: normalizeCityName(entry.city),
    used: usedLower.has(String(entry.code || '').trim().toLowerCase()),
    cityMatch: !!targetCity && normalizeCityName(entry.city) === targetCity
  }))

  // 同城市排最前，未使用的排已使用前面
  return list.sort((a, b) => {
    if (a.cityMatch !== b.cityMatch) return a.cityMatch ? -1 : 1
    if (a.used !== b.used) return a.used ? 1 : -1
    return a.value.localeCompare(b.value)
  })
}
