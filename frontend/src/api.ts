import axios from 'axios'
import type { Envelope, Failure, Settling } from './types'

const api = axios.create({ baseURL: '/api', timeout: 15000, validateStatus: () => true })
export class Rejection extends Error {
  constructor(
    readonly code: string,
    message: string,
    readonly detail: Failure = {},
  ) {
    super(message)
  }
}

export async function request<T>(url: string, params: object = {}, csrf?: string, key?: string) {
  const res =
    csrf === undefined
      ? await api.get<Envelope<T>>(url, { params })
      : await api.post<Envelope<T>>(url, params, {
          headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': key },
        })
  const { data, code, message, traceId } = res.data
  if (res.status === 200 && code === 'OK') return data
  if (res.status === 202 && code === 'SETTLING') throw new Batch(data as Settling)
  let hint = message || '请求失败，请稍后重试'
  if (res.status === 429 && res.headers['retry-after'])
    hint += '，请在 ' + res.headers['retry-after'] + ' 秒后重试'
  if (res.status >= 500) hint = '服务暂不可用' + (traceId ? '，追踪编号 ' + traceId : '')
  if (code === 'INVALID_CREDENTIALS') hint = '凭据无效，请检查后重试'
  throw new Rejection(code, hint, (data || {}) as Failure)
}

export class Batch {
  constructor(readonly progress: Settling) {}
}
