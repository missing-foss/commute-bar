# commute-bar

A Kiosk Satellite plugin: a slim bar at the top of the kiosk that answers **"can I still make it?"** for the household's regular trips. It shows the next usable train or bus, when to leave the house for it, and how long the drive takes right now. It appears when it is useful and stays out of the way the rest of the day.

**Graduated 2026-10-29:** now built in its own repository, `missing-foss/commute-bar`. This folder stays as the record of how it started.

*Renamed from **departure-board** on 2026-10-29.* A board lists what leaves a stop. A commute is a trip from A to B at a time of day, and that is what a hallway tablet gets asked about.

## Why

The Community Plugins directory (35 plugins on 2026-10-25) has nothing for public transport or travel times. HA can already answer the question, through the Swiss public transport integration and the travel-time integrations (Waze, Google Maps, HERE), but only on a dashboard card nobody looks at while putting their shoes on. The answer should be on screen, in the right window of the day, without anyone touching anything.

## What the bar shows

One line per commute (up to three). For example:

```
🚆 Work      07:42 · in 9 min · leave in 3 · pl. 4      then 07:57
🚌 School    07:51 · +2 late · leave now                 then 08:06
🚗 Office    23 min (usually 17)
```

- **Next usable departure.** Departures the walk to the stop can no longer reach are skipped, not just dimmed, and the next one takes the slot. "Then" shows the one after.
- **Leave hint.** "Leave in N", "leave now", or nothing when there is plenty of time. Computed from the departure, the delay, the walking time and a buffer.
- **Disruptions in a few characters.** A delay is shown as "+N". A cancellation shows the planned time struck through with a badge, and the next departure moves up. A replacement bus gets its own icon.
- **Car and bike commutes** show the travel time now against the usual time, from an HA travel-time sensor.
- **Data age.** When data is older than a threshold, the line greys out and says how old it is. It never shows stale minutes as if they were live.
- **States:** expanded (all commutes), collapsed (a small tab with the most urgent line), or hidden.

## When it shows

- **Per-commute time windows:** days of the week plus from/to times, e.g. weekdays 06:45–08:15.
- **An optional HA condition per commute,** e.g. a workday `binary_sensor` or any entity state, so holidays and absences hide it without editing the windows.
- **Presence.** Kiosk Satellite's person/presence detection (`detection.person`, `detection.presence`) expands the bar when someone is in front of the kiosk, and collapses it again after a while.
- **Over the screensaver, optionally.** A bar shown `onTop` stays visible over the screensaver during the window, so the answer is there without waking the dashboard.
- **Outside the windows:** hidden, with its reserved space handed back to the dashboard.

## Data sources (pluggable adapters)

| Adapter | What it reads | Needs |
|---|---|---|
| **HA connection** (v1) | The Swiss public transport integration (a configured A→B connection). Its sensors give the next three departures; its `fetch_connections` action returns more. Delay, platform, line and transfers come with them. | `host.read`, and `ha` for the action |
| **HA travel time** (v1) | Waze / Google Maps / HERE travel-time sensors, for car or bike commutes | `host.read` |
| **HA generic** (later) | Any sensor whose attributes hold departures, through a field mapping (the same schema idea as flight-map) | `host.read` |
| **Direct, transport.opendata.ch** (v1 or v2) | `/connections` and `/locations` for Switzerland, with no key, so it works without HA | none (network) |
| **Direct, GTFS-realtime** (later) | Other countries' open feeds; some need a key | a `secret` setting |

HA first gives the widest reach for the least code. The direct Swiss source makes the plugin useful on a kiosk without HA, and lets stop names be searched in the settings.

## Built on what Kiosk Satellite added recently

A survey of the SDK at Kiosk Satellite 2026.10.42 (2026-10-27). These are the features the design above relies on.

| SDK feature (KS release) | Use in commute-bar |
|---|---|
| **Native overlays** + `setContentInsets` | The bar is one long-lived overlay at `TOP`. It reserves its depth so Home Assistant pads the dashboard and the first cards stay visible. It changes contents in place instead of being re-created (the SDK's advice for low-power panels). |
| **`KsTheme`**: colours, Rubik, `icon("mdi:…")` | KS's look in light and dark, and MDI icons (`mdi:train`, `mdi:bus`, `mdi:car`, `mdi:bus-alert`) without bundling an icon font |
| **Transitions**, `onTop`, `touchable` | Slide in at the window's start and fade out at its end. Optionally shown over the screensaver. |
| **`action` settings (2026.10.42)** | Each commute row has a **tap action** the user picks, using the same chooser as Gestures: a timetable view, an HA script, the transport app. The plugin decides when it runs, never what it does, and no `ha` capability is needed for it. |
| **`list` settings**, `visibleWhen`, `required` | The commutes are a list. Each row has a name, an icon, a source, then only the fields that source needs, walking minutes, a window and an action. |
| **Plugin choices (2026.10.35)**: `setSettingChoices` with groups, details and icons; `"choices": "plugin"` in list rows; the `settings.page` event | A stop/station picker filled from the direct source's search, grouped by place, with transport-mode icons. The plugin refreshes the choices only while the settings page is open. |
| **`number` with `"input": "field"` (2026.10.35)** | Walking minutes and the buffer as exact numbers, not sliders |
| **`entity` picker with `includeHidden` (2026.10.41)** | Picks the HA connection, travel-time or condition sensors, hidden ones included |
| **Detection events**: `detection.person`, `detection.presence`, `detection.proximity` | Expand when someone is there |
| **`screen.state`, `screensaver.state`, `device.network`** | Poll only while the window is open and the screen is on. Go stale cleanly when offline. Be kind to free APIs. |
| **`entities`**: sensors, binary sensors | Publish "next commute" text sensors and a **"leave now" binary sensor** to HA, so automations in Home Assistant can announce or flash a light. The plugin itself never makes sounds. |
| **Gesture triggers** (`fireTrigger`) | A `leaveNow` trigger the user can map to any gesture action |
| **Commands** | Show, hide and refresh, which the user can put in the drawer or expose as ESPHome buttons |
| **Status tiles**, `status()` | A Remote Admin tile with the data source's health and the data's age |
| **`publishScreensaverView` + `screensaver.mode` (2026.10.35)** | Not v1. A later full-screen board could take over the screensaver during the window and hand it back after. |

**`minAppVersion`: 2026.10.42**, because of action settings. `headless` is not set, because the plugin needs a screen.

## Scope (v1, proposed)

- The bar only: expanded, collapsed and hidden. Up to three commutes.
- **Sources:** HA connection and direct transport.opendata.ch. (HA travel time for car/bike commutes waits for v2.)
- Time windows, an HA condition, presence expand, and over-the-screensaver as an option.
- The leave hint, delays, cancellations and data age.
- A per-commute tap action, the "leave now" entity and trigger, show/hide/refresh commands, and a status tile.
- English, French and German strings.
- **An original name and design.** No operator's livery, typeface, pictograms or trademarks. Rubik and MDI icons only.

**Not in v1:** the full-screen board or screensaver, GTFS-realtime, multi-leg journey detail beyond "1 change", and sounds.

## Options to settle

1. ~~First source~~: settled 2026-10-29, HA plus direct Swiss (see Decisions).
2. ~~Bar layout~~: settled 2026-10-29, both, as a setting.
3. **Polling budget:** the interval inside the window, and none outside it. Check transport.opendata.ch's current terms and limits before choosing.
4. **Leave hint maths:** walk plus a fixed buffer, or walk plus a buffer that grows with a delay's uncertainty. Also when "leave now" becomes "too late, next one".
5. **Coexistence with other top bars.** `setContentInsets` keeps the *largest* inset per edge, not the sum, so two plugins at `TOP` overlap. Options: a setting to choose top or bottom, an offset setting, or a shared "bar host" that our future bars (alert-banner, energy-flow) could share.

## Open questions

1. ~~Display name~~: settled 2026-10-29, "Commute Bar", id `commute-bar`.
2. ~~Car/bike commutes in v1~~: settled 2026-10-29, not in v1.
3. Should an HA "leave now" announcement be an example in the README (an automation on the published binary sensor), or left to the household?

## Decisions

- 2026-10-25 (geoff): worth incubating (as departure-board).
- 2026-10-29 (geoff): renamed **commute bar**; the first Kiosk Satellite idea to be worked on.
- 2026-10-29 (geoff): **sources = HA plus the direct Swiss API** (transport.opendata.ch), both in v1.
- 2026-10-29 (geoff): **bar layout = both** (one line per commute, or one rotating line), chosen in a setting.
- 2026-10-29 (geoff): **name "Commute Bar", id `commute-bar`.**
- 2026-10-29 (geoff): **car/bike commutes are not in v1.**
- 2026-10-29 (geoff): **graduated**: its own repo, `missing-foss/commute-bar`, for garfin-bot.
