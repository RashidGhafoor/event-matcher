# Decisions

## False merge vs miss

If we merge two different games into one event, someone can buy a ticket for the wrong game. If we miss a match, the list just shows the same game twice. The first one is much worse. So when the data is not clear enough, the matcher does not guess. It sends the listing to a person, and every decision below follows from that.

## What I decided

| Decision | Why | What it costs |
|---|---|---|
| **Merge automatically only at 0.90 or more.** Teams, venue, start time (within 15 minutes) and status all have to match, and nothing can be guessed. | Every automatic merge should be easy to explain as "everything matched". | Some real matches wait for a person. 3 of the 4 "same game?" questions here are almost surely right. |
| **Hard rules:** different teams, different venue, different game number, more than 3 hours apart, or a missing start time is never the same event. | Nothing else can make up for these. 3 hours is less than the ~6 hours between doubleheader games, and more than a late update from a feed. | If a game is moved more than 3 hours on the same day, we miss it. But we never merge it wrong. |
| **A guessed time costs 0.15.** | A perfect match with one guessed time ends up at 0.85, just under the auto bar, so it goes to review. | A person checks these even when the guess is clearly right. |
| **Postponed and makeup game: link them, don't merge.** | Different dates mean different tickets and refunds. A merge would hide the original date. | Someone has to answer "Is this the makeup of the postponed game?". Yes confirms the link, no removes it. Either way they stay two events. |
| **No team names (TS-701): review only.** If the round names differ ("Conference Finals" vs "Finals"), the question shows it as a warning, even when the game number is the same. | Venue and time alone can't tell apart two events at the same arena, and a matching game number doesn't mean the same round. | Always one manual decision. |
| **Never guess a team when the name can mean more than one team.** "Miami" can be the Dolphins or the Hurricanes, so "Miami vs Clemson" (SM-4402) goes to review. | No feed says which league a team plays in. I could decide it from the opponent's league, but then an automatic merge would depend on data I typed in myself, and leagues change: teams move, colleges change conference, new teams join. | One more question for a person. |
| **Two listings from the same feed are never merged automatically.** Even a perfect match goes to review, marked as a probable duplicate. | If a partner lists the same game twice, that is a problem in their data and a person should see it. I don't want to merge it quietly. The person can still merge it. | One manual decision for every duplicate. |
| **Every event says why it was not merged** with similar events (same teams, or same stadium on the same day). | The brief asks the matcher to group listings "or explain why it will not". | None. |
| **The event title uses our own team names**, not one partner's spelling, and keeps the game number ("Game 2"). Feed B's "Bulls vs Knicks" becomes "Chicago Bulls vs New York Knicks". | The same game should always look the same to the people using it. | A listing without known teams (the concert, "Miami vs Clemson") keeps the partner's title. |
| **Reference data is in the code:** team and venue names in `Catalog`, the format of each feed in `FeedLoader`. | With three fixed feeds and about 20 teams, this was faster and easier to test than tables and an admin page. | A new nickname, venue or partner needs a code change. |
| **A review question is yes or no for the whole group,** and an answer can be undone in the UI only right after you give it (the Undo stays for 6 seconds). | I kept the review screen simple and spent the time on the matching rules. | A reviewer can't take out just one listing, or fix a wrong click later. Both are in "What I would do later". |
| **Every listing ends up in exactly one event.** | The notes say not to drop listings that only one feed has. The review queue only *suggests* merges. | While a listing waits for an answer, it is its own event. I don't show it under "All events" until someone answers, because seeing the same game twice was confusing. |

## What I assumed without asking

- A feed B time without a `Z` is the local time of the venue (SM-4409 = 13:00 Miami time, same as the other listings).
- An empty or unknown time zone in feed C (for example "XT") means the venue's time zone, and it is flagged as a guess.
- "ET", "CT" and "PT" follow daylight saving (America/New_York etc.), they are not a fixed offset.
- Same teams at the same venue more than 3 hours apart, with one listing postponed and the other within 14 days, is probably the makeup game.
- Team and venue names that are not in my small lists are unknown, and I don't guess them.

## Questions for product

1. **Postponed and makeup:** for people who bought tickets, is the makeup game the *same* event (tickets carry over) or a new one? This decides if a confirmed link should become a merge.
2. **Where should the thresholds come from?** Is 15 minutes "the same start time" for every partner, or do some feeds round the time or update late?
3. **Who works on the review queue, and how fast?** If it's slow, a lower bar for some trusted feeds might be worth the risk.
4. **Duplicate listings from one partner:** I send them to review instead of merging them quietly. Is it ever on purpose (for example different seat sections)? And should we tell the partner, automatically or by hand?
5. **Which feed do we trust most** for the event time when they don't agree? Right now I take a listing that names the teams, then one where we didn't guess the time, then feed A.
6. **Events that are not games** (like the concert): do we match them too, or only sports?
7. **Should a reviewer be able to merge two listings that the matcher never suggested?** Right now only open review items can be answered, so a person can't create a wrong merge by accident.
8. **When a partner's time format looks wrong** (UTC without a `Z`), should we stop trusting all the times from that feed until they fix it? Even a `Z` only means the partner *says* it is UTC. Only the partner can really confirm it.
9. **Where can we get the league for each team?** Can partners send a league or a team id, or should we use a sports data provider? This would let us settle names like "Miami" safely instead of asking a person.

## What I would do later

- **With another day:** move the team names, venue names, time zone labels and feed formats into the database, with a small admin page to edit them (see the README).
- **Leagues:** add the league to the team data from a source we can trust, with dates for when it is valid, so "Miami vs Clemson" can be settled from the opponent's league.
- **An "Answered" tab** with every answer and an Undo button, so a wrong click can be fixed later.
- **Untick one listing before merging,** so a reviewer can take out one listing (for example a partner's duplicate) and merge the rest.
- **AI in the matching and the score,** for the cases the rules can't read: a nickname not in our list, a title without team names, a partner's new time format. The AI would suggest a match and explain why, but the hard rules would still block a wrong merge, and its suggestions would go to the review queue until the review answers show how often it is right.
