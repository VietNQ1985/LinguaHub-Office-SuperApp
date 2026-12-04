import { useEffect, useMemo, useRef, useState } from 'react'

export type TaskSourceSnapshot = {
  conversationId: string
  text: string
  messages: Array<{ text: string; side: 'left' | 'right' | 'center' }>
  service: string
  capturedAt: number
}

export type WorkTask = {
  id?: string
  title: string
  description: string
  assignedBy?: string
  waiting?: boolean
  status: 'todo' | 'doing' | 'done'
  remindAt: number | null
  dueAt?: number | null
  important?: boolean
  steps?: { id: string; text: string; done: boolean }[]
  source?: { service: string; conversationId: string; evidence: string }
  updatedAt?: number
}

type SortKey = 'priority' | 'updated' | 'title'

const KNOWN_CHAT_SERVICES = new Set(['whatsapp', 'teams', 'outlook', 'zalo', 'telegram', 'zoom', 'meet'])
const blank = (): WorkTask => ({ title: '', description: '', status: 'todo', remindAt: null, dueAt: null, steps: [], important: false })
const label = (service: string) => ({ whatsapp: 'WhatsApp', teams: 'Microsoft Teams', outlook: 'Outlook', zalo: 'Zalo Web', telegram: 'Telegram', zoom: 'Zoom', meet: 'Google Meet', dashboard: 'Tổng quan', documents: 'Tài liệu', memory: 'Bộ nhớ AI' }[service] || service)

const localDate = (time: number | null | undefined) => {
  if (typeof time !== 'number' || !Number.isFinite(time)) return ''
  const date = new Date(time - new Date(time).getTimezoneOffset() * 60000)
  return Number.isFinite(date.getTime()) ? date.toISOString().slice(0, 16) : ''
}

const parseLocalDate = (raw: string): number | null => {
  if (!raw) return null
  const ts = new Date(raw).getTime()
  return Number.isFinite(ts) ? ts : null
}

const dayEnd = (now: number) => {
  const d = new Date(now)
  d.setHours(23, 59, 59, 999)
  return d.getTime()
}

const presetDue = (daysAhead: number, hour = 17) => {
  const d = new Date()
  d.setDate(d.getDate() + daysAhead)
  d.setHours(hour, 0, 0, 0)
  return d.getTime()
}

const nextStatus = (status: WorkTask['status']): WorkTask['status'] =>
  status === 'todo' ? 'doing' : status === 'doing' ? 'done' : 'todo'

const statusLabel = (status: WorkTask['status']) =>
  status === 'doing' ? 'Đang làm' : status === 'done' ? 'Đã xong' : 'Chưa làm'

export function taskMatches(task: WorkTask, filter: string, now: number) {
  if (filter === 'done') return task.status === 'done'
  if (task.status === 'done') return false
  if (filter === 'important') return !!task.important
  if (filter === 'today') return !!task.dueAt && task.dueAt <= dayEnd(now)
  if (filter === 'overdue') return !!task.dueAt && task.dueAt < now
  if (filter === 'doing') return task.status === 'doing'
  if (filter === 'waiting') return !!task.waiting
  return true
}

function notifyTasksChanged() {
  window.dispatchEvent(new Event('linguahub:tasks-changed'))
}

export function WorkTasks({
  service,
  model,
  sourceSnapshot,
  onBack,
  onOpenService,
}: {
  service: string
  model: string
  sourceSnapshot?: TaskSourceSnapshot | null
  onBack?: () => void
  onOpenService?: (service: string) => void
}) {
  const [rows, setRows] = useState<WorkTask[]>([])
  const [draft, setDraft] = useState<WorkTask | null>(null)
  const [quick, setQuick] = useState('')
  const [filter, setFilter] = useState('all')
  const [query, setQuery] = useState('')
  const [sourceFilter, setSourceFilter] = useState('all')
  const [sortBy, setSortBy] = useState<SortKey>('priority')
  const [suggestions, setSuggestions] = useState<WorkTask[]>([])
  const [busy, setBusy] = useState(false)
  const [saving, setSaving] = useState(false)
  const [message, setMessage] = useState('')
  const [step, setStep] = useState('')
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null)
  const [confirmClearDone, setConfirmClearDone] = useState(false)
  const [clock, setClock] = useState(Date.now())
  const generation = useRef(0)
  const request = useRef<string | null>(null)
  const latestSource = useRef(sourceSnapshot)
  latestSource.current = sourceSnapshot

  const refresh = () => window.lingua.listTasks().then(setRows)
  const cancel = () => {
    generation.current++
    if (request.current) void window.lingua.cancelAi(request.current).catch(() => {})
    request.current = null
    setBusy(false)
  }

  useEffect(() => {
    void refresh().catch(() => setMessage('Chưa đọc được công việc.'))
    const timer = setInterval(() => setClock(Date.now()), 60000)
    return () => {
      clearInterval(timer)
      generation.current++
      if (request.current) void window.lingua.cancelAi(request.current).catch(() => {})
    }
  }, [])

  useEffect(() => {
    cancel()
    setSuggestions([])
  }, [service, model, sourceSnapshot])

  useEffect(() => {
    if (!draft) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setDraft(null)
        setConfirmDeleteId(null)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [draft])

  const availableSources = useMemo(
    () => [...new Set(rows.flatMap(r => (r.source ? [r.source.service] : [])))],
    [rows],
  )

  useEffect(() => {
    if (sourceFilter !== 'all' && !availableSources.includes(sourceFilter)) {
      setSourceFilter('all')
    }
  }, [availableSources, sourceFilter])

  const persist = async (value: WorkTask) => {
    setSaving(true)
    try {
      const saved = await window.lingua.saveTask(value)
      setRows(current => {
        const exists = saved.id && current.some(row => row.id === saved.id)
        return exists ? current.map(row => (row.id === saved.id ? saved : row)) : [saved, ...current]
      })
      setDraft(current => (current?.id && saved.id && current.id === saved.id ? saved : current))
      notifyTasksChanged()
      return saved
    } catch (e) {
      setMessage(e instanceof Error ? e.message : String(e))
      return null
    } finally {
      setSaving(false)
    }
  }

  const removeTask = async (id: string) => {
    setSaving(true)
    try {
      await window.lingua.deleteTask(id)
      setRows(current => current.filter(row => row.id !== id))
      setDraft(current => (current?.id === id ? null : current))
      setConfirmDeleteId(null)
      setMessage('Đã xóa công việc.')
      notifyTasksChanged()
    } catch (e) {
      setMessage(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const clearDoneTasks = async () => {
    const doneIds = rows.filter(r => r.status === 'done' && r.id).map(r => r.id!)
    if (!doneIds.length) return
    setSaving(true)
    try {
      for (const id of doneIds) await window.lingua.deleteTask(id)
      setRows(current => current.filter(row => row.status !== 'done'))
      setDraft(current => (current?.status === 'done' ? null : current))
      setConfirmClearDone(false)
      setMessage(`Đã dọn ${doneIds.length} việc đã xong.`)
      notifyTasksChanged()
    } catch (e) {
      setMessage(e instanceof Error ? e.message : String(e))
    } finally {
      setSaving(false)
    }
  }

  const addSuggestion = async (item: WorkTask) => {
    if (rows.some(row => row.title.trim().toLocaleLowerCase('vi') === item.title.trim().toLocaleLowerCase('vi') && row.status !== 'done')) {
      setMessage('Việc này đã có trong danh sách.')
      return
    }
    const saved = await persist(item)
    if (saved) {
      setSuggestions(items => items.filter(value => value !== item))
      setMessage('Đã thêm công việc. Chọn việc để đặt hạn hoặc giờ nhắc.')
    }
  }

  const capture = async () => {
    const version = ++generation.current
    setBusy(true)
    setMessage('')
    setSuggestions([])
    try {
      const cached = sourceSnapshot
      if (cached === null) {
        setMessage('Quay lại chat/email, bật quyền đọc và mở lại Công việc để lấy nguồn.')
        return
      }
      if (!cached && !(await window.lingua.hasVisibleChatReadAuthorization()) && !(await window.lingua.authorizeVisibleChatRead())) {
        setMessage('Anh chưa cấp quyền đọc nội dung chat/email.')
        return
      }
      const source = cached || (await window.lingua.readVisibleChat())
      if (version !== generation.current) return
      if (!source?.text.trim()) throw new Error('Chưa có nội dung nguồn. Mở chat/email rồi vào Công việc.')
      if (model.startsWith('chatgpt:') && !(await window.lingua.allowCloud())) {
        setMessage('Anh chưa cho phép gửi nội dung đến ChatGPT.')
        return
      }
      if (version !== generation.current) return
      if (cached && latestSource.current !== cached) return
      if (!cached) {
        const check = await window.lingua.readVisibleChat()
        if (version !== generation.current) return
        if (check?.conversationId !== source.conversationId || check.text !== source.text) {
          throw new Error('Nội dung đã đổi. Anh lấy lại nguồn.')
        }
      }
      const id = 'tasks-' + crypto.randomUUID()
      request.current = id
      const value = (await window.lingua.runAi('extractTasks', source.text.slice(0, 11000), model, id)) as {
        actions?: { text: string; evidence: string; deadline?: string | null; assignedBy?: string | null }[]
      }
      if (version !== generation.current) return
      if (cached && latestSource.current !== cached) return
      if (!cached) {
        const check = await window.lingua.readVisibleChat()
        if (version !== generation.current) return
        if (check?.conversationId !== source.conversationId || check.text !== source.text) {
          throw new Error('Chat/email đã đổi. Đã bỏ đề xuất cũ.')
        }
      }
      const seen = new Set<string>()
      const next = (value.actions || [])
        .filter(a => typeof a.text === 'string' && a.text.trim() && typeof a.evidence === 'string' && a.evidence.trim())
        .filter(a => {
          const key = a.text.trim().toLocaleLowerCase('vi')
          if (seen.has(key)) return false
          seen.add(key)
          return true
        })
        .slice(0, 10)
        .map(a => ({
          ...blank(),
          title: a.text.trim().slice(0, 200),
          assignedBy: typeof a.assignedBy === 'string' && a.assignedBy.trim() ? a.assignedBy.trim().slice(0, 200) : '',
          description: a.deadline ? `Hạn trong nguồn: ${a.deadline}. Cần xác nhận ngày giờ.` : '',
          source: { service, conversationId: source.conversationId, evidence: a.evidence },
        }))
      setSuggestions(next)
      setMessage(next.length ? `Tìm thấy ${next.length} đề xuất. Chỉ lưu những việc anh bấm Thêm.` : 'Không tìm thấy đầu việc rõ ràng trong nguồn.')
    } catch (e) {
      if (version === generation.current) setMessage(e instanceof Error ? e.message : String(e))
    } finally {
      if (version === generation.current) {
        setBusy(false)
        request.current = null
      }
    }
  }

  const counts = useMemo(() => {
    const endToday = dayEnd(clock)
    const c = { all: 0, today: 0, important: 0, overdue: 0, doing: 0, waiting: 0, done: 0 }
    for (const row of rows) {
      if (row.status === 'done') {
        c.done++
        continue
      }
      c.all++
      if (row.important) c.important++
      if (row.dueAt && row.dueAt <= endToday) c.today++
      if (row.dueAt && row.dueAt < clock) c.overdue++
      if (row.status === 'doing') c.doing++
      if (row.waiting) c.waiting++
    }
    return c
  }, [rows, clock])

  const filtered = useMemo(() => {
    const q = query.trim().toLocaleLowerCase('vi')
    return rows
      .filter(row => {
        if (!taskMatches(row, filter, clock)) return false
        if (sourceFilter !== 'all' && row.source?.service !== sourceFilter) return false
        if (!q) return true
        const haystack = [
          row.title,
          row.description,
          row.assignedBy || '',
          row.source?.evidence || '',
          ...(row.steps?.map(s => s.text) || []),
        ]
          .join(' ')
          .toLocaleLowerCase('vi')
        return haystack.includes(q)
      })
      .sort((a, b) => {
        if (sortBy === 'updated') return (b.updatedAt || 0) - (a.updatedAt || 0)
        if (sortBy === 'title') return a.title.localeCompare(b.title, 'vi')
        return (
          Number(!!b.important) - Number(!!a.important) ||
          (a.dueAt || Infinity) - (b.dueAt || Infinity) ||
          (b.updatedAt || 0) - (a.updatedAt || 0)
        )
      })
  }, [rows, filter, clock, sourceFilter, query, sortBy])

  const snooze = async (item: WorkTask, hours: number) => {
    const saved = await persist({ ...item, remindAt: Date.now() + hours * 3600000 })
    if (saved) setMessage(`Đã dời nhắc lại sau ${hours} giờ.`)
  }

  const addStepToDraft = () => {
    if (!draft || !step.trim() || (draft.steps?.length || 0) >= 30) return
    setDraft({
      ...draft,
      steps: [...(draft.steps || []), { id: crypto.randomUUID(), text: step.trim(), done: false }],
    })
    setStep('')
  }

  const isChatSource = KNOWN_CHAT_SERVICES.has(service)

  return (
    <section className="task-center" aria-label="Quản lý công việc">
      <header className="task-center-header">
        <div>
          <p className="task-eyebrow">KHÔNG GIAN LÀM VIỆC</p>
          <h1>Công việc của tôi</h1>
          <p>
            {counts.all} việc cần làm · {counts.doing} đang làm · {counts.overdue} quá hạn
          </p>
        </div>
        <button type="button" className="secondary-button" onClick={onBack}>
          ← Quay lại {label(service)}
        </button>
      </header>

      <div className="task-center-layout">
        <nav className="task-sidebar" aria-label="Lọc công việc">
          {[
            ['all', '☷ Tất cả', counts.all],
            ['today', '☀ Hôm nay', counts.today],
            ['important', '★ Quan trọng', counts.important],
            ['overdue', '◷ Quá hạn', counts.overdue],
            ['doing', '◉ Đang làm', counts.doing],
            ['waiting', '↩ Chờ phản hồi', counts.waiting],
            ['done', '✓ Đã xong', counts.done],
          ].map(([id, name, count]) => (
            <button
              type="button"
              key={id as string}
              aria-pressed={filter === id}
              className={filter === id ? 'selected' : ''}
              onClick={() => {
                setFilter(id as string)
                setConfirmClearDone(false)
              }}
            >
              {name}
              <span>{count}</span>
            </button>
          ))}
          <p>Danh sách riêng trên máy này. Nhắc hạn cần LinguaHub đang chạy.</p>
        </nav>

        <main className="task-main">
          <div className="task-tools">
            <input
              aria-label="Tìm công việc"
              placeholder="Tìm tên việc, người giao, bước làm hoặc trích dẫn…"
              value={query}
              onChange={e => setQuery(e.target.value)}
            />
            <select aria-label="Lọc nguồn" value={sourceFilter} onChange={e => setSourceFilter(e.target.value)}>
              <option value="all">Mọi nguồn</option>
              {availableSources.map(s => (
                <option key={s} value={s}>
                  {label(s)}
                </option>
              ))}
            </select>
            <select aria-label="Sắp xếp" value={sortBy} onChange={e => setSortBy(e.target.value as SortKey)}>
              <option value="priority">Ưu tiên &amp; Hạn</option>
              <option value="updated">Mới cập nhật</option>
              <option value="title">Tên A–Z</option>
            </select>
          </div>

          <form
            className="task-quick-add"
            onSubmit={async e => {
              e.preventDefault()
              if (!quick.trim() || saving) return
              const saved = await persist({ ...blank(), title: quick.trim() })
              if (saved) {
                setQuick('')
                setMessage('Đã thêm việc.')
              }
            }}
          >
            <input
              aria-label="Thêm nhanh công việc"
              maxLength={200}
              placeholder="＋ Thêm việc cần làm…"
              value={quick}
              onChange={e => setQuick(e.target.value)}
            />
            <button disabled={saving || !quick.trim()} type="submit">
              Thêm việc
            </button>
            <button
              type="button"
              onClick={() => {
                setDraft(blank())
                setStep('')
                setConfirmDeleteId(null)
              }}
            >
              Chi tiết
            </button>
          </form>

          {isChatSource && (
            <section className="task-source-capture">
              <div>
                <strong>Tìm việc từ {label(service)}</strong>
                <small>
                  {sourceSnapshot
                    ? `Nguồn lấy lúc ${new Date(sourceSnapshot.capturedAt).toLocaleTimeString('vi-VN')}. Quay lại ứng dụng để cập nhật.`
                    : 'Mở chat/email, bật đọc nội dung rồi quay lại đây.'}
                </small>
              </div>
              <button
                className="primary-button"
                type="button"
                disabled={busy || !model || sourceSnapshot === null}
                onClick={() => void capture()}
              >
                {busy ? 'Đang tìm…' : '⌕ Tìm việc trong chat/email'}
              </button>
              {busy && (
                <button type="button" onClick={cancel}>
                  Hủy
                </button>
              )}
            </section>
          )}

          {suggestions.length > 0 && (
            <section className="task-proposals">
              <h2>AI đề xuất · chọn việc muốn lưu</h2>
              {suggestions.map((item, i) => (
                <article key={`${item.title}-${i}`}>
                  <div>
                    <strong>{item.title}</strong>
                    {item.assignedBy && <small>Người giao: {item.assignedBy}</small>}
                    <blockquote>{item.source?.evidence}</blockquote>
                    {item.description && <small>{item.description}</small>}
                  </div>
                  <button type="button" disabled={saving} onClick={() => void addSuggestion(item)}>
                    ＋ Thêm
                  </button>
                  <button
                    type="button"
                    aria-label={`Bỏ đề xuất ${item.title}`}
                    onClick={() => setSuggestions(list => list.filter(x => x !== item))}
                  >
                    ×
                  </button>
                </article>
              ))}
            </section>
          )}

          {filter === 'done' && counts.done > 0 && (
            <div className="task-bulk-bar">
              {confirmClearDone ? (
                <>
                  <span>Xóa toàn bộ {counts.done} việc đã xong?</span>
                  <button type="button" className="task-delete" disabled={saving} onClick={() => void clearDoneTasks()}>
                    Xác nhận xóa
                  </button>
                  <button type="button" className="secondary-button" onClick={() => setConfirmClearDone(false)}>
                    Hủy
                  </button>
                </>
              ) : (
                <button type="button" className="secondary-button" disabled={saving} onClick={() => setConfirmClearDone(true)}>
                  Dọn {counts.done} việc đã xong
                </button>
              )}
            </div>
          )}

          {message && (
            <p className="task-message" role="status">
              {message}
            </p>
          )}

          <div className="task-list" aria-label="Danh sách công việc">
            {filtered.map(item => (
              <article className={item.status === 'done' ? 'task-row completed' : 'task-row'} key={item.id}>
                <input
                  aria-label={`Hoàn thành ${item.title}`}
                  type="checkbox"
                  checked={item.status === 'done'}
                  disabled={saving}
                  onChange={e => void persist({ ...item, status: e.target.checked ? 'done' : 'todo' })}
                />
                <button
                  className="task-row-body"
                  type="button"
                  onClick={() => {
                    setDraft(item)
                    setStep('')
                    setConfirmDeleteId(null)
                  }}
                >
                  <strong>{item.title}</strong>
                  <div className="task-row-meta">
                    {item.status === 'doing' && <span className="status-doing">◉ Đang làm</span>}
                    {item.assignedBy && <span>Người giao: {item.assignedBy}</span>}
                    {item.waiting && <span>Chờ phản hồi</span>}
                    {item.source && <span>{label(item.source.service)}</span>}
                    {item.dueAt && (
                      <span className={item.dueAt < clock && item.status !== 'done' ? 'overdue' : ''}>
                        Hạn {new Date(item.dueAt).toLocaleString('vi-VN')}
                      </span>
                    )}
                    {item.remindAt && <span>🔔 {new Date(item.remindAt).toLocaleString('vi-VN')}</span>}
                    {!!item.steps?.length && (
                      <span>
                        {item.steps.filter(s => s.done).length}/{item.steps.length} bước
                      </span>
                    )}
                  </div>
                  {item.source && <blockquote>“{item.source.evidence}”</blockquote>}
                </button>
                <button
                  type="button"
                  className="task-status-cycle"
                  title={`Chuyển trạng thái (hiện tại: ${statusLabel(item.status)})`}
                  aria-label={`Đổi trạng thái ${item.title}`}
                  disabled={saving}
                  onClick={() => void persist({ ...item, status: nextStatus(item.status) })}
                >
                  {item.status === 'doing' ? '◉' : item.status === 'done' ? '✓' : '○'}
                </button>
                <button
                  type="button"
                  aria-label={`Đánh dấu quan trọng ${item.title}`}
                  aria-pressed={!!item.important}
                  disabled={saving}
                  onClick={() => void persist({ ...item, important: !item.important })}
                >
                  {item.important ? '★' : '☆'}
                </button>
              </article>
            ))}
          </div>

          {!filtered.length && (
            <div className="task-empty">
              <span>✓</span>
              <h2>{filter === 'done' ? 'Chưa có việc hoàn thành' : 'Danh sách đang trống'}</h2>
              <p>Thêm một việc hoặc tìm đầu việc từ chat/email đang chọn.</p>
            </div>
          )}
        </main>

        {draft && (
          <aside className="task-editor" aria-label="Chi tiết công việc">
            <div className="task-editor-heading">
              <h2>{draft.id ? 'Chi tiết công việc' : 'Tạo công việc'}</h2>
              <button
                type="button"
                aria-label="Đóng chi tiết"
                onClick={() => {
                  setDraft(null)
                  setConfirmDeleteId(null)
                }}
              >
                ×
              </button>
            </div>
            <form
              onSubmit={async e => {
                e.preventDefault()
                if (await persist(draft)) {
                  setDraft(null)
                  setConfirmDeleteId(null)
                }
              }}
            >
              <label>
                Tên công việc
                <input
                  required
                  maxLength={200}
                  value={draft.title}
                  onChange={e => setDraft({ ...draft, title: e.target.value })}
                />
              </label>
              <label>
                Người giao việc
                <input
                  maxLength={200}
                  value={draft.assignedBy || ''}
                  onChange={e => setDraft({ ...draft, assignedBy: e.target.value })}
                />
              </label>
              <label>
                <input
                  type="checkbox"
                  checked={!!draft.waiting}
                  onChange={e => setDraft({ ...draft, waiting: e.target.checked })}
                />{' '}
                Chờ phản hồi
              </label>
              <label>
                Ghi chú
                <textarea
                  maxLength={5000}
                  value={draft.description}
                  onChange={e => setDraft({ ...draft, description: e.target.value })}
                />
              </label>
              <label>
                Trạng thái
                <select
                  value={draft.status}
                  onChange={e => setDraft({ ...draft, status: e.target.value as WorkTask['status'] })}
                >
                  <option value="todo">Chưa làm</option>
                  <option value="doing">Đang làm</option>
                  <option value="done">Đã xong</option>
                </select>
              </label>
              <label>
                Hạn hoàn thành
                <input
                  type="datetime-local"
                  value={localDate(draft.dueAt)}
                  onChange={e => setDraft({ ...draft, dueAt: parseLocalDate(e.target.value) })}
                />
              </label>
              <div className="task-reminder-presets">
                <button type="button" onClick={() => setDraft({ ...draft, dueAt: presetDue(0) })}>
                  Hôm nay 17:00
                </button>
                <button type="button" onClick={() => setDraft({ ...draft, dueAt: presetDue(1) })}>
                  Mai 17:00
                </button>
                <button type="button" onClick={() => setDraft({ ...draft, dueAt: presetDue(7) })}>
                  Tuần sau
                </button>
                <button type="button" onClick={() => setDraft({ ...draft, dueAt: null })}>
                  Bỏ hạn
                </button>
              </div>
              <label>
                Nhắc tôi lúc
                <input
                  type="datetime-local"
                  value={localDate(draft.remindAt)}
                  onChange={e => setDraft({ ...draft, remindAt: parseLocalDate(e.target.value) })}
                />
              </label>
              <div className="task-reminder-presets">
                <button type="button" onClick={() => setDraft({ ...draft, remindAt: Date.now() + 3600000 })}>
                  Sau 1 giờ
                </button>
                <button
                  type="button"
                  onClick={() => {
                    const d = new Date()
                    d.setDate(d.getDate() + 1)
                    d.setHours(9, 0, 0, 0)
                    setDraft({ ...draft, remindAt: d.getTime() })
                  }}
                >
                  Mai 9:00
                </button>
                <button type="button" onClick={() => setDraft({ ...draft, remindAt: null })}>
                  Bỏ nhắc
                </button>
              </div>
              <fieldset>
                <legend>Các bước thực hiện</legend>
                {draft.steps?.map(s => (
                  <label className="task-step" key={s.id}>
                    <input
                      type="checkbox"
                      checked={s.done}
                      onChange={e =>
                        setDraft({
                          ...draft,
                          steps: draft.steps?.map(x => (x.id === s.id ? { ...x, done: e.target.checked } : x)),
                        })
                      }
                    />
                    {s.text}
                    <button
                      type="button"
                      aria-label={`Xóa bước ${s.text}`}
                      onClick={() => setDraft({ ...draft, steps: draft.steps?.filter(x => x.id !== s.id) })}
                    >
                      ×
                    </button>
                  </label>
                ))}
                <div className="task-step-add">
                  <input
                    aria-label="Bước mới"
                    maxLength={200}
                    placeholder="Nhập bước rồi bấm Enter hoặc ＋"
                    value={step}
                    onChange={e => setStep(e.target.value)}
                    onKeyDown={e => {
                      if (e.key === 'Enter') {
                        e.preventDefault()
                        addStepToDraft()
                      }
                    }}
                  />
                  <button
                    type="button"
                    disabled={!step.trim() || (draft.steps?.length || 0) >= 30}
                    onClick={addStepToDraft}
                  >
                    ＋
                  </button>
                </div>
              </fieldset>
              {draft.source && (
                <details>
                  <summary>Nguồn: {label(draft.source.service)}</summary>
                  <blockquote>{draft.source.evidence}</blockquote>
                  <div className="task-source-actions">
                    {onOpenService && KNOWN_CHAT_SERVICES.has(draft.source.service) && (
                      <button type="button" onClick={() => onOpenService(draft.source!.service)}>
                        Mở {label(draft.source.service)}
                      </button>
                    )}
                    <button type="button" onClick={() => setDraft({ ...draft, source: undefined })}>
                      Gỡ trích dẫn
                    </button>
                  </div>
                </details>
              )}
              <button className="primary-button" type="submit" disabled={saving}>
                {saving ? 'Đang lưu…' : 'Lưu công việc'}
              </button>
            </form>
            {draft.id && (
              <>
                <button type="button" disabled={saving} onClick={() => void snooze(draft, 1)}>
                  Nhắc lại sau 1 giờ
                </button>
                {confirmDeleteId === draft.id ? (
                  <div className="task-confirm-delete">
                    <button
                      className="task-delete"
                      type="button"
                      disabled={saving}
                      onClick={() => void removeTask(draft.id!)}
                    >
                      Xác nhận xóa
                    </button>
                    <button type="button" className="secondary-button" onClick={() => setConfirmDeleteId(null)}>
                      Hủy
                    </button>
                  </div>
                ) : (
                  <button
                    className="task-delete"
                    type="button"
                    disabled={saving}
                    onClick={() => setConfirmDeleteId(draft.id!)}
                  >
                    Xóa công việc
                  </button>
                )}
              </>
            )}
          </aside>
        )}
      </div>
    </section>
  )
}
