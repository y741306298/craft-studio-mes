// 每个登录会话创建一个订阅。退出或切换工厂时调用返回的停止函数。
// getToken 返回原始登录令牌。onAlert 成功处理后再保存 eventId，按用户和工厂分开保存。
export function subscribeLayoutAlerts({ getToken, onAlert, after, onError = console.warn }) {
  const controller = new AbortController()
  const { signal } = controller
  let timer
  let retryMs = 1000

  async function listen() {
    try {
      const token = await getToken()
      if (!token || signal.aborted) return
      const headers = { Authorization: 'Bearer ' + token, Accept: 'text/event-stream' }
      if (after) headers['Last-Event-ID'] = after
      const response = await fetch('/api/manufacturerSide/graphics/workflows/layout-alerts/stream',
        { headers, signal, cache: 'no-store' })
      if (response.status === 401 || response.status === 403) {
        onError(new Error('排版通知登录已失效，请重新登录'))
        return
      }
      if (!response.ok || !response.headers.get('content-type')?.startsWith('text/event-stream')) {
        throw new Error('排版通知连接失败，HTTP ' + response.status)
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
      let buffer = ''
      try {
        while (!signal.aborted) {
          const { done, value } = await reader.read()
          if (done) break
          buffer = (buffer + value).replaceAll('\r\n', '\n')
          let boundary
          while ((boundary = buffer.indexOf('\n\n')) >= 0 && !signal.aborted) {
            const lines = buffer.slice(0, boundary).split('\n')
            buffer = buffer.slice(boundary + 2)
            if (!lines.some(line => /^event: *layout-alert$/.test(line))) continue
            const item = JSON.parse(lines.filter(line => line.startsWith('data:'))
              .map(line => line.slice(5)).join('\n'))
            if (!item.eventId || item.eventId === after) continue
            await onAlert(item)
            after = item.eventId
            retryMs = 1000
          }
        }
      } finally {
        await reader.cancel()
      }
    } catch (error) {
      if (signal.aborted) return
      onError(error)
    }
    if (!signal.aborted) {
      timer = setTimeout(listen, retryMs)
      retryMs = Math.min(30000, 2 * retryMs)
    }
  }

  void listen()
  return () => {
    clearTimeout(timer)
    controller.abort()
  }
}
