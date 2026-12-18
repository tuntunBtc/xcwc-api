import { api, adminPath } from './operations'
import { getToken } from '@/utils/auth'

function qs(params) {
  const sp = new URLSearchParams()
  Object.entries(params || {}).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') sp.set(k, String(v))
  })
  const str = sp.toString()
  return str ? '?' + str : ''
}

export const listAdoptionBrandOptions = () => api('/adoptions/brand-options')
export const listAdoptionUsers = params => api('/adoptions/users' + qs(params))
export const getAdoptionUserDetail = userId => api('/adoptions/users/' + encodeURIComponent(userId))
export const listAdoptionBirds = params => api('/adoptions/birds' + qs(params))
export const getAdoptionBirdDetail = codeOrId => api('/adoptions/birds/' + encodeURIComponent(codeOrId))
export const setAdoptionBirdStatus = (codeOrId, active) =>
  api('/adoptions/birds/' + encodeURIComponent(codeOrId) + '/status', { method: 'POST', body: { active } })

export const listAdoptionTasks = params => api('/adoptions/tasks' + qs(params))
export const getAdoptionTaskDetail = taskId => api('/adoptions/tasks/' + encodeURIComponent(taskId))
export const createAdoptionTask = body =>
  api('/adoptions/tasks', { method: 'POST', body, timeoutMs: 60000 })
export const updateAdoptionTask = (taskId, body) =>
  api('/adoptions/tasks/' + encodeURIComponent(taskId), { method: 'PUT', body })
export const setAdoptionTaskStatus = (taskId, active, includeAdopted = false) =>
  api('/adoptions/tasks/' + encodeURIComponent(taskId) + '/status', {
    method: 'POST',
    body: { active, includeAdopted }
  })

export async function downloadAdoptionTaskExcel(taskId, scope = 'ALL', fallbackFilename = 'adoption_codes.xlsx') {
  const url = adminPath('/adoptions/tasks/' + encodeURIComponent(taskId) + '/export' + qs({ scope }))
  const response = await fetch(url, {
    headers: { Authorization: 'Bearer ' + getToken() },
    signal: AbortSignal.timeout(60000)
  })
  if (!response.ok) {
    const err = await response.json().catch(() => ({}))
    throw new Error(err.message || '导出 Excel 失败')
  }
  const blob = await response.blob()
  let filename = fallbackFilename
  const cd = response.headers.get('content-disposition') || ''
  const utf8Match = cd.match(/filename\*=UTF-8''([^;\s]+)/i)
  const plainMatch = cd.match(/filename="?([^";\n]+)"?/i)
  if (utf8Match && utf8Match[1]) {
    try {
      filename = decodeURIComponent(utf8Match[1])
    } catch {
      filename = utf8Match[1]
    }
  } else if (plainMatch && plainMatch[1]) {
    filename = plainMatch[1]
  }
  const objectUrl = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = objectUrl
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
  return filename
}
