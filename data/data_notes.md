# Option A data notes

Three ticket partner feeds, three different schemas, on purpose. All rows are synthetic.

## feed_a_ticket_source.csv
Columns: listing_id, title, venue_name, event_datetime_local, timezone, status

event_datetime_local is the start time in the timezone column (IANA names). status is scheduled or postponed.

## feed_b_seat_mart.csv
Columns: id, name, venue, venue_city, start_utc, status

The start_utc column is named as if every value is UTC. Do not assume that is true for every row.

## feed_c_gate_list.csv
Columns: sku, headline, place, start, start_tz, flags

start is a loosely formatted local time. start_tz uses short labels such as ET, CT, PT, and AEDT, and may be blank. flags may be blank.

## What you should produce
A grouping of listings into canonical events, with a confidence score, an auto-merge or review decision, and enough explanation that a teammate could disagree with you. Include the unmerged or singleton listings too. Do not drop a listing just because it appears in only one feed.
