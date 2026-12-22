import api from './axios'

export async function ai(path, data) {
  const url = '/ai/' + path
  try {
    const {data: result} = await (data === undefined ? api.get(url) : api.post(url, data))
    if (result?.code && result.code !== 200) throw Error(result.message || '请求失败')
    return result
  } catch (error) {
    throw Error(error.response?.data?.detail || error.response?.data?.message || error.message)
  }
}

// fetch allows the same bearer header as Axios without exposing it in a URL.
export async function snapshots(id, signal, receive) {
  const response = await fetch(api.getUri({url:'/ai/runs/'+encodeURIComponent(id)+'/events'}), {
    signal, headers: {Accept:'text/event-stream', Authorization:'Bearer '+localStorage.getItem('token')}
  })
  if (!response.ok || !response.headers.get('content-type')?.includes('text/event-stream')) return
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  try {
    while (!signal.aborted) {
      const {done,value} = await reader.read()
      if (done) break
      buffer += value
      const frames = buffer.split(/\r?\n\r?\n/)
      buffer = frames.pop()
      for (const frame of frames) {
        const data = frame.split(/\r?\n/).filter(line => line.startsWith('data:'))
          .map(line => line.slice(5).trimStart()).join('\n')
        if (!data) continue
        const run = JSON.parse(data)
        if (run.id === id && !signal.aborted) {
          receive(run)
          if (run.status !== 'RUNNING') return
        }
      }
    }
  } finally { await reader.cancel() }
}

export const statuses = {
  RUNNING:'处理中', WAITING_CONFIRMATION:'待确认', CANCELLED:'已取消',
  FAILED:'执行失败', COMPLETED:'已完成', CONFIRMED:'已提交'
}
export const tools = {movement:'指定流水',lookup:'查询库存',investigate:'库存调查',replenish:'补货建议',draft:'申请草稿',knowledge:'知识检索'}
export const modes = {offline:'本地规则',openai:'模型推理',fallback:'规则回退'}
export const timestamp = value => {
  if (!value || isNaN(Date.parse(value))) return '—'
  return new Date(value).toLocaleString('zh-CN', {
    year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hour12:false
  })
}
