# Changelog

Each version's section is what its release says in Kiosk Satellite's plugin update screen.

## 0.4.0

- **On a native dashboard, a bar at the top moves to the bottom**, the small tab too, and goes back when
  the dashboard closes. The dashboard's title and its close button stay free. This needs Kiosk
  Satellite 2026.12.41 or newer. On an older one, choose the bottom edge yourself.
- **Time to leave fires once per departure** with the Home Assistant source. It could fire several times,
  and Leave now could go off and on again.
- **A transport service that answers too slowly no longer holds the plugin up.** After 30 seconds, a
  request counts as no answer and is made again later.

## 0.3.2

- **A faulty answer from a transport service can no longer close Kiosk Satellite.** The plugin runs
  inside the app, so an answer too large for its memory ended the whole app. An answer over 2 MB now
  counts as no answer: the plugin's page says so, and the commute is asked for again later.
- **No other failure in the plugin's own tasks closes the app either**, or stops the bar's clock.

## 0.3.1

- **The README says how to install the plugin**, with a button that opens it in Kiosk Satellite, and
  **where data goes**: which service each commute asks, what a request contains, and when.
- Nothing changes in the bar or the card.

## 0.3.0

- **Commute**, a card for native dashboards: when to leave for the next train or bus, in a place of its
  own on the dashboard. It shows the most urgent commute, or the first, second or third of your list.
  A larger card adds the next departure and the arrival. Outside its window, it says when the commute
  is next shown.
- **The card names a cancelled departure**, for Belgian rail and Norway. The bar leaves it out, as
  before.
- **The bar's form: Off**, for a kiosk that only uses the card. Departures are then asked for only
  while a card is on screen.
- The plugin now asks for the **dashboard.card** permission, which lets it bring the card.
- Needs Kiosk Satellite 2026.12.8 or newer.
- **Connection lists only sensors** in its picker, on Kiosk Satellite 2026.12.10 and newer. It used to
  list every entity in Home Assistant.

## 0.2.1

- **It steps aside for a native dashboard's popups**, more info dialogs and questions, and comes back
  when they close, on Kiosk Satellite 2026.12.8 and newer. It used to draw over them.

## 0.2.0

- **Belgian rail through iRail**: a commute's **Departures from** can now be Belgian rail. Station
  names are matched against iRail's station list, and the plugin's page says which network found
  them.
- **Norway through Entur**: a commute's **Departures from** can now be Norway. Stops are looked up
  with Entur's geocoder, and departures come with live times. While an Entur commute is on the
  expanded bar, a small *Data from Entur* line credits the source, as its licence asks.
- **Default network**, at the top of the Commutes group, is what new commutes follow. It starts on
  *Choose a network*: until one is chosen, those commutes wait and say so. Saved commutes keep the
  source they were saved with.
- **The bar stays on screen over every page**, not only over the dashboard: the calendar, the Music
  Library, alarms and the other pages, on Kiosk Satellite 2026.11.14 and newer. On older releases it
  shows over the dashboard alone, as before.
- **It steps aside while a camera view is open**, and comes back when the view closes.
- **Duplicate**, next to Delete in a commute's editor, copies the commute with every field: a return
  trip is a copy and two edits.

## 0.1.0

The first version.

- **A slim bar at the top of the kiosk** that shows, for your regular trips, the next train or bus you
  can still catch and when to leave for it: **leave in N**, then **leave now**. It shows on each
  commute's days, inside its time window.
- **Two sources:** Home Assistant's Swiss public transport integration, or transport.opendata.ch
  directly, typing **From** and **To** as names.
- **Lines:** show only the journeys that use the lines you name. A journey that starts on foot departs
  with its first vehicle.
- **Show arrival time**, live when there's an estimate, planned otherwise. Off by default.
- **The bar's form:** always expanded, a small tab until tapped, or expand when someone is there (the
  default).
- **Readings, a trigger and three commands** for automations, and a status tile in Remote Admin.
- **In the device's language:** French, German and Italian, and English otherwise.
- The **then** departure is never the same train listed a second time.
