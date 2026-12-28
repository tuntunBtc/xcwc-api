const isPlayable = action => !!(action && action.enabled && action.videoUrl)

/**
 * 解析后台「小窝试玩」触发槽位，与小程序端 resolveCareClipKey / resolveTriggeredClipKey 保持一致：
 * 1. 优先使用显式 triggers 绑定（若绑定动作停用或缺素材，保留该槽位以提示待配置）；
 * 2. 喂食/喂水未显式绑定时，优先使用已启用且有视频的 eat/drink；
 * 3. 仍未命中时，回退到已启用且有视频的默认共用动作 food_fed_happy（含历史「吃饱喝足」命名兼容）；
 * 4. 全部未命中时不写入该键，由播放器落回默认槽位并显示「待配置」。
 */
export function resolvePreviewTriggerSlots(rows = []) {
  const list = Array.isArray(rows) ? rows : []
  const triggerSlots = {}

  for (const { key, primaryCode } of [
    { key: 'feed', primaryCode: 'eat' },
    { key: 'water', primaryCode: 'drink' }
  ]) {
    const explicitIdx = list.findIndex(a => Array.isArray(a?.triggers) && a.triggers.includes(key))
    if (explicitIdx >= 0) {
      triggerSlots[key] = explicitIdx
      continue
    }
    const primaryIdx = list.findIndex(a => a?.actionCode === primaryCode && isPlayable(a))
    if (primaryIdx >= 0) {
      triggerSlots[key] = primaryIdx
      continue
    }
    const fallbackIdx = list.findIndex(a => isPlayable(a) && (
      a.actionCode === 'food_fed_happy'
      || a.actionCode === 'emotion-71177029015d407ba748cb2b547a23d5'
      || /吃饱喝足|吃饱|喝足/.test(String(a.name || ''))
    ))
    if (fallbackIdx >= 0) {
      triggerSlots[key] = fallbackIdx
    }
  }

  const footIdx = list.findIndex(a => Array.isArray(a?.triggers) && a.triggers.includes('foot_tap'))
  if (footIdx >= 0) triggerSlots.foot_tap = footIdx

  return triggerSlots
}
