import { useEffect, useState } from 'react'
import { Alert, Button, Empty, Spin } from 'antd'

/** AG-032：Agent 页面共用的加载、空态、错误和网络恢复状态。 */

export function useOnlineStatus() {
  const [online, setOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine !== false))

  useEffect(() => {
    const goOnline = () => setOnline(true)
    const goOffline = () => setOnline(false)
    window.addEventListener('online', goOnline)
    window.addEventListener('offline', goOffline)
    return () => {
      window.removeEventListener('online', goOnline)
      window.removeEventListener('offline', goOffline)
    }
  }, [])

  return online
}

/** 网络恢复（浏览器重新触发 online）后自动重试一次失败的加载。 */
export function useRetryWhenOnline(failed: boolean, retry: () => void) {
  useEffect(() => {
    if (!failed) return undefined
    const onOnline = () => retry()
    window.addEventListener('online', onOnline)
    return () => window.removeEventListener('online', onOnline)
  }, [failed, retry])
}

export function AgentLoading({ label }: { label: string }) {
  return (
    <div className="agent-loading" role="status" aria-live="polite" aria-busy="true">
      <Spin size="large" />
      <span>{label}</span>
    </div>
  )
}

export function AgentEmpty({ description }: { description: string }) {
  return (
    <div className="agent-empty">
      <Empty description={description} />
    </div>
  )
}

export function AgentError({
  title,
  description,
  onRetry,
}: {
  title: string
  description: string
  onRetry: () => void
}) {
  return (
    <Alert
      className="agent-error"
      type="error"
      showIcon
      role="alert"
      message={title}
      description={description}
      action={<Button onClick={onRetry}>重试</Button>}
    />
  )
}
