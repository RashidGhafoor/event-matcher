# Event matcher

Three ticket partners send us their listings, and each one writes the same game in its own way. This project groups the listings that are the same real game into one event, with a confidence score and the reasons, or explains why it won't. When it is not sure, it doesn't guess. It asks a person.

## The short answers

- **What I cut, and why:** login, deployment, polish, and a real Postgres server for running the app. The brief said not to spend time on the first three, and a server only makes it harder for you to run. The app uses an H2 file database in PostgreSQL mode, so there is nothing to install, and a test runs the same Flyway migrations and API on a real Postgres in Docker.
- **Main trade-off:** merging two different games is much worse than missing a match, because someone can get a ticket for the wrong game. So the auto-merge bar is high (0.90), some rules always block a merge, and anything we had to guess goes to a person. The cost is more questions for a person.
- **One thing I would do with another day:** move what is hardcoded today (team names, venue names, time zone labels, the format of each feed) into the database, with a small admin page to edit it. Then a new nickname ("Bolts" = Chargers) or a new partner is a change in the UI, not in the code.
- **How I used AI:** Claude (in Claude Code) wrote most of the code from my plan. I decided the rules and the thresholds, checked the result against the data, and changed several things it did. Details in [How I used AI](#how-i-used-ai).

Questions for product, assumptions and all my decisions are in [DECISIONS.md](DECISIONS.md).

## When it acts on its own, and when it asks a person

- **Merges on its own** only when teams, stadium, start time (within 15 minutes) and status all match, nothing was guessed, and the two listings come from different partners. Score 0.90 or more.
- **Asks a person** when it had to guess a time zone, a listing has no team names, a team name could mean two teams ("Miami"), a partner lists the same game twice, or a postponed game probably has a makeup date.
- **Never merges** different teams, different stadiums, different game numbers, games more than 3 hours apart, or a listing without a time. Every event shows why it was not merged with similar events.

## How to run it

You need Java 21 and Node 20.19+ (or 22+).

```bash
(cd backend && ./mvnw spring-boot:run)        # terminal 1: API on :8080
(cd frontend && npm install && npm run dev)   # terminal 2: http://localhost:5173
(cd backend && ./mvnw test)                   # 41 tests (8 need Docker, skipped without it)
```

In the UI you first see the three partner lists as they came in. Click the match button and you get "Needs your decision" (every listing on the left, and what will be saved if you say yes on the right) and "All events".

**Tests:** `EventMatcherTest` has one test for each problem in the data below. `PostgresEndToEndTest` starts a real Postgres in Docker, runs the migrations and tests the whole API over HTTP.

## Result on the sample data

27 listings → **16 events**: 9 merged automatically, 7 single listings, **5 questions for a person** and 1 reschedule link.

| Problem in the data | What the matcher does |
|---|---|
| A "UTC" time without a `Z` (SM-4409) and an empty time zone (GL-99) | Read as the stadium's local time and flagged as a guess, so 0.85. Both go to **review**. |
| The same game listed twice by one partner (SM-4401 + SM-4409, GL-17 + GL-99) | Never merged automatically, even if everything matches. The second one goes to **review** as a probable duplicate. |
| Miami Hurricanes vs Clemson, and feed B just says "Miami vs Clemson" | The college game never merges with the Dolphins ("different teams"). "Miami" alone can be either team, so I don't guess: SM-4402 goes to **review**. |
| Yankees vs Red Sox doubleheader, and the next game at Fenway | Two games 6 hours apart stay two events ("starts 6 h apart, more than the 3 h limit"). The Fenway game is its own event ("different stadium"). |
| Fenway game that is already Dec 17 in UTC | All times are compared in UTC, so it matches. |
| Postponed (Dec 10) and makeup game (Dec 11) | **Linked, not merged.** A person is asked "Is this the makeup of the postponed game?". |
| "Conference Finals Game 3" without team names | Venue and time match, but only 0.60, so **review**. The question also warns that Seat Mart calls it "Finals", so it may not be the same round. |
| Concert on the same day, Australian game in one feed only | Each stays its own event. Nothing is dropped. |
| "Hollywood Park (SoFi)", "The Garden", "Hard Rock Stad." | A list of other names for each venue. |

## Rules I added that the brief didn't ask for

- **A partner's duplicates are never merged quietly.** If one partner lists a game twice, a person should see it, even when everything matches.
- **"Miami" is never guessed.** Leagues are not in the data and they change, so a name that can mean two teams goes to a person.
- **The postponed game gets its own question,** and the answer is a confirmed link, never a merge, because different dates mean different tickets.
- **Groups are checked again after merging,** so a chain of strong matches (A = B, B = C) can't join two different games.
- **The review screen shows what will be saved** before you say yes, and the event title uses our own team names ("Bulls vs Knicks" becomes "Chicago Bulls vs New York Knicks").

## How it works

1. **Clean up each row.** Team and venue names are looked up in small lists. Every time is turned into UTC with real time zones, so daylight saving is handled. A missing or wrong time zone falls back to the stadium's zone and is flagged as a guess.
2. **Score every pair.** First the rules that always block a merge. Then points: teams 0.40, venue 0.25, start within 15 minutes 0.25, same status 0.10, and −0.15 for every guessed time.
3. **Group them.** 0.90 or more merges automatically, 0.50 to 0.90 becomes a question for a person.
4. **Save it.** Listings, events and a person's answers go to the database (two Flyway migrations), so answers survive a restart and can be undone.

## How I used AI

- **What I did:** I read the data first, listed all the problems in it, and made the plan and the rules: the 0.90 / 0.50 bars, the blocking rules, link-don't-merge for postponed games, and review for listings without teams. I checked the report row by row against the three CSV files.
- **What Claude did:** most of the code, the tests, and the first draft of these docs.
- **What it got wrong or left incomplete:**
  - It could not read feed C times like "1:00pm" because of the lower-case "pm", so 7 listings had no time. I found it by running the report, not from the tests.
  - The first web service did not start because the controller was registered twice, but the tests still passed because they did not start the server. Now the tests start the full app and call the real endpoints.
  - The docs said a person confirms the postponed / makeup link, but the app had no way to do it. I added the question to the review queue.
  - Merging "Conference Finals Game 3" would have renamed the Liberty vs Sun event to that title, because feed A always won. Now the title comes from a listing that names the teams.
  - The matcher knew why it didn't merge similar games, but the UI never showed it. Now every event says why.
- **What I checked or overrode:**
  - Claude settled "Miami" from the opponent's league. I changed it to never guess, because the leagues are typed in by us and they change.
  - Claude's version merged a partner's duplicate listings automatically. I changed it so they always go to a person.
  - I made the review screen simpler: all listings on one side and what will be saved on the other, with a plain score.
  - I asked for the real Postgres test, a controller / service / repository structure, and to remove comments that only repeat the code.
