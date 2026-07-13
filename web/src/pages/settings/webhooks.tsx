import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { webhookApi } from '@/api/client'
import { useMyNamespaces } from '@/shared/hooks/use-namespace-queries'
import type { WebhookEndpointRequest, WebhookEndpointResponse, WebhookDeliveryLogResponse } from '@/api/types'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/shared/ui/card'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { toast } from '@/shared/lib/toast'
import { Trash2, Play, AlertCircle, Plus, Edit, Check, Settings } from 'lucide-react'

const EVENT_TYPES = [
  'skill.published',
  'skill.yanked',
  'skill.status_changed',
  'review.submitted',
  'review.approved',
  'review.rejected',
  'promotion.submitted',
  'promotion.approved',
  'promotion.rejected',
  'report.submitted',
  'report.resolved',
]

export function ExternalNotificationsPage() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()

  // 1. 获取当前用户可管理的命名空间列表
  const { data: namespaces = [], isLoading: isNamespacesLoading } = useMyNamespaces()
  const [selectedNamespaceSlug, setSelectedNamespaceSlug] = useState<string>('')

  // 当命名空间列表加载完毕后，默认选择第一个
  useEffect(() => {
    if (namespaces.length > 0 && !selectedNamespaceSlug) {
      setSelectedNamespaceSlug(namespaces[0].slug)
    }
  }, [namespaces, selectedNamespaceSlug])

  // 2. 根据所选命名空间获取已配置的 WebHook 列表
  const { data: webhooks = [], isLoading: isWebhooksLoading } = useQuery({
    queryKey: ['webhooks', selectedNamespaceSlug],
    queryFn: () => webhookApi.listNamespaceWebhooks(selectedNamespaceSlug),
    enabled: !!selectedNamespaceSlug,
  })

  // 3. 表单状态管理
  const [isEditing, setIsEditing] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null) // null 表示新增
  const [name, setName] = useState('')
  const [url, setUrl] = useState('')
  const [selectedEvents, setSelectedEvents] = useState<string[]>([])
  const [active, setActive] = useState(true)
  const [validationErrors, setValidationErrors] = useState<Record<string, string>>({})
  const [testResult, setTestResult] = useState<WebhookDeliveryLogResponse | null>(null)
  const [isTesting, setIsTesting] = useState(false)

  // 4. Mutations 接口请求封装
  const createMutation = useMutation({
    mutationFn: (req: WebhookEndpointRequest) => webhookApi.createNamespaceWebhook(selectedNamespaceSlug, req),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['webhooks', selectedNamespaceSlug] })
      toast.success(t('webhooks.createSuccess'))
      resetForm()
    },
    onError: (err: unknown) => {
      const message = err instanceof Error ? err.message : String(err)
      toast.error(t('webhooks.testFailed'), message)
    },
  })

  const updateMutation = useMutation({
    mutationFn: ({ id, req }: { id: number; req: WebhookEndpointRequest }) =>
      webhookApi.updateNamespaceWebhook(selectedNamespaceSlug, id, req),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['webhooks', selectedNamespaceSlug] })
      toast.success(t('webhooks.updateSuccess'))
      resetForm()
    },
    onError: (err: unknown) => {
      const message = err instanceof Error ? err.message : String(err)
      toast.error(t('webhooks.testFailed'), message)
    },
  })

  const deleteMutation = useMutation({
    mutationFn: (id: number) => webhookApi.deleteNamespaceWebhook(selectedNamespaceSlug, id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['webhooks', selectedNamespaceSlug] })
      toast.success(t('webhooks.deleteSuccess'))
      if (editingId) resetForm()
    },
  })

  const testMutation = useMutation({
    mutationFn: (id: number) => webhookApi.testNamespaceWebhook(selectedNamespaceSlug, id),
    onSuccess: () => {
      toast.success(t('webhooks.testSuccess'))
    },
    onError: (err: unknown) => {
      const message = err instanceof Error ? err.message : String(err)
      toast.error(t('webhooks.testFailed'), message)
      setIsTesting(false)
    },
  })

  // 5. 交互逻辑
  function resetForm() {
    setIsEditing(false)
    setEditingId(null)
    setName('')
    setUrl('')
    setSelectedEvents([])
    setActive(true)
    setValidationErrors({})
    setTestResult(null)
    setIsTesting(false)
  }

  function handleStartAdd() {
    resetForm()
    setIsEditing(true)
  }

  function handleStartEdit(webhook: WebhookEndpointResponse) {
    setEditingId(webhook.id)
    setName(webhook.name)
    setUrl(webhook.url)
    // 后端逗号分隔 events
    const eventsArray = webhook.events
      ? webhook.events.split(',').map((e) => e.trim())
      : []
    setSelectedEvents(eventsArray)
    setActive(webhook.active)
    setValidationErrors({})
    setTestResult(null)
    setIsTesting(false)
    setIsEditing(true)
  }

  function handleToggleEvent(eventType: string) {
    setSelectedEvents((prev) =>
      prev.includes(eventType)
        ? prev.filter((e) => e !== eventType)
        : [...prev, eventType]
    )
    setValidationErrors((prev) => {
      const next = { ...prev }
      delete next.events
      return next
    })
  }

  function validate(): boolean {
    const errors: Record<string, string> = {}
    if (!name.trim()) {
      errors.name = t('webhooks.validation.nameRequired')
    }
    if (!url.trim()) {
      errors.url = t('webhooks.validation.urlRequired')
    } else if (!/^https?:\/\/.+/i.test(url.trim())) {
      errors.url = t('webhooks.validation.urlInvalid')
    }
    if (selectedEvents.length === 0) {
      errors.events = t('webhooks.validation.eventsRequired')
    }
    setValidationErrors(errors)
    return Object.keys(errors).length === 0;
  }

  function handleSave(shouldEnable: boolean) {
    if (!validate()) return

    const req: WebhookEndpointRequest = {
      name: name.trim(),
      url: url.trim(),
      events: selectedEvents.join(','),
      active: shouldEnable,
    }

    if (editingId !== null) {
      updateMutation.mutate({ id: editingId, req })
    } else {
      createMutation.mutate(req)
    }
  }

  function handleTest() {
    if (editingId === null) {
      toast.error(t('webhooks.saveRequiredForTest'))
      return
    }

    setIsTesting(true)
    setTestResult(null)

    // 1. 先获取当前最新的一条日志 ID 作为基准线
    webhookApi.listNamespaceWebhookLogs(selectedNamespaceSlug, editingId, 0, 1)
      .then((res) => {
        const prevLatestId = (res && res.items && res.items.length > 0) ? res.items[0].id : -1

        // 2. 触发测试通知
        testMutation.mutate(editingId, {
          onSuccess: () => {
            // 3. 开始智能轮询对比最新产生的日志 ID
            let attempts = 0
            const maxAttempts = 6 // 最多轮询 6 次 (6秒)

            const poll = () => {
              attempts++
              webhookApi.listNamespaceWebhookLogs(selectedNamespaceSlug, editingId, 0, 1)
                .then((pollRes) => {
                  if (pollRes && pollRes.items && pollRes.items.length > 0) {
                    const latestLog = pollRes.items[0]
                    // 核心匹配判定：最新的日志 ID 大于测试之前的最新 ID，且事件类型是 test.ping
                    if (latestLog.id > prevLatestId && latestLog.eventType === 'test.ping') {
                      setTestResult(latestLog)
                      setIsTesting(false)
                      return // 成功匹配，终止轮询
                    }
                  }

                  if (attempts < maxAttempts) {
                    setTimeout(poll, 1000)
                  } else {
                    toast.error("未获取到最新的测试投递日志，投递可能延迟，请稍后在日志列表中查看")
                    setIsTesting(false)
                  }
                })
                .catch((err: unknown) => {
                  console.error("Failed to fetch test logs", err)
                  if (attempts < maxAttempts) {
                    setTimeout(poll, 1000)
                  } else {
                    setIsTesting(false)
                  }
                })
            }

            // 延迟 1 秒后开始第一次轮询
            setTimeout(poll, 1000)
          },
          onError: () => {
            setIsTesting(false)
          }
        })
      })
      .catch((err: unknown) => {
        console.error("Failed to get initial logs", err)
        // 基准线获取失败时直接执行测试，采用降级策略
        testMutation.mutate(editingId, {
          onSuccess: () => {
            setTimeout(() => {
              webhookApi.listNamespaceWebhookLogs(selectedNamespaceSlug, editingId, 0, 1)
                .then((res) => {
                  if (res && res.items && res.items.length > 0) {
                    setTestResult(res.items[0])
                  }
                  setIsTesting(false)
                })
                .catch(() => setIsTesting(false))
            }, 1500)
          },
          onError: () => setIsTesting(false)
        })
      })
  }

  function handleDelete(id: number) {
    if (window.confirm(t('webhooks.deleteConfirm'))) {
      deleteMutation.mutate(id)
    }
  }

  // 6. UI 骨架/空状态处理
  if (isNamespacesLoading) {
    return (
      <div className="mx-auto max-w-2xl space-y-6">
        <Card className="glass-strong animate-pulse">
          <div className="h-48 bg-muted/20 rounded-lg" />
        </Card>
      </div>
    )
  }

  if (namespaces.length === 0) {
    return (
      <div className="mx-auto max-w-2xl">
        <Card className="glass-strong border-yellow-500/20 bg-yellow-500/5">
          <CardContent className="flex items-center gap-3 pt-6">
            <AlertCircle className="h-5 w-5 text-yellow-600 dark:text-yellow-400" />
            <p className="text-sm text-yellow-700 dark:text-yellow-400">
              {t('webhooks.noNamespaces')}
            </p>
          </CardContent>
        </Card>
      </div>
    )
  }

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      {/* 头部信息 */}
      <Card className="glass-strong">
        <CardHeader>
          <CardTitle className="flex items-center gap-2">
            <Settings className="h-5 w-5 text-primary" />
            {t('webhooks.title')}
          </CardTitle>
          <CardDescription>{t('webhooks.subtitle')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {/* 命名空间切换选择 */}
          <div className="flex flex-col gap-2">
            <label className="text-sm font-medium text-muted-foreground">
              {t('webhooks.selectNamespace')}
            </label>
            <select
              value={selectedNamespaceSlug}
              onChange={(e) => {
                setSelectedNamespaceSlug(e.target.value)
                resetForm()
              }}
              className="flex h-11 w-full items-center justify-between rounded-lg border border-border/60 bg-secondary/50 px-4 py-2 text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-primary/40 focus:border-primary/50 transition-all duration-200"
            >
              {namespaces.map((ns) => (
                <option key={ns.slug} value={ns.slug}>
                  {ns.displayName || ns.slug}
                </option>
              ))}
            </select>
          </div>
        </CardContent>
      </Card>

      {/* 已配置的 WebHook 列表 */}
      {!isEditing && (
        <Card className="glass-strong">
          <CardHeader className="flex flex-row items-center justify-between space-y-0">
            <div className="space-y-1">
              <CardTitle className="text-lg">{t('webhooks.listTitle')}</CardTitle>
            </div>
            <Button size="sm" onClick={handleStartAdd} className="gap-1.5">
              <Plus className="h-4 w-4" />
              {t('webhooks.addBtn')}
            </Button>
          </CardHeader>
          <CardContent>
            {isWebhooksLoading ? (
              <div className="space-y-2 py-4">
                <div className="h-10 bg-muted/20 animate-pulse rounded" />
                <div className="h-10 bg-muted/20 animate-pulse rounded" />
              </div>
            ) : webhooks.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-8 text-center border-2 border-dashed border-border/60 rounded-xl bg-secondary/10">
                <p className="text-sm text-muted-foreground mb-4">
                  {t('webhooks.noWebhooks')}
                </p>
              </div>
            ) : (
              <div className="divide-y divide-border/60 border border-border/60 rounded-xl overflow-hidden bg-secondary/10">
                {webhooks.map((wh) => (
                  <div
                    key={wh.id}
                    className="flex items-center justify-between p-4 hover:bg-secondary/20 transition-all duration-150"
                  >
                    <div className="space-y-1 pr-4 min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-sm truncate">{wh.name}</span>
                        <span
                          className={`text-xs px-2 py-0.5 rounded-full font-medium ${
                            wh.active
                              ? 'bg-green-500/15 text-green-700 dark:text-green-400'
                              : 'bg-muted text-muted-foreground'
                          }`}
                        >
                          {wh.active ? '已启用' : '已禁用'}
                        </span>
                      </div>
                      <p className="text-xs text-muted-foreground truncate font-mono">
                        {wh.url}
                      </p>
                    </div>
                    <div className="flex items-center gap-1 shrink-0">
                      <Button
                        size="icon"
                        variant="ghost"
                        onClick={() => handleStartEdit(wh)}
                        title={t('webhooks.editBtn')}
                        className="h-8 w-8 hover:bg-primary/10 hover:text-primary"
                      >
                        <Edit className="h-4 w-4" />
                      </Button>
                      <Button
                        size="icon"
                        variant="ghost"
                        onClick={() => handleDelete(wh.id)}
                        title={t('webhooks.deleteBtn')}
                        className="h-8 w-8 text-destructive hover:bg-destructive/10"
                      >
                        <Trash2 className="h-4 w-4" />
                      </Button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </CardContent>
        </Card>
      )}

      {/* 配置表单 */}
      {isEditing && (
        <Card className="glass-strong transition-all duration-200">
          <CardHeader>
            <CardTitle className="text-lg">
              {editingId !== null ? t('webhooks.formTitleEdit') : t('webhooks.formTitleAdd')}
            </CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            {/* 1. 名称 */}
            <div className="space-y-1.5">
              <label className="text-sm font-medium">{t('webhooks.name')}</label>
              <Input
                value={name}
                onChange={(e) => {
                  setName(e.target.value)
                  setValidationErrors((prev) => {
                    const next = { ...prev }
                    delete next.name
                    return next
                  })
                }}
                placeholder={t('webhooks.namePlaceholder')}
              />
              {validationErrors.name && (
                <p className="text-xs text-red-500 flex items-center gap-1">
                  <AlertCircle className="h-3 w-3" />
                  {validationErrors.name}
                </p>
              )}
            </div>

            {/* 2. URL + 测试按钮 */}
            <div className="space-y-1.5">
              <label className="text-sm font-medium">{t('webhooks.url')}</label>
              <div className="flex gap-2">
                <Input
                  value={url}
                  onChange={(e) => {
                    setUrl(e.target.value)
                    setValidationErrors((prev) => {
                      const next = { ...prev }
                      delete next.url
                      return next
                    })
                  }}
                  placeholder={t('webhooks.urlPlaceholder')}
                  className="flex-1 font-mono"
                />
                <Button
                  variant="outline"
                  type="button"
                  onClick={handleTest}
                  disabled={editingId === null || testMutation.isPending || isTesting}
                  className="shrink-0 gap-1.5"
                >
                  <Play className="h-3.5 w-3.5" />
                  {isTesting ? "测试中..." : t('webhooks.testBtn')}
                </Button>
              </div>
              {validationErrors.url && (
                <p className="text-xs text-red-500 flex items-center gap-1">
                  <AlertCircle className="h-3 w-3" />
                  {validationErrors.url}
                </p>
              )}
            </div>

            {/* 3. 事件多选 */}
            <div className="space-y-2">
              <div className="space-y-0.5">
                <label className="text-sm font-medium">{t('webhooks.events')}</label>
                <p className="text-xs text-muted-foreground">{t('webhooks.eventsDesc')}</p>
              </div>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-2 border border-border/60 rounded-xl p-4 bg-secondary/10">
                {EVENT_TYPES.map((et) => {
                  const isChecked = selectedEvents.includes(et)
                  const domId = `event-cb-${et.replace(/\./g, '-')}`
                  return (
                    <div
                      key={et}
                      onClick={() => handleToggleEvent(et)}
                      className={`flex items-center gap-2.5 p-2 rounded-lg cursor-pointer transition-all duration-150 ${
                        isChecked
                          ? 'bg-primary/10 border-primary/20 text-foreground font-medium'
                          : 'hover:bg-secondary/30 text-muted-foreground'
                      }`}
                    >
                      <button
                        id={domId}
                        role="checkbox"
                        aria-checked={isChecked}
                        type="button"
                        className={`h-4 w-4 shrink-0 rounded border transition-colors flex items-center justify-center focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring ${
                          isChecked ? 'bg-primary border-primary text-primary-foreground' : 'border-input bg-background'
                        }`}
                      >
                        {isChecked && <Check className="h-3 w-3 stroke-[3]" />}
                      </button>
                      <span className="text-xs select-none">
                        {t(`webhooks.eventNames.${et}`, et)}
                      </span>
                    </div>
                  )
                })}
              </div>
              {validationErrors.events && (
                <p className="text-xs text-red-500 flex items-center gap-1">
                  <AlertCircle className="h-3 w-3" />
                  {validationErrors.events}
                </p>
              )}
            </div>

            {/* 4. 激活状态开关 */}
            <div className="flex items-center justify-between border border-border/60 rounded-xl p-4 bg-secondary/10">
              <div className="space-y-0.5">
                <label className="text-sm font-medium">{t('webhooks.active')}</label>
                <p className="text-xs text-muted-foreground">{t('webhooks.activeDesc')}</p>
              </div>
              <button
                role="switch"
                aria-checked={active}
                onClick={() => setActive(!active)}
                className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 ease-in-out focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 ${
                  active ? 'bg-primary' : 'bg-input'
                }`}
              >
                <span
                  aria-hidden="true"
                  className={`pointer-events-none inline-block h-5 w-5 rounded-full bg-background shadow-lg ring-0 transition duration-200 ease-in-out ${
                    active ? 'translate-x-5' : 'translate-x-0'
                  }`}
                />
              </button>
            </div>

            {/* 表单按钮栏 */}
            <div className="flex gap-2 pt-2">
              <Button
                type="button"
                onClick={() => handleSave(active)}
                disabled={createMutation.isPending || updateMutation.isPending}
              >
                {t('webhooks.save')}
              </Button>
              <Button
                type="button"
                variant="default"
                onClick={() => handleSave(true)}
                disabled={createMutation.isPending || updateMutation.isPending}
                className="bg-primary hover:bg-primary/90 text-primary-foreground"
              >
                {t('webhooks.saveAndEnable')}
              </Button>
              <Button
                type="button"
                variant="outline"
                onClick={resetForm}
                disabled={createMutation.isPending || updateMutation.isPending}
              >
                {t('webhooks.cancel')}
              </Button>
            </div>

            {/* 测试结果展示区域 */}
            {testResult && (
              <div className="mt-6 border border-border/80 rounded-xl p-4 bg-secondary/20 space-y-3 animate-in fade-in duration-200">
                <div className="flex items-center justify-between border-b border-border/60 pb-2">
                  <h4 className="text-sm font-semibold flex items-center gap-1.5 text-foreground">
                    <Play className="h-4 w-4 text-primary animate-pulse" />
                    测试投递结果
                  </h4>
                  <span
                    className={`text-xs px-2 py-0.5 rounded-full font-medium ${
                      testResult.success
                        ? 'bg-green-500/15 text-green-700 dark:text-green-400'
                        : 'bg-red-500/15 text-red-700 dark:text-red-400'
                    }`}
                  >
                    {testResult.success ? '投递成功' : '投递失败'}
                  </span>
                </div>

                <div className="grid grid-cols-2 gap-4 text-xs">
                  <div>
                    <span className="text-muted-foreground block mb-0.5 font-medium">投递时间</span>
                    <span className="font-mono text-foreground/80">{new Date(testResult.deliveredAt).toLocaleString()}</span>
                  </div>
                  <div>
                    <span className="text-muted-foreground block mb-0.5 font-medium">响应状态码</span>
                    <span className={`font-semibold font-mono text-sm ${testResult.success ? 'text-green-600 dark:text-green-400' : 'text-red-600 dark:text-red-400'}`}>
                      {testResult.responseStatus || 'N/A (无响应/超时)'}
                    </span>
                  </div>
                  <div className="col-span-2">
                    <span className="text-muted-foreground block mb-0.5 font-medium">投递 ID</span>
                    <span className="font-mono text-muted-foreground select-all">{testResult.deliveryId}</span>
                  </div>
                </div>

                {testResult.requestHeaders && (
                  <div className="space-y-1">
                    <span className="text-xs text-muted-foreground font-medium">请求头 (Request Headers)</span>
                    <pre className="text-[11px] font-mono bg-background/50 border border-border/40 rounded-lg p-2.5 max-h-32 overflow-y-auto whitespace-pre-wrap select-all">
                      {testResult.requestHeaders}
                    </pre>
                  </div>
                )}

                <div className="space-y-1">
                  <span className="text-xs text-muted-foreground font-medium">响应内容 (Response Body)</span>
                  <pre className="text-[11px] font-mono bg-background/50 border border-border/40 rounded-lg p-2.5 max-h-40 overflow-y-auto whitespace-pre-wrap select-all">
                    {testResult.responseBody || '无返回体'}
                  </pre>
                </div>
              </div>
            )}
          </CardContent>
        </Card>
      )}
    </div>
  )
}
