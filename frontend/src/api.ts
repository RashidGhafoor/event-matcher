// Types mirror the backend's JSON (EventMatcher.Result).

export type Decision = 'AUTO_MERGED' | 'MERGED_BY_REVIEW' | 'SINGLE'

export interface ListingView {
  id: string
  feed: string
  feedName: string
  title: string
  venue: string
  start: string // exactly as the partner sent it
  startUtc: string | null
  startLocal: string | null // e.g. "Sun 13 Dec · 1:00 PM EST", in the venue's time zone
  flags: string[]
}

export interface RawFeed {
  feed: string
  name: string
  file: string
  columns: string[]
  rows: Record<string, string>[]
}

export interface MatchEvent {
  id: string
  decision: Decision
  confidence: number | null
  title: string
  venue: string
  startUtc: string | null
  startLocal: string | null
  status: string
  listings: ListingView[]
  notes: string[]
  /** Similar events this one was kept apart from, and why ("starts 6 h apart, more than the 3 h limit"). */
  notMerged: { eventId: string; reason: string }[]
}

/** SAME_GAME: merge or keep separate. RESCHEDULE: is this the makeup of a postponed game? (never a merge) */
export interface ReviewItem {
  kind: 'SAME_GAME' | 'RESCHEDULE'
  listingId: string
  candidateEventId: string
  candidateListingIds: string[]
  score: number | null
  reasons: string[]
  question: string
  ifMerged: { title: string; venue: string; startLocal: string | null; listings: number } | null
}

export type Answer = 'MERGE' | 'KEEP_SEPARATE' | 'CONFIRM' | 'REJECT'

export interface Link {
  fromEventId: string
  toEventId: string
  type: string
  confirmed: boolean
  reasons: string[]
}

export interface Summary {
  listings: number
  events: number
  autoMerged: number
  mergedByReview: number
  singles: number
  reviewItems: number
  links: number
  decisions: number
  autoMergeThreshold: number
  reviewThreshold: number
}

export interface ReviewDecision {
  listingId: string
  targetListingId: string
  type: 'MERGE' | 'KEEP_SEPARATE'
}

export interface MatchResult {
  summary: Summary
  events: MatchEvent[]
  reviewQueue: ReviewItem[]
  links: Link[]
  decisions: ReviewDecision[]
}

async function request(path: string, init?: RequestInit): Promise<MatchResult> {
  const res = await fetch(path, init)
  if (!res.ok) {
    const body = await res.json().catch(() => null)
    throw new Error(body?.message || body?.error || `Request failed (${res.status})`)
  }
  return res.json()
}

export async function getFeeds(): Promise<RawFeed[]> {
  const res = await fetch('/api/feeds')
  if (!res.ok) throw new Error(`Could not load the feeds (${res.status})`)
  return res.json()
}

export const getEvents = () => request('/api/events')

const answerPath = (item: Pick<ReviewItem, 'kind' | 'listingId'>) =>
  `/api/${item.kind === 'RESCHEDULE' ? 'links' : 'review'}/${encodeURIComponent(item.listingId)}`

export const decide = (item: ReviewItem, decision: Answer) =>
  request(answerPath(item), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ decision }),
  })

export const undo = (item: Pick<ReviewItem, 'kind' | 'listingId'>) => request(answerPath(item), { method: 'DELETE' })
