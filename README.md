<p align="center"><img src="assets/icon.png" width="128" alt="Commute Bar icon"></p>

<p align="center"><a href="https://ko-fi.com/missingfoss"><img src="https://img.shields.io/badge/Ko--fi-support-FF5E5B?logo=kofi&logoColor=white" alt="Support on Ko-fi"></a></p>

# Commute Bar

A plugin for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite): a slim bar at the top of the kiosk that shows, for the household's regular trips, the next train or bus you can still catch and when to leave for it. It shows up in the time windows you choose, and when someone is in front of the kiosk. The same commutes can sit on a native dashboard as [a card](#the-dashboard-card).

Data comes from Home Assistant (the Swiss public transport integration) or directly from a network: the Swiss open transport API (transport.opendata.ch), Belgian rail through iRail (api.irail.be), or Norway through Entur (api.entur.io).

The design is in `docs/`.

## What it shows

One line per commute, or one line that rotates through them:

- the next departure you can still reach on foot, and how far off it is. A delay shows as "+N";
- **leave in N** from a few minutes before you need to go, then **leave now** once your buffer is being used. A departure you can no longer reach is skipped, and the next one takes its place;
- the platform, and the departure after (**then**).

The leave hint plans with a delay one minute shorter than reported, since a delay can shrink. Data that is out of date greys the line out and says how old it is, and the hint goes away.

The bar follows the device's language in French, German and Italian, with English for any other, and changes at the next redraw. So do the status tile and the `next_` sensors' text. The `leave_now` sensor and the trigger don't depend on the wording. The settings and the status on the plugin's page stay in English: Kiosk Satellite 2026.10.45 has no way to translate a plugin's manifest.

The bar shows only on a commute's days, inside its window. **The bar's form** chooses how it waits. **Expand when someone is there**, the default, is a small tab in the corner that expands when the kiosk sees someone or the tab is tapped, and goes back to the tab a minute after. **Small tab until tapped** expands only on a tap, and **Always expanded** stays expanded through the window. The older on and off switch carries over: on becomes the default and off becomes **Always expanded**. While expanded, it keeps a Home Assistant dashboard clear of itself; the tab doesn't. A page that lays out its own edges, such as Panalume 0.44.1, may not make room: the expanded bar then covers the edge of its cards. **Small tab until tapped** suits such a page better.

**On a native dashboard, a bar at the top moves to the bottom**, and goes back when the dashboard closes. Kiosk Satellite makes room for a plugin's bar on Home Assistant's own dashboards, not on native ones, where a bar at the top would cover the title and the close button. The end of a long page stays under the expanded bar. This needs Kiosk Satellite 2026.12.41 or newer. On an older one the bar stays at the top, so put it at the bottom yourself (**Edge**).

## Installation

### Community Plugins (Recommended)

This button opens Commute Bar in your Kiosk Satellite, where you review it and choose **Trust and install**.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=missing-foss/commute-bar)

If it is listed in [Community Plugins](https://kiosksatellite.com/plugins/), you can also search for `Commute Bar` in **Settings > Plugin Manager > Browse plugins** in Kiosk Satellite.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/missing-foss/commute-bar` and choose **Preview**.
3. Review the plugin and choose **Trust and install**.

## Home Assistant

Set up a connection in Home Assistant's [Swiss public transport](https://www.home-assistant.io/integrations/swiss_public_transport/) integration first, then pick its **Departure** sensor as the commute's **Connection**. The picker lists your sensors (every entity before Kiosk Satellite 2026.12.10): type `departure` to find it.

The bar reads that sensor and the ones the integration creates beside it: the two departures after it, and the first one's delay, platform and line. The integration refreshes them anyway, so reading them costs nothing extra. It knows the delay of the first departure only. So inside a window, when the bar is expanded or when fewer than two departures are still in reach on foot, the plugin also calls the integration's `fetch_connections` action, for six departures with their delays. That is one more request to the transport API each time, and the plugin asks at most every two minutes.

A line greys out when the sensor is unavailable, or when its departure has already gone and the integration hasn't refreshed yet.

## Without Home Assistant

A commute can also read the Swiss open transport API, [transport.opendata.ch](https://transport.opendata.ch), directly. Type a station, stop or place into **From** and **To**, and save. The plugin looks each name up once, and again after 2, 4, then every 8 minutes if the lookup gets no answer, and shows what it found at the top of its page in Plugin Manager, such as `Work: Bern → Zürich HB, found on Swiss open transport. Every day, 06:45-08:15.`, or which name found nothing. The API guesses at close spellings, so check that line. It also says why the bar is empty, such as outside every window, with no network or when the API can't be reached.

**Lines** is optional. Type `15, 25` to show only journeys that use those lines in that order, with or without other vehicles around them; `IC 1` or `S3` also work. Case and spaces don't matter. A commute with Lines asks for 16 journeys instead of 4, in the same one request, and the status says so if none of them match. For another route between the same stops, add a second commute with its own Lines, days and window. Lines doesn't apply to the Home Assistant source.

**Show arrival time** is off by default. On, the line shows when the journey reaches **To**: `arrives ~07:31` is a live estimate that follows delays, and `arrives 07:30` is the planned time, used when the API has no estimate. With **Lines**, it's the arrival of the matching journey. The arrival drops off on screens narrower than 570 dp, or 630 dp in French and German and 590 dp in Italian, and `then` drops before it. The departure board used while the connection search fails has no arrival. Measured on 2026-10-31 over 192 journeys on 12 routes, 121 had an estimate, and none of the 9 that end on foot did. Home Assistant's integration gives a trip's duration but no arrival, so this doesn't apply to that source.

A journey that starts on foot departs with its first vehicle: the time, the platform and the leave hint are that vehicle's. Add the walk to **Walk to the stop**.

This needs a newer Android than 7.0, which doesn't trust the certificate the API uses: the plugin says so on its page. It was tested failing on Android 7.0 and working on Android 14; 7.1 and 8.1 weren't run. The Home Assistant source works on 7.0.

Apart from those lookups, the plugin asks only inside a window, with the screen on and the network up. It asks every minute while leaving is at most 20 minutes away, otherwise every 3 minutes. Each request is for four departures, from the time your walk reaches the stop. When the connection search fails, the plugin waits 2, then 4, then 8 minutes before trying it again. In between it reads the departure board at the From stop and keeps the trains that stop at To, so it shows direct trains only until the connection search answers again. A line greys out when it has had no answer for 3 minutes.

## Readings, the trigger and the commands

Readings appear on the plugin's page in Plugin Manager. With ESPHome on in Kiosk Satellite, they also reach Home Assistant as entities:

- **one text reading per commute**, with its line: `07:42 · +2 · in 9 min · leave in 3 · pl. 4 · then 07:57`. It is empty while the commute is outside its window or its condition doesn't hold;
- **Leave now**, a binary sensor: on while any commute says "leave now".

As Leave now turns on, the plugin also fires its **Time to leave** trigger, which you can map to any gesture action in Kiosk Satellite. If Leave now goes off and comes back within half a minute, the trigger doesn't fire a second time.

The plugin itself never makes a sound. To be told, add an automation in Home Assistant, for example one that flashes the hallway light:

```yaml
automation:
  - alias: "Time to leave"
    triggers:
      - trigger: state
        entity_id: binary_sensor.kiosk_leave_now   # your kiosk's Leave now entity
        to: "on"
    actions:
      - action: light.turn_on
        target:
          entity_id: light.hallway
        data:
          flash: short
```

Three commands can go in the drawer, on a gesture or on an ESPHome button:

- **Show** expands the bar for a minute;
- **Hide** takes it off the screen until its next window;
- **Refresh** asks for departures again, as soon as a minute has passed since the last request, however often it is pressed.

In Remote Admin, a **Commute Bar** status tile is green while every open commute has fresh data. It turns amber when one is stale or still waiting for its first answer, and stays grey outside the windows.

### Belgian rail (iRail)

A commute set to **Belgian rail (iRail)** works the same way, with Belgian station names such as `Gent-Sint-Pieters`. iRail has no station search, so the plugin fetches its list of about 700 stations once a day and matches each typed name itself: the same name first, ignoring case and accents, otherwise the first station whose name starts with it. The status line names the station it found and the network, so a name matched on the wrong network shows at once.

- **Departures** come from iRail's connection search, with the same rhythm and Lines as the Swiss source. iRail returns at most about seven journeys, so a commute with Lines chooses among those.
- **A cancelled train** is left off the bar.
- **iRail's departure board** names only each train's last stop, not where it calls, so there's no board to read while the connection search fails. The commute says it has no departures and waits 2, 4, then 8 minutes before asking again.
- **Every request** names the plugin and its source repository in its `User-Agent`, as iRail asks of its clients. No key is needed.

### Norway (Entur)

A commute set to **Norway (Entur)** works the same way, with Norwegian stop names such as `Oslo S`. Entur's geocoder looks up each typed name among stop places: the same name first, ignoring case and accents, otherwise the geocoder's first. A town's bus station often comes before its railway station, so type the stop's full name, such as `Lillehammer stasjon`, and check the status line, which names the stop found.

- **Departures** come from Entur's journey planner, with live times. A journey that starts with a walk inside the station shows its first train, bus or boat. Your own walk to the stop stays your commute's *Walk to the stop*.
- **A journey cancelled where you board or leave a train, bus or boat** is left off the bar.
- **There's no departure board to fall back on**: while the journey planner fails, the commute says so and waits 2, 4, then 8 minutes before asking again.
- **Every request** names the plugin in the `ET-Client-Name` header, as Entur asks of its clients. No key is needed.
- **The credit:** Entur's data is published under the Norwegian Licence for Open Government Data (NLOD) 2.0. So while an Entur commute is on the expanded bar, the bar ends with a small *Data from Entur* line. The collapsed tab has no room for it.

### Default network

A new commute's **Departures from** is **Default network**, which follows the setting of that name at the top of the Commutes group. It starts on **Choose a network**, so no country is assumed: until a network is chosen there, a commute on Default network says *Choose a network in the settings* on the plugin's page and is never polled. Changing the default moves every commute that follows it, and their stations are looked up again on the new network. A commute set to a network of its own keeps it. Commutes saved by 0.1.0 already store their own source, so they behave as before.

## Settings

Under **Plugin Manager → Commute Bar**:

- **Default network**: the network that commutes set to Default network use, or Choose a network;
- **Commutes** (up to three), each with:
  - a **Name** and an **Icon**;
  - **Walk to the stop** and a **Buffer**, in minutes;
  - **Departures from**: Default network, Home Assistant, the Swiss open transport API, Belgian rail (iRail) or Norway (Entur);
  - a **Connection**: the Departure sensor of a Swiss public transport connection in Home Assistant. Or, without Home Assistant, **From** and **To**;
  - **Days** (every day, Mon–Fri, Mon–Sat, Sat–Sun or one day) and a **Window** such as `06:45-08:15`. A window may cross midnight. A row whose window doesn't read as `HH:MM-HH:MM` is skipped, and the plugin's status says which;
  - **Only when**, optional: an entity, such as a workday sensor, and the state it must be in for the commute to show. Until Home Assistant has said what state it is in, the commute stays off the bar;
  - **Leave hint from**: how many minutes before leaving "leave in N" appears;
  - a **Tap action**, any Kiosk Satellite action, run when you tap the commute's line.

  **Duplicate**, next to **Delete** in a commute's editor, copies the commute with every field,
  the Tap action included, so a similar trip starts from an existing one. It needs a Kiosk
  Satellite release that has the button (older ones simply don't show it), and it is hidden once
  there are three commutes.
- **Layout**: one line per commute, or one rotating line. The rotating line shows each commute for 8 seconds, and the most urgent one for 16;
- **Edge**: top or bottom. With another plugin's bar at the top, put this one at the bottom: two bars at the same edge overlap. On a native dashboard, Top moves to the bottom too;
- **The bar's form**: **Always expanded**, **Small tab until tapped**, **Expand when someone is there**, the default, or **Off**, for a kiosk that only uses [the dashboard card](#the-dashboard-card);
- **Over the screensaver**: keeps the bar visible over the screensaver.

**Where the bar shows.** The bar stays on screen over the calendar, the Music Library, alarms and the
other pages, not only over the dashboard. It steps aside while a camera view is open, and for a native
dashboard's popups and more info dialogs, and comes back when they close.

## The dashboard card

On a native dashboard, choose **Add card** and pick **Commute**. The card shows one commute in its own
place: what to do in large letters (*leave in 4*, then *leave now*), or the departure itself while
there is plenty of time, then the departure, its delay and its platform.

Its one setting, **Commute**, is **The most urgent** (the default) or **First**, **Second** or
**Third**, in the order of the plugin's list. The commutes themselves are set up once, on the plugin's
page. The card is added 6 columns wide and 2 rows high. From 9 columns by 3 rows it also shows the
minutes to the departure, the one after it, and the arrival for a commute with *Show arrival time*. A
tap does what the card's own **Tap** setting says; a commute's **Tap action** belongs to the bar.

- **Outside its window**, or while its *Only when* doesn't hold, a commute turns grey and says when
  its window next opens, such as *tomorrow, from 06:45 to 08:15*. Nothing is asked for then.
- **A cancelled departure** is named, such as *07:32 cancelled*, beside the next one that runs. Belgian
  rail and Entur mark them; Swiss data doesn't, and the bar leaves them out as before.
- **Old data** turns grey, with its age instead of a hint.
- **Data from Entur** shows on the card while its commute reads Entur.

With **The bar's form** on **Off**, departures from a network are asked for only while a card is on
screen. While none is, those commutes' readings are empty and **Leave now** is off, so an automation
that relies on them needs the bar on. If a card comes on screen while it is already time to leave,
**Time to leave** fires then. The **Show** command does nothing while the bar is off.

## Requirements

Kiosk Satellite 2026.12.8 or newer, on Android 7.0 or newer, on a device with a screen.

## Where data goes

Commute Bar asks only the service each commute is set to. Nothing is sent to us: the plugin itself has no account, no statistics and no crash reports, and your commutes stay in its settings on the kiosk.

| Departures from | Where requests go | What they contain |
|---|---|---|
| Swiss open transport API | `transport.opendata.ch` | the From and To names as you typed them, to find the stations; then the two stations and the day and time to leave from |
| Belgian rail (iRail) | `api.irail.be` | nothing you typed: the plugin downloads the station list and finds the names itself; then the two stations and the day and time |
| Norway (Entur) | `api.entur.io` | the From and To names as you typed them, to find the stops; then the two stops and the day and time |
| Home Assistant | your own Home Assistant | which connection to read and how many departures to ask for (six), and the entity in *Only when*, whatever the source |

- **The time in a request** is now plus your walk to the stop. A commute's name, window, lines, buffer and tap action are never in a request.
- **As with any website,** the service sees your network's IP address. Each request to a network also names the plugin and its source repository, not your kiosk.
- **When:** the names are looked up when the plugin starts and when you save a new one, and again if a lookup got no answer. Departures are asked for only on a commute's days, inside its window, while its *Only when* holds, with the screen on, and while the bar isn't **Off** or a card is on screen. For each commute that is at most once a minute from a network, and at most every two minutes from Home Assistant, or one minute after you use **Refresh**.
- **With Home Assistant,** the plugin sends nothing to a transport service itself. Home Assistant's integration asks the Swiss open transport API, on its own schedule and when the plugin asks it for departures.
- **What Home Assistant gets:** with ESPHome on in Kiosk Satellite, each commute's name and line, and whether it is time to leave. The status tile is for Remote Admin.
- **What it reads on the kiosk:** whether the screen is on, the network is up, someone is in front of it, a camera view or a popup is open, and how many of its cards are on screen. It uses these to decide what to show and when to ask, and none of it is in a request.

## Develop

You need Python 3, JDK 17 or newer, Node.js 18 or newer, and an Android SDK with a platform and build-tools (`ANDROID_HOME` set).

```sh
python3 tools/test.py                            # every test
python3 tools/build.py --android-platform 35     # dist/commute-bar-<version>.zip
```

The build also writes the ZIP's SBOM beside it, `commute-bar-<version>.zip.cdx.json` (CycloneDX 1.7, by `tools/sbom.py`), and `SHA256SUMS` over both. Nothing third-party goes into the ZIP, so the SBOM lists the plugin alone, with the ZIP's SHA-256. It fails if the ZIP gains an entry that `tools/sbom.py` doesn't name as the plugin's own (each file by name): a new file has to be looked at there, and listed in the SBOM if it isn't the plugin's own.

`tools/test.py` runs:

- the bar's rules without a host (`tests/LogicTest.java`): windows and days, the leave hint, each line's text and what the bar shows when;
- the plugin against the SDK without a device (`tests/CommuteBarTest.java`), with a hand-written host and a clock the test moves;
- the Home Assistant source (`tests/HaSourceTest.java`) against a host that answers the way Home Assistant does;
- the direct source (`tests/DirectSourceTest.java`) against answers in the API's own shape: the requests, the polling pace, the fallback and the station lookup;
- what the dashboard card says, and when it asks for departures (`tests/CardTest.java`), and the card's template (`assets/cards/commute.json`) in Node (`tests/card.test.js`);
- the manifest's checks (`tests/manifest.test.js`), and the build tools' own tests.

The icon's source is `art/icon.svg`. Render it with `rsvg-convert -w 256 -h 256 art/icon.svg -o assets/icon.png`.

## Support

Commute Bar is free. If it gets you to the train on time and you'd like to support its development, you can on [Ko-fi](https://ko-fi.com/missingfoss).

## Licence

[Apache-2.0](LICENSE), as the plugin template and SDK it builds on.
