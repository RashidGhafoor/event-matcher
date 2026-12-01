import { useEffect, useRef, useState } from 'react'
import { decide, getEvents, getFeeds, undo, type Answer, type MatchResult, type RawFeed, type ReviewItem } from './api'
import { FeedsView } from './components/FeedsView'
import { ResultsView } from './components/ResultsView'

interface Toast {
  text: string
  item: Pick<ReviewItem, 'kind' | 'listingId'>
}

const TOAST_TEXT: Record<Answer, (title?: string) => string> = {
  MERGE: (title) => `Merged into “${title}”`,
  KEEP_SEPARATE: () => 'Kept as a separate event',
  CONFIRM: () => 'Marked as the makeup game',
  REJECT: () => 'Not linked: two different games',
}

export default function App() {
  const [feeds, setFeeds] = useState<RawFeed[] | null>(null)
  const [result, setResult] = useState<MatchResult | null>(null)
  const [step, setStep] = useState<'feeds' | 'results'>('feeds')
  const [matching, setMatching] = useState(false)
  const [busy, setBusy] = useState<string | null>(null)   // listing id being decided
  const [error, setError] = useState<string | null>(null)
  const [toast, setToast] = useState<Toast | null>(null)
  const toastTimer = useRef<number | undefined>(undefined)

  useEffect(() => {
    getFeeds().then(setFeeds).catch((e: Error) => setError(e.message))
  }, [])

  async function match() {
    setMatching(true)
    setError(null)
    try {
      setResult(await getEvents())
      setStep('results')
      window.scrollTo({ top: 0 })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setMatching(false)
    }
  }

  function showToast(t: Toast) {
    window.clearTimeout(toastTimer.current)
    setToast(t)
    toastTimer.current = window.setTimeout(() => setToast(null), 6000)
  }

  async function onDecide(item: ReviewItem, decision: Answer) {
    setBusy(item.listingId)
    setError(null)
    try {
      const next = await decide(item, decision)
      setResult(next)
      showToast({ item, text: TOAST_TEXT[decision](item.ifMerged?.title) })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  async function onUndo(item: Toast['item']) {
    setToast(null)
    try {
      setResult(await undo(item))
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <div className="min-h-screen">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-6xl items-center gap-3 px-4 py-4">
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-600 text-white">≡</span>
          <div>
            <h1 className="font-semibold leading-tight">Event matcher</h1>
            <p className="text-xs text-slate-500">One clean list of events from many ticket partners</p>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-8">
        {error && (
          <p className="mb-6 rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
            {error}. Is the backend running on port 8080?
          </p>
        )}
        {!feeds && !error && <p className="text-slate-500">Loading the feeds…</p>}

        {feeds && step === 'feeds' && <FeedsView feeds={feeds} matching={matching} onMatch={match} />}
        {result && step === 'results' && (
          <ResultsView result={result} busy={busy} onDecide={onDecide} onBack={() => setStep('feeds')} />
        )}
      </main>

      {toast && (
        <div className="fixed inset-x-0 bottom-6 flex justify-center px-4">
          <div className="flex items-center gap-4 rounded-lg bg-slate-900 px-4 py-3 text-sm text-white shadow-lg">
            <span>{toast.text}</span>
            <button onClick={() => onUndo(toast.item)} className="font-medium text-indigo-300 hover:text-indigo-200">
              Undo
            </button>
          </div>
        </div>
      )}
    </div>
  )
}
