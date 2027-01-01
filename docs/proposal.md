# Commute Bar v1: proposal

The design record is [`idea.md`](idea.md). This proposal says how v1 would be built. Where it departs from the record, it says so under [Departures from the record](#departures-from-the-record). Nothing is built yet.

The SDK facts below were read from the Kiosk Satellite plugin SDK documentation and from the app at release 2026.10.43, the newest one. That release changes nothing about overlays, settings or events since 2026.10.42. The data-source facts were read from the transport.opendata.ch documentation and from the Home Assistant integration's source on 2026-10-29, with live requests the same day.

## 1. Settings

The commutes are one `list` setting. The other settings sit at the top level. The SDK has no time or weekday setting type, so the two fields that need one are a `select` and a short string.

### Top level

| Key | Type | Default | Notes |
|---|---|---|---|
| `commutes` | list, 1–3 rows | empty | Rows as below. The row shows the commute's name, its icon and its source. |
| `layout` | select: One line per commute / One rotating line | One line per commute | The rotating line shows each commute for 8 s, and shows the most urgent one twice as long. |
| `edge` | select: Top / Bottom | Top | See [coexistence](#25-coexistence-with-other-top-bars). |
| `presence` | boolean | on | Expand when someone is in front of the kiosk. Collapse 60 s after they leave. |
| `overScreensaver` | boolean | off | Show the bar over the screensaver during a window (`onTop`). |
| `stationSearch` | string, `"choices"` not set | empty | Search text for the station picker. Shown only to set up the direct source. See [Station search](#station-search). |

### A commute row (14 of the 16 fields a row allows)

| Key | Type | Shown when | Default |
|---|---|---|---|
| `name` | string, required | always | empty |
| `icon` | icon | always | `mdi:train` |
| `source` | select: Home Assistant / Swiss open transport | always | Home Assistant |
| `haConnection` | entity (`includeHidden`), required | source = Home Assistant | empty |
| `from` | string, `"choices": "plugin"`, required | source = Swiss open transport | empty |
| `to` | string, `"choices": "plugin"`, required | source = Swiss open transport | empty |
| `walk` | number 0–60 min, `"input": "field"` | always | 5 |
| `buffer` | number 0–15 min, `"input": "field"` | always | 2 |
| `days` | select | always | Mon–Fri |
| `window` | string `HH:MM-HH:MM`, required | always | `06:45-08:15` |
| `condition` | entity (`includeHidden`) | always | empty |
| `conditionState` | string | condition not empty | `on` |
| `tap` | action | always | none |
| `minutes` | number 1–30 min, `"input": "field"` | always | 15: "leave in N" shows from this many minutes before leaving |

- **`days`** has 11 options: Every day, Mon–Fri, Mon–Sat, Sat–Sun, and each day alone. A pattern like Mon, Wed, Fri goes through `condition` instead.
- **`window`** is checked by the plugin, since the SDK cannot validate a string's format. If it doesn't parse, the row is skipped, and the status tile and `status()` name the row. A window may cross midnight (`22:30-00:30`).
- **`condition`** shows the commute only while that entity's state equals `conditionState`. The plugin subscribes to it through `ha.entity.<id>`. There is a limit of 16 subscriptions, and three commutes need at most six.

### Station search

The SDK's plugin choices are one list, shared by every row, and filled by the plugin. I found nothing in the SDK that passes the text a user types into the picker back to the plugin. So the search is a separate top-level field:

1. The user types a place, a station or a stop into `stationSearch`.
2. While the settings page is open (`settings.page`), the plugin queries `/locations?type=station` for that text. It adds the results to the choices, grouped by place (the part before the comma: "Zürich", "Bern"). Each result keeps its own mode icon (`train`, `tram`, `bus`, `ship`, `cableway`) and shows the stop id as its detail.
3. In the row, `from` and `to` pick from those choices.

Picked stations stay in the choice list, so a saved row keeps its label after the next search. The plugin also keeps them in its own state, because a choice's label comes from the choice list and not from the saved value. The direct source sends the stop id, so a name that matches more than one stop is never sent.

**To check on a device first:** that `configure` receives `stationSearch` while the page is still open. The SDK documents `configure` for setting changes but doesn't say when it runs during editing.

## 2. The three open points

### 2.1 Polling budget

**What the sources say, as of 2026-10-29:**

- **transport.opendata.ch.**
  - Since 5 October 2026 it answers from the national timetable and its real-time feed directly, with the `/v1` parameters and answers unchanged.
  - Its documentation says "There is no fixed limit per client." It also says "An application that asks the same question every few seconds will be throttled", without saying how a throttled answer looks.
  - It also says the real-time feed is renewed every 30 seconds at the source, that "station boards read it every 30 seconds, the journey planner every minute", and that "`delay` and `prognosis` are at most about a minute behind the source".
- **Home Assistant's integration documentation** still says "The Swiss public transport API only allows 1000 requests per 24 hours". That predates the change above.
  - The integration polls every 90 s around the clock: 960 requests a day for each configured connection, whatever the bar does.
  - Each call of its `fetch_connections` action is one more request.

**The HA source costs nothing extra by default.** The bar reads the connection's sensors, which the integration refreshes anyway.

Those sensors carry three departure times, but only the first departure's delay, platform and line. So the bar calls `fetch_connections` (limit 6) only in two cases:

- fewer than two of the three departures are still reachable (the walk is longer than the gap between departures);
- the bar is expanded and needs the "then" departure's delay.

It calls it at most once every 2 minutes, and only inside a window.

**The direct source polls only inside a window**, and only while the screen is on and the network is up (`screen.state`, `device.network`). The interval depends on how soon the user leaves:

| Next "leave" time | Interval |
|---|---|
| within 20 min | 60 s |
| later | 3 min |
| outside every window, screen off or offline | none |

That means 1 request a minute at most, per commute. A 90-minute window costs at most 90 requests a day for one commute, or 270 for three, and fewer when the next departure is far off. That is far from "every few seconds". The 60 s floor matches how often the journey planner behind `/connections` reads the real-time feed ("every minute"), so a faster poll would fetch the same answer. Station boards read it every 30 s, which matters only for the `/stationboard` fallback below.

- **Fewer requests per poll.** One request per commute asks for `limit=4` departures from `now + walk` (`time=`). Departures the walk can no longer reach then never come back. `fields[]` trims the answer to the fields the bar uses.
- **Errors.** On a 5xx, a 429 or a timeout (10 s without a byte, 30 s in all), the bar keeps the last answer, shows its age, and backs off: 2, 4, then 8 minutes, back to normal on the first success.
- **Measured on 2026-10-29 around 16:45 UTC:** `/connections` answered 503 "The router is not reachable" on three tries between 16:43 and 16:48 UTC, while `/locations` and `/stationboard` answered normally. So this is a real case, not a corner case.

**A departure I'd suggest from the record for v1.** If `/connections` stays unreliable, the direct source could fall back to `/stationboard` at the `from` stop, filtered to trains toward `to`. That costs the same one request. It only works for direct trips, because the departure board doesn't know about changes. So it is a fallback, not a replacement. **Your call:** include it in v1, or wait.

### 2.2 The leave hint

The departure's expected time is its prognosis when one is given, else the planned time plus the delay, else the planned time.

- `leaveAt = expected − walk − buffer`
- **Reachable** means `expected − walk ≥ now`: you can still make it by leaving now and using up the buffer.

| Condition | The line says |
|---|---|
| not reachable | nothing: the next departure takes the slot, as in the record |
| `now ≥ leaveAt` (the buffer is being used) | **leave now** |
| `leaveAt − now ≤ minutes` | **leave in N** (N rounded down, so it never promises a minute too many) |
| otherwise | no hint: plenty of time |

"Too late, next one" is not a separate state. The line moves on to the next departure the moment the walk can no longer make it, and it shows that one's hint.

**Fixed buffer, not one that grows with the delay's uncertainty.** Neither source gives a confidence for a delay. A buffer that grows with uncertainty would be our own guess presented as data. The one risk is a delay that shrinks: you trust "+5", the train makes up three minutes, and the hint was three minutes too late. So the bar credits only part of a delay: `credited = max(0, delay − 1)` minutes. It shows the full delay as "+N", but plans with one minute less. That rule is mine, not the record's. It is one line to change.

**Data age.** The line greys out and says how old its data is ("data 7 min old") in either case:

- **Direct:** there has been no fresh answer for 3 minutes.
- **HA:** the sensor is `unavailable` (the integration marks it so when a refresh fails), or its departure is already in the past.

A sensor that simply hasn't changed is not stale, because HA updates a state only when its value changes. So `lastUpdated` can't measure the data's age. The leave hint goes away, because it would be counting on old minutes. That matches the record's rule.

### 2.3 Coexistence with other top bars

`setContentInsets` keeps the largest inset per edge, as the record says. The SDK's own documentation states: "With several plugins, each edge keeps the largest." Two overlays at `TOP` share the same anchor, and the newer one draws on top. A plugin can't read another plugin's insets or overlays. The SDK's own template plugin, `hello-world`, is in the community directory, and it draws a `TOP` bar and reserves its inset. So the clash is real today, not only with our future bars.

Options:

1. **An edge setting, Top or Bottom** (recommended for v1). It works today, without guessing what another plugin does.
2. **An offset setting:** move the bar down by N dp and reserve N + its own height. It works with one known neighbour, but the user has to measure that neighbour, and it breaks when the neighbour's height changes.
3. **A shared bar host:** one plugin that draws every bar, with commute-bar, alert-banner and energy-flow as its sources. This is the clean answer, but it is a new plugin with its own API, and a plugin can't call another plugin, so the bars would have to be one package. That should be its own proposal, after v1.

## 3. Mocks

The mocks are in [`mock/`](mock), drawn at their real size in dp:

| File | Device |
|---|---|
| `tablet-light.svg`, `tablet-dark.svg` | a landscape tablet, 1280×800 dp (2560×1600 px at 2×) |
| `panel-light.svg`, `panel-dark.svg` | a 960×480 panel, at 1× |

Each file shows three states:

- one line per commute, expanded;
- one rotating line, expanded;
- collapsed. Collapsed is the same tab in both layouts: the most urgent line alone.

**Sizes.**

- Text is Rubik at 16 sp for times, and at 14 sp for "then" and the platform.
- A line is 32 dp tall, so three lines reserve 104 dp with the padding. On the 480 dp panel that is 22 % of the height, and the rotating line is there for that case: 40 dp.
- The collapsed tab is 32 dp and sits at the right end, over the dashboard's own header, so it reserves no inset.
- The commute names and times are made up, in the record's example's shape. No real stop appears in the mocks.

**What the mocks don't show exactly.** The colours are close to KS's but not KS's own. The plugin takes every colour from `KsTheme` (`surfaceContainer`, `onSurface`, `onSurfaceVariant`, `primary`, `error`), and its icons from `KsTheme.icon(name, role)`. A viewer without Rubik sees the fallback sans-serif.

## 4. Test plan

**Logic without a device, as in the clocks.** The adapters and the bar's logic are plain Java with no Android types. They are tested with `java -ea` under `tools/test.py`, against a hand-written `PluginHost`, as the SDK's own template does, since the SDK ships no fake host.

Each test is checked by mutation: the test must fail when the line it guards is broken.

- **Leave-hint tests:** each row of the table above, at its boundary minute; a null delay; prognosis against delay; a window across midnight; DST changes (the last Sunday of March and of October in Europe/Zurich).
- **Window and days:** parsing, bad input, and the edges.
- **Adapters against recorded fixtures, never live APIs.**
  - **Recorded:** `/connections`, `/locations` and `/stationboard` answers for Bern and Zürich HB; the HA sensor states; and a `fetch_connections` response from a test HA.
  - **Edited from those recordings:** an empty answer, a 503, a 429, a timeout, a missing prognosis, and a delay that shrinks between two polls.
  - **No private stops:** fixtures use only well-known stations, and any personal stop a recording happens to contain is replaced before it is committed.
- **Polling:** a fake clock and fake events (screen off, offline, window over) and a count of the requests made. The budget in 2.1 becomes a test: at most one request a minute per commute, and none outside a window.

**On devices, as for the clocks.**

- **The API 24 emulator.** It runs on Kiosk Satellite 2026.10.42, the minimum, and shows that `minAppVersion` and the settings render there.
- **The Pixel Tablet.** It checks the bar's size, presence expand, over-the-screensaver, and the inset the dashboard gets.

I run the emulator. The tablet runs are yours, as before.

## 5. Repository setup, like the clocks

The first build PR is a scaffold in literal-clock's layout:

- `LICENSE`, and the README with the Ko-fi line;
- the SDK stub and `tools/` (build, manifest and asset checks, `package_check.py`, `test.py`);
- the forge `ci.yml` (tests, build, `validate_package`) and the GitHub `build.yml` (tag to draft, pinned SHAs), ready for a later release;
- an icon, and a plugin that publishes an empty bar.

The bar itself is the second PR, and the HA adapter and the direct adapter could be a third and a fourth, to keep each reviewable.

Strings: the SDK has no translation mechanism. Manifest titles are single strings. So "English, French and German" in the record can cover the bar's own text, picked by the device locale, but not the settings page. **Your call:** settings in English only, or the bar's text in English only too, until the SDK has a way.

## Departures from the record

1. **Cancellations can't be shown in v1.** Neither source marks one:
   - The HA integration has no cancellation field.
   - transport.opendata.ch documents none. Sixty live departures from its departure board on 2026-10-29 carried no such field either.

   The record's struck-through planned time with a badge needs data the sources don't give. A cancelled departure presumably just drops out of the answer, and the next one moves up. I haven't seen that happen, so it goes on the device check list.
2. **Replacement buses** have the same problem: the API gives a category (`B` for a bus), not a reason. The bar can show the bus icon for a bus leg, but it can't tell a replacement bus from a regular one.
3. **Translations of the settings** aren't possible with this SDK (see 5).
4. **`KsTheme.icon` takes a name and a colour role,** not just a name. This is a detail of the record's table, with no effect on the design.
5. **`idea.md` differs from the write-up in one phrase**, in the `entities` row. The original wording trips the leak scan, so it now reads "so automations in Home Assistant can announce or flash a light". The meaning is unchanged.

## Open questions for you

1. The `/stationboard` fallback for the direct source in v1 (2.1): yes or later?
2. The partial delay credit (`delay − 1`) in the leave hint (2.2): keep, or plan with the full delay?
3. The edge setting as v1's answer to coexistence (2.3), with the shared bar host as a later proposal?
4. Settings in English only (5)?
5. The record's open question 3, a README example automation on the "leave now" sensor: I'd include one. It is three lines and shows what the sensor is for.
