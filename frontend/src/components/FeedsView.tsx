import type { RawFeed } from '../api'

interface Props {
  feeds: RawFeed[]
  matching: boolean
  onMatch: () => void
}

export function FeedsView({ feeds, matching, onMatch }: Props) {
  const total = feeds.reduce((n, f) => n + f.rows.length, 0)
  return (
    <>
      <div className="mb-6">
        <p className="text-sm font-medium text-indigo-600">Step 1 of 2</p>
        <h2 className="mt-1 text-xl font-semibold">What the partners sent</h2>
        <p className="mt-1 max-w-2xl text-slate-600">
          Three ticket partners list the same games in their own way: different team names, stadium names, time
          formats and time zones. Some values are missing or wrong on purpose.
        </p>
      </div>

      <div className="space-y-6 pb-28">
        {feeds.map((f) => (
          <FeedTable key={f.feed} feed={f} />
        ))}
      </div>

      <div className="fixed inset-x-0 bottom-0 border-t border-slate-200 bg-white/95 backdrop-blur">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-4 px-4 py-4">
          <p className="text-sm text-slate-600">
            <b className="text-slate-900">{total} listings</b> from {feeds.length} partners
          </p>
          <button
            onClick={onMatch}
            disabled={matching}
            className="rounded-lg bg-indigo-600 px-5 py-2.5 font-medium text-white shadow-sm hover:bg-indigo-500 disabled:opacity-60"
          >
            {matching ? 'Matching…' : `Match ${total} listings →`}
          </button>
        </div>
      </div>
    </>
  )
}

function FeedTable({ feed }: { feed: RawFeed }) {
  return (
    <section className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
      <header className="flex flex-wrap items-baseline justify-between gap-2 border-b border-slate-200 px-4 py-3">
        <h3 className="font-semibold">{feed.name}</h3>
        <span className="text-sm text-slate-500">
          {feed.rows.length} listings · <span className="font-mono text-xs">{feed.file}</span>
        </span>
      </header>
      <div className="overflow-x-auto">
        <table className="w-full text-left text-sm">
          <thead className="bg-slate-50 text-xs text-slate-500">
            <tr>
              {feed.columns.map((c) => (
                <th key={c} className="px-4 py-2 font-medium whitespace-nowrap">
                  {c}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {feed.rows.map((row, i) => (
              <tr key={i} className="hover:bg-slate-50">
                {feed.columns.map((c) => (
                  <td key={c} className="px-4 py-2 whitespace-nowrap">
                    {row[c] ? row[c] : <span className="text-slate-300">empty</span>}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}
