import { api } from './operations'

function qs(params) {
  const sp = new URLSearchParams()
  Object.entries(params || {}).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') sp.set(k, String(v))
  })
  const str = sp.toString()
  return str ? '?' + str : ''
}

export const listAdoptionUsers = params => api('/adoptions/users' + qs(params))
export const getAdoptionUserDetail = userId => api('/adoptions/users/' + encodeURIComponent(userId))
export const listAdoptionBirds = params => api('/adoptions/birds' + qs(params))
export const getAdoptionBirdDetail = codeOrId => api('/adoptions/birds/' + encodeURIComponent(codeOrId))
