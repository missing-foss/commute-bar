# Networks beyond Switzerland: proposal

The release after 0.1.0 adds **Belgian rail through iRail**, then **Norway through Entur**. Transitous comes later: its own proposal is [`transitous.md`](transitous.md). **Built so far:** all of it: the settings (N1, N2), the station lookup (N3), iRail, Entur and the credit line (N4).

Mock: [`mock/networks.html`](mock/networks.html), rendered as `mock/networks-light.png` and `mock/networks-dark.png`. All the names in it are made up.

## 1. Settings

### The network is the existing *Departures from* (N2)

Each commute already chooses where its departures come from, in `source`: Home Assistant or Swiss open transport. A network is the same choice, so `source` gains options rather than a second select beside it:

| Option (the stored value) | What it means |
|---|---|
| `Default network` | the network chosen at the top of the group (N1); **the default for a new commute** |
| `Home Assistant` | unchanged |
| `Swiss open transport` | unchanged |
| `Belgian rail (iRail)` | new |
| `Norway (Entur)` | new |

- **Saved commutes keep working exactly as before**, with nothing to migrate:
  - **Every released commute already stores its `source`.** 0.1.0 shipped with the `source` field, and the host stores every field of a row when it's saved: both its editors, the app's and the remote page's, fill each field with its value or its manifest default before saving.
  - **So a commute saved by 0.1.0 keeps** *Swiss open transport* or *Home Assistant*. A commute added after the update stores *Default network*, the new manifest default, so no country is assumed for it.
  - **Measured on the host** with the app's editor, on the emulator:
    - a commute added under 0.1.0 and left on the default stored `"source": "Swiss open transport"`;
    - after an update to a build whose default is *Default network*, that row still held it;
    - a commute added after the update stored `"source": "Default network"`.
    - Each row stored all 16 of its fields. The remote page's editor was read from its code, not measured.
  - **The plugin couldn't rewrite them anyway:** the host refuses plugin writes to a list holding actions.
  - **A row that somehow has no `source`** (none can come from either editor) is read as *Home Assistant*, as 0.1.0 reads it: such a row would predate the choice.
- **`from`, `to`, `lines` and `arrival` show for every source except Home Assistant:** `visibleWhen: {"key": "source", "notEquals": "Home Assistant"}`. The host's list editor supports `notEquals`.

### *Default network* (N1)

- **A new top-level select at the head of the Commutes group,** with the direct networks. **It starts empty** (*Choose a network*): no country is assumed.
  - **Built as:** *Choose a network* is the select's first option and its default. Every value the setting can hold is then one of its options, and the plugin reads that one as none chosen.
- **While it's empty,** a commute on *Default network* says *Choose a network in the settings* in the plugin's status and isn't polled.
- **Why a commute can't simply be given the default as its value:** a row's default is fixed in the manifest. The host can't make it follow another setting, so *Default network* is a value of its own and is resolved when the plugin reads the row.
- **Changing the default** moves every commute set to *Default network*. Their stations are looked up again on that network at the next configure.

### Station lookup (N3)

The way it works today stays: From and To are typed names, looked up once after Save, and the found stations are named at the top of the page.

- **The lookup is now made on the commute's own network.** That makes a separate *Search in* box unnecessary: there's no shared station picker, because 0.1.0 never used the host's choices for stations.
- **The found line names the network** ("found on Norway (Entur)"), so a name found on the wrong network shows at once.
- **Not found** is said for that commute, as today, and that commute is skipped.

### Keys

**Neither iRail nor Entur needs a key**, only a header naming the app, so this release has no key fields. A network that needs a key later gets a top-level field of its own (a key belongs to the user's account, not to a trip), shown only while some commute uses that network.

## 2. The two networks

Both were checked live on 2026-12-01, a handful of read-only requests each with a generic client name. The facts the code depends on are at the end of this section.

| | iRail (Belgium) | Entur (Norway) |
|---|---|---|
| Station lookup | the whole station list, `GET /stations/`, fetched once a day and matched on the tablet (iRail has no server-side search) | the geocoder's autocomplete, venues only |
| Departures | `GET /connections/` from → to, with no fallback (see below) | the journey planner's GraphQL trip query |
| Identifying the app | a `User-Agent` naming Commute Bar and its source repository | an `ET-Client-Name` header, `missing-foss-commutebar` |
| Published limit | 3 requests a second | 500 trip requests a minute |
| Real-time | a delay per departure | expected times per call |
| Credit shown | none required: iRail's documentation asks only for the `User-Agent` | "Data from Entur", which NLOD 2.0 requires |

**Measured, and what the code must do about it:**
- **iRail:**
  - The old paths answer `303` to the same request under `/v1/`. The client calls `/v1/` directly, so it doesn't spend two requests per poll.
  - Every number is a string: `time` in Unix seconds, `delay` in seconds, `canceled` and `platform` likewise.
  - `/v1/stations` lists 715 stations in about 120 KB, small enough to keep for a day.
  - An unknown station name is a `400`, which reads as "not found" for that commute.
  - Its documentation asks for a `User-Agent` with the app's name and a way to reach its developer. The plugin sends the app and the repository's address. The version isn't included: the plugin's code can't read it today without a change to the build.
  - **Its departure board names only each train's last stop**, not where the train calls. So it can't do what the Swiss fallback does, keeping only the trains that reach To. iRail therefore has no fallback: while `/connections/` fails, the commute says so and waits out the backoff.
  - **At most about seven journeys** come back, whatever `results` asks for.
- **Entur:**
  - The geocoder returns `NSR:StopPlace:…` ids with their categories (rail, bus, …).
  - The trip query takes those ids directly, and each answer carries `rate-limit-allowed` / `rate-limit-used` headers.
  - **The trip query is POST only:** a GET answers `405`. Every request, the geocoder's included, carries `ET-Client-Name`.
  - **The published limit has moved:** the answers now say 1000 requests per 2 minutes (`rate-limit-range: PT2M`), the same rate as before.
  - **An unknown stop id isn't an error:** the trip query answers `200` with no trips, which reads as "no journey".
  - **The geocoder ranks a town's bus station before its railway station** ("Lillehammer" finds *Lillehammer skysstasjon* first). The same name, ignoring case and accents, wins over that order; otherwise the first is taken, as for the Swiss source.
  - **Entur has no board here**, as iRail hasn't: while the trip query fails, the commute waits out its backoff.
  - **A trip may begin with a walking leg** (`mode: foot`, no line). The departure shown is the first leg with a line, and the walk is left to the commute's own *Walk to the stop*.

**The polling budget is unchanged:** the same one request a minute per commute, inside its window, as for the Swiss source. Three commutes stay far under either limit.

**The code:**
- iRail fits the existing `DirectSource` shape (stations, then connections), so it's a second field map over the same flow, without the Swiss source's board fallback.
- Entur's GraphQL gets its own small client.
- Both return the same `Departure` list the bar already draws.

## 3. Credits (N4)

- **Expanded:** the bar ends with one line in its smallest text naming the networks the commutes **on screen** use, such as "Data from Entur". A bar showing only Swiss or Home Assistant commutes has no line.
- **Collapsed:** the bar shows no credit; there's no room in a 32 dp tab.
- **The plugin's page** lists every network's credit and licence, always.
- **Built as:** a 24 dp line, its text 12 sp and right-aligned, under a divider inset like the rows, as in the mock. The words are the bar's own, in its four languages: *Data from Entur*, *Données : Entur*, *Daten: Entur*, *Dati: Entur*. The plugin's page credits Entur in the plugin's description, which Kiosk Satellite shows at the top of that page.

## 4. Tests

- **A recorded answer per network,** taken from the live check and with stop names replaced: parsing, delays, cancelled trips, an empty answer and a 429.
- **The default resolved:** a row on *Default network* follows a change of the top-level setting. A row with its own network doesn't. With no default chosen, the row isn't polled and the status says so.
- **Saved 0.1.0 settings** read unchanged: rows with *Swiss open transport* and *Home Assistant* stored behave as before, and a row with no `source` reads as *Home Assistant*.
- **Measured on the host:** done before the build, as §1 records. A commute saved by 0.1.0 and one added after the update each store `source`.
- **The credit line** lists only the networks of the commutes shown.
- **Mutants for each of these,** as in the existing suite.

## 5. Decided

1. ***Default network*** stays as an option per commute. The top-level setting **starts empty**, and existing commutes behave exactly as before.
2. **iRail:** no credit on the bar, named on the plugin's page. Entur's credit as in N4.
