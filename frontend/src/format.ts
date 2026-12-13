import type { ActivityType, Target, Item } from './types'

export const names: Record<ActivityType, string> = {
  CULTIVATION: '修炼',
  GATHERING: '采集',
  CRAFTING: '制造',
  STUDY: '参悟',
  HUNTING: '狩猎',
}
export const same = (a: Target | null, b: Target | null) =>
  a?.type === b?.type && a?.targetCode === b?.targetCode
export const label = (t: Target | null) =>
  t ? [names[t.type], t.targetCode].filter(Boolean).join(' · ') : '空闲'
export const target = (t: Target): Target => ({ type: t.type, targetCode: t.targetCode })
export const percent = (ppm: number) => Number((ppm / 10000).toFixed(4)) + '%'
export const time = (ms: number) =>
  new Date(ms).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
export function duration(ms: number) {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
    .map((n) => String(n).padStart(2, '0'))
    .join(':')
}
export function owned(items: Item[], code: string) {
  return items
    .filter((i) => i.itemCode === code && !i.slot)
    .reduce((n, i) => n + BigInt(i.quantity), 0n)
    .toString()
}
export function validate(key: string, value: string) {
  const len = [...value].length
  if (key === 'account' && !/^[A-Za-z0-9_]{4,24}$/.test(value)) return '请输入 4～24 位英文字母、数字或下划线'
  if ((key === 'password' || key === 'newPassword') && (len < 12 || len > 64))
    return '密码为 12～64 个字符，保留空格和大小写'
  if (key === 'name' && (len < 2 || len > 12 || !/^[\p{Script=Han}A-Za-z0-9]+$/u.test(value)))
    return '请使用 2～12 个汉字、英文字母或数字'
  if (!value) return '请填写此项'
}
