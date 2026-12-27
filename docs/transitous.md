# Transitous as a third network: proposal

Transitous is the community-run journey planner built on MOTIS, with open data from many countries. This proposal adds it beside iRail and Entur, as one more option of a commute's *Departures from*. **Nothing is built yet.** The maintainer contacts Transitous about the expected load (§4) before anything is.

Mock: [`mock/transitous.html`](mock/transitous.html), rendered as `mock/transitous-light.png` and `mock/transitous-dark.png`. All the names in it are made up.

## 1. What Transitous offers, and its conditions

Measured on 2026-12-17 from the published API reference and its usage policy, plus a handful of read-only requests with a generic client name.

- **A stable, versioned API.** The MOTIS 2 API is declared stable and versioned. A breaking change gets a new path version (`/api/v1/` … `/api/v6/` so far), and the old paths keep answering. The live server runs the same release the reference describes.
- **Except the fields marked *Experimental*,** which can break without a version bump. The plugin uses none of them: not `fetchStops`, `nextStops` or `previousStops`.
- **No rate limit is stated** for departures or station search. **The one number is for journey planning:** more than 720 `/plan` requests a day, or an app with many users, should be discussed with Transitous first.
- **Use:** open source, non-commercial, light on resources, best-effort. Commute Bar meets the first three.
- **Every request names the app, its version and a contact** in its `User-Agent` (§3).
- **Credit:** a visible link to `transitous.org/sources/`, and the sources' own conditions, OpenStreetMap's attribution among them (§5).

## 2. The endpoint: two departure-board calls, matched on the trip

Commute Bar asks for trips from From to To. There are two stable ways to get them on Transitous:

| | Two `stoptimes` calls (proposed) | `/plan` |
|---|---|---|
| Requests per poll | 2 | 1 |
| The endpoint's standing | departure boards; no limit stated | journey planning, the kind Transitous rations (720 a day) |
| Trips with a change | no: direct trips only | yes |
| Real time | yes, per departure and per arrival | yes |

**Proposed: the two `stoptimes` calls.** `/plan` is the endpoint the policy rations, and one tablet with three commutes on the default window would spend 270 of the 720 a day (§4), so a published plugin would pass it with a few tablets. The cost is that only direct trips show, as the Swiss source's fallback does today.

**Not used: `nextStops`.** Asking From's departures with the stops each one calls at next would be one call, but `nextStops` is experimental.

**How a poll works:**
1. **Departures at From:** `GET /api/v6/stoptimes?stopId=<From>&time=<now + walk>&window=3600`, the next hour of departures.
2. **Arrivals at To:** `GET /api/v6/stoptimes?stopId=<To>&arriveBy=true&direction=LATER&time=<now + walk>&window=7200`, the next two hours of arrivals, so a trip of up to an hour that leaves within the hour is in both lists.
3. **A departure is kept** when its `tripId` is in To's arrivals **and its arrival at To comes after its departure from From.** The second condition matters. In the live check from Brussels-Central to Antwerpen-Centraal, 10 of 81 departures had a matching `tripId`, and 2 of those were trains running the other way, through Antwerp first. A `tripId` carries its service date, so yesterday's trip with the same number doesn't match.
4. **A trip that skips To** (its arrival there `cancelled`) is dropped. A trip cancelled at From shows as cancelled, as on the other networks.
5. **The Lines filter** matches `displayName` (such as "IC 2407"), as it matches the line name elsewhere.
6. **The first four kept departures** go to the bar, as for every network.

**Measured in the same check** (Belgian rail, around 12:20 UTC):
- The planned and live times are `scheduledDeparture` / `departure` (and `…Arrival` at To). The `realTime` flag was set for 15 of 81 departures. One matched train had a live arrival 7 minutes late.
- No platform (`track`) came back for Belgian rail. The bar shows one when a network gives it.
- **Size:** one hour of departures at Brussels-Central was 54 departures, 106 KB of JSON, **7.6 KB compressed**. Two hours of arrivals at Antwerpen-Centraal were 56 arrivals, 104 KB, **6.3 KB compressed**. The next 8 departures alone were 18 KB, 2.3 KB compressed.

**When a call fails:** as on iRail and Entur, there is no departure board to fall back on. The commute says so and waits out its backoff of 2, 4, then 8 minutes.

**Station lookup:** `GET /api/v1/geocode?text=<name>&type=STOP`, once after Save, as for the other networks. The same name (ignoring case and accents) wins, otherwise the first hit, as for Entur. The found line names the network: "found on Transitous".

**Not measured yet, to check while building:** the same station can exist in two data sources (Antwerpen-Centraal came back from the Belgian feed first and from a German feed second). If From and To are found in different sources, their trips might not share a `tripId`. `stoptimes` by default includes "stops with a similar name", which may cover this. The build tests it on such a pair before relying on it.

## 3. The User-Agent, with a version

- **Today, every network sends** `CommuteBar (+<repository URL>)`, with no version: the plugin's code can't read its own version.
- **Proposed:** the build writes the manifest's version into a generated constant before compiling. Every request then sends `CommuteBar/<version> (+<repository URL>)`. The repository URL is the contact Transitous asks for (a website or an e-mail).
- **This changes the header for all four networks,** not only Transitous. iRail asks for the same thing, so it only adds to what they get.

## 4. Expected load, per tablet and per day

From the code on main: a commute polls only inside its window, with the screen on and the network up. It polls **every 60 s while leaving for the next reachable departure is 20 minutes away or less**, and every 3 minutes otherwise. With a train every 20 minutes or more often, that is every minute for the whole window.

**A correction to the step 1 report:** it put one commute at about 43 requests a day. That assumed few departures. With a frequent service the 60 s pace holds for the whole window, and Transitous needs two requests per poll, so the figures are higher.

**Proposed, to roughly halve the load:** departures at From are asked at the usual pace. Arrivals at To are asked **at most every 3 minutes**: they only tell which trips reach To and when, and their two-hour window still covers the next hour of departures.

| | Requests |
|---|---|
| One commute, per hour of window, at most | 60 (From) + 20 (To) = **80** |
| One commute, default window (90 minutes), per day | **120** |
| One tablet, three commutes (the maximum), default windows, per day | **360** |
| Station lookups | 2 per commute when its settings are saved |
| Compressed size per hour of window, one commute | about 0.6 MB at a large station: 60 × 7.6 KB + 20 × 6.3 KB, measured above |

- **Fewer in practice:** a commute polls only on its days, with the screen on and its *Only when* condition met, and every 3 minutes when departures are far apart.
- **A longer window scales the same way:** 80 requests per hour of window per commute.
- **Without the 3-minute pace for To,** the last two rows of the first three would be 180 and 540.
- **All of these are `stoptimes` and `geocode`:** no `/plan`.

## 5. Credit

- **The bar, expanded:** the existing credit line names Transitous with its sources link: *Data from Transitous · transitous.org/sources*. In the bar's four languages: *Données : Transitous · transitous.org/sources*, *Daten: Transitous · transitous.org/sources*, *Dati: Transitous · transitous.org/sources*. Beside another network it reads, for instance, *Data from Entur, Transitous · transitous.org/sources*.
- **Collapsed:** no credit, as for Entur: there is no room in a 32 dp tab.
- **The plugin's page:** the plugin's description, which Kiosk Satellite shows at the top of the page, names Transitous among the sources and ends with *Transitous data from the sources listed at transitous.org/sources; station search © OpenStreetMap contributors.*, the address written in full (`https://transitous.org/sources/`).
- **Not proposed:** the optional donation link, and asking to be listed on Transitous's site.

## 6. Settings

- ***Departures from*** gains one option: *Transitous (many countries)*. *Default network* offers it too.
- **No key:** Transitous needs none, so there is no new field.
- **Saved commutes don't change:** a new option adds nothing to migrate, as with iRail and Entur.

## 7. Tests

- **A recorded answer for each call,** from the live check with stop names replaced: the match on `tripId`, a trip running the other way, a trip skipping To, a cancelled departure, live times, an empty answer, and a 429.
- **The To call's pace:** asked at most every 3 minutes while From is asked every minute.
- **The User-Agent** carries the manifest's version on every network.
- **The credit line** with and without another network, in all four languages.
- **Mutants for each of these,** as in the existing suite.

## 8. Decided

The maintainer approved the proposal as written:

1. **The two `stoptimes` calls** rather than `/plan`, with direct trips only.
2. **Arrivals at To at most every 3 minutes,** which sets the load at 360 requests per tablet per day rather than 540.
3. **The option's name,** *Transitous (many countries)*.

Building waits until Transitous has answered about the load in §4.
