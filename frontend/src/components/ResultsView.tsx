import { useState } from 'react'
import type { Answer, Link, ListingView, MatchEvent, MatchResult, ReviewItem } from '../api'
import { DECISION_LABEL, flagText, listingsById, reasonPoint, scoreText, splitLocal } from '../lib/text'

interface Props {
  result: MatchResult
  busy: string | null
  onDecide: (item: ReviewItem, decision: Answer) => void
  onBack: () => void
}

export function ResultsView({ result, busy, onDecide, onBack }: Props) {
  const toReview = result.reviewQueue.length
  const [tab, setTab] = useState<'review' | 'all'>(toReview > 0 ? 'review' : 'all')
  const s = result.summary
  const matched = s.autoMerged + s.mergedByReview
  const shown = visibleEvents(result)
  const singles = shown.filter((e) => e.decision === 'SINGLE').length

  return (
    <>
      <div className="mb-6">
        <button onClick={onBack} className="text-sm text-slate-500 hover:text-slate-900">
          ← Back to the feeds
        </button>
        <p className="mt-3 text-sm font-medium text-indigo-600">Step 2 of 2</p>
        <h2 className="mt-1 text-xl font-semibold">{s.listings} listings became {shown.length} events</h2>
        <p className="mt-1 text-slate-600">
          {matched} matched across partners · {singles} listed only once ·{' '}
          <b className={toReview ? 'text-amber-700' : 'text-emerald-700'}>
            {toReview ? `${toReview} need your decision` : 'nothing left to review'}
          </b>
        </p>
      </div>

      <div className="mb-5 flex gap-1 rounded-lg bg-slate-200/70 p-1 text-sm font-medium sm:inline-flex">
        <TabButton on={tab === 'review'} onClick={() => setTab('review')}>
          Needs your decision {toReview > 0 && <span className="ml-1 rounded-full bg-amber-500 px-2 text-xs text-white">{toReview}</span>}
        </TabButton>
        <TabButton on={tab === 'all'} onClick={() => setTab('all')}>
          All events <span className="ml-1 text-slate-500">{shown.length}</span>
        </TabButton>
      </div>

      {tab === 'review' ? (
        <ReviewList result={result} busy={busy} onDecide={onDecide} />
      ) : (
        <EventsByDay result={result} />
      )}
    </>
  )
}

/**
 * Events for "All events". A listing that is waiting for a same-game answer is left out: until a person
 * decides, it isn't an event of its own yet. It shows up only in "Needs your decision".
 */
function visibleEvents(result: MatchResult): MatchEvent[] {
  const waiting = new Set(result.reviewQueue.filter((r) => r.kind === 'SAME_GAME').map((r) => r.listingId))
  return result.events.filter((e) => !(e.listings.length === 1 && waiting.has(e.listings[0].id)))
}

function TabButton({ on, onClick, children }: { on: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button onClick={onClick}
      className={`flex-1 rounded-md px-4 py-1.5 whitespace-nowrap ${on ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900'}`}>
      {children}
    </button>
  )
}

function ReviewList({ result, busy, onDecide }: Omit<Props, 'onBack'>) {
  if (result.reviewQueue.length === 0) {
    return (
      <div className="rounded-xl border border-dashed border-emerald-300 bg-emerald-50 p-8 text-center text-emerald-800">
        All done. Every listing is either matched or clearly on its own.
      </div>
    )
  }
  const byId = listingsById(result)
  return (
    <div className="space-y-4">
      {result.reviewQueue.map((item) => (
        <ReviewCard key={`${item.kind}-${item.listingId}`} item={item} result={result} byId={byId}
          busy={busy === item.listingId} onDecide={onDecide} />
      ))}
    </div>
  )
}

function ReviewCard({ item, result, byId, busy, onDecide }: {
  item: ReviewItem
  result: MatchResult
  byId: Map<string, ListingView>
  busy: boolean
  onDecide: Props['onDecide']
}) {
  if (item.kind === 'RESCHEDULE') return <MakeupCard item={item} result={result} busy={busy} onDecide={onDecide} />
  const listing = byId.get(item.listingId)
  const event = result.events.find((e) => e.id === item.candidateEventId)
  // The listing's own flags say *why* something is uncertain. Where a flag explains a reason,
  // show the flag instead of the generic reason, so each point is said once.
  const flagPoints = (listing?.flags ?? []).map((f) => ({ ok: false, text: flagText(f) }))
  const explainsTime = flagPoints.some((f) => /time zone|stadium time/.test(f.text))
  const points = item.reasons.map((r) => reasonPoint(r, byId))
    .filter((p) => !(explainsTime && p.text.includes('best guess')))
  const namesTeams = points.some((p) => p.text.includes("doesn't name the teams"))
  const flags = flagPoints.filter((f) => !(namesTeams && f.text.includes("doesn't name the teams")))
  // An ambiguous-name flag names the teams; the generic reason would repeat it less precisely
  const explainsTeams = flags.some((f) => f.text.includes("so we didn't guess"))
  const reasons = points.filter((p) => !(explainsTeams && p.text.includes('could mean more than one team')))
  const unique = [...reasons.filter((p) => p.ok), ...reasons.filter((p) => !p.ok), ...flags]

  return (
    <article className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
      <header className="flex items-center justify-between gap-4">
        <h3 className="text-lg font-semibold">Are these the same game?</h3>
        {item.score != null && <Confidence score={item.score} />}
      </header>

      {event && listing && (
        <div className="mt-4 grid gap-3 md:grid-cols-[3fr_2fr]">
          <ListingsBox title="What the partners sent" listings={[listing, ...event.listings]} />
          <div className="rounded-lg border border-indigo-200 bg-indigo-50/50 p-3">
            <p className="text-sm font-medium text-indigo-800">If you say yes, Event matcher saves</p>
            <p className="mt-2 font-medium">{item.ifMerged?.title}</p>
            <p className="text-sm text-slate-600">{item.ifMerged?.venue}</p>
            <p className="text-sm text-slate-600">{item.ifMerged?.startLocal ?? 'Time unknown'}</p>
            <p className="mt-2 text-sm text-slate-600">
              {item.ifMerged?.listings} listings: {partnerSummary([...event.listings, listing])}
            </p>
            <p className="mt-3 border-t border-indigo-100 pt-2 text-xs text-slate-500">If you say no, {listing.feedName} {listing.id} stays its own event.</p>
          </div>
        </div>
      )}

      <ul className="mt-4 space-y-1.5 text-sm">
        {unique.map((p) => (
          <li key={p.text} className="flex gap-2">
            <span className={p.ok ? 'text-emerald-600' : 'text-amber-600'}>{p.ok ? '✓' : '⚠'}</span>
            <span className={p.ok ? 'text-slate-700' : 'text-slate-900'}>{p.text}</span>
          </li>
        ))}
      </ul>

      <footer className="mt-4 flex flex-wrap justify-end gap-2">
        <button disabled={busy} onClick={() => onDecide(item, 'KEEP_SEPARATE')}
          className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium hover:bg-slate-50 disabled:opacity-50">
          No, keep separate
        </button>
        <button disabled={busy} onClick={() => onDecide(item, 'MERGE')}
          className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-500 disabled:opacity-50">
          Yes, same game
        </button>
      </footer>
    </article>
  )
}

function ListingsBox({ title, listings }: { title: string; listings: ListingView[] }) {
  return (
    <div className="rounded-lg border border-slate-200 p-3">
      <p className="text-sm font-medium text-slate-600">{title}</p>
      <ul className="mt-2 space-y-1.5 text-sm">
        {listings.map((l) => (
          <li key={l.id} className="rounded-md bg-slate-50 px-2 py-1.5">
            <p>
              <span className="font-medium">{l.feedName}</span>{' '}
              <span className="font-mono text-xs text-slate-500">{l.id}</span>
            </p>
            <p className="text-slate-700">{l.title}</p>
            <p className="text-xs text-slate-500">{l.venue} · {l.startLocal ?? 'time unknown'}</p>
          </li>
        ))}
      </ul>
    </div>
  )
}

/** Postponed game vs its probable makeup game. Either answer keeps them as two events: a link is never a merge. */
function MakeupCard({ item, result, busy, onDecide }: {
  item: ReviewItem
  result: MatchResult
  busy: boolean
  onDecide: Props['onDecide']
}) {
  const postponed = result.events.find((e) => e.listings.some((l) => l.id === item.listingId))
  const makeup = result.events.find((e) => e.id === item.candidateEventId)
  if (!postponed || !makeup) return null
  const when = (e: MatchEvent) => { const { day, time } = splitLocal(e.startLocal); return `${day}, ${time}` }
  return (
    <article className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
      <header>
        <h3 className="text-lg font-semibold">Is this the makeup of the postponed game?</h3>
        <p className="mt-1 text-sm text-slate-600">
          Same teams at the same stadium: one is postponed, the other is {when(makeup)}. No partner says they belong together.
        </p>
      </header>
      <div className="mt-4 grid gap-3 md:grid-cols-2">
        <ListingsBox title={`Postponed · ${when(postponed)}`} listings={postponed.listings} />
        <ListingsBox title={`New date? · ${when(makeup)}`} listings={makeup.listings} />
      </div>
      <div className="mt-4 space-y-0.5 rounded-lg bg-slate-50 px-3 py-2 text-sm text-slate-600">
        <p><b className="text-slate-900">Yes</b> → they stay 2 events (different dates mean different tickets), and the postponed game shows “Moved to {when(makeup)}”</p>
        <p><b className="text-slate-900">No</b> → no link, they are just 2 different games</p>
      </div>
      <footer className="mt-4 flex flex-wrap justify-end gap-2">
        <button disabled={busy} onClick={() => onDecide(item, 'REJECT')}
          className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium hover:bg-slate-50 disabled:opacity-50">
          No, different games
        </button>
        <button disabled={busy} onClick={() => onDecide(item, 'CONFIRM')}
          className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-500 disabled:opacity-50">
          Yes, it's the makeup
        </button>
      </footer>
    </article>
  )
}

/** "Ticket Source, Seat Mart ×2, Gate List": a partner listing a game twice shows up as ×2. */
function partnerSummary(listings: ListingView[]): string {
  const counts = new Map<string, number>()
  for (const l of listings) counts.set(l.feedName, (counts.get(l.feedName) ?? 0) + 1)
  return [...counts].map(([name, c]) => (c > 1 ? `${name} ×${c}` : name)).join(', ')
}

function Confidence({ score }: { score: number }) {
  return (
    <div className="text-right text-sm text-slate-600">
      Score <b className="font-semibold text-slate-900 tabular-nums">{scoreText(score)}</b>
      <span className="block text-xs text-slate-400">auto-merge needs 0.90</span>
    </div>
  )
}

function EventsByDay({ result }: { result: MatchResult }) {
  const days = new Map<string, MatchEvent[]>()
  for (const e of visibleEvents(result)) {
    const { day } = splitLocal(e.startLocal)
    days.set(day, [...(days.get(day) ?? []), e])
  }
  const titleOf = (id: string) => result.events.find((e) => e.id === id)
  const shown = new Map(visibleEvents(result).map((e) => [e.id, e]))
  const inReview = new Set(result.reviewQueue.map((r) => r.listingId))
  return (
    <div className="space-y-6">
      {[...days].map(([day, events]) => (
        <section key={day}>
          <h3 className="mb-2 text-xs font-semibold tracking-wide text-slate-500 uppercase">{day}</h3>
          <div className="divide-y divide-slate-100 overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
            {events.map((e) => {
              const movedTo = result.links.find((l) => l.fromEventId === e.id)
              const movedFrom = result.links.find((l) => l.toEventId === e.id)
              return (
                <EventRow key={e.id} event={e}
                  waiting={e.listings.some((l) => inReview.has(l.id))}
                  movedTo={movedTo && { link: movedTo, event: titleOf(movedTo.toEventId) }}
                  movedFrom={movedFrom && { link: movedFrom, event: titleOf(movedFrom.fromEventId) }}
                  keptApart={e.notMerged.flatMap((nm) => {
                    const other = shown.get(nm.eventId)
                    return other ? [{ event: other, reason: nm.reason }] : []
                  })} />
              )
            })}
          </div>
        </section>
      ))}
    </div>
  )
}

function EventRow({ event, waiting, movedTo, movedFrom, keptApart }: {
  event: MatchEvent
  waiting: boolean
  movedTo?: { link: Link; event?: MatchEvent }
  movedFrom?: { link: Link; event?: MatchEvent }
  keptApart: { event: MatchEvent; reason: string }[]
}) {
  const [open, setOpen] = useState(false)
  const { time } = splitLocal(event.startLocal)
  const partners = [...new Set(event.listings.map((l) => l.feedName))]
  const dot = event.decision === 'SINGLE' ? 'bg-slate-300' : event.decision === 'MERGED_BY_REVIEW' ? 'bg-indigo-500' : 'bg-emerald-500'
  return (
    <div className="px-4 py-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span className={`h-2.5 w-2.5 flex-none rounded-full ${dot}`} />
        <span className="font-medium">{event.title}</span>
        {event.status.startsWith('postponed') && <Pill tone="rose">Postponed</Pill>}
        {event.status.includes('makeup') && <Pill tone="violet">Makeup game</Pill>}
        {waiting && <Pill tone="amber">Waiting for your decision</Pill>}
        <span className="ml-auto text-sm text-slate-500">{time} · {event.venue}</span>
      </div>

      <div className="mt-1 flex flex-wrap items-center gap-x-3 pl-5 text-sm text-slate-500">
        <span>{DECISION_LABEL[event.decision]}</span>
        <span>·</span>
        <span>{partners.length > 1 ? `Listed by ${partners.join(', ')}` : `Only on ${partners[0]}`}</span>
        <button onClick={() => setOpen(!open)} className="text-indigo-600 hover:text-indigo-800">
          {open ? 'Hide source data ▴' : 'Show source data ▾'}
        </button>
      </div>

      {movedTo?.event && (
        <p className="mt-2 ml-5 rounded-md bg-violet-50 px-3 py-1.5 text-sm text-violet-800">
          {movedTo.link.confirmed ? 'Moved to' : 'Probably moved to'} {splitLocal(movedTo.event.startLocal).day},{' '}
          {splitLocal(movedTo.event.startLocal).time}.{' '}
          {movedTo.link.confirmed ? 'Confirmed by a reviewer. Kept as a separate event.' : 'Waiting for your decision.'}
        </p>
      )}
      {movedFrom?.event && (
        <p className="mt-2 ml-5 rounded-md bg-violet-50 px-3 py-1.5 text-sm text-violet-800">
          {movedFrom.link.confirmed ? 'The new date of' : 'Probably the new date of'} the game postponed on{' '}
          {splitLocal(movedFrom.event.startLocal).day}.
        </p>
      )}

      {keptApart.length > 0 && (
        <ul className="mt-2 ml-5 space-y-0.5 text-sm text-slate-500">
          {keptApart.map(({ event: other, reason }) => {
            const { day, time } = splitLocal(other.startLocal)
            return (
              <li key={other.id}>
                Not merged with <span className="text-slate-700">{other.title}</span> ({day}, {time}): {reason}
              </li>
            )
          })}
        </ul>
      )}

      {open && (
        <div className="mt-3 ml-5 overflow-x-auto rounded-lg border border-slate-200">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr>
                <th className="px-3 py-1.5 font-medium">Partner</th>
                <th className="px-3 py-1.5 font-medium">Their title</th>
                <th className="px-3 py-1.5 font-medium">Their stadium</th>
                <th className="px-3 py-1.5 font-medium">Their time</th>
                <th className="px-3 py-1.5 font-medium">Our reading</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {event.listings.map((l) => (
                <tr key={l.id} className="align-top">
                  <td className="px-3 py-1.5 whitespace-nowrap">{l.feedName}</td>
                  <td className="px-3 py-1.5">{l.title}</td>
                  <td className="px-3 py-1.5">{l.venue}</td>
                  <td className="px-3 py-1.5 font-mono text-xs whitespace-nowrap">{l.start}</td>
                  <td className="px-3 py-1.5">
                    <span className="whitespace-nowrap">{l.startLocal ?? 'unknown'}</span>
                    {l.flags.map((f) => (
                      <p key={f} className="text-xs text-amber-700">⚠ {flagText(f)}</p>
                    ))}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function Pill({ tone, children }: { tone: 'rose' | 'violet' | 'amber'; children: React.ReactNode }) {
  const styles = {
    rose: 'bg-rose-100 text-rose-800',
    violet: 'bg-violet-100 text-violet-800',
    amber: 'bg-amber-100 text-amber-800',
  }
  return <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${styles[tone]}`}>{children}</span>
}
