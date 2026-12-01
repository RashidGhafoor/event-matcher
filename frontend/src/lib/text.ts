// Turns the matcher's terse reasons and flags into short sentences for people.

import type { Decision, ListingView, MatchResult } from '../api'

export const DECISION_LABEL: Record<Decision, string> = {
  AUTO_MERGED: 'Matched automatically',
  MERGED_BY_REVIEW: 'Merged by you',
  SINGLE: 'Only one listing',
}

export const scoreText = (score: number) => score.toFixed(2)

export function listingsById(result: MatchResult): Map<string, ListingView> {
  return new Map(result.events.flatMap((e) => e.listings).map((l) => [l.id, l]))
}

export interface Point {
  ok: boolean
  text: string
}

const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1)

/** One reason from the matcher → a ✓ (agrees) or ⚠ (why it's unsure) line. */
export function reasonPoint(reason: string, byId: Map<string, ListingView>): Point {
  const feedOf = (id: string) => byId.get(id)?.feedName ?? id
  let m: RegExpMatchArray | null
  if (reason === 'same teams') return { ok: true, text: 'Same teams' }
  if (reason === 'same venue') return { ok: true, text: 'Same stadium' }
  if ((m = reason.match(/^same venue \('(.+)' = '(.+)'\)$/))) return { ok: true, text: `Same stadium (written “${m[1]}” and “${m[2]}”)` }
  if (reason === 'same start time') return { ok: true, text: 'Same start time' }
  if ((m = reason.match(/^start times (\d+) min apart$/))) return { ok: Number(m[1]) <= 15, text: `Starts ${m[1]} minutes apart` }
  if ((m = reason.match(/^both say game (\d+)$/))) return { ok: true, text: `Both say Game ${m[1]}` }
  if ((m = reason.match(/^(\S+)'s start time was guessed$/)))
    return { ok: false, text: `The ${feedOf(m[1])} start time is our best guess, not what the partner said` }
  if ((m = reason.match(/^(\S+) names no teams/)))
    return { ok: false, text: `The ${feedOf(m[1])} listing doesn't name the teams, so only the stadium and time match` }
  if ((m = reason.match(/^(\S+) has a team name that could mean several teams/)))
    return { ok: false, text: `A team name in the ${feedOf(m[1])} listing could mean more than one team, so only the stadium and time match` }
  if ((m = reason.match(/^(\S+) says '(.+)', (\S+) says '(.+)'$/)))
    return { ok: false, text: `${feedOf(m[1])} says “${m[2]}”, ${feedOf(m[3])} says “${m[4]}”: maybe not the same round` }
  if ((m = reason.match(/^feed (\S+) already lists this event as ([^\s:]+)/)))
    return { ok: false, text: `${feedOf(m[2])} already lists this game, so this is probably a duplicate` }
  return { ok: false, text: cap(reason) }
}

export function flagText(flag: string): string {
  if (/has no Z, so it was read as the venue's local time/.test(flag))
    return 'Its “UTC” time had no time zone marker, so we read it as stadium time'
  if (flag.startsWith('no time zone given')) return "No time zone was given, so we used the stadium's"
  if (flag === 'title names no teams') return "The title doesn't name the teams"
  const m = flag.match(/^'(.+)' could mean (.+), so the teams were not used$/)
  if (m) return `“${m[1]}” could be ${m[2]}, so we didn't guess: only the stadium and time match`
  return cap(flag)
}

/** "Sun 13 Dec 2026, 1:00 PM EST" → { day: "Sun 13 Dec 2026", time: "1:00 PM EST" } */
export function splitLocal(local: string | null): { day: string; time: string } {
  if (!local) return { day: 'Date unknown', time: '' }
  const i = local.indexOf(', ')
  return i < 0 ? { day: local, time: '' } : { day: local.slice(0, i), time: local.slice(i + 2) }
}
